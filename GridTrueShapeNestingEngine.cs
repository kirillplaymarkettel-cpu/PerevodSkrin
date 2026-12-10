using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Threading;
using Clipper2Lib;
using NestFlowCnc.Core.Geometry;
using NestFlowCnc.Core.Models;

namespace NestFlowCnc.Core.Nesting;

/// <summary>
/// Режим 2: «Точно (Сетка)» — быстрая фигурная раскладка по растровой сетке занятости
/// с финальной геометрической верификацией через Clipper2 (гарантия нулевых пересечений).
/// </summary>
public sealed class GridTrueShapeNestingEngine : INestingEngine
{
    public string DisplayName => "Точно (Сетка)";

    public NestingResult Nest(
        IReadOnlyList<PartDefinition> definitions,
        SheetModel sheetTemplate,
        NestingOptions options,
        IProgress<NestingProgress>? progress = null,
        CancellationToken ct = default)
    {
        var sw = Stopwatch.StartNew();
        var jobs = NestingHelpers.ExpandJobs(definitions);
        var result = new NestingResult
        {
            TotalRequestedCount = jobs.Count,
            AlgorithmName = DisplayName
        };

        foreach (var def in definitions)
            ClipperBridge.EnsurePartHaloCache(def, options.PartGapMm);

        // Адаптивный размер ячейки сетки: баланс между скоростью и плотностью (~250..420 ячеек по длинной стороне)
        double maxSheetDim = Math.Max(sheetTemplate.WidthMm, sheetTemplate.HeightMm);
        double cellSize = Math.Clamp(Math.Max(options.GridCellSizeMm, maxSheetDim / 340.0), 2.5, 10.0);

        var remaining = new List<PartJob>(jobs);
        int sheetIdx = 0;
        int placedTotal = 0;

        while (remaining.Count > 0 && sheetIdx < 32)
        {
            ct.ThrowIfCancellationRequested();

            var sheet = NestingHelpers.CloneSheetTemplate(sheetTemplate, sheetIdx);
            var usable = sheet.UsableBounds;
            var usableContainer = NestingHelpers.BuildUsableContainer(sheet);
            var keepOutPaths = NestingHelpers.BuildKeepOutPaths(sheet);

            int gridW = Math.Max(1, (int)Math.Floor(usable.Width / cellSize));
            int gridH = Math.Max(1, (int)Math.Floor(usable.Height / cellSize));
            var sheetGrid = new bool[gridW * gridH];

            // Запрещаем области вне делового обрезка и зоны саморезов в растровой сетке
            if (sheet.RemnantBoundary is { Points.Count: >= 3 })
            {
                var remPath = ClipperBridge.ToPath64(sheet.RemnantBoundary.Points);
                for (int gy = 0; gy < gridH; gy++)
                {
                    double wy = usable.MinY + (gy + 0.5) * cellSize;
                    for (int gx = 0; gx < gridW; gx++)
                    {
                        double wx = usable.MinX + (gx + 0.5) * cellSize;
                        if (Clipper.PointInPolygon(ClipperBridge.ToPoint64(new Point2D(wx, wy)), remPath) == PointInPolygonResult.IsOutside)
                            sheetGrid[gy * gridW + gx] = true;
                    }
                }
            }

            foreach (var kp in keepOutPaths)
                MarkPolygonOnGrid(sheetGrid, gridW, gridH, usable.MinX, usable.MinY, cellSize, kp, padCells: 1);

            var placedRecords = new List<(PartPlacement Placement, Rect2D HaloBounds, Paths64 HaloPaths)>();
            var nextRemaining = new List<PartJob>();
            int placedOnThisSheet = 0;

            foreach (var job in remaining)
            {
                ct.ThrowIfCancellationRequested();
                var angles = NestingHelpers.GetAllowedAngles(job.Definition, maxAnglesCap: 8);

                // 1) Попытка вложить внутрь крупных пустот
                if (options.AllowNestInHoles && placedRecords.Count > 0 &&
                    NestingHelpers.TryPlaceInsideExistingHoles(job, sheet, options.PartGapMm, angles, keepOutPaths, placedRecords, out var holePlaced) &&
                    holePlaced != null)
                {
                    sheet.Placements.Add(holePlaced);
                    var halo = ClipperBridge.GetWorldHaloPaths64(holePlaced, options.PartGapMm);
                    placedRecords.Add((holePlaced, holePlaced.GetWorldBounds().Inflate(options.PartGapMm * 0.5 + 0.5), halo));
                    placedOnThisSheet++;
                    placedTotal++;
                    progress?.Report(new NestingProgress(placedTotal, jobs.Count, sheetIdx + 1, $"Сетка • Лист {sheetIdx + 1}: вложено в выборку ({placedTotal}/{jobs.Count})"));
                    continue;
                }

                PartPlacement? bestPlacement = null;
                Paths64? bestHalo = null;
                double bestScore = double.PositiveInfinity;

                foreach (double angle in angles)
                {
                    ct.ThrowIfCancellationRequested();
                    var mask = RasterizePartHalo(job.Definition, angle, options.PartGapMm, cellSize);
                    if (mask.WidthCells == 0 || mask.HeightCells == 0 || mask.WidthCells > gridW || mask.HeightCells > gridH)
                        continue;

                    // Поиск самой плотной позиции снизу-слева по растровой маске
                    int maxGx = gridW - mask.WidthCells;
                    int maxGy = gridH - mask.HeightCells;
                    bool foundForAngle = false;

                    for (int gx = 0; gx <= maxGx && !foundForAngle; gx++)
                    {
                        for (int gy = 0; gy <= maxGy; gy++)
                        {
                            double roughScore = (gx * cellSize) + (gy * cellSize) * 1.15;
                            if (roughScore >= bestScore) continue;

                            if (!CanPlaceMask(sheetGrid, gridW, gx, gy, mask))
                                continue;

                            double worldMinX = usable.MinX + gx * cellSize;
                            double worldMinY = usable.MinY + gy * cellSize;
                            double ox = worldMinX - mask.RotOuterBounds.MinX;
                            double oy = worldMinY - mask.RotOuterBounds.MinY;

                            // Точная доводка к левой/нижней границе и финальная верификация через Clipper2
                            var candidate = new PartPlacement(job.Definition, job.CopyIndex, sheetIdx)
                            {
                                OffsetX = ox,
                                OffsetY = oy,
                                AngleDeg = angle
                            };

                            if (!VerifyExactPlacement(candidate, options.PartGapMm, usable, sheet.RemnantBoundary != null, usableContainer, keepOutPaths, placedRecords, out var candHalo))
                                continue;

                            bestScore = roughScore;
                            bestPlacement = candidate;
                            bestHalo = candHalo;
                            foundForAngle = true;
                            break;
                        }
                    }
                }

                if (bestPlacement != null && bestHalo != null)
                {
                    sheet.Placements.Add(bestPlacement);
                    var hBounds = bestPlacement.GetWorldBounds().Inflate(options.PartGapMm * 0.5 + 0.5);
                    placedRecords.Add((bestPlacement, hBounds, bestHalo));

                    foreach (var hp in bestHalo)
                        MarkPolygonOnGrid(sheetGrid, gridW, gridH, usable.MinX, usable.MinY, cellSize, hp, padCells: 0);

                    placedOnThisSheet++;
                    placedTotal++;
                    progress?.Report(new NestingProgress(placedTotal, jobs.Count, sheetIdx + 1, $"Сетка • Лист {sheetIdx + 1}: уложено {placedTotal}/{jobs.Count}"));
                }
                else
                {
                    nextRemaining.Add(job);
                }
            }

            if (placedOnThisSheet == 0)
            {
                foreach (var u in nextRemaining)
                    result.UnplacedParts.Add(u.Definition);
                if (result.Sheets.Count == 0)
                    result.Sheets.Add(sheet);
                break;
            }

            result.Sheets.Add(sheet);
            remaining = nextRemaining;
            sheetIdx++;
        }

        result.TotalPlacedCount = placedTotal;
        result.ElapsedMilliseconds = sw.Elapsed.TotalMilliseconds;
        return result;
    }

