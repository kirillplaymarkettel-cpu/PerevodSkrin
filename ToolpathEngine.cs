using System;
using System.Collections.Generic;
using System.Linq;
using NestFlowCnc.Core.Models;

namespace NestFlowCnc.Core.Toolpath;

public sealed class ToolpathBuildResult
{
    public List<ToolpathStep> Steps { get; } = new();
    public ToolpathMetrics Metrics { get; } = new();
}

/// <summary>
/// Построитель последовательности реза под ЧПУ.
/// Железный инвариант: внутри каждой детали ВСЕ внутренние выборки (дырочки) всегда режутся строго РАНЬШЕ
/// её внешнего обрезного контура, чтобы деталь не оторвалась от листа до окончания фрезеровки отверстий.
/// </summary>
public sealed class ToolpathEngine
{
    public ToolpathBuildResult BuildToolpath(
        SheetModel sheet,
        ToolpathSortMode sortMode,
        IReadOnlyList<Point2D>? guideCurvePoints,
        double cuttingFeedMmPerMin,
        double rapidFeedMmPerMin,
        double accelerationFactor)
    {
        var result = new ToolpathBuildResult();
        if (sheet.Placements.Count == 0)
            return result;

        // 1. Сортируем детали согласно выбранному режиму обхода
        List<PartPlacement> orderedParts = sortMode switch
        {
            ToolpathSortMode.SnakeX => SortSnakeX(sheet.Placements),
            ToolpathSortMode.SnakeY => SortSnakeY(sheet.Placements),
            ToolpathSortMode.NearestNeighbor => SortNearestNeighborWith2Opt(sheet.Placements),
            ToolpathSortMode.GuideCurve when guideCurvePoints is { Count: >= 2 } => SortAlongGuideCurve(sheet.Placements, guideCurvePoints),
            ToolpathSortMode.Manual => SortManual(sheet.Placements),
            _ => SortSnakeX(sheet.Placements)
        };

        // 2. Присваиваем порядковые номера деталей (1..N) и генерируем шаги строго «Изнутри наружу»
        var currentToolPos = Point2D.Zero;
        int stepIndex = 0;
        double totalCutMm = 0;
        double totalRapidMm = 0;
        int totalHoles = 0;

        for (int pIdx = 0; pIdx < orderedParts.Count; pIdx++)
        {
            var placement = orderedParts[pIdx];
            placement.CutOrderIndex = pIdx + 1;

            // 2A. Сначала ВСЕ внутренние выборки детали (жадный ближайший сосед по дырочкам)
            var remainingHoles = placement.GetWorldHolePoints()
                .Where(pts => pts.Count >= 3)
                .ToList();

            while (remainingHoles.Count > 0)
            {
                int bestHoleIdx = 0;
                int bestVertexIdx = 0;
                double bestDistSq = double.PositiveInfinity;

                for (int h = 0; h < remainingHoles.Count; h++)
                {
                    var pts = remainingHoles[h];
                    for (int v = 0; v < pts.Count; v++)
                    {
                        double dSq = currentToolPos.DistanceSquaredTo(pts[v]);
                        if (dSq < bestDistSq)
                        {
                            bestDistSq = dSq;
                            bestHoleIdx = h;
                            bestVertexIdx = v;
                        }
                    }
                }

                var holePts = RotatePolygonStart(remainingHoles[bestHoleIdx], bestVertexIdx);
                remainingHoles.RemoveAt(bestHoleIdx);

                double cutLen = ComputePolylineLength(holePts, isClosed: true);
                double rapidLen = currentToolPos.DistanceTo(holePts[0]);

                var step = new ToolpathStep
                {
                    StepIndex = stepIndex++,
                    PartOrderIndex = placement.CutOrderIndex,
                    PlacementId = placement.Id,
                    PartName = placement.Definition.Name,
                    IsHole = true,
                    IsClosed = true,
                    WorldPoints = holePts,
                    CutLengthMm = cutLen,
                    RapidFromPreviousMm = rapidLen,
                    RapidStartPoint = currentToolPos
                };

                result.Steps.Add(step);
                totalCutMm += cutLen;
                totalRapidMm += rapidLen;
                totalHoles++;
                currentToolPos = step.ExitPoint;
            }

            // 2B. Только ПОСЛЕ всех внутренних выборок — внешний обрезной контур детали
            var rawOuter = placement.GetWorldOuterPoints();
            if (rawOuter.Count >= 2)
            {
                bool isClosed = placement.Definition.OuterContour.IsClosed;
                var outerPts = isClosed
                    ? RotatePolygonStart(rawOuter, FindClosestVertexIndex(rawOuter, currentToolPos))
                    : rawOuter;

                double cutLen = ComputePolylineLength(outerPts, isClosed);
                double rapidLen = currentToolPos.DistanceTo(outerPts[0]);

                var step = new ToolpathStep
                {
                    StepIndex = stepIndex++,
                    PartOrderIndex = placement.CutOrderIndex,
                    PlacementId = placement.Id,
                    PartName = placement.Definition.Name,
                    IsHole = false,
                    IsClosed = isClosed,
                    WorldPoints = outerPts,
                    CutLengthMm = cutLen,
                    RapidFromPreviousMm = rapidLen,
                    RapidStartPoint = currentToolPos
                };

                result.Steps.Add(step);
                totalCutMm += cutLen;
                totalRapidMm += rapidLen;
                currentToolPos = step.ExitPoint;
            }
        }

        // 3. Расчёт времени обработки с учётом подач и коэффициента ускорения/торможения станка
        double safeCutFeed = Math.Max(10.0, cuttingFeedMmPerMin);
        double safeRapidFeed = Math.Max(10.0, rapidFeedMmPerMin);
        double safeAccel = Math.Max(1.0, accelerationFactor);

        double cutMin = totalCutMm / safeCutFeed;
        double rapidMin = totalRapidMm / safeRapidFeed;

        result.Metrics.CutLengthMm = totalCutMm;
        result.Metrics.RapidLengthMm = totalRapidMm;
        result.Metrics.CutTimeMinutes = cutMin;
        result.Metrics.RapidTimeMinutes = rapidMin;
        result.Metrics.TotalTimeMinutes = (cutMin + rapidMin) * safeAccel;
        result.Metrics.TotalContours = result.Steps.Count;
        result.Metrics.TotalHoles = totalHoles;
        result.Metrics.TotalParts = orderedParts.Count;

        return result;
    }

