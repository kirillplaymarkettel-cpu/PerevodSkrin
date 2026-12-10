using System;
using System.Collections.Generic;
using System.Globalization;
using System.Linq;
using System.Windows;
using System.Windows.Input;
using System.Windows.Media;
using NestFlowCnc.Core.Collision;
using NestFlowCnc.Core.Geometry;
using NestFlowCnc.Core.Models;
using NestFlowCnc.UI.Themes;

namespace NestFlowCnc.UI.Controls;

public sealed class CncCanvasControl : FrameworkElement
{
    private readonly VisualCollection _visuals;
    private readonly DrawingVisual _drawingVisual = new();
    private readonly CollisionSolver _collisionSolver = new();

    private double _zoom = 0.45;
    private double _panX = 70.0;
    private double _panY = 620.0;

    private bool _isPanning;
    private Point _lastMousePos;
    private bool _hasInitialFit;

    // Ручное перетаскивание с физическим упором
    private bool _isDraggingPart;
    private PartPlacement? _draggedPart;
    private Point2D _dragGrabOffsetWorld;
    private bool _lastMoveHitBarrier;
    private Point2D? _highlightedFocusPoint;

    // Рисование ручной направляющей кривой/стрелки
    private bool _isDrawingGuide;
    private readonly List<Point2D> _draftGuideCurve = new();

    public static readonly DependencyProperty SheetProperty =
        DependencyProperty.Register(nameof(Sheet), typeof(SheetModel), typeof(CncCanvasControl),
            new FrameworkPropertyMetadata(null, OnVisualDataChanged));

    public static readonly DependencyProperty VisibilityStateProperty =
        DependencyProperty.Register(nameof(VisibilityState), typeof(LayerVisibilityState), typeof(CncCanvasControl),
            new FrameworkPropertyMetadata(null, OnVisibilityStateChanged));

    public static readonly DependencyProperty PartGapMmProperty =
        DependencyProperty.Register(nameof(PartGapMm), typeof(double), typeof(CncCanvasControl),
            new FrameworkPropertyMetadata(8.0, OnVisualDataChanged));

    public static readonly DependencyProperty EnableCollisionStopProperty =
        DependencyProperty.Register(nameof(EnableCollisionStop), typeof(bool), typeof(CncCanvasControl),
            new FrameworkPropertyMetadata(true));

    public static readonly DependencyProperty PreflightIssuesProperty =
        DependencyProperty.Register(nameof(PreflightIssues), typeof(IReadOnlyList<PreflightIssue>), typeof(CncCanvasControl),
            new FrameworkPropertyMetadata(null, OnVisualDataChanged));

    public static readonly DependencyProperty ToolpathStepsProperty =
        DependencyProperty.Register(nameof(ToolpathSteps), typeof(IReadOnlyList<ToolpathStep>), typeof(CncCanvasControl),
            new FrameworkPropertyMetadata(null, OnVisualDataChanged));

    public static readonly DependencyProperty GuideCurvePointsProperty =
        DependencyProperty.Register(nameof(GuideCurvePoints), typeof(IReadOnlyList<Point2D>), typeof(CncCanvasControl),
            new FrameworkPropertyMetadata(null, OnVisualDataChanged));

    public static readonly DependencyProperty ActiveStepIndexProperty =
        DependencyProperty.Register(nameof(ActiveStepIndex), typeof(int), typeof(CncCanvasControl),
            new FrameworkPropertyMetadata(-1, OnVisualDataChanged));

    public static readonly DependencyProperty TrailWindowSizeProperty =
        DependencyProperty.Register(nameof(TrailWindowSize), typeof(int), typeof(CncCanvasControl),
            new FrameworkPropertyMetadata(7, OnVisualDataChanged));

    public static readonly DependencyProperty TrailModeProperty =
        DependencyProperty.Register(nameof(TrailMode), typeof(TrailWindowMode), typeof(CncCanvasControl),
            new FrameworkPropertyMetadata(TrailWindowMode.Trail, OnVisualDataChanged));

    public static readonly DependencyProperty DimOutsideWindowProperty =
        DependencyProperty.Register(nameof(DimOutsideWindow), typeof(bool), typeof(CncCanvasControl),
            new FrameworkPropertyMetadata(true, OnVisualDataChanged));

    public static readonly DependencyProperty IsPlacingKeepOutProperty =
        DependencyProperty.Register(nameof(IsPlacingKeepOut), typeof(bool), typeof(CncCanvasControl),
            new FrameworkPropertyMetadata(false));

    public static readonly DependencyProperty IsDrawingGuideCurveModeProperty =
        DependencyProperty.Register(nameof(IsDrawingGuideCurveMode), typeof(bool), typeof(CncCanvasControl),
            new FrameworkPropertyMetadata(false));

    public static readonly DependencyProperty IsManualNumberingModeProperty =
        DependencyProperty.Register(nameof(IsManualNumberingMode), typeof(bool), typeof(CncCanvasControl),
            new FrameworkPropertyMetadata(false));

    public static readonly DependencyProperty RenderVersionProperty =
        DependencyProperty.Register(nameof(RenderVersion), typeof(int), typeof(CncCanvasControl),
            new FrameworkPropertyMetadata(0, OnVisualDataChanged));

    public SheetModel? Sheet
    {
        get => (SheetModel?)GetValue(SheetProperty);
        set => SetValue(SheetProperty, value);
    }

    public LayerVisibilityState? VisibilityState
    {
        get => (LayerVisibilityState?)GetValue(VisibilityStateProperty);
        set => SetValue(VisibilityStateProperty, value);
    }

