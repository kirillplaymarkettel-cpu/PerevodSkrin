using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading;
using Clipper2Lib;
using NestFlowCnc.Core.Geometry;
using NestFlowCnc.Core.Models;

namespace NestFlowCnc.Core.Nesting;

public sealed class NestingOptions
{
    public double PartGapMm { get; set; } = 8.0;
    public bool AllowNestInHoles { get; set; } = true;
    public int MaxNfpIterations { get; set; } = 10;
    public double GridCellSizeMm { get; set; } = 4.0;
}

public sealed class NestingResult
{
    public List<SheetModel> Sheets { get; } = new();
    public List<PartDefinition> UnplacedParts { get; } = new();
    public int TotalRequestedCount { get; set; }
    public int TotalPlacedCount { get; set; }
    public double ElapsedMilliseconds { get; set; }
    public string AlgorithmName { get; set; } = string.Empty;
    public bool WasCancelled { get; set; }
}

public interface INestingEngine
{
    string DisplayName { get; }

    NestingResult Nest(
        IReadOnlyList<PartDefinition> definitions,
        SheetModel sheetTemplate,
        NestingOptions options,
        IProgress<NestingProgress>? progress = null,
        CancellationToken ct = default);
}

internal sealed record PartJob(PartDefinition Definition, int CopyIndex, double SortAreaMm2, double MaxDimMm);

internal static class NestingHelpers
{
    public static List<PartJob> ExpandJobs(IReadOnlyList<PartDefinition> definitions)
    {
        var jobs = new List<PartJob>();
        foreach (var def in definitions)
        {
            if (def.OuterContour.Points.Count < 3) continue;
            int qty = Math.Max(1, def.Quantity);
            var bounds = def.LocalBounds;
            double maxDim = Math.Max(bounds.Width, bounds.Height);
            double area = Math.Max(def.OuterContour.Area, bounds.Area * 0.5);

            for (int c = 0; c < qty; c++)
            {
                jobs.Add(new PartJob(def, c, area, maxDim));
            }
        }

        // Крупные детали всегда раскладываются первыми (Best-Fit Decreasing)
        return jobs
            .OrderByDescending(j => j.SortAreaMm2)
            .ThenByDescending(j => j.MaxDimMm)
            .ToList();
    }

    public static double[] GetAllowedAngles(PartDefinition def, int maxAnglesCap = 24)
    {
        switch (def.RotationMode)
        {
            case RotationMode.Locked0:
                return new[] { 0.0 };

            case RotationMode.Grain180:
                return new[] { 0.0, 180.0 };

            case RotationMode.Free:
            default:
                double step = def.RotationStepDeg > 0.5 ? def.RotationStepDeg : 90.0;
                int count = (int)Math.Round(360.0 / step);
                if (count < 1) return new[] { 0.0 };
                if (count > maxAnglesCap)
                {
                    // Ограничиваем число пробных углов при шаге 1°/5°, чтобы NFP/сетка оставались интерактивными
                    step = 360.0 / maxAnglesCap;
                    count = maxAnglesCap;
                }

                var angles = new double[count];
                for (int i = 0; i < count; i++)
                    angles[i] = Math.Round(i * step, 2);
                return angles;
        }
    }

    public static SheetModel CloneSheetTemplate(SheetModel template, int newIndex)
    {
        var sheet = new SheetModel
        {
            Index = newIndex,
            WidthMm = template.WidthMm,
            HeightMm = template.HeightMm,
            MarginLeftMm = template.MarginLeftMm,
            MarginRightMm = template.MarginRightMm,
            MarginTopMm = template.MarginTopMm,
            MarginBottomMm = template.MarginBottomMm,
            RemnantBoundary = template.RemnantBoundary?.Clone()
        };

        // Прижимы первого листа переносим только на первый лист (на последующих пользователь расставляет отдельно)
        if (newIndex == 0)
        {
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
        }

        return sheet;
    }

    public static Paths64 BuildUsableContainer(SheetModel sheet)
    {
        var poly = ClipperBridge.ToPath64(sheet.GetUsableBoundaryPolygon());
        if (poly.Count < 3) return new Paths64();
        if (Clipper.Area(poly) < 0) poly.Reverse();
        return new Paths64 { poly };
    }

    public static Paths64 BuildKeepOutPaths(SheetModel sheet)
    {
        var paths = new Paths64();
        foreach (var zone in sheet.KeepOutZones)
        {
            var path = ClipperBridge.ToPath64(zone.ToPolygon());
            if (path.Count < 3) continue;
            if (Clipper.Area(path) < 0) path.Reverse();
            paths.Add(path);
        }
        return paths;
    }

