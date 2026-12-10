using System;
using System.Collections.Generic;
using System.Linq;
using Clipper2Lib;
using NestFlowCnc.Core.Geometry;
using NestFlowCnc.Core.Models;

namespace NestFlowCnc.Core.Collision;

public sealed record DragMoveResult(
    double ResolvedX,
    double ResolvedY,
    bool HitBarrier,
    bool HasOverlap);

/// <summary>
/// Движок физического упора и скольжения (Collision Stop & Slide) на целочисленном ядре Clipper2.
/// Гарантирует защиту от туннелирования при резком движении мыши (swept binary search)
/// и плавное скольжение вдоль соседних деталей, зон прижима и краёв листа ровно на расстоянии заданного зазора.
/// </summary>
public sealed class CollisionSolver
{
    private const double BinarySearchToleranceMm = 0.05;
    private const int BinarySearchIterations = 12;

    /// <summary>
    /// Рассчитывает допустимую позицию детали при перетаскивании к целевой точке (targetX, targetY).
    /// </summary>
    public DragMoveResult ResolveDragMove(
        PartPlacement active,
        double targetX,
        double targetY,
        SheetModel sheet,
        double partGapMm,
        bool ignoreCollisions)
    {
        var context = BuildObstacleContext(active, sheet, partGapMm);

        if (ignoreCollisions)
        {
            bool overlaps = CheckCollisionAt(active, targetX, targetY, active.AngleDeg, partGapMm, context);
            return new DragMoveResult(targetX, targetY, HitBarrier: false, HasOverlap: overlaps);
        }

        double curX = active.OffsetX;
        double curY = active.OffsetY;

        // Если стартовая позиция уже была в коллизии (например, после переноса с Alt), позволяем свободно вывести деталь
        bool startedInCollision = CheckCollisionAt(active, curX, curY, active.AngleDeg, partGapMm, context);
        if (startedInCollision)
        {
            bool targetCollides = CheckCollisionAt(active, targetX, targetY, active.AngleDeg, partGapMm, context);
            return new DragMoveResult(targetX, targetY, HitBarrier: false, HasOverlap: targetCollides);
        }

        // Фаза 1: Swept-движение (защита от туннелирования) к целевой точке
        var (stopX, stopY, hitPrimary) = SweepAndStop(active, curX, curY, targetX, targetY, partGapMm, context);

        if (!hitPrimary)
        {
            return new DragMoveResult(stopX, stopY, HitBarrier: false, HasOverlap: false);
        }

        // Фаза 2: Скольжение вдоль границы касания (до 2 проходов для плавного огибания углов)
        double remX = targetX - stopX;
        double remY = targetY - stopY;

        for (int pass = 0; pass < 2; pass++)
        {
            double remLen = Math.Sqrt(remX * remX + remY * remY);
            if (remLen < 0.08) break;

            if (!TrySlideStep(active, stopX, stopY, remX, remY, partGapMm, context, out double nextX, out double nextY))
                break;

            double movedDx = nextX - stopX;
            double movedDy = nextY - stopY;
            if (movedDx * movedDx + movedDy * movedDy < 0.0025)
                break;

            stopX = nextX;
            stopY = nextY;
            remX = targetX - stopX;
            remY = targetY - stopY;
        }

        return new DragMoveResult(stopX, stopY, HitBarrier: true, HasOverlap: false);
    }

