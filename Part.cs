using System;
using System.Collections.Generic;
using System.Linq;

namespace NestFlowCnc.Core.Models;

public enum RotationMode
{
    /// <summary>Свободное вращение с выбранным шагом угла.</summary>
    Free,

    /// <summary>Вдоль волокон с переворотом (только 0° и 180°).</summary>
    Grain180,

    /// <summary>Жёсткий замок текстуры (только 0°, вращение запрещено).</summary>
    Locked0
}

public sealed class PartDefinition
{
    public Guid Id { get; init; } = Guid.NewGuid();
    public string Name { get; set; } = "Деталь";
    public Contour OuterContour { get; set; } = new();
    public List<Contour> Holes { get; set; } = new();

    /// <summary>Количество копий для раскладки.</summary>
    public int Quantity { get; set; } = 1;

    /// <summary>Режим вращения / фиксации текстуры дерева.</summary>
    public RotationMode RotationMode { get; set; } = RotationMode.Free;

    /// <summary>Шаг угла при режиме Free (1°, 5°, 15°, 45°, 90°).</summary>
    public double RotationStepDeg { get; set; } = 90.0;

    /// <summary>Основной идентификатор исходной группы/формы в CorelDRAW.</summary>
    public int? CorelStaticId { get; set; }

    /// <summary>
    /// Все StaticID объектов CorelDRAW, объединённых в данную деталь (например, внешний контур + отдельные несгруппированные выборки).
    /// </summary>
    public List<int> SourceCorelStaticIds { get; set; } = new();

    /// <summary>Исходная базовая точка в координатах CorelDRAW до нормализации в локальный центр.</summary>
    public Point2D OriginalOriginMm { get; set; }

    /// <summary>
    /// Кэш точного фигурного ореола безопасности (Clipper2 offset на Зазор / 2) в локальных координатах детали.
    /// </summary>
    public List<List<Point2D>> CachedLocalHaloPolygons { get; set; } = new();
    public double CachedHaloOffsetMm { get; set; } = -1.0;

    public double NetAreaMm2 => Math.Max(0, OuterContour.Area - Holes.Sum(h => h.Area));

    public Rect2D LocalBounds => OuterContour.GetBounds();

    public void InvalidateHaloCache()
    {
        CachedHaloOffsetMm = -1.0;
        CachedLocalHaloPolygons.Clear();
    }

    /// <summary>
    /// Нормализует геометрию детали так, чтобы центр ограничивающего прямоугольника оказался в (0, 0),
    /// сохраняя исходное смещение для обратного сопоставления с CorelDRAW.
    /// </summary>
    public void NormalizeToLocalCenter()
    {
        var bounds = OuterContour.GetBounds();
        if (bounds.IsEmpty) return;

        var center = bounds.Center;
        OriginalOriginMm = new Point2D(OriginalOriginMm.X + center.X, OriginalOriginMm.Y + center.Y);

        ShiftContour(OuterContour, -center.X, -center.Y);
        foreach (var hole in Holes)
        {
            ShiftContour(hole, -center.X, -center.Y);
        }

        InvalidateHaloCache();
    }

    private static void ShiftContour(Contour contour, double dx, double dy)
    {
        for (int i = 0; i < contour.Points.Count; i++)
        {
            contour.Points[i] = contour.Points[i].Offset(dx, dy);
        }
    }
}

public sealed class PartPlacement
{
    public Guid Id { get; init; } = Guid.NewGuid();
    public PartDefinition Definition { get; }
    public int CopyIndex { get; set; }
    public int SheetIndex { get; set; }

    public double OffsetX { get; set; }
    public double OffsetY { get; set; }
    public double AngleDeg { get; set; }

    /// <summary>Порядковый номер детали в маршруте реза (1..N).</summary>
    public int CutOrderIndex { get; set; }

    /// <summary>Флаг пересечения (при игнорировании упора через Alt).</summary>
    public bool HasCollision { get; set; }

    public bool IsSelected { get; set; }

    public Transform2D Transform => new(OffsetX, OffsetY, AngleDeg);

    public PartPlacement(PartDefinition definition, int copyIndex = 0, int sheetIndex = 0)
    {
        Definition = definition;
        CopyIndex = copyIndex;
        SheetIndex = sheetIndex;
    }

    public Rect2D GetWorldBounds() => Definition.OuterContour.GetTransformedBounds(Transform);

    public List<Point2D> GetWorldOuterPoints() => Definition.OuterContour.GetTransformedPoints(Transform);

    public IEnumerable<List<Point2D>> GetWorldHolePoints()
    {
        var t = Transform;
        foreach (var hole in Definition.Holes)
        {
            yield return hole.GetTransformedPoints(t);
        }
    }

    public List<List<Point2D>> GetWorldHaloPolygons()
    {
        var t = Transform;
        var result = new List<List<Point2D>>(Definition.CachedLocalHaloPolygons.Count);
        foreach (var localPoly in Definition.CachedLocalHaloPolygons)
        {
            var worldPoly = new List<Point2D>(localPoly.Count);
            foreach (var pt in localPoly)
                worldPoly.Add(t.Apply(pt));
            result.Add(worldPoly);
        }
        return result;
    }

    public bool HitTest(Point2D worldPoint)
    {
        var bounds = GetWorldBounds();
        if (!bounds.Contains(worldPoint))
            return false;

        var localPoint = Transform.ApplyInverse(worldPoint);
        return Definition.OuterContour.ContainsPoint(localPoint);
    }
}