    private static List<PartPlacement> SortSnakeX(List<PartPlacement> parts)
    {
        if (parts.Count <= 1) return new List<PartPlacement>(parts);

        double avgHeight = Math.Max(40.0, parts.Average(p => p.GetWorldBounds().Height) * 0.75);
        var withCenter = parts.Select(p => (Part: p, Center: p.GetWorldBounds().Center)).ToList();
        double minY = withCenter.Min(x => x.Center.Y);

        var bands = withCenter
            .GroupBy(x => (int)Math.Floor((x.Center.Y - minY) / avgHeight))
            .OrderBy(g => g.Key)
            .ToList();

        var ordered = new List<PartPlacement>(parts.Count);
        for (int b = 0; b < bands.Count; b++)
        {
            bool leftToRight = (b % 2 == 0);
            var row = leftToRight
                ? bands[b].OrderBy(x => x.Center.X)
                : bands[b].OrderByDescending(x => x.Center.X);

            foreach (var item in row)
                ordered.Add(item.Part);
        }

        return ordered;
    }

    private static List<PartPlacement> SortSnakeY(List<PartPlacement> parts)
    {
        if (parts.Count <= 1) return new List<PartPlacement>(parts);

        double avgWidth = Math.Max(40.0, parts.Average(p => p.GetWorldBounds().Width) * 0.75);
        var withCenter = parts.Select(p => (Part: p, Center: p.GetWorldBounds().Center)).ToList();
        double minX = withCenter.Min(x => x.Center.X);

        var cols = withCenter
            .GroupBy(x => (int)Math.Floor((x.Center.X - minX) / avgWidth))
            .OrderBy(g => g.Key)
            .ToList();

        var ordered = new List<PartPlacement>(parts.Count);
        for (int c = 0; c < cols.Count; c++)
        {
            bool bottomToTop = (c % 2 == 0);
            var col = bottomToTop
                ? cols[c].OrderBy(x => x.Center.Y)
                : cols[c].OrderByDescending(x => x.Center.Y);

            foreach (var item in col)
                ordered.Add(item.Part);
        }

        return ordered;
    }