    /// <summary>
    /// Выполняет поворот выбранной детали с учётом замка текстуры (Free / Grain180 / Locked0) и физического упора.
    /// </summary>
    public bool TryRotatePart(
        PartPlacement active,
        double requestedDeltaDeg,
        SheetModel sheet,
        double partGapMm,
        bool ignoreCollisions,
        out string feedbackMessage,
        bool usePartStep = true)
    {
        var def = active.Definition;

        if (def.RotationMode == RotationMode.Locked0)
        {
            feedbackMessage = $"Деталь «{def.Name}» заблокирована замком текстуры (Locked 0°).";
            return false;
        }

        double newAngle;
        if (def.RotationMode == RotationMode.Grain180)
        {
            newAngle = Math.Abs(NormalizeAngle(active.AngleDeg)) < 90.0 ? 180.0 : 0.0;
        }
        else if (usePartStep)
        {
            double step = def.RotationStepDeg > 0 ? def.RotationStepDeg : 15.0;
            double signedStep = requestedDeltaDeg >= 0 ? step : -step;
            newAngle = NormalizeAngle(active.AngleDeg + signedStep);
        }
        else
        {
            newAngle = NormalizeAngle(active.AngleDeg + requestedDeltaDeg);
        }

        var context = BuildObstacleContext(active, sheet, partGapMm);
        bool collides = CheckCollisionAt(active, active.OffsetX, active.OffsetY, newAngle, partGapMm, context);

        if (collides && !ignoreCollisions)
        {
            feedbackMessage = $"Поворот на {newAngle:0.#}° заблокирован физическим упором (зажмите Alt для обхода).";
            return false;
        }

        active.AngleDeg = newAngle;
        active.HasCollision = collides;
        UpdateAllCollisionFlags(sheet, partGapMm);
        feedbackMessage = $"Деталь «{def.Name}» повёрнута: {newAngle:0.#}°" + (collides ? " (пересечение!)" : string.Empty);
        return true;
    }

    /// <summary>
    /// Пересчитывает флаг HasCollision для всех деталей на листе (для точной красной подсветки).
    /// </summary>
    public void UpdateAllCollisionFlags(SheetModel sheet, double partGapMm)
    {
        foreach (var p in sheet.Placements)
            ClipperBridge.EnsurePartHaloCache(p.Definition, partGapMm);

        var usablePoly = ClipperBridge.ToPath64(sheet.GetUsableBoundaryPolygon());
        if (usablePoly.Count >= 3 && Clipper.Area(usablePoly) < 0)
            usablePoly.Reverse();
        var usableContainer = usablePoly.Count >= 3 ? new Paths64 { usablePoly } : new Paths64();

        var keepOutPaths = BuildKeepOutPaths(sheet);

        int n = sheet.Placements.Count;
        var halos = new Paths64[n];
        var bounds = new Rect2D[n];
        var outers = new Paths64[n];

        for (int i = 0; i < n; i++)
        {
            halos[i] = ClipperBridge.GetWorldHaloPaths64(sheet.Placements[i], partGapMm);
            outers[i] = ClipperBridge.GetWorldOuterPaths64(sheet.Placements[i]);
            bounds[i] = sheet.Placements[i].GetWorldBounds().Inflate(partGapMm * 0.5 + 0.5);
            sheet.Placements[i].HasCollision = false;
        }

        // Проверка выхода за поля листа и попадания на саморезы
        for (int i = 0; i < n; i++)
        {
            if (usableContainer.Count > 0 && !ClipperBridge.IsFullyInside(outers[i], usableContainer))
            {
                sheet.Placements[i].HasCollision = true;
                continue;
            }

            if (keepOutPaths.Count > 0 && ClipperBridge.PolygonsOverlap(halos[i], keepOutPaths))
            {
                sheet.Placements[i].HasCollision = true;
            }
        }

        // Попарная проверка пересечения ореолов безопасности деталей
        for (int i = 0; i < n; i++)
        {
            for (int j = i + 1; j < n; j++)
            {
                if (!bounds[i].Intersects(bounds[j]))
                    continue;

                if (ClipperBridge.PolygonsOverlap(halos[i], halos[j]))
                {
                    sheet.Placements[i].HasCollision = true;
                    sheet.Placements[j].HasCollision = true;
                }
            }
        }
    }

