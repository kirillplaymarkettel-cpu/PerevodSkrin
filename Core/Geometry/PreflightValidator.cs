using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading;
using Clipper2Lib;
using NestFlowCnc.Core.Models;

namespace NestFlowCnc.Core.Geometry;

/// <summary>
/// Инспектор подготовки векторов под ЧПУ-фрезеровку (Pre-flight):
/// 1) Поиск и удаление дубликатов сегментов (допуск 0.05 мм).
/// 2) Поиск и сшивка микроразрывов.
/// 3) Поиск самопересечений и микроартефактов.
/// 4) Морфологический инспектор диаметра фрезы (эрозия + дилатация Clipper2) с выделением непрорезаемых углов и перешейков.
/// </summary>
public sealed class PreflightValidator
{
    public PreflightReport AnalyzeSheet(
        SheetModel sheet,
        double bitDiameterMm,
        double duplicateToleranceMm = GeometryConstants.DefaultStitchToleranceMm,
        CancellationToken ct = default)
    {
        var report = new PreflightReport();
        double bitRadiusMm = Math.Max(0.25, bitDiameterMm * 0.5);

        foreach (var placement in sheet.Placements)
        {
            ct.ThrowIfCancellationRequested();

            var def = placement.Definition;
            var transform = placement.Transform;

            // 1. Проверка незамкнутых контуров
            if (!def.OuterContour.IsClosed)
            {
                report.OpenContoursCount++;
                var worldPts = placement.GetWorldOuterPoints();
                var start = worldPts.FirstOrDefault();
                var end = worldPts.LastOrDefault();
                double gap = start.DistanceTo(end);

                report.Issues.Add(new PreflightIssue
                {
                    Code = "OPEN_CONTOUR",
                    Title = "Незамкнутый внешний контур",
                    Description = $"Деталь «{def.Name}»: разрыв {gap:0.00} мм между началом и концом контура.",
                    PartName = def.Name,
                    Severity = PreflightIssueSeverity.Error,
                    LocationMm = start
                });
            }

            // 2. Проверка микродеталей (< 15 мм²)
            if (def.OuterContour.IsClosed && def.OuterContour.Area < 15.0)
            {
                report.MicroContoursCount++;
                report.Issues.Add(new PreflightIssue
                {
                    Code = "MICRO_PART",
                    Title = "Слишком мелкая деталь",
                    Description = $"Деталь «{def.Name}»: площадь всего {def.OuterContour.Area:0.1} мм² (возможный мусорный контур).",
                    PartName = def.Name,
                    Severity = PreflightIssueSeverity.Warning,
                    LocationMm = placement.GetWorldBounds().Center
                });
            }

            // 3. Проверка дублирующихся сегментов внутри детали
            int dupCount = CountDuplicateSegments(def, duplicateToleranceMm, transform, out var dupLocations);
            if (dupCount > 0)
            {
                foreach (var loc in dupLocations.Take(5))
                {
                    report.Issues.Add(new PreflightIssue
                    {
                        Code = "DUP_SEGMENT",
                        Title = "Дублирующийся сегмент",
                        Description = $"Деталь «{def.Name}»: обнаружено {dupCount} дублирующихся/наложенных отрезков (допуск {duplicateToleranceMm:0.00} мм).",
                        PartName = def.Name,
                        Severity = PreflightIssueSeverity.Warning,
                        LocationMm = loc
                    });
                }
            }

            // 4. Проверка самопересечений
            var selfIntersections = FindSelfIntersections(placement.GetWorldOuterPoints(), def.OuterContour.IsClosed);
            foreach (var pt in selfIntersections.Take(3))
            {
                report.SelfIntersectionsCount++;
                report.Issues.Add(new PreflightIssue
                {
                    Code = "SELF_INTERSECT",
                    Title = "Самопересечение контура",
                    Description = $"Деталь «{def.Name}»: контур пересекает сам себя в точке ({pt.X:0.1}, {pt.Y:0.1}).",
                    PartName = def.Name,
                    Severity = PreflightIssueSeverity.Error,
                    LocationMm = pt
                });
            }

            // 5. Морфологический инспектор диаметра фрезы (Clipper2)
            if (def.OuterContour.IsClosed && def.OuterContour.Points.Count >= 3)
            {
                InspectBitClearanceForPlacement(placement, bitDiameterMm, bitRadiusMm, report, ct);
            }
        }

        return report;
    }