    public double PartGapMm
    {
        get => (double)GetValue(PartGapMmProperty);
        set => SetValue(PartGapMmProperty, value);
    }

    public bool EnableCollisionStop
    {
        get => (bool)GetValue(EnableCollisionStopProperty);
        set => SetValue(EnableCollisionStopProperty, value);
    }

    public IReadOnlyList<PreflightIssue>? PreflightIssues
    {
        get => (IReadOnlyList<PreflightIssue>?)GetValue(PreflightIssuesProperty);
        set => SetValue(PreflightIssuesProperty, value);
    }

    public IReadOnlyList<ToolpathStep>? ToolpathSteps
    {
        get => (IReadOnlyList<ToolpathStep>?)GetValue(ToolpathStepsProperty);
        set => SetValue(ToolpathStepsProperty, value);
    }

    public IReadOnlyList<Point2D>? GuideCurvePoints
    {
        get => (IReadOnlyList<Point2D>?)GetValue(GuideCurvePointsProperty);
        set => SetValue(GuideCurvePointsProperty, value);
    }

    public int ActiveStepIndex
    {
        get => (int)GetValue(ActiveStepIndexProperty);
        set => SetValue(ActiveStepIndexProperty, value);
    }

    public int TrailWindowSize
    {
        get => (int)GetValue(TrailWindowSizeProperty);
        set => SetValue(TrailWindowSizeProperty, value);
    }

    public TrailWindowMode TrailMode
    {
        get => (TrailWindowMode)GetValue(TrailModeProperty);
        set => SetValue(TrailModeProperty, value);
    }

    public bool DimOutsideWindow
    {
        get => (bool)GetValue(DimOutsideWindowProperty);
        set => SetValue(DimOutsideWindowProperty, value);
    }

    public bool IsPlacingKeepOut
    {
        get => (bool)GetValue(IsPlacingKeepOutProperty);
        set => SetValue(IsPlacingKeepOutProperty, value);
    }

    public bool IsDrawingGuideCurveMode
    {
        get => (bool)GetValue(IsDrawingGuideCurveModeProperty);
        set => SetValue(IsDrawingGuideCurveModeProperty, value);
    }

    public bool IsManualNumberingMode
    {
        get => (bool)GetValue(IsManualNumberingModeProperty);
        set => SetValue(IsManualNumberingModeProperty, value);
    }

    public int RenderVersion
    {
        get => (int)GetValue(RenderVersionProperty);
        set => SetValue(RenderVersionProperty, value);
    }

    public event EventHandler<Point2D>? CursorWorldMoved;
    public event EventHandler<PartPlacement?>? PartSelected;
    public event EventHandler<Point2D>? KeepOutZoneClicked;
    public event EventHandler<string>? InteractionStatusChanged;
    public event EventHandler? LayoutModified;
    public event EventHandler<List<Point2D>>? GuideCurveDrawn;
    public event EventHandler<PartPlacement>? ManualNumberPartClicked;
    public event EventHandler<int>? StepJumpRequested;
    public event EventHandler<int>? KeyboardStepDeltaRequested;

    public CncCanvasControl()
    {
        _visuals = new VisualCollection(this) { _drawingVisual };
        ClipToBounds = true;
        Focusable = true;
        Cursor = Cursors.Cross;

        Loaded += (_, _) =>
        {
            if (!_hasInitialFit)
            {
                FitToSheet();
                _hasInitialFit = true;
            }
            Redraw();
        };

        SizeChanged += (_, _) =>
        {
            if (!_hasInitialFit && ActualWidth > 50 && ActualHeight > 50)
            {
                FitToSheet();
                _hasInitialFit = true;
            }
            else
            {
                Redraw();
            }
        };

        ThemeManager.ThemeChanged += (_, _) => Redraw();
    }

    protected override int VisualChildrenCount => _visuals.Count;
    protected override Visual GetVisualChild(int index) => _visuals[index];

    private static void OnVisualDataChanged(DependencyObject d, DependencyPropertyChangedEventArgs e)
    {
        if (d is CncCanvasControl ctrl)
            ctrl.Redraw();
    }

    private static void OnVisibilityStateChanged(DependencyObject d, DependencyPropertyChangedEventArgs e)
    {
        if (d is not CncCanvasControl ctrl) return;

        if (e.OldValue is LayerVisibilityState oldState)
            oldState.PropertyChanged -= ctrl.OnLayerPropertyChanged;

        if (e.NewValue is LayerVisibilityState newState)
            newState.PropertyChanged += ctrl.OnLayerPropertyChanged;

        ctrl.Redraw();
    }

    private void OnLayerPropertyChanged(object? sender, System.ComponentModel.PropertyChangedEventArgs e) => Redraw();

    public Point WorldToScreen(Point2D world) =>
        new(_panX + world.X * _zoom, _panY - world.Y * _zoom);

    public Point2D ScreenToWorld(Point screen) =>
        new((screen.X - _panX) / _zoom, (_panY - screen.Y) / _zoom);

    public void FitToSheet()
    {
        if (Sheet == null || ActualWidth < 20 || ActualHeight < 20)
            return;

        _highlightedFocusPoint = null;
        double pad = 48.0;
        double availW = Math.Max(40, ActualWidth - pad * 2);
        double availH = Math.Max(40, ActualHeight - pad * 2);

        double zx = availW / Math.Max(1.0, Sheet.WidthMm);
        double zy = availH / Math.Max(1.0, Sheet.HeightMm);
        _zoom = Math.Clamp(Math.Min(zx, zy), 0.05, 25.0);

        double sheetPxW = Sheet.WidthMm * _zoom;
        double sheetPxH = Sheet.HeightMm * _zoom;
        _panX = (ActualWidth - sheetPxW) * 0.5;
        _panY = (ActualHeight + sheetPxH) * 0.5;

        Redraw();
    }