    private (double X, double Y, bool HitBarrier) SweepAndStop(
        PartPlacement active,
        double startX,
        double startY,
        double targetX,
        double targetY,
        double partGapMm,
        ObstacleContext context)
    {
        double dx = targetX - startX;
        double dy = targetY - startY;
        double dist = Math.Sqrt(dx * dx + dy * dy);
        if (dist < 1e-4)
            return (startX, startY, false);

        // Анти-туннелирование: разбиваем быстрый рывок мыши на шаги не крупнее габарита детали
        var localBounds = active.Definition.LocalBounds;
        double maxSafeStep = Math.Clamp(Math.Min(localBounds.Width, localBounds.Height) * 0.35, 8.0, 25.0);
        int subSteps = Math.Max(1, (int)Math.Ceiling(dist / maxSafeStep));

        double lastSafeX = startX;
        double lastSafeY = startY;
        double firstHitX = targetX;
        double firstHitY = targetY;
        bool collided = false;

        for (int s = 1; s <= subSteps; s++)
        {
            double t = s / (double)subSteps;
            double testX = startX + dx * t;
            double testY = startY + dy * t;

            if (CheckCollisionAt(active, testX, testY, active.AngleDeg, partGapMm, context))
            {
                firstHitX = testX;
                firstHitY = testY;
                collided = true;
                break;
            }

            lastSafeX = testX;
            lastSafeY = testY;
        }

        if (!collided)
            return (targetX, targetY, false);

        // Бинарный поиск точной границы касания (точность < 0.05 мм)
        double loX = lastSafeX, loY = lastSafeY;
        double hiX = firstHitX, hiY = firstHitY;

        for (int iter = 0; iter < BinarySearchIterations; iter++)
        {
            double midX = (loX + hiX) * 0.5;
            double midY = (loY + hiY) * 0.5;

            if (CheckCollisionAt(active, midX, midY, active.AngleDeg, partGapMm, context))
            {
                hiX = midX;
                hiY = midY;
            }
            else
            {
                loX = midX;
                loY = midY;
            }

            double gapSq = (hiX - loX) * (hiX - loX) + (hiY - loY) * (hiY - loY);
            if (gapSq <= BinarySearchToleranceMm * BinarySearchToleranceMm)
                break;
        }

        return (loX, loY, true);
    }

    private bool TrySlideStep(
        PartPlacement active,
        double curX,
        double curY,
        double remX,
        double remY,
        double partGapMm,
        ObstacleContext context,
        out double bestX,
        out double bestY)
    {
        bestX = curX;
        bestY = curY;

        double remLen = Math.Sqrt(remX * remX + remY * remY);
        double dirX = remX / remLen;
        double dirY = remY / remLen;

        // Набор кандидатных направлений скольжения (оси X/Y + веер касательных углов от ±15° до ±82°)
        var candidateDirs = new List<(double Ux, double Uy)>(16);

        if (Math.Abs(remX) > 0.05) candidateDirs.Add((Math.Sign(remX), 0));
        if (Math.Abs(remY) > 0.05) candidateDirs.Add((0, Math.Sign(remY)));

        double[] slideAnglesDeg = { 15, -15, 30, -30, 45, -45, 60, -60, 75, -75, 84, -84 };
        foreach (double deg in slideAnglesDeg)
        {
            double rad = deg * (Math.PI / 180.0);
            double cos = Math.Cos(rad);
            double sin = Math.Sin(rad);
            candidateDirs.Add((dirX * cos - dirY * sin, dirX * sin + dirY * cos));
        }

        double bestProgressScore = 0.0;
        bool found = false;

        foreach (var (ux, uy) in candidateDirs)
        {
            double proj = remX * ux + remY * uy;
            if (proj <= 0.1) continue;

            // Быстрая проверка, что направление не заблокировано в самом начале
            double probeStep = Math.Min(0.4, proj);
            if (CheckCollisionAt(active, curX + ux * probeStep, curY + uy * probeStep, active.AngleDeg, partGapMm, context))
                continue;

            var (sx, sy, _) = SweepAndStop(active, curX, curY, curX + ux * proj, curY + uy * proj, partGapMm, context);
            double progress = (sx - curX) * dirX + (sy - curY) * dirY;

            if (progress > bestProgressScore)
            {
                bestProgressScore = progress;
                bestX = sx;
                bestY = sy;
                found = true;
            }
        }

        return found;
    }

    private sealed class ObstacleContext
    {
        public Paths64 UsableSheetContainer { get; init; } = new();
        public Rect2D UsableSheetBounds { get; init; }
        public bool HasCustomRemnant { get; init; }
        public List<(Rect2D Bounds, Paths64 HaloPaths)> Neighbors { get; } = new();
        public List<(Rect2D Bounds, Paths64 Paths)> KeepOuts { get; } = new();
    }

