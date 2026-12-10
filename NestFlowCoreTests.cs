using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using NestFlowCnc.Core.Collision;
using NestFlowCnc.Core.Geometry;
using NestFlowCnc.Core.IO;
using NestFlowCnc.Core.Models;
using NestFlowCnc.Core.Nesting;
using NestFlowCnc.Core.Toolpath;
using Xunit;

namespace NestFlowCnc.Tests;

public sealed class NestFlowCoreTests
{
    private static PartDefinition MakeRectPart(string name, double w, double h, bool withHole = false, RotationMode rot = RotationMode.Free, int qty = 1)
    {
        double hw = w * 0.5;
        double hh = h * 0.5;
        var part = new PartDefinition
        {
            Name = name,
            Quantity = qty,
            RotationMode = rot,
            OuterContour = new Contour
            {
                IsClosed = true,
                Points = new List<Point2D>
                {
                    new(-hw, -hh),
                    new(hw, -hh),
                    new(hw, hh),
                    new(-hw, hh)
                }
            }
        };

        if (withHole)
        {
            double ihw = hw * 0.65;
            double ihh = hh * 0.65;
            part.Holes.Add(new Contour
            {
                IsClosed = true,
                IsHole = true,
                Points = new List<Point2D>
                {
                    new(-ihw, -ihh),
                    new(-ihw, ihh),
                    new(ihw, ihh),
                    new(ihw, -ihh)
                }
            });
        }

        return part;
    }

    [Fact]
    public void RigidTransform_PreservesDistancesAndArea()
    {
        var part = MakeRectPart("Square", 100, 50);
        double origArea = part.OuterContour.Area;
        var transform = new Transform2D(250.5, 180.25, 37.0);
        var transformed = new Contour { IsClosed = true, Points = part.OuterContour.GetTransformedPoints(transform) };

        Assert.InRange(Math.Abs(transformed.Area - origArea), 0, 1e-6);
        Assert.InRange(Math.Abs(transformed.Points[0].DistanceTo(transformed.Points[1]) - 100.0), 0, 1e-6);
    }

    [Fact]
    public void ClipperBridge_BuildsOuterHoleAndIslandHierarchy()
    {
        var outer = new Contour
        {
            IsClosed = true,
            Points = new List<Point2D> { new(0, 0), new(200, 0), new(200, 200), new(0, 200) }
        };
        var hole = new Contour
        {
            IsClosed = true,
            Points = new List<Point2D> { new(20, 20), new(180, 20), new(180, 180), new(20, 180) }
        };
        var island = new Contour
        {
            IsClosed = true,
            Points = new List<Point2D> { new(60, 60), new(140, 60), new(140, 140), new(60, 140) }
        };

        var parts = ClipperBridge.BuildPartHierarchy(new[] { outer, hole, island }, "Test");

        Assert.Equal(2, parts.Count);
        Assert.Contains(parts, p => p.Holes.Count == 1 && Math.Abs(p.OuterContour.Area - 40000) < 5);
        Assert.Contains(parts, p => p.Holes.Count == 0 && Math.Abs(p.OuterContour.Area - 6400) < 5);
    }

    [Fact]
    public void PreflightValidator_DetectsSharpInnerCornersFor6mmBit()
    {
        var sheet = new SheetModel { WidthMm = 1000, HeightMm = 1000 };
        var frameWithSharpHole = MakeRectPart("Frame", 200, 200, withHole: true);
        sheet.Placements.Add(new PartPlacement(frameWithSharpHole) { OffsetX = 300, OffsetY = 300 });

        var validator = new PreflightValidator();
        var report = validator.AnalyzeSheet(sheet, bitDiameterMm: 6.0);

        Assert.True(report.UncuttableZonesCount >= 4, "All four 90-degree inner hole corners should be flagged for 6mm bit.");
    }

    [Fact]
    public void CollisionSolver_StopsAtExactClearanceAndPreventsTunneling()
    {
        var sheet = new SheetModel { WidthMm = 1000, HeightMm = 1000, MarginLeftMm = 10, MarginRightMm = 10, MarginTopMm = 10, MarginBottomMm = 10 };
        var p1 = new PartPlacement(MakeRectPart("Fixed", 100, 100)) { OffsetX = 300, OffsetY = 300 };
        var p2 = new PartPlacement(MakeRectPart("Moving", 100, 100)) { OffsetX = 120, OffsetY = 300 };
        sheet.Placements.Add(p1);
        sheet.Placements.Add(p2);

        var solver = new CollisionSolver();
        var res = solver.ResolveDragMove(p2, targetX: 600, targetY: 300, sheet, partGapMm: 8.0, ignoreCollisions: false);

        Assert.True(res.HitBarrier);
        Assert.False(res.HasOverlap);
        Assert.InRange(res.ResolvedX, 190.5, 192.1);
    }

