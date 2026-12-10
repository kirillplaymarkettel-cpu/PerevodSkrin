using System;
using System.Collections.Concurrent;
using System.Collections.Generic;
using System.Diagnostics;
using System.Linq;
using System.Threading;
using Clipper2Lib;
using NestFlowCnc.Core.Geometry;
using NestFlowCnc.Core.Models;

namespace NestFlowCnc.Core.Nesting;

/// <summary>
/// Режим 3: Максимальная плотность (Точный NFP / IFP через Clipper2 MinkowskiSum + итеративный подбор порядка в фоне).
/// Поддерживает кэширование пар NFP, вложение деталей в крупные пустоты, зоны саморезов, замки текстуры и отмену CancellationToken.
/// </summary>
public sealed class NfpTrueShapeNestingEngine : INestingEngine
{
    public string Name => "Максимум (Точный NFP Clipper2)";
    public NestingAlgorithmType AlgorithmType => NestingAlgorithmType.NfpTrueShape;

    private readonly ConcurrentDictionary<string, Paths64> _nfpPairCache = new();
    private readonly ConcurrentDictionary<string, Path64> _simplifiedHaloCache = new();

    public NestingResult Nest(
        IReadOnlyList<PartDefinition> parts,
        SheetModel sheetTemplate,
        NestingOptions options,
        IProgress<NestingProgress>? progress = null,
        CancellationToken ct = default)
    {
        var sw = Stopwatch.StartNew();
        _nfpPairCache.Clear();
        _simplifiedHaloCache.Clear();

        foreach (var def in parts)
            ClipperBridge.EnsurePartHaloCache(def, options.PartGapMm);

        var baseInstances = NestingHelpers.ExpandInstances(parts);
        int totalCount = baseInstances.Count;

        if (totalCount == 0)
        {
            var empty = new NestingResult { AlgorithmName = Name, Elapsed = sw.Elapsed };
            empty.Sheets.Add(NestingHelpers.CloneSheetTemplate(sheetTemplate, 0));
            return empty;
        }

        var orderings = BuildCandidateOrderings(baseInstances, Math.Clamp(options.MaxNfpIterations, 1, 16));

        NestingResult? bestResult = null;
        double bestObjective = double.PositiveInfinity;
        bool wasCancelled = false;

        for (int iter = 0; iter < orderings.Count; iter++)
        {
            if (ct.IsCancellationRequested)
            {
                wasCancelled = true;
                break;
            }

            try
            {
                var candidate = RunSingleNfpPass(
                    orderings[iter],
                    sheetTemplate,
                    options,
                    iter + 1,
                    orderings.Count,
                    progress,
                    ct);

                double obj = EvaluateLayoutObjective(candidate);
                if (bestResult == null || obj < bestObjective)
                {
                    bestObjective = obj;
                    bestResult = candidate;
                }

                double bestFill = bestResult.Sheets.Count > 0 ? bestResult.Sheets[0].FillEfficiencyPercent : 0;
                progress?.Report(new NestingProgress(
                    ((iter + 1) * 100.0) / orderings.Count,
                    $"NFP итерация {iter + 1}/{orderings.Count}: листов {bestResult.Sheets.Count}, лучший КПД листа 1 = {bestFill:0.1}%",
                    bestResult.PlacedInstances,
                    totalCount,
                    bestResult.Sheets.Count,
                    bestFill));
            }
            catch (OperationCanceledException)
            {
                wasCancelled = true;
                break;
            }
        }

        bestResult ??= new NestingResult { AlgorithmName = Name };
        if (bestResult.Sheets.Count == 0)
            bestResult.Sheets.Add(NestingHelpers.CloneSheetTemplate(sheetTemplate, 0));

        bestResult.WasCancelled = wasCancelled;
        bestResult.Elapsed = sw.Elapsed;
        return bestResult;
    }