    public void ZoomByFactor(double factor)
    {
        var center = new Point(ActualWidth * 0.5, ActualHeight * 0.5);
        var worldBefore = ScreenToWorld(center);
        _zoom = Math.Clamp(_zoom * factor, 0.04, 40.0);
        _panX = center.X - worldBefore.X * _zoom;
        _panY = center.Y + worldBefore.Y * _zoom;
        Redraw();
    }

    public void FocusOnWorldPoint(Point2D worldPt, double viewSpanMm = 140.0)
    {
        if (ActualWidth < 40 || ActualHeight < 40) return;

        double minPx = Math.Min(ActualWidth, ActualHeight);
        _zoom = Math.Clamp(minPx / Math.Max(20.0, viewSpanMm), 0.25, 25.0);
        _panX = ActualWidth * 0.5 - worldPt.X * _zoom;
        _panY = ActualHeight * 0.5 + worldPt.Y * _zoom;
        _highlightedFocusPoint = worldPt;
        Redraw();
    }

    protected override void OnKeyDown(KeyEventArgs e)
    {
        base.OnKeyDown(e);
        if (e.Key == Key.F)
        {
            FitToSheet();
            e.Handled = true;
        }
        else if (e.Key == Key.Left)
        {
            KeyboardStepDeltaRequested?.Invoke(this, -1);
            e.Handled = true;
        }
        else if (e.Key == Key.Right)
        {
            KeyboardStepDeltaRequested?.Invoke(this, 1);
            e.Handled = true;
        }
    }

    protected override void OnMouseWheel(MouseWheelEventArgs e)
    {
        base.OnMouseWheel(e);

        if (Keyboard.Modifiers.HasFlag(ModifierKeys.Control) && Sheet != null)
        {
            var selected = Sheet.Placements.FirstOrDefault(p => p.IsSelected);
            if (selected != null)
            {
                bool ignoreCollisions = !EnableCollisionStop || Keyboard.Modifiers.HasFlag(ModifierKeys.Alt);
                double dir = e.Delta > 0 ? 1.0 : -1.0;

                if (_collisionSolver.TryRotatePart(selected, dir, Sheet, PartGapMm, ignoreCollisions, out string msg))
                {
                    LayoutModified?.Invoke(this, EventArgs.Empty);
                    Redraw();
                }

                InteractionStatusChanged?.Invoke(this, msg);
                e.Handled = true;
                return;
            }
        }

        var mousePos = e.GetPosition(this);
        var worldBefore = ScreenToWorld(mousePos);

        double factor = e.Delta > 0 ? 1.15 : (1.0 / 1.15);
        _zoom = Math.Clamp(_zoom * factor, 0.04, 40.0);

        _panX = mousePos.X - worldBefore.X * _zoom;
        _panY = mousePos.Y + worldBefore.Y * _zoom;

        Redraw();
        e.Handled = true;
    }

    protected override void OnMouseDown(MouseButtonEventArgs e)
    {
        base.OnMouseDown(e);
        Focus();

        if (e.ChangedButton == MouseButton.Middle ||
            (e.ChangedButton == MouseButton.Left && Keyboard.IsKeyDown(Key.Space)))
        {
            if (e.ClickCount == 2 && e.ChangedButton == MouseButton.Middle)
            {
                FitToSheet();
                e.Handled = true;
                return;
            }

            _isPanning = true;
            _lastMousePos = e.GetPosition(this);
            CaptureMouse();
            Cursor = Cursors.SizeAll;
            e.Handled = true;
            return;
        }

        if (e.ChangedButton == MouseButton.Left && Sheet != null)
        {
            _highlightedFocusPoint = null;
            var worldPt = ScreenToWorld(e.GetPosition(this));

            // 1. Shift + ЛКМ: мгновенный прыжок таймлайна к кликнутому контуру
            if (Keyboard.Modifiers.HasFlag(ModifierKeys.Shift) && ToolpathSteps is { Count: > 0 })
            {
                int stepIdx = FindClosestToolpathStep(worldPt);
                if (stepIdx >= 0)
                {
                    StepJumpRequested?.Invoke(this, stepIdx);
                    e.Handled = true;
                    return;
                }
            }

            // 2. Режим рисования ручной направляющей кривой/стрелки
            if (IsDrawingGuideCurveMode)
            {
                _isDrawingGuide = true;
                _draftGuideCurve.Clear();
                _draftGuideCurve.Add(worldPt);
                CaptureMouse();
                Cursor = Cursors.Pen;
                Redraw();
                e.Handled = true;
                return;
            }

            // 3. Режим расстановки зон саморезов
            if (IsPlacingKeepOut)
            {
                KeepOutZoneClicked?.Invoke(this, worldPt);
                e.Handled = true;
                return;
            }

            PartPlacement? hit = null;
            for (int i = Sheet.Placements.Count - 1; i >= 0; i--)
            {
                if (Sheet.Placements[i].HitTest(worldPt))
                {
                    hit = Sheet.Placements[i];
                    break;
                }
            }

            // 4. Режим ручной клик-нумерации (1 -> 2 -> 3...)
            if (IsManualNumberingMode)
            {
                if (hit != null)
                {
                    ManualNumberPartClicked?.Invoke(this, hit);
                    Redraw();
                }
                e.Handled = true;
                return;
            }

            foreach (var p in Sheet.Placements)
                p.IsSelected = (p == hit);

            PartSelected?.Invoke(this, hit);

            if (hit != null)
            {
                _isDraggingPart = true;
                _draggedPart = hit;
                _dragGrabOffsetWorld = new Point2D(hit.OffsetX - worldPt.X, hit.OffsetY - worldPt.Y);
                _lastMoveHitBarrier = false;
                CaptureMouse();
                Cursor = Cursors.Hand;
            }

            Redraw();
            e.Handled = true;
        }
    }