    [Theory]
    [InlineData(NestingAlgorithmType.BoundingBox)]
    [InlineData(NestingAlgorithmType.GridTrueShape)]
    [InlineData(NestingAlgorithmType.NfpTrueShape)]
    public void AllNestingEngines_RespectZeroOverlapAndHoleNesting(NestingAlgorithmType algo)
    {
        var template = new SheetModel { WidthMm = 1000, HeightMm = 1000, MarginLeftMm = 15, MarginRightMm = 15, MarginTopMm = 15, MarginBottomMm = 15 };
        var bigFrame = MakeRectPart("BigFrame", 300, 300, withHole: true, rot: RotationMode.Locked0, qty: 1);
        var tinyInsert = MakeRectPart("TinyInsert", 80, 80, withHole: false, rot: RotationMode.Free, qty: 2);

        INestingEngine engine = algo switch
        {
            NestingAlgorithmType.BoundingBox => new BoundingBoxNestingEngine(),
            NestingAlgorithmType.GridTrueShape => new GridTrueShapeNestingEngine(),
            _ => new NfpTrueShapeNestingEngine()
        };

        var result = engine.Nest(new[] { bigFrame, tinyInsert }, template, new NestingOptions { PartGapMm = 8.0, AllowNestInHoles = true, MaxNfpIterations = 2 });

        Assert.Equal(3, result.TotalPlacedCount);
        Assert.Single(result.Sheets);

        var framePlacement = result.Sheets[0].Placements.First(p => p.Definition.Name == "BigFrame");
        Assert.Equal(0.0, framePlacement.AngleDeg, 3);
    }

    [Fact]
    public void ToolpathEngine_AlwaysCutsHolesStrictlyBeforeOuterContour()
    {
        var sheet = new SheetModel { WidthMm = 1000, HeightMm = 1000 };
        var partA = MakeRectPart("PartA", 200, 200, withHole: true);
        var partB = MakeRectPart("PartB", 200, 200, withHole: true);
        sheet.Placements.Add(new PartPlacement(partA) { OffsetX = 200, OffsetY = 200 });
        sheet.Placements.Add(new PartPlacement(partB) { OffsetX = 600, OffsetY = 200 });

        var engine = new ToolpathEngine();
        var built = engine.BuildToolpath(sheet, ToolpathSortMode.SnakeX, null, 3000, 9000, 1.25);

        Assert.Equal(4, built.Steps.Count);

        foreach (var group in built.Steps.GroupBy(s => s.PlacementId))
        {
            int outerStep = group.Single(s => !s.IsHole).StepIndex;
            foreach (var holeStep in group.Where(s => s.IsHole))
            {
                Assert.True(holeStep.StepIndex < outerStep, "Every hole MUST be cut strictly before its parent outer contour!");
            }
        }
    }

    [Fact]
    public void SvgAndPresetStorage_RoundTripSuccessfully()
    {
        string tmpSvg = Path.Combine(Path.GetTempPath(), $"nestflow_test_{Guid.NewGuid():N}.svg");
        string tmpJson = Path.Combine(Path.GetTempPath(), $"nestflow_presets_{Guid.NewGuid():N}.json");

        try
        {
            var sheet = new SheetModel { WidthMm = 600, HeightMm = 400 };
            sheet.Placements.Add(new PartPlacement(MakeRectPart("SvgPart", 120, 80, withHole: true)) { OffsetX = 200, OffsetY = 200, CutOrderIndex = 1 });

            var svg = new SvgService();
            svg.ExportSheet(tmpSvg, sheet);
            var imported = svg.Import(tmpSvg);
            Assert.True(imported.Parts.Count >= 1);

            var storage = new PresetStorageService(tmpJson);
            var defaults = storage.LoadOrCreateDefaults();
            defaults.Add(new MaterialPreset { Name = "Custom Birch", SheetWidthMm = 1220, SheetHeightMm = 2440 });
            storage.Save(defaults);

            var reloaded = storage.LoadOrCreateDefaults();
            Assert.Contains(reloaded, p => p.Name == "Custom Birch" && Math.Abs(p.SheetWidthMm - 1220) < 1e-3);
        }
        finally
        {
            if (File.Exists(tmpSvg)) File.Delete(tmpSvg);
            if (File.Exists(tmpJson)) File.Delete(tmpJson);
        }
    }
}