    private NestingResult RunSingleNfpPass(
        List<PartInstanceTask> orderedTasks,
        SheetModel sheetTemplate,
        NestingOptions options,
        int iterIndex,
        int totalIters,
        IProgress<NestingProgress>? progress,
        CancellationToken ct)
    {
        var passResult = new NestingResult { AlgorithmName = Name };
        var remaining = new List<PartInstanceTask>(orderedTasks);
        int sheetIdx = 0;
        int placedTotal = 0;
        int totalTasks = orderedTasks.Count;

        while (remaining.Count > 0)
        {
            ct.ThrowIfCancellationRequested();

            var sheet = NestingHelpers.CloneSheetTemplate(sheetTemplate, sheetIdx);
            var usableContainer = NestingHelpers.BuildUsableContainer(sheet);
            var keepOuts = NestingHelpers.BuildKeepOutObstacles(sheet);
            var placedGeoms = new List<PlacedPartGeometry>();

            var nextRemaining = new List<PartInstanceTask>();
            int placedOnThisSheet = 0;

            foreach (var task in remaining)
            {
                ct.ThrowIfCancellationRequested();

                var angles = NestingHelpers.GetAllowedAngles(task.Definition, maxAngleSamples: 8);
                bool foundBest = false;
                double bestScore = double.PositiveInfinity;
                double bestX = 0, bestY = 0, bestAngle = 0;

                foreach (double angle in angles)
                {
                    ct.ThrowIfCancellationRequested();

                    var candidates = GenerateNfpCandidates(
                        task.Definition,
                        angle,
                        options,
                        sheet,
                        keepOuts,
                        placedGeoms);

                    candidates.Sort((a, b) =>
                    {
                        double sa = a.X + a.Y * 0.14;
                        double sb = b.X + b.Y * 0.14;
                        return sa.CompareTo(sb);
                    });

                    int checkedCount = 0;
                    foreach (var cand in candidates)
                    {
                        double score = cand.X + cand.Y * 0.14;
                        if (score >= bestScore)
                            break;

                        if (++checkedCount > 240)
                            break;

                        if (NestingHelpers.IsPlacementValidExact(
                                task.Definition, cand.X, cand.Y, angle,
                                options.PartGapMm, options.AllowNestInHoles,
                                sheet, usableContainer, keepOuts, placedGeoms))
                        {
                            bestScore = score;
                            bestX = cand.X;
                            bestY = cand.Y;
                            bestAngle = angle;
                            foundBest = true;
                            break;
                        }
                    }
                }

                if (foundBest)
                {
                    var placement = new PartPlacement(task.Definition, task.CopyIndex, sheetIdx)
                    {
                        OffsetX = bestX,
                        OffsetY = bestY,
                        AngleDeg = bestAngle
                    };
                    sheet.Placements.Add(placement);
                    placedGeoms.Add(NestingHelpers.BuildPlacedGeometry(placement, options.PartGapMm, options.AllowNestInHoles));
                    placedOnThisSheet++;
                    placedTotal++;

                    double iterBase = ((iterIndex - 1) * 100.0) / totalIters;
                    double iterSpan = 100.0 / totalIters;
                    double pct = iterBase + iterSpan * (placedTotal / (double)Math.Max(1, totalTasks));
                    progress?.Report(new NestingProgress(
                        pct,
                        $"NFP ({iterIndex}/{totalIters}): Лист {sheetIdx + 1}, уложено {placedTotal}/{totalTasks}",
                        placedTotal, totalTasks, sheetIdx + 1, sheet.FillEfficiencyPercent));
                }
                else
                {
                    nextRemaining.Add(task);
                }
            }

            if (placedOnThisSheet == 0)
            {
                if (passResult.Sheets.Count == 0)
                    passResult.Sheets.Add(sheet);
                passResult.UnplacedInstances = nextRemaining.Count;
                break;
            }

            passResult.Sheets.Add(sheet);
            remaining = nextRemaining;
            sheetIdx++;
        }

        passResult.PlacedInstances = placedTotal;
        return passResult;
    }