    protected override void OnMouseMove(MouseEventArgs e)
    {
        base.OnMouseMove(e);
        var pos = e.GetPosition(this);

        if (_isPanning)
        {
            var delta = pos - _lastMousePos;
            _panX += delta.X;
            _panY += delta.Y;
            _lastMousePos = pos;
            Redraw();
            return;
        }

        var worldPt = ScreenToWorld(pos);
        CursorWorldMoved?.Invoke(this, worldPt);

        if (_isDrawingGuide)
        {
            if (_draftGuideCurve.Count == 0 || _draftGuideCurve[^1].DistanceTo(worldPt) >= Math.Max(4.0, 6.0 / _zoom))
            {
                _draftGuideCurve.Add(worldPt);
                Redraw();
            }
            return;
        }

        if (_isDraggingPart && _draggedPart != null && Sheet != null)
        {
            double targetX = worldPt.X + _dragGrabOffsetWorld.X;
            double targetY = worldPt.Y + _dragGrabOffsetWorld.Y;
            bool altBypass = Keyboard.Modifiers.HasFlag(ModifierKeys.Alt);
            bool ignoreCollisions = !EnableCollisionStop || altBypass;

            var move = _collisionSolver.ResolveDragMove(_draggedPart, targetX, targetY, Sheet, PartGapMm, ignoreCollisions);
            _draggedPart.OffsetX = move.ResolvedX;
            _draggedPart.OffsetY = move.ResolvedY;
            _draggedPart.HasCollision = move.HasOverlap;
            _lastMoveHitBarrier = move.HitBarrier;

            if (altBypass)
            {
                InteractionStatusChanged?.Invoke(this, move.HasOverlap
                    ? "Alt: обход упора активен — ВНИМАНИЕ: пересечение с препятствием!"
                    : "Alt: обход упора активен (свободный перенос).");
            }
            else if (move.HitBarrier)
            {
                InteractionStatusChanged?.Invoke(this, $"Физический упор: зазор {PartGapMm:0.1} мм (скольжение вдоль границы).");
            }

            Redraw();
        }
    }

    protected override void OnMouseUp(MouseButtonEventArgs e)
    {
        base.OnMouseUp(e);

        if (_isPanning)
        {
            _isPanning = false;
            ReleaseMouseCapture();
            Cursor = Cursors.Cross;
            e.Handled = true;
            return;
        }

        if (_isDrawingGuide)
        {
            _isDrawingGuide = false;
            ReleaseMouseCapture();
            Cursor = Cursors.Cross;

            if (_draftGuideCurve.Count >= 2)
            {
                GuideCurveDrawn?.Invoke(this, new List<Point2D>(_draftGuideCurve));
            }
            _draftGuideCurve.Clear();
            Redraw();
            e.Handled = true;
            return;
        }

        if (_isDraggingPart)
        {
            _isDraggingPart = false;
            _draggedPart = null;
            _lastMoveHitBarrier = false;
            ReleaseMouseCapture();
            Cursor = Cursors.Cross;

            if (Sheet != null)
            {
                _collisionSolver.UpdateAllCollisionFlags(Sheet, PartGapMm);
                LayoutModified?.Invoke(this, EventArgs.Empty);
                Redraw();
            }

            e.Handled = true;
        }
    }

    private int FindClosestToolpathStep(Point2D worldPt)
    {
        if (ToolpathSteps == null || ToolpathSteps.Count == 0) return -1;

        int bestIdx = -1;
        double bestDistSq = double.PositiveInfinity;

        for (int i = 0; i < ToolpathSteps.Count; i++)
        {
            var pts = ToolpathSteps[i].WorldPoints;
            for (int v = 0; v < pts.Count; v++)
            {
                double dSq = worldPt.DistanceSquaredTo(pts[v]);
                if (dSq < bestDistSq)
                {
                    bestDistSq = dSq;
                    bestIdx = i;
                }
            }
        }

        return bestIdx;
    }

    public void Redraw()
    {
        using var dc = _drawingVisual.RenderOpen();
        double w = ActualWidth;
        double h = ActualHeight;
        if (w <= 0 || h <= 0) return;

        double dpi = VisualTreeHelper.GetDpi(this).PixelsPerDip;
        var vis = VisibilityState ?? new LayerVisibilityState();

        var bgBrush = new SolidColorBrush(GetThemeColor("CanvasBgColor", Color.FromRgb(14, 18, 26)));
        dc.DrawRectangle(bgBrush, null, new Rect(0, 0, w, h));

        DrawGrid(dc, w, h, dpi);

        if (Sheet == null) return;

        DrawSheetBase(dc, Sheet);

        if (vis.ShowMarginsAndKeepOut)
            DrawMarginsAndKeepOut(dc, Sheet, dpi);

        DrawParts(dc, Sheet, vis, dpi);

        if (vis.ShowRapidMoves || vis.ShowCutNumbers)
            DrawToolpathOverlay(dc, vis, dpi);

        // Отрисовка направляющей стрелки маршрута
        var activeGuide = _isDrawingGuide && _draftGuideCurve.Count >= 2
            ? (IReadOnlyList<Point2D>)_draftGuideCurve
            : GuideCurvePoints;
        if (activeGuide is { Count: >= 2 })
            DrawGuideCurve(dc, activeGuide);

        if (vis.ShowPreflightErrors && PreflightIssues is { Count: > 0 })
            DrawPreflightIssues(dc, PreflightIssues);

        if (_highlightedFocusPoint.HasValue)
        {
            var focusScreen = WorldToScreen(_highlightedFocusPoint.Value);
            var ringPen = new Pen(new SolidColorBrush(Color.FromRgb(251, 191, 36)), 2.2);
            ringPen.Freeze();
            dc.DrawEllipse(null, ringPen, focusScreen, 18, 18);
            dc.DrawEllipse(null, ringPen, focusScreen, 8, 8);
        }

        DrawOriginAxes(dc, dpi);
    }

