using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Linq;
using System.Threading;
using NestFlowCnc.Core.Geometry;
using NestFlowCnc.Core.Models;

namespace NestFlowCnc.Core.Nesting;

/// <summary>
/// Режим 2: Точная фигурная раскладка на растровой сетке (True-Shape Grid).
/// Учитывает реальные выемки, скосы, зоны саморезов и автоматически вкладывает
/// мелкие детали внутрь крупных пустот, с финальной точной проверкой через Clipper2.
/// </summary>
public sealed class GridTrueShapeNestingEngine : INestingEngine
{
    public string Name => "Точно (Растровая сетка)";
    public NestingAlgorithmType AlgorithmType => NestingAlgorithmType.GridTrueShape;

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
            .OrderByDescending(t => t.Definition.OuterContour.Area)
            .ThenByDescending(t => t.Definition.LocalBounds.Width + t.Definition.LocalBounds.Height)
            .ToList();

        foreach (var def in parts)
            ClipperBridge.EnsurePartHaloCache(def, options.PartGapMm);

        int totalCount = queue.Count;
        int placedTotal = 0;
        var remaining = new List<PartInstanceTask>(queue);
        int sheetIdx = 0;

        var ub = sheetTemplate.UsableBounds;
        double maxSide = Math.Max(ub.Width, ub.Height);
        double cellMm = Math.Clamp(Math.Max(options.GridResolutionMm, maxSide / 420.0), 2.5, 8.0);