    public static Path64 EnsureCcw(Path64 path)
    {
        if (path.Count >= 3 && Clipper.Area(path) < 0)
            path.Reverse();
        return path;
    }

    /// <summary>
    /// Попытка вложить мелкую деталь внутрь крупных выборок (дырочек) уже уложенных на листе деталей.
    /// Гарантирует соблюдение зазора PartGapMm от стенки выборки и от других уже вложенных деталей.
    /// </summary>
    public static bool TryPlaceInsideExistingHoles(
        PartJob job,
        SheetModel sheet,
        double partGapMm,
        double[] angles,
        Paths64 keepOutPaths,
        List<(PartPlacement Placement, Rect2D HaloBounds, Paths64 HaloPaths)> placedRecords,
        out PartPlacement? placed)
    {
        placed = null;
        double minHoleArea = job.Definition.OuterContour.Area * 1.15;

        foreach (var hostRecord in placedRecords)
        {
            var host = hostRecord.Placement;
            if (host.Definition.Holes.Count == 0) continue;

            foreach (var holeWorldPts in host.GetWorldHolePoints())
            {
                var holePath = ClipperBridge.ToPath64(holeWorldPts);
                if (holePath.Count < 3) continue;
                EnsureCcw(holePath);

                double holeArea = ClipperBridge.AreaMm2(holePath);
                if (holeArea < minHoleArea) continue;

                // Сжимаем выборку внутрь на PartGapMm, чтобы вложенная деталь соблюдала точный зазор от края дырки
                var safeHoleContainer = ClipperBridge.InflateSingle(holePath, -partGapMm, JoinType.Round, EndType.Polygon, 0.2);
                if (safeHoleContainer.Count == 0) continue;

                var holeBounds = Rect2D.FromPoints(ClipperBridge.ToPoints2D(safeHoleContainer[0]));

                foreach (double angle in angles)
                {
                    var rotOnly = new Transform2D(0, 0, angle);
                    var localRotBounds = job.Definition.OuterContour.GetTransformedBounds(rotOnly);

                    if (localRotBounds.Width > holeBounds.Width + 0.05 ||
                        localRotBounds.Height > holeBounds.Height + 0.05)
                        continue;

                    // Пробуем центр выборки и 9-точечную сетку внутри safeHoleContainer
                    var candidates = new List<Point2D> { holeBounds.Center };
                    double stepX = Math.Max(4.0, (holeBounds.Width - localRotBounds.Width) * 0.25);
                    double stepY = Math.Max(4.0, (holeBounds.Height - localRotBounds.Height) * 0.25);

                    for (double x = holeBounds.MinX + localRotBounds.Width * 0.5; x <= holeBounds.MaxX - localRotBounds.Width * 0.5 + 0.1; x += stepX)
                    {
                        for (double y = holeBounds.MinY + localRotBounds.Height * 0.5; y <= holeBounds.MaxY - localRotBounds.Height * 0.5 + 0.1; y += stepY)
                        {
                            candidates.Add(new Point2D(x, y));
                        }
                    }

                    foreach (var candCenter in candidates)
                    {
                        double ox = candCenter.X - localRotBounds.Center.X;
                        double oy = candCenter.Y - localRotBounds.Center.Y;
                        var transform = new Transform2D(ox, oy, angle);

                        var tempPlacement = new PartPlacement(job.Definition, job.CopyIndex, sheet.Index)
                        {
                            OffsetX = ox,
                            OffsetY = oy,
                            AngleDeg = angle
                        };

                        var worldOuter = ClipperBridge.GetWorldOuterPaths64(tempPlacement, transform);
                        if (!ClipperBridge.IsFullyInside(worldOuter, safeHoleContainer))
                            continue;

                        var worldHalo = ClipperBridge.GetWorldHaloPaths64(tempPlacement, partGapMm, transform);
                        if (keepOutPaths.Count > 0 && ClipperBridge.PolygonsOverlap(worldHalo, keepOutPaths))
                            continue;

                        // Проверяем отсутствие коллизий с другими деталями (кроме самого контейнера-хозяина, внутри дырки которого мы лежим)
                        var candHaloBounds = tempPlacement.GetWorldBounds().Inflate(partGapMm * 0.5 + 0.5);
                        bool overlapsOther = false;
                        foreach (var other in placedRecords)
                        {
                            if (other.Placement.Id == host.Id) continue;
                            if (!candHaloBounds.Intersects(other.HaloBounds)) continue;
                            if (ClipperBridge.PolygonsOverlap(worldHalo, other.HaloPaths))
                            {
                                overlapsOther = true;
                                break;
                            }
                        }

                        if (!overlapsOther)
                        {
                            placed = tempPlacement;
                            return true;
                        }
                    }
                }
            }
        }

        return false;
    }
}