    private Color GetThemeColor(string key, Color fallback)
    {
        if (Application.Current?.TryFindResource(key) is Color c)
            return c;
        return fallback;
    }

    private void DrawGrid(DrawingContext dc, double width, double height, double dpi)
    {
        double targetPx = 45.0;
        double rawStepMm = targetPx / _zoom;
        double[] niceSteps = { 1, 2, 5, 10, 25, 50, 100, 250, 500, 1000 };
        double minorStep = niceSteps.FirstOrDefault(s => s >= rawStepMm);
        if (minorStep <= 0) minorStep = 1000;
        double majorStep = minorStep * 5.0;

        var topLeftWorld = ScreenToWorld(new Point(0, 0));
        var bottomRightWorld = ScreenToWorld(new Point(width, height));

        double minX = Math.Floor(topLeftWorld.X / minorStep) * minorStep;
        double maxX = Math.Ceiling(bottomRightWorld.X / minorStep) * minorStep;
        double minY = Math.Floor(bottomRightWorld.Y / minorStep) * minorStep;
        double maxY = Math.Ceiling(topLeftWorld.Y / minorStep) * minorStep;

        var minorPen = new Pen(new SolidColorBrush(GetThemeColor("CanvasGridMinorColor", Color.FromRgb(26, 34, 48))), 1.0);
        var majorPen = new Pen(new SolidColorBrush(GetThemeColor("CanvasGridMajorColor", Color.FromRgb(40, 51, 71))), 1.0);
        minorPen.Freeze();
        majorPen.Freeze();

        for (double x = minX; x <= maxX; x += minorStep)
        {
            double sx = _panX + x * _zoom;
            bool isMajor = Math.Abs(x % majorStep) < 1e-4;
            dc.DrawLine(isMajor ? majorPen : minorPen, new Point(sx, 0), new Point(sx, height));
        }

        for (double y = minY; y <= maxY; y += minorStep)
        {
            double sy = _panY - y * _zoom;
            bool isMajor = Math.Abs(y % majorStep) < 1e-4;
            dc.DrawLine(isMajor ? majorPen : minorPen, new Point(0, sy), new Point(width, sy));
        }

        var rulerBg = new SolidColorBrush(ThemeManager.IsDarkTheme ? Color.FromArgb(200, 18, 22, 31) : Color.FromArgb(220, 241, 245, 249));
        var textBrush = new SolidColorBrush(GetThemeColor("TextSecondaryColor", Color.FromRgb(148, 163, 184)));
        var typeface = new Typeface("Segoe UI");

        dc.DrawRectangle(rulerBg, null, new Rect(0, 0, width, 20));
        dc.DrawRectangle(rulerBg, null, new Rect(0, 20, 38, height - 20));

        for (double x = Math.Floor(topLeftWorld.X / majorStep) * majorStep; x <= maxX; x += majorStep)
        {
            double sx = _panX + x * _zoom;
            if (sx < 40 || sx > width - 25) continue;
            var ft = new FormattedText($"{x:0}", CultureInfo.InvariantCulture, FlowDirection.LeftToRight, typeface, 10, textBrush, dpi);
            dc.DrawText(ft, new Point(sx + 3, 3));
        }

        for (double y = Math.Floor(bottomRightWorld.Y / majorStep) * majorStep; y <= maxY; y += majorStep)
        {
            double sy = _panY - y * _zoom;
            if (sy < 24 || sy > height - 15) continue;
            var ft = new FormattedText($"{y:0}", CultureInfo.InvariantCulture, FlowDirection.LeftToRight, typeface, 10, textBrush, dpi);
            dc.DrawText(ft, new Point(3, sy - 7));
        }
    }

    private void DrawSheetBase(DrawingContext dc, SheetModel sheet)
    {
        var fill = new SolidColorBrush(GetThemeColor("CanvasSheetFillColor", Color.FromRgb(22, 29, 42)));
        var stroke = new Pen(new SolidColorBrush(GetThemeColor("CanvasSheetStrokeColor", Color.FromRgb(100, 116, 139))), 1.5);
        stroke.Freeze();

        if (sheet.RemnantBoundary is { Points.Count: >= 3 })
        {
            var geom = BuildPolylineGeometry(sheet.RemnantBoundary.Points, true);
            dc.DrawGeometry(fill, stroke, geom);
        }
        else
        {
            var pBL = WorldToScreen(new Point2D(0, 0));
            var pTR = WorldToScreen(new Point2D(sheet.WidthMm, sheet.HeightMm));
            var rect = new Rect(new Point(pBL.X, pTR.Y), new Point(pTR.X, pBL.Y));
            dc.DrawRectangle(fill, stroke, rect);
        }
    }