    private sealed class RasterMask
    {
        public int WidthCells { get; init; }
        public int HeightCells { get; init; }
        public Rect2D RotOuterBounds { get; init; }
        public List<(int Dx, int Dy)> OccupiedOffsets { get; } = new();
    }

    private static RasterMask RasterizePartHalo(PartDefinition def, double angleDeg, double partGapMm, double cellSize)
    {
        var rotTransform = new Transform2D(0, 0, angleDeg);
        var rotOuterBounds = def.OuterContour.GetTransformedBounds(rotTransform);
        double halfGap = partGapMm * 0.5;

        var haloPaths = new Paths64();
        foreach (var localPoly in def.CachedLocalHaloPolygons)
        {
            var p64 = new Path64(localPoly.Count);
            foreach (var pt in localPoly)
                p64.Add(ClipperBridge.ToPoint64(rotTransform.Apply(pt)));
            if (p64.Count >= 3) haloPaths.Add(p64);
        }

        int wCells = Math.Max(1, (int)Math.Ceiling(rotOuterBounds.Width / cellSize));
        int hCells = Math.Max(1, (int)Math.Ceiling(rotOuterBounds.Height / cellSize));

        var mask = new RasterMask
        {
            WidthCells = wCells,
            HeightCells = hCells,
            RotOuterBounds = rotOuterBounds
        };

        for (int dy = 0; dy < hCells; dy++)
        {
            double ly = rotOuterBounds.MinY + (dy + 0.5) * cellSize;
            for (int dx = 0; dx < wCells; dx++)
            {
                double lx = rotOuterBounds.MinX + (dx + 0.5) * cellSize;
                var pt64 = ClipperBridge.ToPoint64(new Point2D(lx, ly));

                foreach (var hp in haloPaths)
                {
                    if (Clipper.PointInPolygon(pt64, hp) != PointInPolygonResult.IsOutside)
                    {
                        mask.OccupiedOffsets.Add((dx, dy));
                        break;
                    }
                }
            }
        }

        // Если деталь очень узкая и не попала в центры ячеек, добавляем хотя бы центр
        if (mask.OccupiedOffsets.Count == 0 && halfGap >= 0)
            mask.OccupiedOffsets.Add((wCells / 2, hCells / 2));

        return mask;
    }

