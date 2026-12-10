using System;
using System.Collections.Generic;
using System.Linq;
using Clipper2Lib;
using NestFlowCnc.Core.Models;

namespace NestFlowCnc.Core.Geometry;

/// <summary>
/// Целочисленное геометрическое ядро поверх Clipper2.
/// Все булевы операции, офсеты и проверки пересечений выполняются в координатах Int64 с масштабом 1000 (точность 0.001 мм).
/// </summary>
public static class ClipperBridge
{
    private const double Scale = GeometryConstants.ClipperScale;
    private const double InvScale = 1.0 / Scale;
    private const double ScaleSq = Scale * Scale;

    public static Point64 ToPoint64(Point2D p) =>
        new((long)Math.Round(p.X * Scale), (long)Math.Round(p.Y * Scale));

    public static Point2D ToPoint2D(Point64 p) =>
        new(p.X * InvScale, p.Y * InvScale);

    public static Path64 ToPath64(IEnumerable<Point2D> points)
    {
        var path = new Path64();
        foreach (var p in points)
        {
            var pt64 = ToPoint64(p);
            if (path.Count == 0 || path[^1] != pt64)
                path.Add(pt64);
        }

        if (path.Count > 2 && path[0] == path[^1])
            path.RemoveAt(path.Count - 1);

        return path;
    }

    public static Path64 ToPath64(Contour contour, Transform2D transform)
    {
        var path = new Path64(contour.Points.Count);
        foreach (var p in contour.Points)
        {
            var pt64 = ToPoint64(transform.Apply(p));
            if (path.Count == 0 || path[^1] != pt64)
                path.Add(pt64);
        }

        if (path.Count > 2 && path[0] == path[^1])
            path.RemoveAt(path.Count - 1);

        return path;
    }

    public static List<Point2D> ToPoints2D(Path64 path)
    {
        var list = new List<Point2D>(path.Count);
        foreach (var p in path)
            list.Add(ToPoint2D(p));
        return list;
    }

    public static List<List<Point2D>> ToPolygons2D(Paths64 paths)
    {
        var result = new List<List<Point2D>>(paths.Count);
        foreach (var path in paths)
        {
            if (path.Count >= 3)
                result.Add(ToPoints2D(path));
        }
        return result;
    }

    public static double AreaMm2(Path64 path) => Math.Abs(Clipper.Area(path)) / ScaleSq;

    public static double AreaMm2(Paths64 paths) => Math.Abs(Clipper.Area(paths)) / ScaleSq;

    /// <summary>
    /// Выполняет точный офсет контуров на deltaMm (положительный — расширение, отрицательный — эрозия).
    /// </summary>
    public static Paths64 Inflate(
        Paths64 paths,
        double deltaMm,
        JoinType joinType = JoinType.Round,
        EndType endType = EndType.Polygon,
        double arcToleranceMm = GeometryConstants.DefaultChordToleranceMm)
    {
        if (paths.Count == 0)
            return new Paths64();

        if (Math.Abs(deltaMm) < 1e-6)
            return new Paths64(paths);

        var offset = new ClipperOffset(
            miterLimit: 2.5,
            arcTolerance: Math.Max(0.01, arcToleranceMm) * Scale);

        offset.AddPaths(paths, joinType, endType);
        var solution = new Paths64();
        offset.Execute(deltaMm * Scale, solution);
        return solution;
    }

    public static Paths64 InflateSingle(
        Path64 path,
        double deltaMm,
        JoinType joinType = JoinType.Round,
        EndType endType = EndType.Polygon,
        double arcToleranceMm = GeometryConstants.DefaultChordToleranceMm)
    {
        if (path.Count < 3) return new Paths64();
        return Inflate(new Paths64 { path }, deltaMm, joinType, endType, arcToleranceMm);
    }

    /// <summary>
    /// Обновляет (при необходимости) кэш точного фигурного ореола зазора (delta = partGapMm / 2) в локальных координатах детали.
    /// </summary>
    public static void EnsurePartHaloCache(PartDefinition definition, double partGapMm)
    {
        double halfGap = Math.Max(0.0, partGapMm * 0.5);
        if (Math.Abs(definition.CachedHaloOffsetMm - halfGap) < 1e-4 &&
            definition.CachedLocalHaloPolygons.Count > 0)
        {
            return;
        }

        var localOuter = ToPath64(definition.OuterContour.Points);
        if (localOuter.Count < 3)
        {
            definition.CachedLocalHaloPolygons.Clear();
            definition.CachedHaloOffsetMm = halfGap;
            return;
        }

        // Гарантируем CCW ориентацию для корректного положительного офсета наружу
        if (Clipper.Area(localOuter) < 0)
            localOuter.Reverse();

        Paths64 inflated = halfGap > 1e-4
            ? InflateSingle(localOuter, halfGap, JoinType.Round, EndType.Polygon, arcToleranceMm: 0.25)
            : new Paths64 { localOuter };

        // Упрощаем микровершины (допуск 0.05 мм), чтобы рендер и физический упор работали на 60 FPS
        var simplified = new Paths64(inflated.Count);
        foreach (var p in inflated)
        {
            var sp = Clipper.SimplifyPath(p, 0.05 * Scale, isClosedPath: true);
            if (sp.Count >= 3)
                simplified.Add(sp);
        }

        definition.CachedLocalHaloPolygons = ToPolygons2D(simplified.Count > 0 ? simplified : inflated);
        definition.CachedHaloOffsetMm = halfGap;
    }