    /// <summary>
    /// Выполняет автоматическое исправление векторов на листе:
    /// удаляет дубликаты сегментов, сшивает микроразрывы и нормализует контуры.
    /// </summary>
    public PreflightReport AutoFixSheet(
        SheetModel sheet,
        double bitDiameterMm,
        double stitchToleranceMm = 1.5,
        double duplicateToleranceMm = GeometryConstants.DefaultStitchToleranceMm,
        CancellationToken ct = default)
    {
        int removedDups = 0;
        int stitched = 0;

        var processedDefs = new HashSet<Guid>();
        foreach (var placement in sheet.Placements)
        {
            ct.ThrowIfCancellationRequested();
            var def = placement.Definition;
            if (!processedDefs.Add(def.Id))
                continue;

            removedDups += CleanContourDuplicates(def.OuterContour, duplicateToleranceMm);
            if (!def.OuterContour.IsClosed && def.OuterContour.Points.Count >= 3)
            {
                double gap = def.OuterContour.Points[0].DistanceTo(def.OuterContour.Points[^1]);
                if (gap <= stitchToleranceMm)
                {
                    if (gap <= duplicateToleranceMm && def.OuterContour.Points.Count > 3)
                        def.OuterContour.Points.RemoveAt(def.OuterContour.Points.Count - 1);
                    def.OuterContour.IsClosed = true;
                    def.OuterContour.EnsureWinding(counterClockwise: true);
                    stitched++;
                }
            }

            foreach (var hole in def.Holes)
            {
                removedDups += CleanContourDuplicates(hole, duplicateToleranceMm);
                if (!hole.IsClosed && hole.Points.Count >= 3)
                {
                    double gap = hole.Points[0].DistanceTo(hole.Points[^1]);
                    if (gap <= stitchToleranceMm)
                    {
                        hole.IsClosed = true;
                        hole.EnsureWinding(counterClockwise: false);
                        stitched++;
                    }
                }
            }

            // Убираем вырожденные отверстия
            def.Holes.RemoveAll(h => h.Points.Count < 3 || h.Area < 0.05);
            def.InvalidateHaloCache();
        }

        // После исправлений запускаем свежий анализ
        var report = AnalyzeSheet(sheet, bitDiameterMm, duplicateToleranceMm, ct);
        report.DuplicateSegmentsRemoved = removedDups;
        report.StitchedGapsCount = stitched;
        return report;
    }

