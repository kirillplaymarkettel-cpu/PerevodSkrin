using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Linq;
using System.Threading;
using NestFlowCnc.Core.Geometry;
using NestFlowCnc.Core.Models;

namespace NestFlowCnc.Core.Nesting;

/// <summary>
/// Режим 1: Быстрая прямоугольная раскладка (MaxRects Bottom-Left) с поддержкой мультилиста,
/// зон прижима, замков текстуры и опционального вложения мелких деталей в крупные пустоты.
/// </summary>
public sealed class BoundingBoxNestingEngine : INestingEngine
{
    public string Name => "Быстро (Прямоугольники)";
    public NestingAlgorithmType AlgorithmType => NestingAlgorithmType.BoundingBox;

    public NestingResult Nest(
        IReadOnlyList<PartDefinition> parts,
        SheetModel sheetTemplate,
        NestingOptions options,
        IProgress<NestingProgress>? progress = null,
        CancellationToken ct = default)
    {
        var sw = Stopwatch.StartNew();
        var result = new NestingResult { AlgorithmName = Name };

        var queue = NestingHelpers.ExpandInstances(parts)
            .OrderByDescending(t => Math.Max(t.Definition.LocalBounds.Width, t.Definition.LocalBounds.Height))
            .ThenByDescending(t => t.Definition.LocalBounds.Area)
            .ToList();

        int totalCount = queue.Count;
        int placedTotal = 0;

        foreach (var def in parts)
            ClipperBridge.EnsurePartHaloCache(def, options.PartGapMm);

        var remaining = new List<PartInstanceTask>(queue);
        int sheetIdx = 0;

        while (remaining.Count > 0)
        {
            ct.ThrowIfCancellationRequested();

            var sheet = NestingHelpers.CloneSheetTemplate(sheetTemplate, sheetIdx);
            var usableContainer = NestingHelpers.BuildUsableContainer(sheet);
            var keepOuts = NestingHelpers.BuildKeepOutObstacles(sheet);
            var placedGeoms = new List<PlacedPartGeometry>();

            var freeRects = new List<Rect2D> { sheet.UsableBounds };
            foreach (var zone in sheet.KeepOutZones)
            {
                SplitFreeRectsByObstacle(freeRects, zone.GetBounds().Inflate(options.PartGapMm * 0.5));
            }

            var nextRemaining = new List<PartInstanceTask>();
            int placedOnThisSheet = 0;

            foreach (var task in remaining)
            {
                ct.ThrowIfCancellationRequested();

                var angles = NestingHelpers.GetAllowedAngles(task.Definition, maxAngleSamples: 4);
                bool placed = false;

                if (options.AllowNestInHoles && placedGeoms.Count > 0)
                {
                    if (TryPlaceInsideExistingHole(task, angles, options, sheet, usableContainer, keepOuts, placedGeoms, out var holePlacement))
                    {
                        sheet.Placements.Add(holePlacement);
                        placedGeoms.Add(NestingHelpers.BuildPlacedGeometry(holePlacement, options.PartGapMm, options.AllowNestInHoles));
                        placed = true;
                    }
                }

                if (!placed)
                {
                    double bestScore = double.PositiveInfinity;
                    double bestX = 0, bestY = 0, bestAngle = 0;
                    Rect2D bestOccupied = Rect2D.Empty;
                    bool found = false;

                    foreach (double angle in angles)
                    {
                        var rotBounds = task.Definition.OuterContour.GetTransformedBounds(new Transform2D(0, 0, angle));
                        double reqW = rotBounds.Width + options.PartGapMm;
                        double reqH = rotBounds.Height + options.PartGapMm;

                        foreach (var fr in freeRects)
                        {
                            double usableW = fr.Width + (Math.Abs(fr.MaxX - sheet.UsableBounds.MaxX) < 0.1 ? options.PartGapMm : 0);
                            double usableH = fr.Height + (Math.Abs(fr.MaxY - sheet.UsableBounds.MaxY) < 0.1 ? options.PartGapMm : 0);

                            if (rotBounds.Width > usableW + 0.05 || rotBounds.Height > usableH + 0.05)
                                continue;

                            double candX = fr.MinX - rotBounds.MinX;
                            double candY = fr.MinY - rotBounds.MinY;
                            double score = candX + candY * 0.25;

                            if (score >= bestScore)
                                continue;

                            if (NestingHelpers.IsPlacementValidExact(
                                    task.Definition, candX, candY, angle,
                                    options.PartGapMm, options.AllowNestInHoles,
                                    sheet, usableContainer, keepOuts, placedGeoms))
                            {
                                bestScore = score;
                                bestX = candX;
                                bestY = candY;
                                bestAngle = angle;
                                bestOccupied = new Rect2D(fr.MinX, fr.MinY, fr.MinX + reqW, fr.MinY + reqH);
                                found = true;
                            }
                        }
                    }

                    if (found)
                    {
                        var placement = new PartPlacement(task.Definition, task.CopyIndex, sheetIdx)
                        {
                            OffsetX = bestX,
                            OffsetY = bestY,
                            AngleDeg = bestAngle
                        };

                        sheet.Placements.Add(placement);
                        placedGeoms.Add(NestingHelpers.BuildPlacedGeometry(placement, options.PartGapMm, options.AllowNestInHoles));
                        SplitFreeRectsByObstacle(freeRects, bestOccupied);
                        placed = true;
                    }
                }

                if (placed)
                {
                    placedOnThisSheet++;
                    placedTotal++;
                    progress?.Report(new NestingProgress(
                        totalCount > 0 ? (placedTotal * 100.0) / totalCount : 100.0,
                        $"Прямоугольная раскладка: Лист {sheetIdx + 1}, размещено {placedTotal}/{totalCount}",
                        placedTotal, totalCount, sheetIdx + 1, sheet.FillEfficiencyPercent));
                }
                else
                {
                    nextRemaining.Add(task);
                }
            }

            if (placedOnThisSheet == 0)
            {
                if (result.Sheets.Count == 0)
                    result.Sheets.Add(sheet);
                result.UnplacedInstances = nextRemaining.Count;
                break;
            }

            result.Sheets.Add(sheet);
            remaining = nextRemaining;
            sheetIdx++;
        }

        result.PlacedInstances = placedTotal;
        result.Elapsed = sw.Elapsed;
        return result;
    }

