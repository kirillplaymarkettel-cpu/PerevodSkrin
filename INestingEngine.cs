using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading;
using Clipper2Lib;
using NestFlowCnc.Core.Geometry;
using NestFlowCnc.Core.Models;

namespace NestFlowCnc.Core.Nesting;

public interface INestingEngine
{
    string Name { get; }
    NestingAlgorithmType AlgorithmType { get; }

    NestingResult Nest(
        IReadOnlyList<PartDefinition> parts,
        SheetModel sheetTemplate,
        NestingOptions options,
        IProgress<NestingProgress>? progress = null,
        CancellationToken ct = default);
}

internal sealed record PartInstanceTask(PartDefinition Definition, int CopyIndex);

internal static class NestingHelpers
{
    public static List<PartInstanceTask> ExpandInstances(IReadOnlyList<PartDefinition> definitions)
    {
        var list = new List<PartInstanceTask>();
        foreach (var def in definitions)
        {
            if (def.OuterContour.Points.Count < 3) continue;
            int qty = Math.Max(1, def.Quantity);
            for (int c = 0; c < qty; c++)
            {
                list.Add(new PartInstanceTask(def, c));
            }
        }
        return list;
    }

    public static SheetModel CloneSheetTemplate(SheetModel template, int sheetIndex)
    {
        var sheet = new SheetModel
        {
            Index = sheetIndex,
            WidthMm = template.WidthMm,
            HeightMm = template.HeightMm,
            MarginLeftMm = template.MarginLeftMm,
            MarginRightMm = template.MarginRightMm,
            MarginTopMm = template.MarginTopMm,
            MarginBottomMm = template.MarginBottomMm,
            RemnantBoundary = template.RemnantBoundary?.Clone()
        };

        foreach (var z in template.KeepOutZones)
        {
            sheet.KeepOutZones.Add(new KeepOutZone
            {
                Label = z.Label,
                Shape = z.Shape,
                CenterX = z.CenterX,
                CenterY = z.CenterY,
                WidthMm = z.WidthMm,
                HeightMm = z.HeightMm
            });
        }

        return sheet;
    }

    public static List<double> GetAllowedAngles(PartDefinition def, int maxAngleSamples = 16)
    {
        switch (def.RotationMode)
        {
            case RotationMode.Locked0:
                return new List<double> { 0.0 };

            case RotationMode.Grain180:
                return new List<double> { 0.0, 180.0 };

            case RotationMode.Free:
            default:
                double step = def.RotationStepDeg > 0.1 ? def.RotationStepDeg : 90.0;
                int rawCount = Math.Max(1, (int)Math.Round(360.0 / step));

                double effectiveStep = rawCount > maxAngleSamples ? 360.0 / maxAngleSamples : step;
                var angles = new List<double>();
                for (double a = 0; a < 360.0 - 1e-4; a += effectiveStep)
                {
                    angles.Add(Math.Round(a, 2));
                }
                if (angles.Count == 0) angles.Add(0.0);
                return angles;
        }
    }

    public static Paths64 BuildUsableContainer(SheetModel sheet)
    {
        var poly = ClipperBridge.ToPath64(sheet.GetUsableBoundaryPolygon());
        if (poly.Count < 3) return new Paths64();
        if (Clipper.Area(poly) < 0) poly.Reverse();
        return new Paths64 { poly };
    }

    public static List<(Rect2D Bounds, Paths64 Paths)> BuildKeepOutObstacles(SheetModel sheet)
    {
        var list = new List<(Rect2D, Paths64)>();
        foreach (var zone in sheet.KeepOutZones)
        {
            var path = ClipperBridge.ToPath64(zone.ToPolygon());
            if (path.Count < 3) continue;
            if (Clipper.Area(path) < 0) path.Reverse();
            list.Add((zone.GetBounds().Inflate(0.5), new Paths64 { path }));
        }
        return list;
    }