    /// <summary>
    /// Морфологическая проверка фрезы диаметром D (радиус R = D / 2):
    /// - Для внутренних выборок (дырочек): Opening = Dilate(Erode(Hole, -R), +R). Разность (Hole \ Opening) — непрорезаемые углы и узкие щели.
    /// - Для внешнего контура: Closing = Erode(Dilate(Outer, +R), -R). Разность (Closing \ Outer) — вогнутые пазы и острые внутренние вырезы, куда фреза не зайдёт.
    /// </summary>
    private static void InspectBitClearanceForPlacement(
        PartPlacement placement,
        double bitDiameterMm,
        double bitRadiusMm,
        PreflightReport report,
        CancellationToken ct)
    {
        var def = placement.Definition;
        var transform = placement.Transform;

        // А) Проверка вогнутых углов и перешейков внешнего контура (Морфологическое закрытие: +R затем -R)
        var outerPath = ClipperBridge.ToPath64(def.OuterContour, transform);
        if (outerPath.Count >= 3)
        {
            if (Clipper.Area(outerPath) < 0) outerPath.Reverse();
            var outerPaths = new Paths64 { outerPath };

            var dilated = ClipperBridge.Inflate(outerPaths, bitRadiusMm, JoinType.Round, EndType.Polygon, arcToleranceMm: 0.05);
            var closed = ClipperBridge.Inflate(dilated, -bitRadiusMm, JoinType.Round, EndType.Polygon, arcToleranceMm: 0.05);
            var uncutOuterZones = Clipper.Difference(closed, outerPaths, FillRule.NonZero);

            EmitUncuttableIssues(
                uncutOuterZones,
                def.Name,
                $"Вогнутый угол / паз внешнего контура (фреза Ø{bitDiameterMm:0.#} мм)",
                bitDiameterMm,
                report);
        }

        // Б) Проверка внутренних выборок / дырочек (Морфологическое открытие: -R затем +R)
        foreach (var hole in def.Holes)
        {
            ct.ThrowIfCancellationRequested();
            if (!hole.IsClosed || hole.Points.Count < 3) continue;

            var holePath = ClipperBridge.ToPath64(hole, transform);
            if (holePath.Count < 3) continue;
            if (Clipper.Area(holePath) < 0) holePath.Reverse();

            var holePaths = new Paths64 { holePath };
            var eroded = ClipperBridge.Inflate(holePaths, -bitRadiusMm, JoinType.Round, EndType.Polygon, arcToleranceMm: 0.05);

            if (eroded.Count == 0)
            {
                // Выборка целиком меньше диаметра фрезы — фреза физически не пролезет!
                var poly2D = ClipperBridge.ToPoints2D(holePath);
                var bounds = Rect2D.FromPoints(poly2D);
                report.UncuttableZonesCount++;
                report.Issues.Add(new PreflightIssue
                {
                    Code = "HOLE_TOO_SMALL",
                    Title = $"Выборка меньше фрезы Ø{bitDiameterMm:0.#} мм",
                    Description = $"Деталь «{def.Name}»: внутреннее отверстие ({bounds.Width:0.1}×{bounds.Height:0.1} мм) полностью недоступно для фрезы Ø{bitDiameterMm:0.#} мм.",
                    PartName = def.Name,
                    Severity = PreflightIssueSeverity.Error,
                    LocationMm = bounds.Center,
                    HighlightPolygon = poly2D
                });
                continue;
            }

            var opened = ClipperBridge.Inflate(eroded, bitRadiusMm, JoinType.Round, EndType.Polygon, arcToleranceMm: 0.05);
            var uncutHoleCorners = Clipper.Difference(holePaths, opened, FillRule.NonZero);

            EmitUncuttableIssues(
                uncutHoleCorners,
                def.Name,
                $"Непрорезаемый внутренний угол выборки (фреза Ø{bitDiameterMm:0.#} мм)",
                bitDiameterMm,
                report);
        }
    }

    private static void EmitUncuttableIssues(
        Paths64 uncutZones,
        string partName,
        string title,
        double bitDiameterMm,
        PreflightReport report)
    {
        foreach (var zone in uncutZones)
        {
            if (zone.Count < 3) continue;
            double areaMm2 = ClipperBridge.AreaMm2(zone);

            // Фильтруем микропогрешность аппроксимации дуг на гладких кривых
            if (areaMm2 < 0.25) continue;

            var poly2D = ClipperBridge.ToPoints2D(zone);
            var bounds = Rect2D.FromPoints(poly2D);
            double minDim = Math.Min(bounds.Width, bounds.Height);
            if (minDim < 0.18 && areaMm2 < 0.8) continue;

            report.UncuttableZonesCount++;
            report.Issues.Add(new PreflightIssue
            {
                Code = "UNCUTTABLE_CORNER",
                Title = title,
                Description = $"Деталь «{partName}»: остаток материала ~{areaMm2:0.1} мм² в зоне ({bounds.Center.X:0.1}, {bounds.Center.Y:0.1}) — фреза Ø{bitDiameterMm:0.#} мм не пройдёт.",
                PartName = partName,
                Severity = PreflightIssueSeverity.Error,
                LocationMm = bounds.Center,
                HighlightPolygon = poly2D
            });
        }
    }

