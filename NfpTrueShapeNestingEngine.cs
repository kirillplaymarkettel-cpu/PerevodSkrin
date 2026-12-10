using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Linq;
using System.Threading;
using Clipper2Lib;
using NestFlowCnc.Core.Geometry;
using NestFlowCnc.Core.Models;

namespace NestFlowCnc.Core.Nesting;

/// <summary>
/// Режим 3: «Максимум (Точный NFP)» — фигурная раскладка на основе No-Fit Polygon (Clipper.MinkowskiDiff)
/// и Inner-Fit Polygon (IFP) с итеративным поиском перестановок в фоне и поддержкой отмены CancellationToken.
/// </summary>
public sealed class NfpTrueShapeNestingEngine : INestingEngine
{
    public string DisplayName => "Максимум (Точный NFP)";

    public NestingResult Nest(
        IReadOnlyList<PartDefinition> definitions,
        SheetModel sheetTemplate,
        NestingOptions options,
        IProgress<NestingProgress>? progress = null,
        CancellationToken ct = default)
    {
        var sw = Stopwatch.StartNew();
        var baseJobs = NestingHelpers.ExpandJobs(definitions);

        if (baseJobs.Count == 0)
        {
            return new NestingResult
            {
                AlgorithmName = DisplayName,
                TotalRequestedCount = 0,
                ElapsedMilliseconds = sw.Elapsed.TotalMilliseconds
            };
        }

        foreach (var def in definitions)
            ClipperBridge.EnsurePartHaloCache(def, options.PartGapMm);

        // Кэш упрощённых контуров для быстрого расчёта NFP через MinkowskiDiff
        var nfpShapeCache = new Dictionary<(Guid PartId, double AngleDeg), Path64>();

        NestingResult? bestResult = null;
        double bestFitness = double.PositiveInfinity;

        int iterations = Math.Clamp(options.MaxNfpIterations, 1, 12);
        if (baseJobs.Count <= 2) iterations = 1;

        var rng = new Random(42);
        var orderVariants = BuildOrderVariants(baseJobs, iterations, rng);

        for (int iter = 0; iter < orderVariants.Count; iter++)
        {
            if (ct.IsCancellationRequested)
            {
                if (bestResult != null) bestResult.WasCancelled = true;
                break;
            }

            var orderedJobs = orderVariants[iter];
            var candidateResult = RunSingleNfpPass(
                orderedJobs,
                sheetTemplate,
                options,
                nfpShapeCache,
                iter + 1,
                orderVariants.Count,
                progress,
                ct);

            double fitness = EvaluateFitness(candidateResult);
            if (bestResult == null || fitness < bestFitness)
            {
                bestFitness = fitness;
                bestResult = candidateResult;
            }
        }

        bestResult ??= new NestingResult { AlgorithmName = DisplayName, TotalRequestedCount = baseJobs.Count };
        bestResult.ElapsedMilliseconds = sw.Elapsed.TotalMilliseconds;
        return bestResult;
    }