        while (remaining.Count > 0)
        {
            ct.ThrowIfCancellationRequested();

            var sheet = NestingHelpers.CloneSheetTemplate(sheetTemplate, sheetIdx);
            var usableContainer = NestingHelpers.BuildUsableContainer(sheet);
            var keepOuts = NestingHelpers.BuildKeepOutObstacles(sheet);
            var placedGeoms = new List<PlacedPartGeometry>();

            var grid = new OccupancyGrid(sheet, cellMm);
            var nextRemaining = new List<PartInstanceTask>();
            int placedOnThisSheet = 0;

            foreach (var task in remaining)
            {
                ct.ThrowIfCancellationRequested();

                var angles = NestingHelpers.GetAllowedAngles(task.Definition, maxAngleSamples: 8);
                bool found = false;
                double bestScore = double.PositiveInfinity;
                double bestX = 0, bestY = 0, bestAngle = 0;

                foreach (double angle in angles)
                {
                    ct.ThrowIfCancellationRequested();

                    var mask = PartMask.Build(task.Definition, angle, options.PartGapMm, cellMm);
                    if (mask.WidthCells > grid.Cols || mask.HeightCells > grid.Rows)
                        continue;

                    int maxGx = grid.Cols - mask.WidthCells;
                    int maxGy = grid.Rows - mask.HeightCells;

                    for (int gx = 0; gx <= maxGx; gx++)
                    {
                        double approxX = grid.OriginX + gx * cellMm - mask.LocalMinX;
                        if (approxX > bestScore) break;

                        for (int gy = 0; gy <= maxGy; gy++)
                        {
                            double score = approxX + (gy * cellMm) * 0.12;
                            if (score >= bestScore) continue;

                            if (!grid.CanFit(mask, gx, gy))
                                continue;

                            double candX = grid.OriginX + gx * cellMm - mask.LocalMinX;
                            double candY = grid.OriginY + gy * cellMm - mask.LocalMinY;

                            if (!NestingHelpers.IsPlacementValidExact(
                                    task.Definition, candX, candY, angle,
                                    options.PartGapMm, options.AllowNestInHoles,
                                    sheet, usableContainer, keepOuts, placedGeoms))
                            {
                                continue;
                            }

                            (candX, candY) = NudgeBottomLeft(
                                task.Definition, candX, candY, angle,
                                options.PartGapMm, options.AllowNestInHoles,
                                sheet, usableContainer, keepOuts, placedGeoms, cellMm);

                            double refinedScore = candX + candY * 0.12;
                            if (refinedScore < bestScore)
                            {
                                bestScore = refinedScore;
                                bestX = candX;
                                bestY = candY;
                                bestAngle = angle;
                                found = true;
                            }

                            break;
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
                    grid.StampPart(placement, options.PartGapMm, options.AllowNestInHoles);

                    placedOnThisSheet++;
                    placedTotal++;
                    progress?.Report(new NestingProgress(
                        totalCount > 0 ? (placedTotal * 100.0) / totalCount : 100.0,
                        $"Растровая сетка ({cellMm:0.#} мм): Лист {sheetIdx + 1}, размещено {placedTotal}/{totalCount}",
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

    private static (double X, double Y) NudgeBottomLeft(
        PartDefinition def,
        double x,
        double y,
        double angle,
        double partGapMm,
        bool allowNestInHoles,
        SheetModel sheet,
        Clipper2Lib.Paths64 usableContainer,
        IReadOnlyList<(Rect2D Bounds, Clipper2Lib.Paths64 Paths)> keepOuts,
        IReadOnlyList<PlacedPartGeometry> placedGeoms,
        double initialStep)
    {
        double step = initialStep * 0.5;
        while (step >= 0.4)
        {
            bool moved = false;
            if (NestingHelpers.IsPlacementValidExact(def, x - step, y, angle, partGapMm, allowNestInHoles, sheet, usableContainer, keepOuts, placedGeoms))
            {
                x -= step;
                moved = true;
            }
            if (NestingHelpers.IsPlacementValidExact(def, x, y - step, angle, partGapMm, allowNestInHoles, sheet, usableContainer, keepOuts, placedGeoms))
            {
                y -= step;
                moved = true;
            }
            if (!moved) step *= 0.5;
        }
        return (x, y);
    }

    private sealed class PartMask
    {
        public int WidthCells { get; init; }
        public int HeightCells { get; init; }
        public double LocalMinX { get; init; }
        public double LocalMinY { get; init; }
        public List<(int Dx, int Dy)> OccupiedOffsets { get; } = new();

        public static PartMask Build(PartDefinition def, double angleDeg, double partGapMm, double cellMm)
        {
            var t = new Transform2D(0, 0, angleDeg);
            var bounds = def.OuterContour.GetTransformedBounds(t);
            double halfGap = partGapMm * 0.5;
            var inflated = bounds.Inflate(halfGap);

            int w = Math.Max(1, (int)Math.Ceiling(inflated.Width / cellMm));
            int h = Math.Max(1, (int)Math.Ceiling(inflated.Height / cellMm));

            var haloPolys = new List<Contour>();
            foreach (var hp in def.CachedLocalHaloPolygons)
            {
                var c = new Contour { IsClosed = true, Points = hp.Select(p => t.Apply(p)).ToList() };
                haloPolys.Add(c);
            }

            var mask = new PartMask
            {
                WidthCells = w,
                HeightCells = h,
                LocalMinX = bounds.MinX,
                LocalMinY = bounds.MinY
            };

            for (int y = 0; y < h; y++)
            {
                double wy = inflated.MinY + (y + 0.5) * cellMm;
                for (int x = 0; x < w; x++)
                {
                    double wx = inflated.MinX + (x + 0.5) * cellMm;
                    var pt = new Point2D(wx, wy);
                    if (haloPolys.Any(c => c.ContainsPoint(pt)))
                    {
                        mask.OccupiedOffsets.Add((x, y));
                    }
                }
            }

            if (mask.OccupiedOffsets.Count == 0)
                mask.OccupiedOffsets.Add((w / 2, h / 2));

            return mask;
        }
    }

    private sealed class OccupancyGrid
    {
        private readonly bool[] _cells;
        public int Cols { get; }
        public int Rows { get; }
        public double OriginX { get; }
        public double OriginY { get; }
        private readonly double _cellMm;

        public OccupancyGrid(SheetModel sheet, double cellMm)
        {
            _cellMm = cellMm;
            var ub = sheet.UsableBounds;
            OriginX = ub.MinX;
            OriginY = ub.MinY;
            Cols = Math.Max(1, (int)Math.Ceiling(ub.Width / cellMm));
            Rows = Math.Max(1, (int)Math.Ceiling(ub.Height / cellMm));
            _cells = new bool[Cols * Rows];

            if (sheet.RemnantBoundary is { Points.Count: >= 3 } remnant)
            {
                for (int y = 0; y < Rows; y++)
                {
                    double wy = OriginY + (y + 0.5) * cellMm;
                    for (int x = 0; x < Cols; x++)
                    {
                        double wx = OriginX + (x + 0.5) * cellMm;
                        if (!remnant.ContainsPoint(new Point2D(wx, wy)))
                            _cells[y * Cols + x] = true;
                    }
                }
            }

            foreach (var zone in sheet.KeepOutZones)
            {
                var poly = new Contour { IsClosed = true, Points = zone.ToPolygon() };
                var zb = zone.GetBounds().Inflate(cellMm);
                MarkContour(poly, zb, occupied: true);
            }
        }

        public bool CanFit(PartMask mask, int gx, int gy)
        {
            if (gx < 0 || gy < 0 || gx + mask.WidthCells > Cols || gy + mask.HeightCells > Rows)
                return false;

            foreach (var (dx, dy) in mask.OccupiedOffsets)
            {
                if (_cells[(gy + dy) * Cols + (gx + dx)])
                    return false;
            }
            return true;
        }

        public void StampPart(PartPlacement placement, double partGapMm, bool leaveHolesFree)
        {
            var haloPolys = placement.GetWorldHaloPolygons();
            foreach (var hp in haloPolys)
            {
                var c = new Contour { IsClosed = true, Points = hp };
                MarkContour(c, c.GetBounds(), occupied: true);
            }

            if (leaveHolesFree && placement.Definition.Holes.Count > 0)
            {
                double halfGap = partGapMm * 0.5;
                foreach (var hole in placement.Definition.Holes)
                {
                    if (!hole.IsClosed || hole.Area < 100.0) continue;
                    var hPath = NestingHelpers.EnsureCcw(ClipperBridge.ToPath64(hole, placement.Transform));
                    var eroded = ClipperBridge.InflateSingle(hPath, -halfGap, Clipper2Lib.JoinType.Round, Clipper2Lib.EndType.Polygon, 0.25);
                    foreach (var ep in eroded)
                    {
                        var c = new Contour { IsClosed = true, Points = ClipperBridge.ToPoints2D(ep) };
                        MarkContour(c, c.GetBounds(), occupied: false);
                    }
                }
            }
        }

        private void MarkContour(Contour contour, Rect2D bounds, bool occupied)
        {
            int minX = Math.Clamp((int)Math.Floor((bounds.MinX - OriginX) / _cellMm), 0, Cols - 1);
            int maxX = Math.Clamp((int)Math.Ceiling((bounds.MaxX - OriginX) / _cellMm), 0, Cols - 1);
            int minY = Math.Clamp((int)Math.Floor((bounds.MinY - OriginY) / _cellMm), 0, Rows - 1);
            int maxY = Math.Clamp((int)Math.Ceiling((bounds.MaxY - OriginY) / _cellMm), 0, Rows - 1);

            for (int y = minY; y <= maxY; y++)
            {
                double wy = OriginY + (y + 0.5) * _cellMm;
                for (int x = minX; x <= maxX; x++)
                {
                    double wx = OriginX + (x + 0.5) * _cellMm;
                    if (contour.ContainsPoint(new Point2D(wx, wy)))
                    {
                        _cells[y * Cols + x] = occupied;
                    }
                }
            }
        }
    }
}