    private static bool CanPlaceMask(bool[] grid, int gridW, int gx, int gy, RasterMask mask)
    {
        foreach (var (dx, dy) in mask.OccupiedOffsets)
        {
            if (grid[(gy + dy) * gridW + (gx + dx)])
                return false;
        }
        return true;
    }

    private static void MarkPolygonOnGrid(
        bool[] grid,
        int gridW,
        int gridH,
        double originX,
        double originY,
        double cellSize,
        Path64 poly,
        int padCells)
    {
        var bounds = Rect2D.FromPoints(ClipperBridge.ToPoints2D(poly));
        int minGx = Math.Clamp((int)Math.Floor((bounds.MinX - originX) / cellSize) - padCells, 0, gridW - 1);
        int maxGx = Math.Clamp((int)Math.Ceiling((bounds.MaxX - originX) / cellSize) + padCells, 0, gridW - 1);
        int minGy = Math.Clamp((int)Math.Floor((bounds.MinY - originY) / cellSize) - padCells, 0, gridH - 1);
        int maxGy = Math.Clamp((int)Math.Ceiling((bounds.MaxY - originY) / cellSize) + padCells, 0, gridH - 1);

        for (int gy = minGy; gy <= maxGy; gy++)
        {
            double wy = originY + (gy + 0.5) * cellSize;
            for (int gx = minGx; gx <= maxGx; gx++)
            {
                double wx = originX + (gx + 0.5) * cellSize;
                if (Clipper.PointInPolygon(ClipperBridge.ToPoint64(new Point2D(wx, wy)), poly) != PointInPolygonResult.IsOutside)
                    grid[gy * gridW + gx] = true;
            }
        }
    }

    private static bool VerifyExactPlacement(
        PartPlacement candidate,
        double partGapMm,
        Rect2D usableBounds,
        bool hasRemnant,
        Paths64 usableContainer,
        Paths64 keepOutPaths,
        List<(PartPlacement Placement, Rect2D HaloBounds, Paths64 HaloPaths)> placedRecords,
        out Paths64 haloPaths)
    {
        haloPaths = new Paths64();
        var outerBounds = candidate.GetWorldBounds();
        const double edgeTol = 0.02;

        if (!hasRemnant)
        {
            if (outerBounds.MinX < usableBounds.MinX - edgeTol ||
                outerBounds.MaxX > usableBounds.MaxX + edgeTol ||
                outerBounds.MinY < usableBounds.MinY - edgeTol ||
                outerBounds.MaxY > usableBounds.MaxY + edgeTol)
                return false;
        }
        else
        {
            var outer = ClipperBridge.GetWorldOuterPaths64(candidate);
            if (!ClipperBridge.IsFullyInside(outer, usableContainer))
                return false;
        }

        haloPaths = ClipperBridge.GetWorldHaloPaths64(candidate, partGapMm);
        if (keepOutPaths.Count > 0 && ClipperBridge.PolygonsOverlap(haloPaths, keepOutPaths))
            return false;

        var candHaloBounds = outerBounds.Inflate(partGapMm * 0.5 + 0.5);
        foreach (var other in placedRecords)
        {
            if (!candHaloBounds.Intersects(other.HaloBounds)) continue;
            if (ClipperBridge.PolygonsOverlap(haloPaths, other.HaloPaths))
                return false;
        }

        return true;
    }
}