    private NestingResult RunSingleNfpPass(
        List<PartJob> jobs,
        SheetModel sheetTemplate,
        NestingOptions options,
        Dictionary<(Guid, double), Path64> nfpShapeCache,
        int iterationIndex,
        int totalIterations,
        IProgress<NestingProgress>? progress,
        CancellationToken ct)
    {
        var result = new NestingResult
        {
            TotalRequestedCount = jobs.Count,
            AlgorithmName = DisplayName
        };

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

            var placedRecords = new List<(PartPlacement Placement, Rect2D HaloBounds, Paths64 HaloPaths, Path64 NfpPoly)>();
            var holeHelperRecords = new List<(PartPlacement Placement, Rect2D HaloBounds, Paths64 HaloPaths)>();

            var nextRemaining = new List<PartJob>();
            int placedOnThisSheet = 0;

            foreach (var job in remaining)
            {
                ct.ThrowIfCancellationRequested();
                var angles = NestingHelpers.GetAllowedAngles(job.Definition, maxAnglesCap: 8);

                // 1) Приоритет: вложение мелкой детали внутрь крупных пустот уже уложенных деталей
                if (options.AllowNestInHoles && holeHelperRecords.Count > 0 &&
                    NestingHelpers.TryPlaceInsideExistingHoles(job, sheet, options.PartGapMm, angles, keepOutPaths, holeHelperRecords, out var holePlaced) &&
                    holePlaced != null)
                {
                    var halo = ClipperBridge.GetWorldHaloPaths64(holePlaced, options.PartGapMm);
                    var hBounds = holePlaced.GetWorldBounds().Inflate(options.PartGapMm * 0.5 + 0.5);
                    var nfpPoly = GetOrCreateNfpPath(job.Definition, holePlaced.AngleDeg, options.PartGapMm, nfpShapeCache);
                    var worldNfp = TranslatePath(nfpPoly, holePlaced.OffsetX, holePlaced.OffsetY);

                    sheet.Placements.Add(holePlaced);
                    placedRecords.Add((holePlaced, hBounds, halo, worldNfp));
                    holeHelperRecords.Add((holePlaced, hBounds, halo));

                    placedOnThisSheet++;
                    placedTotal++;
                    progress?.Report(new NestingProgress(placedTotal, jobs.Count, sheetIdx + 1,
                        $"NFP [{iterationIndex}/{totalIterations}] • Лист {sheetIdx + 1}: вложено в выборку ({placedTotal}/{jobs.Count})"));
                    continue;
                }

                PartPlacement? bestPlacement = null;
                Paths64? bestHalo = null;
                Path64? bestWorldNfpPoly = null;
                double bestScore = double.PositiveInfinity;

                foreach (double angle in angles)
                {
                    ct.ThrowIfCancellationRequested();

                    var rotOnly = new Transform2D(0, 0, angle);
                    var rotOuterBounds = job.Definition.OuterContour.GetTransformedBounds(rotOnly);

                    if (rotOuterBounds.Width > usable.Width + 0.05 ||
                        rotOuterBounds.Height > usable.Height + 0.05)
                        continue;

                    // Построение Inner-Fit Polygon (IFP) допустимых позиций центра детали внутри листа
                    double ifpMinX = usable.MinX - rotOuterBounds.MinX;
                    double ifpMaxX = usable.MaxX - rotOuterBounds.MaxX;
                    double ifpMinY = usable.MinY - rotOuterBounds.MinY;
                    double ifpMaxY = usable.MaxY - rotOuterBounds.MaxY;
                    if (ifpMinX > ifpMaxX + 0.05 || ifpMinY > ifpMaxY + 0.05) continue;

                    var ifpRect = new Rect2D(ifpMinX, ifpMinY, ifpMaxX, ifpMaxY);
                    var ifpPoly = BuildRectPath64(ifpRect);
                    var ifpPaths = new Paths64 { ifpPoly };

                    var movingNfpLocal = GetOrCreateNfpPath(job.Definition, angle, options.PartGapMm, nfpShapeCache);

                    // Собираем запрещённую область (объединение NFP от всех уложенных деталей и зон саморезов)
                    var forbiddenNfps = new Paths64();

                    foreach (var rec in placedRecords)
                    {
                        if (movingNfpLocal.Count < 3 || rec.NfpPoly.Count < 3) continue;
                        var pairNfp = Clipper.MinkowskiDiff(movingNfpLocal, rec.NfpPoly, true);
                        foreach (var p in pairNfp)
                        {
                            if (p.Count >= 3) forbiddenNfps.Add(p);
                        }
                    }

                    foreach (var kp in keepOutPaths)
                    {
                        if (movingNfpLocal.Count < 3 || kp.Count < 3) continue;
                        var kpNfp = Clipper.MinkowskiDiff(movingNfpLocal, kp, true);
                        foreach (var p in kpNfp)
                        {
                            if (p.Count >= 3) forbiddenNfps.Add(p);
                        }
                    }

                    // Вычисляем допустимые вершины: Feasible = IFP \ Union(NFP_i)
                    Paths64 feasibleRegions = forbiddenNfps.Count > 0
                        ? Clipper.Difference(ifpPaths, forbiddenNfps, FillRule.NonZero)
                        : ifpPaths;

                    var candidatePositions = ExtractCandidatePoints(feasibleRegions, ifpRect);

                    // Выбираем лучшую позицию (минимальный правый край X + плотное прижатие к низу Y)
                    foreach (var pt in candidatePositions)
                    {
                        double rightEdge = pt.X + rotOuterBounds.MaxX;
                        double topEdge = pt.Y + rotOuterBounds.MaxY;
                        double score = rightEdge * 1.0 + pt.Y * 0.45 + topEdge * 0.15;
                        if (score >= bestScore) continue;

                        var candidate = new PartPlacement(job.Definition, job.CopyIndex, sheetIdx)
                        {
                            OffsetX = pt.X,
                            OffsetY = pt.Y,
                            AngleDeg = angle
                        };

                        // Железная проверка нулевого наложения по полным контурам Clipper2
                        if (!VerifyExactPlacement(candidate, options.PartGapMm, usable, sheet.RemnantBoundary != null, usableContainer, keepOutPaths, placedRecords, out var candHalo))
                            continue;

                        bestScore = score;
                        bestPlacement = candidate;
                        bestHalo = candHalo;
                        bestWorldNfpPoly = TranslatePath(movingNfpLocal, pt.X, pt.Y);
                        break; // candidatePositions уже отсортированы по X/Y
                    }
                }

                if (bestPlacement != null && bestHalo != null && bestWorldNfpPoly != null)
                {
                    var hBounds = bestPlacement.GetWorldBounds().Inflate(options.PartGapMm * 0.5 + 0.5);
                    sheet.Placements.Add(bestPlacement);
                    placedRecords.Add((bestPlacement, hBounds, bestHalo, bestWorldNfpPoly));
                    holeHelperRecords.Add((bestPlacement, hBounds, bestHalo));

                    placedOnThisSheet++;
                    placedTotal++;
                    progress?.Report(new NestingProgress(placedTotal, jobs.Count, sheetIdx + 1,
                        $"NFP [{iterationIndex}/{totalIterations}] • Лист {sheetIdx + 1}: уложено {placedTotal}/{jobs.Count}"));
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
        return result;
    }

    private static List<List<PartJob>> BuildOrderVariants(List<PartJob> baseJobs, int count, Random rng)
    {
        var variants = new List<List<PartJob>> { new(baseJobs) };

        if (count >= 2)
        {
            variants.Add(baseJobs.OrderByDescending(j => j.MaxDimMm).ThenByDescending(j => j.SortAreaMm2).ToList());
        }
        if (count >= 3)
        {
            variants.Add(baseJobs.OrderByDescending(j => j.Definition.LocalBounds.Height).ThenByDescending(j => j.SortAreaMm2).ToList());
        }

        for (int i = variants.Count; i < count; i++)
        {
            var mutated = new List<PartJob>(baseJobs);
            // Локальные перестановки (Simulated Annealing / Genetic swap) с сохранением приоритета крупных деталей
            int swaps = Math.Max(2, mutated.Count / 3);
            for (int s = 0; s < swaps; s++)
            {
                int a = rng.Next(mutated.Count);
                int b = Math.Clamp(a + rng.Next(-3, 4), 0, mutated.Count - 1);
                (mutated[a], mutated[b]) = (mutated[b], mutated[a]);
            }
            variants.Add(mutated);
        }

        return variants;
    }

    private static double EvaluateFitness(NestingResult res)
    {
        // Чем меньше значение — тем лучше раскладка: меньше неуложенных, меньше листов, короче занятая длина X последнего листа
        double penaltyUnplaced = res.UnplacedParts.Count * 1_000_000.0;
        double sheetsPenalty = res.Sheets.Count * 50_000.0;
        double lastSheetSpan = 0.0;
        if (res.Sheets.Count > 0)
        {
            var last = res.Sheets[^1];
            foreach (var p in last.Placements)
                lastSheetSpan = Math.Max(lastSheetSpan, p.GetWorldBounds().MaxX);
        }

        return penaltyUnplaced + sheetsPenalty + lastSheetSpan;
    }

    private static Path64 GetOrCreateNfpPath(
        PartDefinition def,
        double angleDeg,
        double partGapMm,
        Dictionary<(Guid, double), Path64> cache)
    {
        var key = (def.Id, angleDeg);
        if (cache.TryGetValue(key, out var cached))
            return cached;

        ClipperBridge.EnsurePartHaloCache(def, partGapMm);
        var rot = new Transform2D(0, 0, angleDeg);

        // Берём внешний полигон ореола (с лёгким упрощением 0.35 мм для быстрого MinkowskiDiff без потери формы)
        var bestLocal = def.CachedLocalHaloPolygons
            .OrderByDescending(p => p.Count)
            .FirstOrDefault() ?? def.OuterContour.Points;

        var p64 = new Path64(bestLocal.Count);
        foreach (var pt in bestLocal)
            p64.Add(ClipperBridge.ToPoint64(rot.Apply(pt)));

        NestingHelpers.EnsureCcw(p64);
        var simplified = Clipper.SimplifyPath(p64, 0.35 * GeometryConstants.ClipperScale, true);
        if (simplified.Count >= 3) p64 = NestingHelpers.EnsureCcw(simplified);

        cache[key] = p64;
        return p64;
    }

    private static Path64 TranslatePath(Path64 localPath, double dxMm, double dyMm)
    {
        long dx = (long)Math.Round(dxMm * GeometryConstants.ClipperScale);
        long dy = (long)Math.Round(dyMm * GeometryConstants.ClipperScale);
        var result = new Path64(localPath.Count);
        foreach (var p in localPath)
            result.Add(new Point64(p.X + dx, p.Y + dy));
        return result;
    }

    private static Path64 BuildRectPath64(Rect2D r)
    {
        return new Path64
        {
            ClipperBridge.ToPoint64(new Point2D(r.MinX, r.MinY)),
            ClipperBridge.ToPoint64(new Point2D(r.MaxX, r.MinY)),
            ClipperBridge.ToPoint64(new Point2D(r.MaxX, r.MaxY)),
            ClipperBridge.ToPoint64(new Point2D(r.MinX, r.MaxY))
        };
    }

    private static List<Point2D> ExtractCandidatePoints(Paths64 feasibleRegions, Rect2D ifpRect)
    {
        var points = new List<Point2D>();
        foreach (var path in feasibleRegions)
        {
            for (int i = 0; i < path.Count; i++)
            {
                var pt = ClipperBridge.ToPoint2D(path[i]);
                // Небольшой сдвиг на 0.05 мм внутрь IFP предотвращает граничный шум при точной проверке
                double clampedX = Math.Clamp(pt.X, ifpRect.MinX, ifpRect.MaxX);
                double clampedY = Math.Clamp(pt.Y, ifpRect.MinY, ifpRect.MaxY);
                points.Add(new Point2D(clampedX, clampedY));
            }
        }

        // Сортируем кандидатов: сначала самые левые и нижние (Bottom-Left Fill)
        points.Sort((a, b) =>
        {
            double sa = a.X + a.Y * 0.45;
            double sb = b.X + b.Y * 0.45;
            return sa.CompareTo(sb);
        });

        // Удаляем слишком близкие дубликаты кандидатов (< 0.5 мм)
        var dedup = new List<Point2D>(Math.Min(points.Count, 120));
        foreach (var pt in points)
        {
            if (dedup.Count == 0 || dedup[^1].DistanceSquaredTo(pt) > 0.25)
                dedup.Add(pt);
            if (dedup.Count >= 140) break;
        }

        return dedup;
    }

    private static bool VerifyExactPlacement(
        PartPlacement candidate,
        double partGapMm,
        Rect2D usableBounds,
        bool hasRemnant,
        Paths64 usableContainer,
        Paths64 keepOutPaths,
        List<(PartPlacement Placement, Rect2D HaloBounds, Paths64 HaloPaths, Path64 NfpPoly)> placedRecords,
        out Paths64 haloPaths)
    {
        haloPaths = new Paths64();
        var outerBounds = candidate.GetWorldBounds();
        const double edgeTol = 0.05;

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
