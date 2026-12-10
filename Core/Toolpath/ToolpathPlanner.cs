using System;
using System.Collections.Generic;
using System.Linq;
using NestFlowCnc.Core.Models;

namespace NestFlowCnc.Core.Toolpath;

/// <summary>
/// Построитель последовательности реза с железным соблюдением правила «Изнутри наружу»:
/// 1) Если мелкая деталь вложена внутрь выборки крупной детали, она режется строго раньше внешнего контура родителя.
/// 2) Внутри каждой детали ВСЕ внутренние выборки («дырочки») всегда режутся строго раньше её внешнего контура.
/// 3) Поддерживает Змейку по X, Змейку по Y, Ближайшего соседа, Ручную направляющую кривую и Ручную клик-нумерацию.
/// </summary>
public sealed class ToolpathPlanner
{
    public ToolpathBuildResult BuildToolpath(
        SheetModel sheet,
        ToolpathSortMode sortMode,
        MachineSpeedSettings speedSettings,
        IReadOnlyList<Point2D>? guideCurve = null,
        IReadOnlyList<Guid>? manualPartOrder = null)
    {
        var result = new ToolpathBuildResult();
        if (sheet.Placements.Count == 0)
            return result;

        List<PartPlacement> orderedParts = sortMode switch
        {
            ToolpathSortMode.SnakeX => SortSnake(sheet.Placements, alongX: true),
            ToolpathSortMode.SnakeY => SortSnake(sheet.Placements, alongX: false),
            ToolpathSortMode.NearestNeighbor => SortNearestNeighbor(sheet.Placements),
            ToolpathSortMode.GuideCurve when guideCurve is { Count: >= 2 } => SortByGuideCurve(sheet.Placements, guideCurve),
            ToolpathSortMode.Manual when manualPartOrder is { Count: > 0 } => SortByManualOrder(sheet.Placements, manualPartOrder),
            _ => SortSnake(sheet.Placements, alongX: true)
        };

        orderedParts = EnforceNestedPartDependencies(orderedParts);

        Point2D headPos = Point2D.Zero;
        int stepCounter = 0;

        for (int pIdx = 0; pIdx < orderedParts.Count; pIdx++)
        {
            var placement = orderedParts[pIdx];
            placement.CutOrderIndex = pIdx + 1;

            // Сначала ВСЕ внутренние выборки («дырочки») этой детали
            var remainingHoles = placement.GetWorldHolePoints()
                .Where(pts => pts.Count >= 2)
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
                        double dSq = headPos.DistanceSquaredTo(pts[v]);
                        if (dSq < bestDistSq)
                        {
                            bestDistSq = dSq;
                            bestHoleIdx = h;
                            bestVertexIdx = v;
                        }
                    }
                }

                var holePts = RotateStartVertex(remainingHoles[bestHoleIdx], bestVertexIdx);
                remainingHoles.RemoveAt(bestHoleIdx);