    private static int CountDuplicateSegments(
        PartDefinition def,
        double toleranceMm,
        Transform2D transform,
        out List<Point2D> locations)
    {
        locations = new List<Point2D>();
        var segments = new List<(Point2D A, Point2D B)>();

        void Collect(Contour c)
        {
            int count = c.IsClosed ? c.Points.Count : c.Points.Count - 1;
            for (int i = 0; i < count; i++)
            {
                var a = c.Points[i];
                var b = c.Points[(i + 1) % c.Points.Count];
                segments.Add((a, b));
            }
        }

        Collect(def.OuterContour);
        foreach (var h in def.Holes) Collect(h);

        double tolSq = toleranceMm * toleranceMm;
        int dups = 0;

        for (int i = 0; i < segments.Count; i++)
        {
            var (a1, b1) = segments[i];
            if (a1.DistanceSquaredTo(b1) <= tolSq)
            {
                dups++;
                locations.Add(transform.Apply(a1));
                continue;
            }

            for (int j = i + 1; j < segments.Count; j++)
            {
                var (a2, b2) = segments[j];
                bool sameDir = a1.DistanceSquaredTo(a2) <= tolSq && b1.DistanceSquaredTo(b2) <= tolSq;
                bool revDir = a1.DistanceSquaredTo(b2) <= tolSq && b1.DistanceSquaredTo(a2) <= tolSq;
                if (sameDir || revDir)
                {
                    dups++;
                    var mid = new Point2D((a1.X + b1.X) * 0.5, (a1.Y + b1.Y) * 0.5);
                    locations.Add(transform.Apply(mid));
                    break;
                }
            }
        }

        return dups;
    }

    private static int CleanContourDuplicates(Contour contour, double toleranceMm)
    {
        if (contour.Points.Count < 2) return 0;
        double tolSq = toleranceMm * toleranceMm;
        int removed = 0;

        var cleaned = new List<Point2D>(contour.Points.Count);
        foreach (var pt in contour.Points)
        {
            if (cleaned.Count == 0 || cleaned[^1].DistanceSquaredTo(pt) > tolSq)
                cleaned.Add(pt);
            else
                removed++;
        }

        if (contour.IsClosed && cleaned.Count > 2 && cleaned[0].DistanceSquaredTo(cleaned[^1]) <= tolSq)
        {
            cleaned.RemoveAt(cleaned.Count - 1);
            removed++;
        }

        // Удаление возвратных "шпилек" A -> B -> A (нулевая толщина / наложенный обратный сегмент)
        bool changed;
        do
        {
            changed = false;
            int n = cleaned.Count;
            if (n < 3) break;

            for (int i = 0; i < n; i++)
            {
                int prev = (i - 1 + n) % n;
                int next = (i + 1) % n;
                if (!contour.IsClosed && (i == 0 || i == n - 1)) continue;

                if (cleaned[prev].DistanceSquaredTo(cleaned[next]) <= tolSq)
                {
                    cleaned.RemoveAt(i);
                    removed++;
                    changed = true;
                    break;
                }
            }
        } while (changed);

        contour.Points = cleaned;
        return removed;
    }

    private static List<Point2D> FindSelfIntersections(List<Point2D> pts, bool isClosed)
    {
        var hits = new List<Point2D>();
        int n = pts.Count;
        if (n < 4) return hits;

        int segCount = isClosed ? n : n - 1;
        for (int i = 0; i < segCount; i++)
        {
            var a1 = pts[i];
            var a2 = pts[(i + 1) % n];

            for (int j = i + 2; j < segCount; j++)
            {
                if (isClosed && i == 0 && j == segCount - 1) continue;

                var b1 = pts[j];
                var b2 = pts[(j + 1) % n];

                if (TrySegmentIntersection(a1, a2, b1, b2, out var pt))
                {
                    hits.Add(pt);
                }
            }
        }

        return hits;
    }

    private static bool TrySegmentIntersection(Point2D p1, Point2D p2, Point2D p3, Point2D p4, out Point2D intersection)
    {
        intersection = Point2D.Zero;
        double d1x = p2.X - p1.X;
        double d1y = p2.Y - p1.Y;
        double d2x = p4.X - p3.X;
        double d2y = p4.Y - p3.Y;

        double denom = d1x * d2y - d1y * d2x;
        if (Math.Abs(denom) < 1e-9) return false;

        double dx = p3.X - p1.X;
        double dy = p3.Y - p1.Y;

        double t = (dx * d2y - dy * d2x) / denom;
        double u = (dx * d1y - dy * d1x) / denom;

        const double eps = 1e-4;
        if (t > eps && t < 1.0 - eps && u > eps && u < 1.0 - eps)
        {
            intersection = new Point2D(p1.X + t * d1x, p1.Y + t * d1y);
            return true;
        }

        return false;
    }
}