    private List<Point2D> GenerateNfpCandidates(
        PartDefinition movingDef,
        double movingAngleDeg,
        NestingOptions options,
        SheetModel sheet,
        IReadOnlyList<(Rect2D Bounds, Paths64 Paths)> keepOuts,
        IReadOnlyList<PlacedPartGeometry> placedGeoms)
    {
        var result = new List<Point2D>();
        var rotBounds = movingDef.OuterContour.GetTransformedBounds(new Transform2D(0, 0, movingAngleDeg));
        var ub = sheet.RemnantBoundary is { Points.Count: >= 3 }
            ? sheet.RemnantBoundary.GetBounds()
            : sheet.UsableBounds;

        double ifpMinX = ub.MinX - rotBounds.MinX;
        double ifpMaxX = ub.MaxX - rotBounds.MaxX;
        double ifpMinY = ub.MinY - rotBounds.MinY;
        double ifpMaxY = ub.MaxY - rotBounds.MaxY;

        if (ifpMinX > ifpMaxX + 0.05 || ifpMinY > ifpMaxY + 0.05)
            return result;

        var ifpRectPath = ClipperBridge.ToPath64(new[]
        {
            new Point2D(ifpMinX, ifpMinY),
            new Point2D(ifpMaxX, ifpMinY),
            new Point2D(ifpMaxX, ifpMaxY),
            new Point2D(ifpMinX, ifpMaxY)
        });
        var ifpPaths = new Paths64 { NestingHelpers.EnsureCcw(ifpRectPath) };

        result.Add(new Point2D(ifpMinX, ifpMinY));
        result.Add(new Point2D(ifpMinX, ifpMaxY));

        if (options.AllowNestInHoles && placedGeoms.Count > 0)
        {
            double movingArea = movingDef.OuterContour.Area;
            foreach (var host in placedGeoms)
            {
                foreach (var hole in host.SafeHoleContainers)
                {
                    if (hole.Bounds.Area < movingArea * 1.05) continue;
                    if (rotBounds.Width > hole.Bounds.Width || rotBounds.Height > hole.Bounds.Height) continue;

                    double cx = hole.Bounds.Center.X - rotBounds.Center.X;
                    double cy = hole.Bounds.Center.Y - rotBounds.Center.Y;
                    result.Add(new Point2D(cx, cy));
                    result.Add(new Point2D(hole.Bounds.MinX - rotBounds.MinX, hole.Bounds.MinY - rotBounds.MinY));
                }
            }
        }

        if (placedGeoms.Count == 0 && keepOuts.Count == 0)
            return result;

        var movingHaloLocal = GetSimplifiedRotatedHalo(movingDef, movingAngleDeg, options.PartGapMm);
        if (movingHaloLocal.Count < 3)
            return result;

        var forbiddenRegions = new Paths64();

        foreach (var placed in placedGeoms)
        {
            var nfpLocal = GetOrComputePartPairNfp(
                placed.Placement.Definition, placed.Placement.AngleDeg,
                movingDef, movingAngleDeg,
                options.PartGapMm, movingHaloLocal);

            long tx = (long)Math.Round(placed.Placement.OffsetX * GeometryConstants.ClipperScale);
            long ty = (long)Math.Round(placed.Placement.OffsetY * GeometryConstants.ClipperScale);

            foreach (var p in nfpLocal)
            {
                var translated = new Path64(p.Count);
                foreach (var v in p)
                    translated.Add(new Point64(v.X + tx, v.Y + ty));
                forbiddenRegions.Add(translated);
            }
        }

        foreach (var (_, kPaths) in keepOuts)
        {
            foreach (var kp in kPaths)
            {
                var nfpZone = ComputeMinkowskiNfp(kp, movingHaloLocal);
                forbiddenRegions.AddRange(nfpZone);
            }
        }

        var feasible = Clipper.Difference(ifpPaths, forbiddenRegions, FillRule.NonZero);

        foreach (var path in feasible)
        {
            foreach (var pt64 in path)
            {
                result.Add(ClipperBridge.ToPoint2D(pt64));
            }
        }

        return result;
    }

