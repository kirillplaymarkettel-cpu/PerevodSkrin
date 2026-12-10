using System;
using System.Collections.Generic;

namespace NestFlowCnc.Core.Models;

public sealed class Contour
{
    public Guid Id { get; init; } = Guid.NewGuid();
    public List<Point2D> Points { get; set; } = new();
    public bool IsClosed { get; set; } = true;
    public bool IsHole { get; set; }
    public int NestingDepth { get; set; }
    public string SourceLayer { get; set; } = "0";

    /// <summary>
    /// Внутренний идентификатор исходного объекта CorelDRAW для возврата трансформации без искажения кривых Безье.
    /// </summary>
    public int? CorelStaticId { get; set; }

    public double SignedArea
    {
        get
        {
            if (Points.Count < 3) return 0;
            double sum = 0;
            for (int i = 0; i < Points.Count; i++)
            {
                var p1 = Points[i];
                var p2 = Points[(i + 1) % Points.Count];
                sum += (p1.X * p2.Y) - (p2.X * p1.Y);
            }
            return sum * 0.5;
        }
    }

    public double Area => Math.Abs(SignedArea);

    public double Perimeter
    {
        get
        {
            if (Points.Count < 2) return 0;
            double len = 0;
            int limit = IsClosed ? Points.Count : Points.Count - 1;
            for (int i = 0; i < limit; i++)
            {
                var p1 = Points[i];
                var p2 = Points[(i + 1) % Points.Count];
                len += p1.DistanceTo(p2);
            }
            return len;
        }
    }

    public Rect2D GetBounds() => Rect2D.FromPoints(Points);

    public List<Point2D> GetTransformedPoints(Transform2D transform)
    {
        var result = new List<Point2D>(Points.Count);
        foreach (var pt in Points)
        {
            result.Add(transform.Apply(pt));
        }
        return result;
    }

    public Rect2D GetTransformedBounds(Transform2D transform)
    {
        if (Points.Count == 0) return Rect2D.Empty;
        double minX = double.PositiveInfinity;
        double minY = double.PositiveInfinity;
        double maxX = double.NegativeInfinity;
        double maxY = double.NegativeInfinity;

        foreach (var pt in Points)
        {
            var t = transform.Apply(pt);
            if (t.X < minX) minX = t.X;
            if (t.Y < minY) minY = t.Y;
            if (t.X > maxX) maxX = t.X;
            if (t.Y > maxY) maxY = t.Y;
        }

        return new Rect2D(minX, minY, maxX, maxY);
    }

    /// <summary>
    /// Проверка принадлежности точки полигону методом луча (Ray Casting).
    /// </summary>
    public bool ContainsPoint(Point2D pt)
    {
        if (!IsClosed || Points.Count < 3) return false;

        bool inside = false;
        for (int i = 0, j = Points.Count - 1; i < Points.Count; j = i++)
        {
            var pi = Points[i];
            var pj = Points[j];

            bool intersect = ((pi.Y > pt.Y) != (pj.Y > pt.Y)) &&
                             (pt.X < (pj.X - pi.X) * (pt.Y - pi.Y) / (pj.Y - pi.Y + 1e-12) + pi.X);
            if (intersect)
                inside = !inside;
        }
        return inside;
    }

    public void EnsureWinding(bool counterClockwise)
    {
        if (Points.Count < 3) return;
        bool isCcw = SignedArea > 0;
        if (isCcw != counterClockwise)
        {
            Points.Reverse();
        }
    }

    public Contour Clone()
    {
        return new Contour
        {
            Id = Guid.NewGuid(),
            Points = new List<Point2D>(Points),
            IsClosed = IsClosed,
            IsHole = IsHole,
            NestingDepth = NestingDepth,
            SourceLayer = SourceLayer,
            CorelStaticId = CorelStaticId
        };
    }
}