    private static List<PartPlacement> SortNearestNeighborWith2Opt(List<PartPlacement> parts)
    {
        if (parts.Count <= 1) return new List<PartPlacement>(parts);

        var remaining = parts.Select(p => (Part: p, Center: p.GetWorldBounds().Center)).ToList();
        var tour = new List<(PartPlacement Part, Point2D Center)>(parts.Count);
        var current = Point2D.Zero;

        while (remaining.Count > 0)
        {
            int bestIdx = 0;
            double bestDistSq = double.PositiveInfinity;
            for (int i = 0; i < remaining.Count; i++)
            {
                double dSq = current.DistanceSquaredTo(remaining[i].Center);
                if (dSq < bestDistSq)
                {
                    bestDistSq = dSq;
                    bestIdx = i;
                }
            }

            tour.Add(remaining[bestIdx]);
            current = remaining[bestIdx].Center;
            remaining.RemoveAt(bestIdx);
        }

        // 2-opt локальная оптимизация холостых переездов
        bool improved = true;
        int guard = 0;
        while (improved && guard++ < 40)
        {
            improved = false;
            for (int i = 0; i < tour.Count - 2; i++)
            {
                for (int j = i + 2; j < tour.Count; j++)
                {
                    var a = i == 0 ? Point2D.Zero : tour[i - 1].Center;
                    var b = tour[i].Center;
                    var c = tour[j].Center;

                    double curCost = a.DistanceTo(b) + (j + 1 < tour.Count ? c.DistanceTo(tour[j + 1].Center) : 0);
                    double newCost = a.DistanceTo(c) + (j + 1 < tour.Count ? b.DistanceTo(tour[j + 1].Center) : 0);

                    if (newCost + 0.5 < curCost)
                    {
                        tour.Reverse(i, j - i + 1);
                        improved = true;
                    }
                }
            }
        }

        return tour.Select(t => t.Part).ToList();
    }

    /// <summary>
    /// Проецирует центр каждой детали на нарисованную пользователем направляющую кривую/стрелку
    /// и сортирует детали строго вдоль длины дуги маршрута.
    /// </summary>
    private static List<PartPlacement> SortAlongGuideCurve(List<PartPlacement> parts, IReadOnlyList<Point2D> curve)
    {
        var cumulativeLen = new double[curve.Count];
        for (int i = 1; i < curve.Count; i++)
            cumulativeLen[i] = cumulativeLen[i - 1] + curve[i - 1].DistanceTo(curve[i]);

        var projected = new List<(PartPlacement Part, double ArcParam, double DistToCurve)>(parts.Count);

        foreach (var part in parts)
        {
            var center = part.GetWorldBounds().Center;
            double bestDistSq = double.PositiveInfinity;
            double bestArcParam = 0.0;

            for (int i = 0; i < curve.Count - 1; i++)
            {
                var a = curve[i];
                var b = curve[i + 1];
                double abx = b.X - a.X;
                double aby = b.Y - a.Y;
                double abLenSq = abx * abx + aby * aby;

                double t = abLenSq > 1e-9
                    ? Math.Clamp(((center.X - a.X) * abx + (center.Y - a.Y) * aby) / abLenSq, 0.0, 1.0)
                    : 0.0;

                double projX = a.X + abx * t;
                double projY = a.Y + aby * t;
                double dSq = (center.X - projX) * (center.X - projX) + (center.Y - projY) * (center.Y - projY);

                if (dSq < bestDistSq)
                {
                    bestDistSq = dSq;
                    bestArcParam = cumulativeLen[i] + Math.Sqrt(abLenSq) * t;
                }
            }

            projected.Add((part, bestArcParam, Math.Sqrt(bestDistSq)));
        }

        return projected
            .OrderBy(p => p.ArcParam)
            .ThenBy(p => p.DistToCurve)
            .Select(p => p.Part)
            .ToList();
    }

    private static List<PartPlacement> SortManual(List<PartPlacement> parts)
    {
        return parts
            .OrderBy(p => p.CutOrderIndex <= 0 ? int.MaxValue : p.CutOrderIndex)
            .ToList();
    }

    private static int FindClosestVertexIndex(List<Point2D> pts, Point2D target)
    {
        int bestIdx = 0;
        double bestDistSq = double.PositiveInfinity;
        for (int i = 0; i < pts.Count; i++)
        {
            double dSq = target.DistanceSquaredTo(pts[i]);
            if (dSq < bestDistSq)
            {
                bestDistSq = dSq;
                bestIdx = i;
            }
        }
        return bestIdx;
    }

    private static List<Point2D> RotatePolygonStart(List<Point2D> pts, int startIndex)
    {
        if (startIndex <= 0 || startIndex >= pts.Count)
            return new List<Point2D>(pts);

        var rotated = new List<Point2D>(pts.Count);
        for (int i = 0; i < pts.Count; i++)
            rotated.Add(pts[(startIndex + i) % pts.Count]);
        return rotated;
    }

    private static double ComputePolylineLength(List<Point2D> pts, bool isClosed)
    {
        if (pts.Count < 2) return 0;
        double sum = 0;
        int segs = isClosed ? pts.Count : pts.Count - 1;
        for (int i = 0; i < segs; i++)
            sum += pts[i].DistanceTo(pts[(i + 1) % pts.Count]);
        return sum;
    }
}