    private Paths64 GetOrComputePartPairNfp(
        PartDefinition stationaryDef,
        double stationaryAngleDeg,
        PartDefinition movingDef,
        double movingAngleDeg,
        double partGapMm,
        Path64 movingHaloLocal)
    {
        string key = $"{stationaryDef.Id:N}_{stationaryAngleDeg:0.#}|{movingDef.Id:N}_{movingAngleDeg:0.#}|{partGapMm:0.##}";
        return _nfpPairCache.GetOrAdd(key, _ =>
        {
            var statHalo = GetSimplifiedRotatedHalo(stationaryDef, stationaryAngleDeg, partGapMm);
            if (statHalo.Count < 3) return new Paths64();
            return ComputeMinkowskiNfp(statHalo, movingHaloLocal);
        });
    }

    private static Paths64 ComputeMinkowskiNfp(Path64 stationaryA, Path64 movingB)
    {
        var negB = new Path64(movingB.Count);
        for (int i = 0; i < movingB.Count; i++)
            negB.Add(new Point64(-movingB[i].X, -movingB[i].Y));

        NestingHelpers.EnsureCcw(negB);
        var sum = Clipper.MinkowskiSum(negB, stationaryA, isClosed: true);
        if (sum.Count == 0) return sum;

        var unified = Clipper.Union(sum, FillRule.NonZero);
        return ClipperBridge.Inflate(unified, 0.08, JoinType.Miter, EndType.Polygon, arcToleranceMm: 0.2);
    }

    private Path64 GetSimplifiedRotatedHalo(PartDefinition def, double angleDeg, double partGapMm)
    {
        string key = $"{def.Id:N}_{angleDeg:0.#}_{partGapMm:0.##}";
        return _simplifiedHaloCache.GetOrAdd(key, _ =>
        {
            ClipperBridge.EnsurePartHaloCache(def, partGapMm);
            var localPts = def.CachedLocalHaloPolygons.Count > 0
                ? def.CachedLocalHaloPolygons.OrderByDescending(p => new Contour { Points = p }.Area).First()
                : def.OuterContour.Points;

            var t = new Transform2D(0, 0, angleDeg);
            var raw = new Path64(localPts.Count);
            foreach (var p in localPts)
                raw.Add(ClipperBridge.ToPoint64(t.Apply(p)));

            NestingHelpers.EnsureCcw(raw);
            var simplified = Clipper.SimplifyPath(raw, 0.6 * GeometryConstants.ClipperScale, isClosedPath: true);
            return simplified.Count >= 3 ? NestingHelpers.EnsureCcw(simplified) : raw;
        });
    }

    private static List<List<PartInstanceTask>> BuildCandidateOrderings(List<PartInstanceTask> source, int count)
    {
        var list = new List<List<PartInstanceTask>>
        {
            source.OrderByDescending(t => t.Definition.OuterContour.Area).ToList()
        };

        if (count <= 1 || source.Count <= 2) return list;

        list.Add(source.OrderByDescending(t => Math.Max(t.Definition.LocalBounds.Width, t.Definition.LocalBounds.Height)).ToList());

        if (count <= 2) return list;

        list.Add(source.OrderByDescending(t => t.Definition.OuterContour.Perimeter).ToList());

        var rng = new Random(42);
        var baseOrder = list[0];
        for (int i = list.Count; i < count; i++)
        {
            var mutated = new List<PartInstanceTask>(baseOrder);
            int swaps = Math.Max(1, mutated.Count / 3);
            for (int s = 0; s < swaps; s++)
            {
                int a = rng.Next(mutated.Count);
                int b = rng.Next(mutated.Count);
                (mutated[a], mutated[b]) = (mutated[b], mutated[a]);
            }
            list.Add(mutated);
        }

        return list;
    }

    private static double EvaluateLayoutObjective(NestingResult res)
    {
        double unplacedPenalty = res.UnplacedInstances * 1_000_000_000.0;
        double sheetsPenalty = res.Sheets.Count * 10_000_000.0;

        double compactness = 0;
        if (res.Sheets.Count > 0)
        {
            var last = res.Sheets[^1];
            if (last.Placements.Count > 0)
            {
                double maxX = last.Placements.Max(p => p.GetWorldBounds().MaxX);
                double maxY = last.Placements.Max(p => p.GetWorldBounds().MaxY);
                compactness = maxX * 100.0 + maxY * 15.0;
            }
        }

        return unplacedPenalty + sheetsPenalty + compactness;
    }
}