                var step = CreateStep(stepCounter++, placement, isHole: true, holePts, isClosed: true, headPos);
                result.Steps.Add(step);
                result.TotalCutLengthMm += step.CutLengthMm;
                result.TotalRapidLengthMm += step.RapidFromPreviousMm;
                headPos = step.ExitPoint;
            }

            // Только после завершения всех выборок — внешний обрезной контур
            var outerPts = placement.GetWorldOuterPoints();
            if (outerPts.Count >= 2)
            {
                if (placement.Definition.OuterContour.IsClosed)
                {
                    int entryIdx = FindClosestVertexIndex(outerPts, headPos);
                    outerPts = RotateStartVertex(outerPts, entryIdx);
                }

                var outerStep = CreateStep(
                    stepCounter++,
                    placement,
                    isHole: false,
                    outerPts,
                    placement.Definition.OuterContour.IsClosed,
                    headPos);

                result.Steps.Add(outerStep);
                result.TotalCutLengthMm += outerStep.CutLengthMm;
                result.TotalRapidLengthMm += outerStep.RapidFromPreviousMm;
                headPos = outerStep.ExitPoint;
            }
        }

        double cutFeed = Math.Max(10.0, speedSettings.CuttingFeedMmPerMin);
        double rapidFeed = Math.Max(10.0, speedSettings.RapidFeedMmPerMin);
        double accelFactor = Math.Max(1.0, speedSettings.AccelerationFactor);

        result.CutTimeMinutes = result.TotalCutLengthMm / cutFeed;
        result.RapidTimeMinutes = result.TotalRapidLengthMm / rapidFeed;
        result.TotalTimeMinutes = (result.CutTimeMinutes + result.RapidTimeMinutes) * accelFactor;
        result.HierarchyValid = ValidateInsideOutHierarchy(result.Steps);

        return result;
    }

    public static bool ValidateInsideOutHierarchy(IReadOnlyList<ToolpathStep> steps)
    {
        var outerStepByPart = new Dictionary<Guid, int>();
        foreach (var s in steps)
        {
            if (!s.IsHole)
                outerStepByPart[s.PlacementId] = s.StepIndex;
        }

        foreach (var s in steps)
        {
            if (s.IsHole && outerStepByPart.TryGetValue(s.PlacementId, out int outerIdx))
            {
                if (s.StepIndex >= outerIdx)
                    return false;
            }
        }

        return true;
    }

    private static ToolpathStep CreateStep(
        int stepIndex,
        PartPlacement placement,
        bool isHole,
        List<Point2D> worldPoints,
        bool isClosed,
        Point2D previousHeadPos)
    {
        double cutLen = ComputePolylineLength(worldPoints, isClosed);
        var entry = worldPoints[0];
        double rapidLen = previousHeadPos.DistanceTo(entry);

        return new ToolpathStep
        {
            StepIndex = stepIndex,
            PartOrderIndex = placement.CutOrderIndex,
            PlacementId = placement.Id,
            PartName = placement.Definition.Name,
            IsHole = isHole,
            WorldPoints = worldPoints,
            CutLengthMm = cutLen,
            RapidFromPreviousMm = rapidLen,
            RapidStartPoint = previousHeadPos
        };
    }

    private static List<PartPlacement> SortSnake(IReadOnlyList<PartPlacement> placements, bool alongX)
    {
        if (placements.Count <= 1) return placements.ToList();

        double avgDim = alongX
            ? placements.Average(p => p.GetWorldBounds().Height)
            : placements.Average(p => p.GetWorldBounds().Width);

        double bandSize = Math.Max(30.0, avgDim * 0.75);

        var groups = placements
            .GroupBy(p =>
            {
                var c = p.GetWorldBounds().Center;
                double primary = alongX ? c.Y : c.X;
                return (int)Math.Floor(primary / bandSize);
            })
            .OrderBy(g => g.Key)
            .ToList();

        var ordered = new List<PartPlacement>(placements.Count);
        bool forward = true;

        foreach (var grp in groups)
        {
            IEnumerable<PartPlacement> row = alongX
                ? (forward ? grp.OrderBy(p => p.GetWorldBounds().Center.X) : grp.OrderByDescending(p => p.GetWorldBounds().Center.X))
                : (forward ? grp.OrderBy(p => p.GetWorldBounds().Center.Y) : grp.OrderByDescending(p => p.GetWorldBounds().Center.Y));

            ordered.AddRange(row);
            forward = !forward;
        }

        return ordered;
    }

    private static List<PartPlacement> SortNearestNeighbor(IReadOnlyList<PartPlacement> placements)
    {
        var remaining = placements.ToList();
        var ordered = new List<PartPlacement>(remaining.Count);
        var current = Point2D.Zero;

        while (remaining.Count > 0)
        {
            int bestIdx = 0;
            double bestDistSq = double.PositiveInfinity;
            for (int i = 0; i < remaining.Count; i++)
            {
                double dSq = current.DistanceSquaredTo(remaining[i].GetWorldBounds().Center);
                if (dSq < bestDistSq)
                {
                    bestDistSq = dSq;
                    bestIdx = i;
                }
            }

            var chosen = remaining[bestIdx];
            remaining.RemoveAt(bestIdx);
            ordered.Add(chosen);
            current = chosen.GetWorldBounds().Center;
        }

        if (ordered.Count >= 4)
        {
            bool improved = true;
            int guard = 0;
            while (improved && guard++ < 40)
            {
                improved = false;
                for (int i = 0; i < ordered.Count - 2; i++)
                {
                    for (int k = i + 2; k < ordered.Count - 1; k++)
                    {
                        var a = ordered[i].GetWorldBounds().Center;
                        var b = ordered[i + 1].GetWorldBounds().Center;
                        var c = ordered[k].GetWorldBounds().Center;
                        var d = ordered[k + 1].GetWorldBounds().Center;

                        double oldDist = a.DistanceTo(b) + c.DistanceTo(d);
                        double newDist = a.DistanceTo(c) + b.DistanceTo(d);
                        if (newDist + 0.5 < oldDist)
                        {
                            ordered.Reverse(i + 1, k - i);
                            improved = true;
                        }
                    }
                }
            }
        }

        return ordered;
    }

    private static List<PartPlacement> SortByGuideCurve(IReadOnlyList<PartPlacement> placements, IReadOnlyList<Point2D> curve)
    {
        var cumulative = new double[curve.Count];
        for (int i = 1; i < curve.Count; i++)
            cumulative[i] = cumulative[i - 1] + curve[i - 1].DistanceTo(curve[i]);

        return placements
            .Select(p =>
            {
                var center = p.GetWorldBounds().Center;
                var (arcParam, perpDistSq) = ProjectPointOntoPolyline(center, curve, cumulative);
                return (Placement: p, ArcParam: arcParam, PerpDistSq: perpDistSq);
            })
            .OrderBy(x => x.ArcParam)
            .ThenBy(x => x.PerpDistSq)
            .Select(x => x.Placement)
            .ToList();
    }

    private static List<PartPlacement> SortByManualOrder(IReadOnlyList<PartPlacement> placements, IReadOnlyList<Guid> manualIds)
    {
        var byId = placements.ToDictionary(p => p.Id);
        var ordered = new List<PartPlacement>(placements.Count);
        var used = new HashSet<Guid>();

        foreach (var id in manualIds)
        {
            if (byId.TryGetValue(id, out var p) && used.Add(id))
                ordered.Add(p);
        }

        var leftover = placements.Where(p => !used.Contains(p.Id)).ToList();
        if (leftover.Count > 0)
            ordered.AddRange(SortSnake(leftover, alongX: true));

        return ordered;
    }

    private static List<PartPlacement> EnforceNestedPartDependencies(List<PartPlacement> ordered)
    {
        var result = new List<PartPlacement>(ordered);
        bool swapped;
        int safety = 0;

        do
        {
            swapped = false;
            for (int i = 0; i < result.Count; i++)
            {
                var host = result[i];
                if (host.Definition.Holes.Count == 0) continue;
                var hostBounds = host.GetWorldBounds();

                for (int j = i + 1; j < result.Count; j++)
                {
                    var inner = result[j];
                    var innerCenter = inner.GetWorldBounds().Center;
                    if (!hostBounds.Contains(innerCenter)) continue;

                    if (host.HitTest(innerCenter))
                    {
                        result.RemoveAt(j);
                        result.Insert(i, inner);
                        swapped = true;
                        break;
                    }
                }
                if (swapped) break;
            }
        } while (swapped && safety++ < result.Count * 2);

        return result;
    }

    private static (double ArcParam, double PerpDistSq) ProjectPointOntoPolyline(
        Point2D pt,
        IReadOnlyList<Point2D> poly,
        double[] cumulativeLen)
    {
        double bestDistSq = double.PositiveInfinity;
        double bestArc = 0;

        for (int i = 0; i < poly.Count - 1; i++)
        {
            var a = poly[i];
            var b = poly[i + 1];
            double abx = b.X - a.X;
            double aby = b.Y - a.Y;
            double abLenSq = abx * abx + aby * aby;

            double t = 0;
            if (abLenSq > 1e-9)
            {
                t = Math.Clamp(((pt.X - a.X) * abx + (pt.Y - a.Y) * aby) / abLenSq, 0.0, 1.0);
            }

            var proj = new Point2D(a.X + t * abx, a.Y + t * aby);
            double dSq = pt.DistanceSquaredTo(proj);
            if (dSq < bestDistSq)
            {
                bestDistSq = dSq;
                bestArc = cumulativeLen[i] + t * Math.Sqrt(abLenSq);
            }
        }

        return (bestArc, bestDistSq);
    }

    private static int FindClosestVertexIndex(List<Point2D> pts, Point2D target)
    {
        int best = 0;
        double bestDistSq = double.PositiveInfinity;
        for (int i = 0; i < pts.Count; i++)
        {
            double dSq = target.DistanceSquaredTo(pts[i]);
            if (dSq < bestDistSq)
            {
                bestDistSq = dSq;
                best = i;
            }
        }
        return best;
    }

    private static List<Point2D> RotateStartVertex(List<Point2D> pts, int startIndex)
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
        double len = 0;
        int segs = isClosed ? pts.Count : pts.Count - 1;
        for (int i = 0; i < segs; i++)
            len += pts[i].DistanceTo(pts[(i + 1) % pts.Count]);
        return len;
    }
}
