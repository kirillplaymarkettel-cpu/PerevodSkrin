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
/// Режим 1: «Быстро (Прямоугольники)» — скоростная раскладка по ограничивающим прямоугольникам (MaxRects / Bottom-Left)
/// с поддержкой мультилиста, замков текстуры, зон прижима и вложения в пустоты.
/// </summary>
public sealed class BoundingBoxNestingEngine : INestingEngine
{
    public string DisplayName => "Быстро (Прямоугольники)";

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

            var placedRecords = new List<(PartPlacement Placement, Rect2D HaloBounds, Paths64 HaloPaths)>();
            var occupiedRects = new List<Rect2D>();

            foreach (var zone in sheet.KeepOutZones)
                occupiedRects.Add(zone.GetBounds().Inflate(options.PartGapMm * 0.5));

            var candidateXs = new SortedSet<double> { usable.MinX };
            var candidateYs = new SortedSet<double> { usable.MinY };

            var nextRemaining = new List<PartJob>();
            int placedOnThisSheet = 0;

            foreach (var job in remaining)
            {
                ct.ThrowIfCancellationRequested();
                var angles = NestingHelpers.GetAllowedAngles(job.Definition, maxAnglesCap: 4);

                // 1) Попытка вложить внутрь крупных пустот уже размещённых деталей
                if (options.AllowNestInHoles && placedRecords.Count > 0 &&
                    NestingHelpers.TryPlaceInsideExistingHoles(job, sheet, options.PartGapMm, angles, keepOutPaths, placedRecords, out var holePlaced) &&
                    holePlaced != null)
                {
                    sheet.Placements.Add(holePlaced);
                    var hBounds = holePlaced.GetWorldBounds().Inflate(options.PartGapMm * 0.5 + 0.5);
                    placedRecords.Add((holePlaced, hBounds, ClipperBridge.GetWorldHaloPaths64(holePlaced, options.PartGapMm)));
                    placedOnThisSheet++;
                    placedTotal++;
                    progress?.Report(new NestingProgress(placedTotal, jobs.Count, sheetIdx + 1, $"Лист {sheetIdx + 1}: вложено в выборку ({placedTotal}/{jobs.Count})"));
                    continue;
                }

                PartPlacement? bestPlacement = null;
                Rect2D bestWorldBounds = Rect2D.Empty;
                double bestScore = double.PositiveInfinity;

                foreach (double angle in angles)
                {
                    var rotOnly = new Transform2D(0, 0, angle);
                    var rotBounds = job.Definition.OuterContour.GetTransformedBounds(rotOnly);
                    double w = rotBounds.Width;
                    double h = rotBounds.Height;

                    if (w > usable.Width + 0.05 || h > usable.Height + 0.05)
                        continue;

                    foreach (double cy in candidateYs)
                    {
                        if (cy + h > usable.MaxY + 0.05) break;
                        foreach (double cx in candidateXs)
                        {
                            if (cx + w > usable.MaxX + 0.05) break;

                            double score = cx + cy * 1.15;
                            if (score >= bestScore) continue;

                            var testRect = new Rect2D(cx, cy, cx + w, cy + h);
                            if (OverlapsAnyRect(testRect, occupiedRects, options.PartGapMm))
                                continue;

                            double ox = cx - rotBounds.MinX;
                            double oy = cy - rotBounds.MinY;
                            var candidate = new PartPlacement(job.Definition, job.CopyIndex, sheetIdx)
                            {
                                OffsetX = ox,
                                OffsetY = oy,
                                AngleDeg = angle
                            };

                            // Для делового обрезка проверяем точное попадание в контур
                            if (sheet.RemnantBoundary is { Points.Count: >= 3 })
                            {
                                var outer = ClipperBridge.GetWorldOuterPaths64(candidate);
                                if (!ClipperBridge.IsFullyInside(outer, usableContainer))
                                    continue;
                            }

                            bestScore = score;
                            bestPlacement = candidate;
                            bestWorldBounds = testRect;
                            break;
                        }
                    }
                }

                if (bestPlacement != null)
                {
                    sheet.Placements.Add(bestPlacement);
                    occupiedRects.Add(bestWorldBounds);
                    var hBounds = bestWorldBounds.Inflate(options.PartGapMm * 0.5 + 0.5);
                    placedRecords.Add((bestPlacement, hBounds, ClipperBridge.GetWorldHaloPaths64(bestPlacement, options.PartGapMm)));

                    candidateXs.Add(bestWorldBounds.MaxX + options.PartGapMm);
                    candidateYs.Add(bestWorldBounds.MaxY + options.PartGapMm);

                    placedOnThisSheet++;
                    placedTotal++;
                    progress?.Report(new NestingProgress(placedTotal, jobs.Count, sheetIdx + 1, $"Лист {sheetIdx + 1}: уложено {placedTotal}/{jobs.Count}"));
                }
                else
                {
                    nextRemaining.Add(job);
                }
            }

            if (placedOnThisSheet == 0)
            {
                // Ни одна оставшаяся деталь не помещается даже на пустой лист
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

    private static bool OverlapsAnyRect(Rect2D candidate, List<Rect2D> occupied, double gapMm)
    {
        const double eps = 0.02;
        foreach (var occ in occupied)
        {
            if (candidate.MinX < occ.MaxX + gapMm - eps &&
                candidate.MaxX > occ.MinX - gapMm + eps &&
                candidate.MinY < occ.MaxY + gapMm - eps &&
                candidate.MaxY > occ.MinY - gapMm + eps)
            {
                return true;
            }
        }
        return false;
    }
}