    public static Paths64 GetWorldHaloPaths64(PartPlacement placement, double partGapMm, Transform2D? overrideTransform = null)
    {
        EnsurePartHaloCache(placement.Definition, partGapMm);
        var transform = overrideTransform ?? placement.Transform;
        var result = new Paths64(placement.Definition.CachedLocalHaloPolygons.Count);

        foreach (var localPoly in placement.Definition.CachedLocalHaloPolygons)
        {
            var path = new Path64(localPoly.Count);
            foreach (var pt in localPoly)
            {
                path.Add(ToPoint64(transform.Apply(pt)));
            }
            if (path.Count >= 3)
                result.Add(path);
        }

        return result;
    }

    public static Paths64 GetWorldOuterPaths64(PartPlacement placement, Transform2D? overrideTransform = null)
    {
        var transform = overrideTransform ?? placement.Transform;
        var outer = ToPath64(placement.Definition.OuterContour, transform);
        if (outer.Count < 3) return new Paths64();
        if (Clipper.Area(outer) < 0) outer.Reverse();
        return new Paths64 { outer };
    }

    /// <summary>
    /// Проверяет, перекрываются ли два набора полигонов с площадью пересечения выше допуска.
    /// Допуск позволяет касаться границами без ложного срабатывания столкновения.
    /// </summary>
    public static bool PolygonsOverlap(Paths64 a, Paths64 b, double areaToleranceMm2 = 0.02)
    {
        if (a.Count == 0 || b.Count == 0) return false;
        var intersection = Clipper.Intersect(a, b, FillRule.NonZero);
        if (intersection.Count == 0) return false;
        return AreaMm2(intersection) > areaToleranceMm2;
    }

    /// <summary>
    /// Проверяет, полностью ли полигоны subject находятся внутри контейнера container.
    /// </summary>
    public static bool IsFullyInside(Paths64 subject, Paths64 container, double areaToleranceMm2 = 0.02)
    {
        if (subject.Count == 0 || container.Count == 0) return false;
        var outside = Clipper.Difference(subject, container, FillRule.NonZero);
        if (outside.Count == 0) return true;
        return AreaMm2(outside) <= areaToleranceMm2;
    }

    /// <summary>
    /// Строит строгую иерархию вложенности контуров (внешние детали + их внутренние выборки)
    /// с помощью PolyTree64 (Clipper2 EvenOdd).
    /// Вложенные детали внутри крупных выборок (глубина 2, 4...) корректно выделяются в отдельные PartDefinition.
    /// </summary>
    public static List<PartDefinition> BuildPartHierarchy(IReadOnlyList<Contour> contours, string baseName)
    {
        var closedPaths = new Paths64();
        var openContours = new List<Contour>();

        foreach (var c in contours)
        {
            if (c.Points.Count < 3 || !c.IsClosed)
            {
                if (c.Points.Count >= 2) openContours.Add(c);
                continue;
            }

            var p64 = ToPath64(c.Points);
            if (p64.Count >= 3 && AreaMm2(p64) > 1e-3)
            {
                closedPaths.Add(p64);
            }
        }

        var parts = new List<PartDefinition>();
        int partIndex = 1;

        if (closedPaths.Count > 0)
        {
            var clipper = new Clipper64();
            clipper.AddSubject(closedPaths);
            var polyTree = new PolyTree64();
            clipper.Execute(ClipType.Union, FillRule.EvenOdd, polyTree);

            TraversePolyTree(polyTree, parts, baseName, ref partIndex);
        }

        // Сохраняем разомкнутые контуры как отдельные объекты (для последующей диагностики на этапе Pre-flight)
        foreach (var open in openContours)
        {
            var part = new PartDefinition
            {
                Name = $"{baseName}_Open_{partIndex++:D2}",
                OuterContour = open.Clone()
            };
            part.NormalizeToLocalCenter();
            parts.Add(part);
        }

        return parts;
    }

    private static void TraversePolyTree(
        PolyPath64 node,
        List<PartDefinition> parts,
        string baseName,
        ref int partIndex)
    {
        foreach (var childObj in node)
        {
            if (childObj is not PolyPath64 child || child.Polygon == null || child.Polygon.Count < 3)
                continue;

            if (!child.IsHole)
            {
                var outerPts = ToPoints2D(child.Polygon);
                var outerContour = new Contour
                {
                    Points = outerPts,
                    IsClosed = true,
                    IsHole = false,
                    NestingDepth = child.Level - 1
                };
                outerContour.EnsureWinding(counterClockwise: true);

                var part = new PartDefinition
                {
                    Name = $"{baseName}_{partIndex++:D2}",
                    OuterContour = outerContour
                };

                // Непосредственные дочерние узлы внешнего контура — это его внутренние выборки (дырочки)
                foreach (var grandChildObj in child)
                {
                    if (grandChildObj is not PolyPath64 holeNode || holeNode.Polygon == null || holeNode.Polygon.Count < 3)
                        continue;

                    if (holeNode.IsHole)
                    {
                        var holeContour = new Contour
                        {
                            Points = ToPoints2D(holeNode.Polygon),
                            IsClosed = true,
                            IsHole = true,
                            NestingDepth = holeNode.Level - 1
                        };
                        holeContour.EnsureWinding(counterClockwise: false);
                        part.Holes.Add(holeContour);

                        // Если внутри дырочки лежит ещё одна самостоятельная деталь (островок), рекурсивно извлекаем её
                        TraversePolyTree(holeNode, parts, baseName, ref partIndex);
                    }
                }

                part.NormalizeToLocalCenter();
                parts.Add(part);
            }
            else
            {
                TraversePolyTree(child, parts, baseName, ref partIndex);
            }
        }
    }
}
