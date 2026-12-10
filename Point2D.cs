using System;
using System.Collections.Generic;

namespace NestFlowCnc.Core.Models;

public static class GeometryConstants
{
    /// <summary>
    /// Коэффициент масштабирования миллиметров в целочисленные координаты Clipper2 (0.001 мм).
    /// </summary>
    public const double ClipperScale = 1000.0;

    /// <summary>
    /// Шаг аппроксимации кривых Безье и дуг в полилинии по умолчанию (мм).
    /// </summary>
    public const double DefaultChordToleranceMm = 0.05;

    /// <summary>
    /// Допуск сшивки разрывов и поиска дубликатов (мм).
    /// </summary>
    public const double DefaultStitchToleranceMm = 0.05;
}

public readonly record struct Point2D(double X, double Y)
{
    public static Point2D Zero => new(0, 0);

    public double Length => Math.Sqrt(X * X + Y * Y);
    public double LengthSquared => X * X + Y * Y;

    public double DistanceTo(Point2D other)
    {
        double dx = X - other.X;
        double dy = Y - other.Y;
        return Math.Sqrt(dx * dx + dy * dy);
    }

    public double DistanceSquaredTo(Point2D other)
    {
        double dx = X - other.X;
        double dy = Y - other.Y;
        return dx * dx + dy * dy;
    }

    public Point2D Offset(double dx, double dy) => new(X + dx, Y + dy);

    public Point2D RotateAround(Point2D pivot, double angleDeg)
    {
        if (Math.Abs(angleDeg) < 1e-9)
            return this;

        double rad = angleDeg * (Math.PI / 180.0);
        double cos = Math.Cos(rad);
        double sin = Math.Sin(rad);
        double dx = X - pivot.X;
        double dy = Y - pivot.Y;

        return new Point2D(
            pivot.X + dx * cos - dy * sin,
            pivot.Y + dx * sin + dy * cos);
    }

    public static double Dot(Point2D a, Point2D b) => a.X * b.X + a.Y * b.Y;
    public static double Cross(Point2D a, Point2D b) => a.X * b.Y - a.Y * b.X;

    public static Point2D operator +(Point2D a, Point2D b) => new(a.X + b.X, a.Y + b.Y);
    public static Point2D operator -(Point2D a, Point2D b) => new(a.X - b.X, a.Y - b.Y);
    public static Point2D operator *(Point2D a, double s) => new(a.X * s, a.Y * s);
}

public readonly record struct Rect2D(double MinX, double MinY, double MaxX, double MaxY)
{
    public static Rect2D Empty => new(double.PositiveInfinity, double.PositiveInfinity, double.NegativeInfinity, double.NegativeInfinity);

    public bool IsEmpty => MinX > MaxX || MinY > MaxY;
    public double Width => IsEmpty ? 0 : MaxX - MinX;
    public double Height => IsEmpty ? 0 : MaxY - MinY;
    public double Area => Width * Height;
    public Point2D Center => IsEmpty ? Point2D.Zero : new Point2D((MinX + MaxX) * 0.5, (MinY + MaxY) * 0.5);

    public bool Contains(Point2D pt) =>
        !IsEmpty && pt.X >= MinX && pt.X <= MaxX && pt.Y >= MinY && pt.Y <= MaxY;

    public bool Intersects(Rect2D other) =>
        !IsEmpty && !other.IsEmpty &&
        MinX <= other.MaxX && MaxX >= other.MinX &&
        MinY <= other.MaxY && MaxY >= other.MinY;

    public Rect2D Inflate(double margin) =>
        IsEmpty ? Empty : new Rect2D(MinX - margin, MinY - margin, MaxX + margin, MaxY + margin);

    public static Rect2D FromPoints(IEnumerable<Point2D> points)
    {
        double minX = double.PositiveInfinity;
        double minY = double.PositiveInfinity;
        double maxX = double.NegativeInfinity;
        double maxY = double.NegativeInfinity;
        bool any = false;

        foreach (var p in points)
        {
            any = true;
            if (p.X < minX) minX = p.X;
            if (p.Y < minY) minY = p.Y;
            if (p.X > maxX) maxX = p.X;
            if (p.Y > maxY) maxY = p.Y;
        }

        return any ? new Rect2D(minX, minY, maxX, maxY) : Empty;
    }
}

/// <summary>
/// Жёсткое преобразование на плоскости (Rigid Body 2D): строго только перенос и поворот.
/// Масштабирование и деформация невозможны на уровне контракта.
/// </summary>
public readonly record struct Transform2D(double OffsetX, double OffsetY, double AngleDeg)
{
    public static Transform2D Identity => new(0, 0, 0);

    public Point2D Apply(Point2D localPoint)
    {
        if (Math.Abs(AngleDeg) < 1e-9)
            return new Point2D(localPoint.X + OffsetX, localPoint.Y + OffsetY);

        double rad = AngleDeg * (Math.PI / 180.0);
        double cos = Math.Cos(rad);
        double sin = Math.Sin(rad);

        double rx = localPoint.X * cos - localPoint.Y * sin;
        double ry = localPoint.X * sin + localPoint.Y * cos;
        return new Point2D(rx + OffsetX, ry + OffsetY);
    }

    public Point2D ApplyInverse(Point2D worldPoint)
    {
        double dx = worldPoint.X - OffsetX;
        double dy = worldPoint.Y - OffsetY;

        if (Math.Abs(AngleDeg) < 1e-9)
            return new Point2D(dx, dy);

        double rad = -AngleDeg * (Math.PI / 180.0);
        double cos = Math.Cos(rad);
        double sin = Math.Sin(rad);

        return new Point2D(dx * cos - dy * sin, dx * sin + dy * cos);
    }
}