    private static ObstacleContext BuildObstacleContext(PartPlacement active, SheetModel sheet, double partGapMm)
    {
        ClipperBridge.EnsurePartHaloCache(active.Definition, partGapMm);

        var usablePoly = ClipperBridge.ToPath64(sheet.GetUsableBoundaryPolygon());
        if (usablePoly.Count >= 3 && Clipper.Area(usablePoly) < 0)
            usablePoly.Reverse();

        var ctx = new ObstacleContext
        {
            UsableSheetContainer = usablePoly.Count >= 3 ? new Paths64 { usablePoly } : new Paths64(),
            UsableSheetBounds = sheet.UsableBounds,
            HasCustomRemnant = sheet.RemnantBoundary is { Points.Count: >= 3 }
        };

        double inflateMargin = partGapMm * 0.5 + 0.5;
        foreach (var other in sheet.Placements)
        {
            if (other.Id == active.Id) continue;
            ClipperBridge.EnsurePartHaloCache(other.Definition, partGapMm);
            ctx.Neighbors.Add((
                other.GetWorldBounds().Inflate(inflateMargin),
                ClipperBridge.GetWorldHaloPaths64(other, partGapMm)));
        }

        foreach (var zone in sheet.KeepOutZones)
        {
            var path = ClipperBridge.ToPath64(zone.ToPolygon());
            if (path.Count < 3) continue;
            if (Clipper.Area(path) < 0) path.Reverse();
            ctx.KeepOuts.Add((zone.GetBounds().Inflate(0.5), new Paths64 { path }));
        }

        return ctx;
    }

    private static Paths64 BuildKeepOutPaths(SheetModel sheet)
    {
        var all = new Paths64();
        foreach (var zone in sheet.KeepOutZones)
        {
            var path = ClipperBridge.ToPath64(zone.ToPolygon());
            if (path.Count < 3) continue;
            if (Clipper.Area(path) < 0) path.Reverse();
            all.Add(path);
        }
        return all;
    }

    private static bool CheckCollisionAt(
        PartPlacement active,
        double candidateX,
        double candidateY,
        double candidateAngleDeg,
        double partGapMm,
        ObstacleContext ctx)
    {
        var candidateTransform = new Transform2D(candidateX, candidateY, candidateAngleDeg);
        var outerBounds = active.Definition.OuterContour.GetTransformedBounds(candidateTransform);

        // 1. Граница листа / полей обрезки (деталь целиком внутри рабочей области листа)
        if (!ctx.HasCustomRemnant)
        {
            const double edgeTol = 0.02;
            if (outerBounds.MinX < ctx.UsableSheetBounds.MinX - edgeTol ||
                outerBounds.MaxX > ctx.UsableSheetBounds.MaxX + edgeTol ||
                outerBounds.MinY < ctx.UsableSheetBounds.MinY - edgeTol ||
                outerBounds.MaxY > ctx.UsableSheetBounds.MaxY + edgeTol)
            {
                return true;
            }
        }
        else if (ctx.UsableSheetContainer.Count > 0)
        {
            var worldOuter = ClipperBridge.GetWorldOuterPaths64(active, candidateTransform);
            if (!ClipperBridge.IsFullyInside(worldOuter, ctx.UsableSheetContainer))
                return true;
        }

        var haloBounds = outerBounds.Inflate(partGapMm * 0.5 + 0.5);
        Paths64? activeHalo = null;

        // 2. Зоны саморезов / прижимов (Keep-Out Zones)
        foreach (var (kBounds, kPaths) in ctx.KeepOuts)
        {
            if (!haloBounds.Intersects(kBounds)) continue;
            activeHalo ??= ClipperBridge.GetWorldHaloPaths64(active, partGapMm, candidateTransform);
            if (ClipperBridge.PolygonsOverlap(activeHalo, kPaths))
                return true;
        }

        // 3. Соседние детали (жёсткий барьер на точном расстоянии PartGapMm = HaloA + HaloB)
        foreach (var (nBounds, nHalo) in ctx.Neighbors)
        {
            if (!haloBounds.Intersects(nBounds)) continue;
            activeHalo ??= ClipperBridge.GetWorldHaloPaths64(active, partGapMm, candidateTransform);
            if (ClipperBridge.PolygonsOverlap(activeHalo, nHalo))
                return true;
        }

        return false;
    }

    private static double NormalizeAngle(double deg)
    {
        double a = deg % 360.0;
        if (a < 0) a += 360.0;
        if (Math.Abs(a - 360.0) < 1e-6) a = 0.0;
        return a;
    }
}