    private void DrawMarginsAndKeepOut(DrawingContext dc, SheetModel sheet, double dpi)
    {
        var pBL = WorldToScreen(new Point2D(0, 0));
        var pTR = WorldToScreen(new Point2D(sheet.WidthMm, sheet.HeightMm));
        var outerRect = new Rect(new Point(pBL.X, pTR.Y), new Point(pTR.X, pBL.Y));

        var ub = sheet.UsableBounds;
        var uBL = WorldToScreen(new Point2D(ub.MinX, ub.MinY));
        var uTR = WorldToScreen(new Point2D(ub.MaxX, ub.MaxY));
        var usableRect = new Rect(new Point(uBL.X, uTR.Y), new Point(uTR.X, uBL.Y));

        var hatchBrush = CreateRedHatchBrush();
        var marginGeom = new CombinedGeometry(GeometryCombineMode.Exclude, new RectangleGeometry(outerRect), new RectangleGeometry(usableRect));
        dc.DrawGeometry(hatchBrush, null, marginGeom);

        var usablePen = new Pen(new SolidColorBrush(Color.FromArgb(170, 239, 68, 68)), 1.0)
        {
            DashStyle = DashStyles.Dash
        };
        usablePen.Freeze();
        dc.DrawRectangle(null, usablePen, usableRect);

        var zonePen = new Pen(new SolidColorBrush(Color.FromRgb(239, 68, 68)), 1.5);
        zonePen.Freeze();
        var labelBrush = new SolidColorBrush(Color.FromRgb(252, 165, 165));
        var typeface = new Typeface("Segoe UI");

        foreach (var zone in sheet.KeepOutZones)
        {
            var poly = BuildPolylineGeometry(zone.ToPolygon(), true);
            dc.DrawGeometry(hatchBrush, zonePen, poly);

            var centerScreen = WorldToScreen(new Point2D(zone.CenterX, zone.CenterY));
            var ft = new FormattedText("✕", CultureInfo.InvariantCulture, FlowDirection.LeftToRight, typeface, 11, labelBrush, dpi);
            dc.DrawText(ft, new Point(centerScreen.X - ft.Width * 0.5, centerScreen.Y - ft.Height * 0.5));
        }
    }

    private void DrawParts(DrawingContext dc, SheetModel sheet, LayerVisibilityState vis, double dpi)
    {
        bool dimBackground = DimOutsideWindow && ActiveStepIndex >= 0 && ToolpathSteps is { Count: > 0 };
        byte baseAlpha = dimBackground ? (byte)36 : (byte)255;

        var outerPen = new Pen(new SolidColorBrush(Color.FromArgb(baseAlpha, 6, 182, 212)), 1.6);
        var selectedPen = new Pen(new SolidColorBrush(Color.FromRgb(56, 189, 248)), 2.4);
        var barrierPen = new Pen(new SolidColorBrush(Color.FromRgb(251, 191, 36)), 2.6);
        var collisionPen = new Pen(new SolidColorBrush(Color.FromRgb(239, 68, 68)), 2.5);
        var holePen = new Pen(new SolidColorBrush(Color.FromArgb(baseAlpha, 245, 158, 11)), 1.4);
        var haloPen = new Pen(new SolidColorBrush(Color.FromArgb(dimBackground ? (byte)20 : (byte)110, 34, 211, 238)), 1.1)
        {
            DashStyle = DashStyles.Dash
        };
        var haloBarrierPen = new Pen(new SolidColorBrush(Color.FromArgb(200, 251, 191, 36)), 1.5)
        {
            DashStyle = DashStyles.Dash
        };
        outerPen.Freeze();
        selectedPen.Freeze();
        barrierPen.Freeze();
        collisionPen.Freeze();
        holePen.Freeze();
        haloPen.Freeze();
        haloBarrierPen.Freeze();

        var partFill = new SolidColorBrush(Color.FromArgb(dimBackground ? (byte)10 : (byte)34, 6, 182, 212));
        var selectedFill = new SolidColorBrush(Color.FromArgb(65, 56, 189, 248));
        var collisionFill = new SolidColorBrush(Color.FromArgb(85, 239, 68, 68));
        var haloFill = new SolidColorBrush(Color.FromArgb(dimBackground ? (byte)5 : (byte)16, 6, 182, 212));
        var holeFill = new SolidColorBrush(Color.FromArgb(dimBackground ? (byte)15 : (byte)65, 15, 23, 42));
        var grainBrush = new SolidColorBrush(Color.FromRgb(168, 85, 247));
        var badgeBg = new SolidColorBrush(Color.FromArgb(dimBackground ? (byte)70 : (byte)215, 15, 23, 42));
        var badgeBorder = new Pen(new SolidColorBrush(Color.FromArgb(dimBackground ? (byte)70 : (byte)220, 6, 182, 212)), 1.2);
        badgeBorder.Freeze();
        var numberBrush = new SolidColorBrush(Color.FromArgb(dimBackground ? (byte)95 : (byte)255, 241, 245, 249));
        var typeface = new Typeface(new FontFamily("Segoe UI"), FontStyles.Normal, FontWeights.SemiBold, FontStretches.Normal);

        foreach (var placement in sheet.Placements)
        {
            var outerWorld = placement.GetWorldOuterPoints();
            if (outerWorld.Count < 2) continue;

            var bounds = placement.GetWorldBounds();
            var centerScreen = WorldToScreen(bounds.Center);
            bool isAtBarrier = _isDraggingPart && _draggedPart == placement && _lastMoveHitBarrier;

            if (vis.ShowClearanceHalo && PartGapMm > 0)
            {
                ClipperBridge.EnsurePartHaloCache(placement.Definition, PartGapMm);
                var haloPolys = placement.GetWorldHaloPolygons();
                foreach (var haloPoly in haloPolys)
                {
                    var haloGeom = BuildPolylineGeometry(haloPoly, true);
                    dc.DrawGeometry(haloFill, isAtBarrier ? haloBarrierPen : haloPen, haloGeom);
                }
            }

            if (vis.ShowOuterContours)
            {
                var geom = BuildPolylineGeometry(outerWorld, placement.Definition.OuterContour.IsClosed);
                Brush fill = placement.HasCollision
                    ? collisionFill
                    : (placement.IsSelected ? selectedFill : partFill);
                Pen pen = placement.HasCollision
                    ? collisionPen
                    : (isAtBarrier ? barrierPen : (placement.IsSelected ? selectedPen : outerPen));

                dc.DrawGeometry(placement.Definition.OuterContour.IsClosed ? fill : null, pen, geom);
            }

            if (vis.ShowInnerHoles)
            {
                foreach (var holePts in placement.GetWorldHolePoints())
                {
                    var holeGeom = BuildPolylineGeometry(holePts, true);
                    dc.DrawGeometry(holeFill, holePen, holeGeom);
                }
            }

            if (vis.ShowCutNumbers && placement.CutOrderIndex > 0)
            {
                var ft = new FormattedText($"{placement.CutOrderIndex}", CultureInfo.InvariantCulture, FlowDirection.LeftToRight, typeface, 11, numberBrush, dpi);
                double r = Math.Max(10.0, Math.Max(ft.Width, ft.Height) * 0.65);
                dc.DrawEllipse(badgeBg, badgeBorder, centerScreen, r, r);
                dc.DrawText(ft, new Point(centerScreen.X - ft.Width * 0.5, centerScreen.Y - ft.Height * 0.5));
            }

            if (vis.ShowGrainLocks && placement.Definition.RotationMode != RotationMode.Free)
            {
                string badge = placement.Definition.RotationMode == RotationMode.Locked0 ? "🔒 0°" : "↕ 0/180°";
                var ft = new FormattedText(badge, CultureInfo.InvariantCulture, FlowDirection.LeftToRight, typeface, 10, grainBrush, dpi);
                dc.DrawText(ft, new Point(centerScreen.X - ft.Width * 0.5, centerScreen.Y + 13));
            }
        }
    }