    public static bool IsPlacementValidExact(
        PartDefinition candidateDef,
        double offsetX,
        double offsetY,
        double angleDeg,
        double partGapMm,
        bool allowNestInHoles,
        SheetModel sheet,
        Paths64 usableContainer,
        IReadOnlyList<(Rect2D Bounds, Paths64 Paths)> keepOuts,
        IReadOnlyList<PlacedPartGeometry> placedGeoms)
    {
        var transform = new Transform2D(offsetX, offsetY, angleDeg);
        var outerBounds = candidateDef.OuterContour.GetTransformedBounds(transform);

        if (sheet.RemnantBoundary is not { Points.Count: >= 3 })
        {
            var ub = sheet.UsableBounds;
            const double tol = 0.02;
            if (outerBounds.MinX < ub.MinX - tol || outerBounds.MaxX > ub.MaxX + tol ||
                outerBounds.MinY < ub.MinY - tol || outerBounds.MaxY > ub.MaxY + tol)
            {
                return false;
            }
        }
        else
        {
            var worldOuter = new Paths64 { EnsureCcw(ClipperBridge.ToPath64(candidateDef.OuterContour, transform)) };
            if (!ClipperBridge.IsFullyInside(worldOuter, usableContainer))
                return false;
        }

        ClipperBridge.EnsurePartHaloCache(candidateDef, partGapMm);
        var candHaloBounds = outerBounds.Inflate(partGapMm * 0.5 + 0.5);
        Paths64? candHalo = null;

        foreach (var (kBounds, kPaths) in keepOuts)
        {
            if (!candHaloBounds.Intersects(kBounds)) continue;
            candHalo ??= TransformLocalPolysToPaths64(candidateDef.CachedLocalHaloPolygons, transform);
            if (ClipperBridge.PolygonsOverlap(candHalo, kPaths))
                return false;
        }

        foreach (var placed in placedGeoms)
        {
            if (!candHaloBounds.Intersects(placed.HaloBounds))
                continue;

            candHalo ??= TransformLocalPolysToPaths64(candidateDef.CachedLocalHaloPolygons, transform);

            if (allowNestInHoles && placed.SafeHoleContainers.Count > 0)
            {
                bool fitsInsideAHole = false;
                foreach (var holeSafe in placed.SafeHoleContainers)
                {
                    if (!holeSafe.Bounds.Intersects(candHaloBounds)) continue;
                    if (ClipperBridge.IsFullyInside(candHalo, holeSafe.Paths))
                    {
                        fitsInsideAHole = true;
                        break;
                    }
                }
                if (fitsInsideAHole)
                    continue;
            }

            if (ClipperBridge.PolygonsOverlap(candHalo, placed.HaloPaths))
                return false;
        }

        return true;
    }

    public static PlacedPartGeometry BuildPlacedGeometry(PartPlacement placement, double partGapMm, bool buildHoleContainers)
    {
        ClipperBridge.EnsurePartHaloCache(placement.Definition, partGapMm);
        var halo = ClipperBridge.GetWorldHaloPaths64(placement, partGapMm);
        var bounds = placement.GetWorldBounds().Inflate(partGapMm * 0.5 + 0.5);

        var safeHoles = new List<(Rect2D Bounds, Paths64 Paths)>();
        if (buildHoleContainers && placement.Definition.Holes.Count > 0)
        {
            double halfGap = partGapMm * 0.5;
            foreach (var hole in placement.Definition.Holes)
            {
                if (!hole.IsClosed || hole.Points.Count < 3 || hole.Area < 100.0)
                    continue;

                var hPath = EnsureCcw(ClipperBridge.ToPath64(hole, placement.Transform));
                if (hPath.Count < 3) continue;

                var eroded = halfGap > 1e-4
                    ? ClipperBridge.InflateSingle(hPath, -halfGap, JoinType.Round, EndType.Polygon, arcToleranceMm: 0.25)
                    : new Paths64 { hPath };

                if (eroded.Count > 0 && ClipperBridge.AreaMm2(eroded) > 25.0)
                {
                    var pts = eroded.SelectMany(ClipperBridge.ToPoints2D);
                    safeHoles.Add((Rect2D.FromPoints(pts), eroded));
                }
            }
        }

        return new PlacedPartGeometry(placement, bounds, halo, safeHoles);
    }

    public static Paths64 TransformLocalPolysToPaths64(List<List<Point2D>> localPolys, Transform2D transform)
    {
        var paths = new Paths64(localPolys.Count);
        foreach (var poly in localPolys)
        {
            var path = new Path64(poly.Count);
            foreach (var pt in poly)
                path.Add(ClipperBridge.ToPoint64(transform.Apply(pt)));
            if (path.Count >= 3)
                paths.Add(EnsureCcw(path));
        }
        return paths;
    }

    public static Path64 EnsureCcw(Path64 path)
    {
        if (path.Count >= 3 && Clipper.Area(path) < 0)
            path.Reverse();
        return path;
    }
}

internal sealed record PlacedPartGeometry(
    PartPlacement Placement,
    Rect2D HaloBounds,
    Paths64 HaloPaths,
    List<(Rect2D Bounds, Paths64 Paths)> SafeHoleContainers);
