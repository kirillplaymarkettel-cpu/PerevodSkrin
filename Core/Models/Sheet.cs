using System;
using System.Collections.Generic;
using System.Linq;

namespace NestFlowCnc.Core.Models;

public enum KeepOutShapeType
{
    Circle,
    Rectangle
}

/// <summary>
/// Зона прижима / самореза на листе, запрещённая для раскладки и упора.
/// </summary>
public sealed class KeepOutZone
{
    public Guid Id { get; init; } = Guid.NewGuid();
    public string Label { get; set; } = "Саморез";
    public KeepOutShapeType Shape { get; set; } = KeepOutShapeType.Circle;
    public double CenterX { get; set; }
    public double CenterY { get; set; }

    /// <summary>Для круга — диаметр, для прямоугольника — ширина (мм).</summary>
    public double WidthMm { get; set; } = 30.0;

    /// <summary>Для круга — диаметр, для прямоугольника — высота (мм).</summary>
    public double HeightMm { get; set; } = 30.0;

    public Rect2D GetBounds() => new(
        CenterX - WidthMm * 0.5,
        CenterY - HeightMm * 0.5,
        CenterX + WidthMm * 0.5,
        CenterY + HeightMm * 0.5);

    public List<Point2D> ToPolygon(int circleSegments = 24)
    {
        var pts = new List<Point2D>();
        if (Shape == KeepOutShapeType.Rectangle)
        {
            double hw = WidthMm * 0.5;
            double hh = HeightMm * 0.5;
            pts.Add(new Point2D(CenterX - hw, CenterY - hh));
            pts.Add(new Point2D(CenterX + hw, CenterY - hh));
            pts.Add(new Point2D(CenterX + hw, CenterY + hh));
            pts.Add(new Point2D(CenterX - hw, CenterY + hh));
        }
        else
        {
            double r = WidthMm * 0.5;
            for (int i = 0; i < circleSegments; i++)
            {
                double ang = (2.0 * Math.PI * i) / circleSegments;
                pts.Add(new Point2D(CenterX + r * Math.Cos(ang), CenterY + r * Math.Sin(ang)));
            }
        }
        return pts;
    }
}

public sealed class SheetModel
{
    public int Index { get; set; }
    public string Name => $"Лист {Index + 1}";

    public double WidthMm { get; set; } = 1525.0;
    public double HeightMm { get; set; } = 1525.0;

    /// <summary>Независимые отступы обрезки по 4 сторонам листа (мм).</summary>
    public double MarginLeftMm { get; set; } = 15.0;
    public double MarginRightMm { get; set; } = 15.0;
    public double MarginTopMm { get; set; } = 15.0;
    public double MarginBottomMm { get; set; } = 15.0;

    /// <summary>Опциональный произвольный контур делового обрезка (в координатах листа).</summary>
    public Contour? RemnantBoundary { get; set; }

    public List<KeepOutZone> KeepOutZones { get; set; } = new();
    public List<PartPlacement> Placements { get; set; } = new();

    public Rect2D OuterBounds => new(0, 0, WidthMm, HeightMm);

    public Rect2D UsableBounds
    {
        get
        {
            double minX = Math.Clamp(MarginLeftMm, 0, WidthMm);
            double maxX = Math.Clamp(WidthMm - MarginRightMm, minX, WidthMm);
            double minY = Math.Clamp(MarginBottomMm, 0, HeightMm);
            double maxY = Math.Clamp(HeightMm - MarginTopMm, minY, HeightMm);
            return new Rect2D(minX, minY, maxX, maxY);
        }
    }

    public List<Point2D> GetUsableBoundaryPolygon()
    {
        if (RemnantBoundary is { Points.Count: >= 3 })
            return RemnantBoundary.Points;

        var u = UsableBounds;
        return new List<Point2D>
        {
            new(u.MinX, u.MinY),
            new(u.MaxX, u.MinY),
            new(u.MaxX, u.MaxY),
            new(u.MinX, u.MaxY)
        };
    }

    public double UsableAreaMm2 =>
        RemnantBoundary is { Points.Count: >= 3 }
            ? RemnantBoundary.Area
            : UsableBounds.Area;

    public double UsedPartsAreaMm2 => Placements.Sum(p => p.Definition.NetAreaMm2);

    public double FillEfficiencyPercent =>
        UsableAreaMm2 > 1e-6 ? Math.Min(100.0, (UsedPartsAreaMm2 / UsableAreaMm2) * 100.0) : 0.0;
}