    private void DrawToolpathOverlay(DrawingContext dc, LayerVisibilityState vis, double dpi)
    {
        if (ToolpathSteps == null || ToolpathSteps.Count == 0) return;

        int total = ToolpathSteps.Count;
        bool hasScrubber = ActiveStepIndex >= 0;
        int active = hasScrubber ? Math.Clamp(ActiveStepIndex, 0, total - 1) : total - 1;
        int win = TrailWindowSize <= 0 ? total : TrailWindowSize;

        for (int i = 0; i < total; i++)
        {
            var step = ToolpathSteps[i];
            int delta = i - active;

            bool inWindow = !hasScrubber || (TrailMode == TrailWindowMode.Trail
                ? (delta <= 0 && delta >= -win)
                : (Math.Abs(delta) <= win));

            if (!inWindow)
                continue;

            byte alpha = 215;
            Color strokeColor;

            if (hasScrubber)
            {
                if (delta == 0)
                {
                    strokeColor = Color.FromRgb(34, 211, 238);
                    alpha = 255;
                }
                else if (delta < 0)
                {
                    double t = 1.0 - (Math.Abs(delta) / (double)(win + 1));
                    alpha = (byte)Math.Clamp(t * 215 + 35, 35, 245);
                    strokeColor = TrailMode == TrailWindowMode.Bracketing
                        ? Color.FromRgb(96, 165, 250) // Приглушённый синий (пройденные шаги)
                        : (step.IsHole ? Color.FromRgb(245, 158, 11) : Color.FromRgb(6, 182, 212));
                }
                else
                {
                    double t = 1.0 - (delta / (double)(win + 1));
                    alpha = (byte)Math.Clamp(t * 195 + 40, 40, 235);
                    strokeColor = Color.FromRgb(52, 211, 153); // Полупрозрачный зелёный (следующие шаги)
                }
            }
            else
            {
                strokeColor = step.IsHole ? Color.FromRgb(245, 158, 11) : Color.FromRgb(6, 182, 212);
            }

            if (vis.ShowRapidMoves && step.RapidFromPreviousMm > 0.1)
            {
                var pFrom = WorldToScreen(step.RapidStartPoint);
                var pTo = WorldToScreen(step.EntryPoint);
                Color rCol = (hasScrubber && delta > 0)
                    ? Color.FromRgb(251, 191, 36)
                    : Color.FromRgb(16, 185, 129);

                var rapidPen = new Pen(new SolidColorBrush(Color.FromArgb(alpha, rCol.R, rCol.G, rCol.B)), delta == 0 && hasScrubber ? 1.8 : 1.2)
                {
                    DashStyle = DashStyles.Dash
                };
                rapidPen.Freeze();
                dc.DrawLine(rapidPen, pFrom, pTo);

                if (vis.ShowCutNumbers)
                    DrawArrowHead(dc, pFrom, pTo, new SolidColorBrush(Color.FromArgb(alpha, rCol.R, rCol.G, rCol.B)), 7.0);
            }

            var stepPen = new Pen(new SolidColorBrush(Color.FromArgb(alpha, strokeColor.R, strokeColor.G, strokeColor.B)), delta == 0 && hasScrubber ? 2.8 : 1.9);
            stepPen.Freeze();
            dc.DrawGeometry(null, stepPen, BuildPolylineGeometry(step.WorldPoints, step.IsClosed));

            // Маркер точки врезания и фрезы на активном шаге
            if (hasScrubber && delta == 0)
            {
                var pt = WorldToScreen(step.EntryPoint);
                dc.DrawEllipse(new SolidColorBrush(Color.FromArgb(80, 239, 68, 68)), null, pt, 12, 12);
                dc.DrawEllipse(new SolidColorBrush(Color.FromRgb(239, 68, 68)), new Pen(Brushes.White, 1.8), pt, 5.5, 5.5);
            }
        }
    }