    private static bool TryPlaceInsideExistingHole(
        PartInstanceTask task,
        List<double> angles,
        NestingOptions options,
        SheetModel sheet,
        Clipper2Lib.Paths64 usableContainer,
        IReadOnlyList<(Rect2D Bounds, Clipper2Lib.Paths64 Paths)> keepOuts,
        IReadOnlyList<PlacedPartGeometry> placedGeoms,
        out PartPlacement placement)
    {
        placement = null!;
        double partArea = task.Definition.OuterContour.Area;

        foreach (var host in placedGeoms)
        {
            foreach (var hole in host.SafeHoleContainers)
            {
                if (hole.Bounds.Area < partArea * 1.05) continue;

                foreach (double angle in angles)
                {
                    var rotBounds = task.Definition.OuterContour.GetTransformedBounds(new Transform2D(0, 0, angle));
                    if (rotBounds.Width > hole.Bounds.Width || rotBounds.Height > hole.Bounds.Height)
                        continue;

                    double cx = hole.Bounds.Center.X - rotBounds.Center.X;
                    double cy = hole.Bounds.Center.Y - rotBounds.Center.Y;

                    if (NestingHelpers.IsPlacementValidExact(
                            task.Definition, cx, cy, angle,
                            options.PartGapMm, true,
                            sheet, usableContainer, keepOuts, placedGeoms))
                    {
                        placement = new PartPlacement(task.Definition, task.CopyIndex, sheet.Index)
                        {
                            OffsetX = cx,
                            OffsetY = cy,
                            AngleDeg = angle
                        };
                        return true;
                    }
                }
            }
        }

        return false;
    }

    private static void SplitFreeRectsByObstacle(List<Rect2D> freeRects, Rect2D obstacle)
    {
        for (int i = freeRects.Count - 1; i >= 0; i--)
        {
            var fr = freeRects[i];
            if (!fr.Intersects(obstacle))
                continue;

            freeRects.RemoveAt(i);

            if (obstacle.MinX > fr.MinX + 0.5)
                freeRects.Add(new Rect2D(fr.MinX, fr.MinY, obstacle.MinX, fr.MaxY));
            if (obstacle.MaxX < fr.MaxX - 0.5)
                freeRects.Add(new Rect2D(obstacle.MaxX, fr.MinY, fr.MaxX, fr.MaxY));
            if (obstacle.MinY > fr.MinY + 0.5)
                freeRects.Add(new Rect2D(fr.MinX, fr.MinY, fr.MaxX, obstacle.MinY));
            if (obstacle.MaxY < fr.MaxY - 0.5)
                freeRects.Add(new Rect2D(fr.MinX, obstacle.MaxY, fr.MaxX, fr.MaxY));
        }

        for (int i = freeRects.Count - 1; i >= 0; i--)
        {
            var a = freeRects[i];
            if (a.Width < 2.0 || a.Height < 2.0)
            {
                freeRects.RemoveAt(i);
                continue;
            }

            for (int j = 0; j < freeRects.Count; j++)
            {
                if (i == j) continue;
                var b = freeRects[j];
                if (a.MinX >= b.MinX - 0.01 && a.MaxX <= b.MaxX + 0.01 &&
                    a.MinY >= b.MinY - 0.01 && a.MaxY <= b.MaxY + 0.01)
                {
                    freeRects.RemoveAt(i);
                    break;
                }
            }
        }
    }
}