    private void DrawGuideCurve(DrawingContext dc, IReadOnlyList<Point2D> curve)
    {
        var guidePen = new Pen(new SolidColorBrush(Color.FromRgb(244, 114, 182)), 3.0)
        {
            StartLineCap = PenLineCap.Round,
            EndLineCap = PenLineCap.Round
        };
        guidePen.Freeze();

        var geom = BuildPolylineGeometry(curve, isClosed: false);
        dc.DrawGeometry(null, guidePen, geom);

        var pPrev = WorldToScreen(curve[^2]);
        var pEnd = WorldToScreen(curve[^1]);
        DrawArrowHead(dc, pPrev, pEnd, new SolidColorBrush(Color.FromRgb(244, 114, 182)), 14.0);
    }

    private static void DrawArrowHead(DrawingContext dc, Point from, Point to, Brush brush, double size)
    {
        var v = to - from;
        double len = v.Length;
        if (len < size * 1.4) return;

        v /= len;
        var perp = new Vector(-v.Y, v.X);
        var tip = to - v * 3.0;
        var left = tip - v * size + perp * (size * 0.45);
        var right = tip - v * size - perp * (size * 0.45);

        var geom = new StreamGeometry();
        using (var ctx = geom.Open())
        {
            ctx.BeginFigure(tip, true, true);
            ctx.LineTo(left, false, false);
            ctx.LineTo(right, false, false);
        }
        geom.Freeze();
        dc.DrawGeometry(brush, null, geom);
    }

    private void DrawPreflightIssues(DrawingContext dc, IReadOnlyList<PreflightIssue> issues)
    {
        var errFill = new SolidColorBrush(Color.FromArgb(145, 239, 68, 68));
        var errPen = new Pen(new SolidColorBrush(Color.FromRgb(248, 113, 113)), 2.0);
        var warnFill = new SolidColorBrush(Color.FromArgb(120, 245, 158, 11));
        var warnPen = new Pen(new SolidColorBrush(Color.FromRgb(251, 191, 36)), 1.8);
        errPen.Freeze();
        warnPen.Freeze();

        foreach (var issue in issues)
        {
            var fill = issue.Severity == PreflightIssueSeverity.Error ? errFill : warnFill;
            var pen = issue.Severity == PreflightIssueSeverity.Error ? errPen : warnPen;

            if (issue.HighlightPolygon.Count >= 3)
            {
                dc.DrawGeometry(fill, pen, BuildPolylineGeometry(issue.HighlightPolygon, true));
            }
            else
            {
                var center = WorldToScreen(issue.LocationMm);
                dc.DrawEllipse(fill, pen, center, 7.5, 7.5);
            }
        }
    }

    private void DrawOriginAxes(DrawingContext dc, double dpi)
    {
        var origin = WorldToScreen(Point2D.Zero);
        var xPen = new Pen(new SolidColorBrush(Color.FromRgb(239, 68, 68)), 2.0);
        var yPen = new Pen(new SolidColorBrush(Color.FromRgb(34, 197, 94)), 2.0);
        xPen.Freeze();
        yPen.Freeze();

        dc.DrawLine(xPen, origin, new Point(origin.X + 36, origin.Y));
        dc.DrawLine(yPen, origin, new Point(origin.X, origin.Y - 36));
        dc.DrawEllipse(Brushes.White, new Pen(Brushes.Black, 1), origin, 3.5, 3.5);

        var typeface = new Typeface("Segoe UI");
        dc.DrawText(new FormattedText("X", CultureInfo.InvariantCulture, FlowDirection.LeftToRight, typeface, 10, xPen.Brush, dpi),
            new Point(origin.X + 39, origin.Y - 7));
        dc.DrawText(new FormattedText("Y", CultureInfo.InvariantCulture, FlowDirection.LeftToRight, typeface, 10, yPen.Brush, dpi),
            new Point(origin.X - 4, origin.Y - 50));
    }

    private StreamGeometry BuildPolylineGeometry(IReadOnlyList<Point2D> worldPoints, bool isClosed)
    {
        var geom = new StreamGeometry();
        if (worldPoints.Count < 2) return geom;

        using (var ctx = geom.Open())
        {
            ctx.BeginFigure(WorldToScreen(worldPoints[0]), isFilled: isClosed, isClosed: isClosed);
            for (int i = 1; i < worldPoints.Count; i++)
            {
                ctx.LineTo(WorldToScreen(worldPoints[i]), isStroked: true, isSmoothJoin: false);
            }
        }
        geom.Freeze();
        return geom;
    }

    private static DrawingBrush CreateRedHatchBrush()
    {
        var line = new GeometryDrawing
        {
            Geometry = new LineGeometry(new Point(0, 8), new Point(8, 0)),
            Pen = new Pen(new SolidColorBrush(Color.FromArgb(120, 239, 68, 68)), 1.2)
        };
        var bg = new GeometryDrawing
        {
            Geometry = new RectangleGeometry(new Rect(0, 0, 8, 8)),
            Brush = new SolidColorBrush(Color.FromArgb(30, 239, 68, 68))
        };
        var group = new DrawingGroup();
        group.Children.Add(bg);
        group.Children.Add(line);

        var brush = new DrawingBrush(group)
        {
            TileMode = TileMode.Tile,
            Viewport = new Rect(0, 0, 8, 8),
            ViewportUnits = BrushMappingMode.Absolute
        };
        brush.Freeze();
        return brush;
    }
}
