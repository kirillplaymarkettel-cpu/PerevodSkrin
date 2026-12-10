using System;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Threading;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Microsoft.Win32;
using NestFlowCnc.Core.Collision;
using NestFlowCnc.Core.Geometry;
using NestFlowCnc.Core.IO;
using NestFlowCnc.Core.Models;
using NestFlowCnc.Core.Nesting;
using NestFlowCnc.Core.Toolpath;
using NestFlowCnc.UI.Themes;

namespace NestFlowCnc.UI.ViewModels;

public sealed partial class MainViewModel : ObservableObject
{
    private readonly DxfService _dxfService = new();
    private readonly SvgService _svgService = new();
    private readonly CorelDrawBridge _corelBridge = new();
    private readonly PresetStorageService _presetStorage = new();
    private readonly PreflightValidator _preflightValidator = new();
    private readonly CollisionSolver _collisionSolver = new();
    private readonly ToolpathEngine _toolpathEngine = new();

    private readonly INestingEngine _bboxEngine = new BoundingBoxNestingEngine();
    private readonly INestingEngine _gridEngine = new GridTrueShapeNestingEngine();
    private readonly INestingEngine _nfpEngine = new NfpTrueShapeNestingEngine();

    private readonly DispatcherTimer _playbackTimer;
    private CancellationTokenSource? _workerCts;
    private int _manualNextOrder = 1;

    public ObservableCollection<MaterialPreset> MaterialPresets { get; } = new();
    public ObservableCollection<SheetModel> Sheets { get; } = new();
    public ObservableCollection<PartDefinition> PartDefinitions { get; } = new();
    public ObservableCollection<PreflightIssue> PreflightIssueItems { get; } = new();

    public LayerVisibilityState VisibilityState { get; } = new();

    [ObservableProperty] private bool _isDarkTheme = true;
    [ObservableProperty] private bool _isVisibilityPanelExpanded = true;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(IsNotBusy))]
    private bool _isBusy;

    public bool IsNotBusy => !IsBusy;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(IsPreflightStage))]
    [NotifyPropertyChangedFor(nameof(IsNestingStage))]
    [NotifyPropertyChangedFor(nameof(IsToolpathStage))]
    [NotifyPropertyChangedFor(nameof(PrimaryActionButtonText))]
    private WorkflowStage _currentStage = WorkflowStage.Nesting;

    public bool IsPreflightStage => CurrentStage == WorkflowStage.Preflight;
    public bool IsNestingStage => CurrentStage == WorkflowStage.Nesting;
    public bool IsToolpathStage => CurrentStage == WorkflowStage.Toolpath;

    public string PrimaryActionButtonText => CurrentStage switch
    {
        WorkflowStage.Preflight => "Запустить проверку фрезы",
        WorkflowStage.Nesting => "Запустить автораскладку",
        WorkflowStage.Toolpath => "Пересчитать маршрут реза",
        _ => "Выполнить"
    };

    [ObservableProperty] private MaterialPreset? _selectedPreset;
    [ObservableProperty] private string _newPresetName = "Мой материал";
    [ObservableProperty] private SheetModel _activeSheet;

    [ObservableProperty] private double _sheetWidthMm = 1525.0;
    [ObservableProperty] private double _sheetHeightMm = 1525.0;
    [ObservableProperty] private double _marginLeftMm = 15.0;
    [ObservableProperty] private double _marginRightMm = 15.0;
    [ObservableProperty] private double _marginTopMm = 15.0;
    [ObservableProperty] private double _marginBottomMm = 15.0;

    [ObservableProperty] private bool _isPlacingKeepOut;
    [ObservableProperty] private KeepOutShapeType _newKeepOutShape = KeepOutShapeType.Circle;
    [ObservableProperty] private double _newKeepOutSizeMm = 35.0;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(RecommendedGapHint))]
    private double _bitDiameterMm = 6.0;

    [ObservableProperty] private double _partGapMm = 8.0;
    [ObservableProperty] private bool _allowNestInHoles = true;
    [ObservableProperty] private bool _enableCollisionStop = true;
    [ObservableProperty] private NestingAlgorithmType _selectedAlgorithm = NestingAlgorithmType.NfpTrueShape;

    public string RecommendedGapHint => $"Рекомендуемый зазор: {BitDiameterMm + 2.0:0.#} мм (фреза {BitDiameterMm:0.#} + 2 мм)";

    [ObservableProperty] private string _preflightSummaryText = "Нажмите «Проверить», чтобы проанализировать углы под фрезу и разрывы.";
    [ObservableProperty] private PreflightIssue? _selectedPreflightIssue;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(HasSelectedPart))]
    private PartPlacement? _selectedPlacement;

    public bool HasSelectedPart => SelectedPlacement != null;

    [ObservableProperty] private string _selectedPartName = "Нет выбранной детали";
    [ObservableProperty] private int _selectedPartQuantity = 1;
    [ObservableProperty] private RotationMode _selectedPartRotationMode = RotationMode.Free;
    [ObservableProperty] private double _selectedPartRotationStep = 90.0;
    [ObservableProperty] private string _selectedPartAngleText = "0°";

    [ObservableProperty] private ToolpathSortMode _selectedSortMode = ToolpathSortMode.SnakeX;
    [ObservableProperty] private bool _isDrawingGuideCurveMode;
    [ObservableProperty] private bool _isManualNumberingMode;
    [ObservableProperty] private IReadOnlyList<Point2D> _guideCurvePoints = Array.Empty<Point2D>();
    [ObservableProperty] private bool _createCorelRouteLayer = true;

    [ObservableProperty] private bool _useStandardMaterialSpeed = true;
    [ObservableProperty] private double _cuttingFeedMmPerMin = 3200.0;
    [ObservableProperty] private double _rapidFeedMmPerMin = 10000.0;
    [ObservableProperty] private double _accelerationFactor = 1.25;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(MaxStepIndex))]
    [NotifyPropertyChangedFor(nameof(HasToolpathSteps))]
    [NotifyPropertyChangedFor(nameof(StepCounterText))]
    private IReadOnlyList<ToolpathStep> _toolpathSteps = Array.Empty<ToolpathStep>();

    [ObservableProperty] private IReadOnlyList<PreflightIssue> _preflightIssues = Array.Empty<PreflightIssue>();

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(StepCounterText))]
    private int _activeStepIndex = -1;

    [ObservableProperty] private int _trailWindowSize = 7;
    [ObservableProperty] private TrailWindowMode _trailMode = TrailWindowMode.Trail;
    [ObservableProperty] private PlaybackGranularity _playbackGranularity = PlaybackGranularity.ByContours;
    [ObservableProperty] private bool _dimOutsideWindow = true;
    [ObservableProperty] private double _playbackSpeed = 1.0;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(PlayPauseButtonText))]
    private bool _isPlaying;

    public int MaxStepIndex => Math.Max(0, ToolpathSteps.Count - 1);
    public bool HasToolpathSteps => ToolpathSteps.Count > 0;
    public string PlayPauseButtonText => IsPlaying ? "⏸" : "▶";

    public string StepCounterText
    {
        get
        {
            if (ToolpathSteps.Count == 0) return "Шаг 0 / 0 (0%)";
            int shown = ActiveStepIndex < 0 ? ToolpathSteps.Count : Math.Clamp(ActiveStepIndex + 1, 1, ToolpathSteps.Count);
            double pct = (shown / (double)ToolpathSteps.Count) * 100.0;
            string kind = ActiveStepIndex >= 0 && ActiveStepIndex < ToolpathSteps.Count
                ? (ToolpathSteps[ActiveStepIndex].IsHole ? "Выборка" : "Контур")
                : "Весь маршрут";
            return $"Шаг {shown} / {ToolpathSteps.Count} ({pct:0}%) • {kind}";
        }
    }

    [ObservableProperty] private string _statusMessage = "Готов к работе. Заберите детали из CorelDRAW, откройте DXF/SVG или нажмите «Демо-набор».";
    [ObservableProperty] private string _cursorCoordinatesText = "X: 0.0 мм  Y: 0.0 мм";
    [ObservableProperty] private string _statsSummaryText = "КПД: 0.0% | Площадь: 0.00 м² | Деталей: 0 | Рез: 0.0 м | Холостой: 0.0 м | Время: 0.0 мин";

    [ObservableProperty] private int _canvasRenderVersion;

    public double[] AvailableRotationSteps { get; } = { 1.0, 5.0, 15.0, 45.0, 90.0 };
    public double[] PlaybackSpeeds { get; } = { 0.5, 1.0, 2.0, 5.0 };

    public event EventHandler? RequestFitToSheet;
    public event EventHandler<double>? RequestZoomByFactor;
    public event EventHandler<Point2D>? RequestFocusPoint;

    public MainViewModel()
    {
        foreach (var preset in _presetStorage.LoadOrCreateDefaults())
            MaterialPresets.Add(preset);

        var firstSheet = new SheetModel { Index = 0 };
        Sheets.Add(firstSheet);
        _activeSheet = firstSheet;
        SelectedPreset = MaterialPresets.FirstOrDefault();

        _playbackTimer = new DispatcherTimer
        {
            Interval = TimeSpan.FromMilliseconds(450)
        };
        _playbackTimer.Tick += (_, _) => AdvancePlaybackStep();

        UpdateStats();
    }

    partial void OnCurrentStageChanged(WorkflowStage value)
    {
        if (value == WorkflowStage.Toolpath)
        {
            RebuildToolpath(preserveStepIndex: false);
            if (ToolpathSteps.Count > 0 && ActiveStepIndex < 0)
                ActiveStepIndex = 0;
        }
        else
        {
            StopPlayback();
            IsDrawingGuideCurveMode = false;
            IsManualNumberingMode = false;
            ActiveStepIndex = -1;
        }
    }

    partial void OnActiveSheetChanged(SheetModel value)
    {
        if (value == null) return;
        StopPlayback();
        SelectedPlacement = null;
        GuideCurvePoints = Array.Empty<Point2D>();
        RebuildToolpath(preserveStepIndex: false);
        RequestFitToSheet?.Invoke(this, EventArgs.Empty);
        TriggerCanvasRedraw();
    }

    partial void OnSelectedSortModeChanged(ToolpathSortMode value)
    {
        if (value != ToolpathSortMode.GuideCurve)
            IsDrawingGuideCurveMode = false;
        if (value != ToolpathSortMode.Manual)
            IsManualNumberingMode = false;

        RebuildToolpath(preserveStepIndex: false);
    }

    partial void OnIsDrawingGuideCurveModeChanged(bool value)
    {
        if (value)
        {
            IsManualNumberingMode = false;
            IsPlacingKeepOut = false;
            SelectedSortMode = ToolpathSortMode.GuideCurve;
            StatusMessage = "Режим стрелки пути: зажмите ЛКМ и нарисуйте маршрут поверх деталей.";
        }
    }

    partial void OnIsManualNumberingModeChanged(bool value)
    {
        if (value)
        {
            IsDrawingGuideCurveMode = false;
            IsPlacingKeepOut = false;
            SelectedSortMode = ToolpathSortMode.Manual;
            _manualNextOrder = 1;
            foreach (var p in ActiveSheet.Placements)
                p.CutOrderIndex = 0;
            StatusMessage = "Режим ручной нумерации: кликайте по деталям в нужном порядке (1 → 2 → 3...).";
            TriggerCanvasRedraw();
        }
    }

    partial void OnPlaybackSpeedChanged(double value)
    {
        double speed = Math.Clamp(value, 0.25, 10.0);
        _playbackTimer.Interval = TimeSpan.FromMilliseconds(Math.Max(45, 450.0 / speed));
    }

    partial void OnCuttingFeedMmPerMinChanged(double value) => RebuildToolpath(preserveStepIndex: true);
    partial void OnRapidFeedMmPerMinChanged(double value) => RebuildToolpath(preserveStepIndex: true);
    partial void OnAccelerationFactorChanged(double value) => RebuildToolpath(preserveStepIndex: true);

    partial void OnSelectedPresetChanged(MaterialPreset? value)
    {
        if (value == null) return;
        NewPresetName = value.Name;
        SheetWidthMm = value.SheetWidthMm;
        SheetHeightMm = value.SheetHeightMm;
        MarginLeftMm = value.MarginLeftMm;
        MarginRightMm = value.MarginRightMm;
        MarginTopMm = value.MarginTopMm;
        MarginBottomMm = value.MarginBottomMm;
        BitDiameterMm = value.DefaultBitDiameterMm;
        PartGapMm = value.DefaultPartGapMm;

        if (UseStandardMaterialSpeed)
        {
            CuttingFeedMmPerMin = value.CuttingFeedMmPerMin;
            RapidFeedMmPerMin = value.RapidFeedMmPerMin;
            AccelerationFactor = value.AccelerationFactor;
        }

        ApplySheetDimensions();
        RequestFitToSheet?.Invoke(this, EventArgs.Empty);
    }

    partial void OnPartGapMmChanged(double value)
    {
        if (ActiveSheet == null) return;
        foreach (var p in ActiveSheet.Placements)
            ClipperBridge.EnsurePartHaloCache(p.Definition, value);

        _collisionSolver.UpdateAllCollisionFlags(ActiveSheet, value);
        TriggerCanvasRedraw();
    }

    partial void OnSelectedPreflightIssueChanged(PreflightIssue? value)
    {
        if (value == null) return;
        VisibilityState.ShowPreflightErrors = true;
        RequestFocusPoint?.Invoke(this, value.LocationMm);
        StatusMessage = $"{value.Title}: {value.Description}";
    }

    partial void OnUseStandardMaterialSpeedChanged(bool value)
    {
        if (value && SelectedPreset != null)
        {
            CuttingFeedMmPerMin = SelectedPreset.CuttingFeedMmPerMin;
            RapidFeedMmPerMin = SelectedPreset.RapidFeedMmPerMin;
            AccelerationFactor = SelectedPreset.AccelerationFactor;
        }
        RebuildToolpath(preserveStepIndex: true);
    }

    partial void OnSheetWidthMmChanged(double value) => ApplySheetDimensions();
    partial void OnSheetHeightMmChanged(double value) => ApplySheetDimensions();
    partial void OnMarginLeftMmChanged(double value) => ApplySheetDimensions();
    partial void OnMarginRightMmChanged(double value) => ApplySheetDimensions();
    partial void OnMarginTopMmChanged(double value) => ApplySheetDimensions();
    partial void OnMarginBottomMmChanged(double value) => ApplySheetDimensions();

    partial void OnSelectedPartQuantityChanged(int value)
    {
        if (SelectedPlacement == null) return;
        SelectedPlacement.Definition.Quantity = Math.Max(1, value);
    }

    partial void OnSelectedPartRotationModeChanged(RotationMode value)
    {
        if (SelectedPlacement == null) return;
        SelectedPlacement.Definition.RotationMode = value;
        if (value == RotationMode.Locked0 && Math.Abs(SelectedPlacement.AngleDeg) > 1e-3)
        {
            SelectedPlacement.AngleDeg = 0;
            SelectedPartAngleText = "0°";
            _collisionSolver.UpdateAllCollisionFlags(ActiveSheet, PartGapMm);
        }
        TriggerCanvasRedraw();
    }

    partial void OnSelectedPartRotationStepChanged(double value)
    {
        if (SelectedPlacement == null) return;
        SelectedPlacement.Definition.RotationStepDeg = value;
    }

    private void ApplySheetDimensions()
    {
        if (ActiveSheet == null) return;
        ActiveSheet.WidthMm = Math.Max(50, SheetWidthMm);
        ActiveSheet.HeightMm = Math.Max(50, SheetHeightMm);
        ActiveSheet.MarginLeftMm = Math.Max(0, MarginLeftMm);
        ActiveSheet.MarginRightMm = Math.Max(0, MarginRightMm);
        ActiveSheet.MarginTopMm = Math.Max(0, MarginTopMm);
        ActiveSheet.MarginBottomMm = Math.Max(0, MarginBottomMm);
        _collisionSolver.UpdateAllCollisionFlags(ActiveSheet, PartGapMm);
        TriggerCanvasRedraw();
        UpdateStats();
    }

    public void UpdateCursorWorldPosition(Point2D worldPos)
    {
        CursorCoordinatesText = $"X: {worldPos.X:0.0} мм  Y: {worldPos.Y:0.0} мм";
    }

    public void OnPartSelectedFromCanvas(PartPlacement? placement)
    {
        SelectedPlacement = placement;
        if (placement != null)
        {
            SelectedPartName = placement.Definition.Name;
            SelectedPartQuantity = placement.Definition.Quantity;
            SelectedPartRotationMode = placement.Definition.RotationMode;
            SelectedPartRotationStep = placement.Definition.RotationStepDeg;
            SelectedPartAngleText = $"{placement.AngleDeg:0.#}°";
            StatusMessage = $"Выбрана деталь: {placement.Definition.Name} ({placement.Definition.LocalBounds.Width:0.0}×{placement.Definition.LocalBounds.Height:0.0} мм, копий: {placement.Definition.Quantity}, выборок: {placement.Definition.Holes.Count}).";
        }
        else
        {
            SelectedPartName = "Нет выбранной детали";
            SelectedPartAngleText = "—";
        }
    }

    public void OnCanvasLayoutModified()
    {
        if (SelectedPlacement != null)
            SelectedPartAngleText = $"{SelectedPlacement.AngleDeg:0.#}°";

        RebuildToolpath(preserveStepIndex: true);
        if (PreflightIssues.Count > 0)
            _ = RunPreflightCheckAsync();
    }

    public void OnGuideCurveDrawn(List<Point2D> curve)
    {
        GuideCurvePoints = curve;
        IsDrawingGuideCurveMode = false;
        SelectedSortMode = ToolpathSortMode.GuideCurve;
        RebuildToolpath(preserveStepIndex: false);
        if (IsToolpathStage && ToolpathSteps.Count > 0)
            ActiveStepIndex = 0;

        StatusMessage = $"Маршрут отсортирован вдоль нарисованной стрелки ({ActiveSheet.Placements.Count} дет., {ToolpathSteps.Count} контуров).";
        TriggerCanvasRedraw();
    }

    public void OnManualNumberPartClicked(PartPlacement clicked)
    {
        clicked.CutOrderIndex = _manualNextOrder++;
        StatusMessage = $"Детали «{clicked.Definition.Name}» назначен номер #{clicked.CutOrderIndex}.";

        if (_manualNextOrder > ActiveSheet.Placements.Count)
        {
            IsManualNumberingMode = false;
            RebuildToolpath(preserveStepIndex: false);
            StatusMessage = $"Ручная нумерация завершена ({ActiveSheet.Placements.Count} деталей). Маршрут перестроен.";
        }
        else
        {
            RebuildToolpath(preserveStepIndex: false);
        }
        TriggerCanvasRedraw();
    }

    public void JumpToToolpathStep(int stepIndex)
    {
        if (ToolpathSteps.Count == 0) return;
        StopPlayback();
        ActiveStepIndex = Math.Clamp(stepIndex, 0, ToolpathSteps.Count - 1);
        StatusMessage = $"Переход по Shift+ЛКМ: {StepCounterText}";
    }

    public void StepTimelineByDelta(int direction)
    {
        if (ToolpathSteps.Count == 0) return;
        StopPlayback();

        if (ActiveStepIndex < 0)
        {
            ActiveStepIndex = direction > 0 ? 0 : ToolpathSteps.Count - 1;
            return;
        }

        if (PlaybackGranularity == PlaybackGranularity.ByContours)
        {
            ActiveStepIndex = Math.Clamp(ActiveStepIndex + direction, 0, ToolpathSteps.Count - 1);
            return;
        }

        Guid currentPartId = ToolpathSteps[ActiveStepIndex].PlacementId;
        int idx = ActiveStepIndex + direction;
        while (idx >= 0 && idx < ToolpathSteps.Count && ToolpathSteps[idx].PlacementId == currentPartId)
            idx += direction;

        ActiveStepIndex = (idx >= 0 && idx < ToolpathSteps.Count)
            ? idx
            : (direction > 0 ? ToolpathSteps.Count - 1 : 0);
    }

    public void SetInteractionStatus(string message) => StatusMessage = message;

    public void AddKeepOutZoneAt(Point2D worldPos)
    {
        double size = Math.Clamp(NewKeepOutSizeMm, 5, 500);
        ActiveSheet.KeepOutZones.Add(new KeepOutZone
        {
            Shape = NewKeepOutShape,
            CenterX = worldPos.X,
            CenterY = worldPos.Y,
            WidthMm = size,
            HeightMm = size,
            Label = NewKeepOutShape == KeepOutShapeType.Circle ? "Саморез" : "Прижим"
        });
        IsPlacingKeepOut = false;
        _collisionSolver.UpdateAllCollisionFlags(ActiveSheet, PartGapMm);
        StatusMessage = $"Добавлена зона прижима ({size:0} мм) в точке ({worldPos.X:0.0}, {worldPos.Y:0.0}).";
        TriggerCanvasRedraw();
    }

    [RelayCommand]
    private void SaveCustomPreset()
    {
        string name = string.IsNullOrWhiteSpace(NewPresetName)
            ? $"Материал {SheetWidthMm:0}×{SheetHeightMm:0}"
            : NewPresetName.Trim();

        var existing = MaterialPresets.FirstOrDefault(p => string.Equals(p.Name, name, StringComparison.OrdinalIgnoreCase));
        var preset = existing ?? new MaterialPreset { Name = name };

        preset.SheetWidthMm = SheetWidthMm;
        preset.SheetHeightMm = SheetHeightMm;
        preset.MarginLeftMm = MarginLeftMm;
        preset.MarginRightMm = MarginRightMm;
        preset.MarginTopMm = MarginTopMm;
        preset.MarginBottomMm = MarginBottomMm;
        preset.DefaultBitDiameterMm = BitDiameterMm;
        preset.DefaultPartGapMm = PartGapMm;
        preset.CuttingFeedMmPerMin = CuttingFeedMmPerMin;
        preset.RapidFeedMmPerMin = RapidFeedMmPerMin;
        preset.AccelerationFactor = AccelerationFactor;

        if (existing == null)
            MaterialPresets.Add(preset);

        _presetStorage.Save(MaterialPresets);
        SelectedPreset = preset;
        StatusMessage = $"Пресет «{preset.Name}» сохранён в JSON ({_presetStorage.StorageFilePath}).";
    }

    [RelayCommand]
    private void DeleteSelectedPreset()
    {
        if (SelectedPreset == null || MaterialPresets.Count <= 1) return;
        string removedName = SelectedPreset.Name;
        MaterialPresets.Remove(SelectedPreset);
        _presetStorage.Save(MaterialPresets);
        SelectedPreset = MaterialPresets.FirstOrDefault();
        StatusMessage = $"Пресет «{removedName}» удалён.";
    }

    [RelayCommand]
    private void LoadRemnantBoundary()
    {
        var dlg = new OpenFileDialog
        {
            Title = "Загрузить контур делового обрезка (DXF / SVG)",
            Filter = "Векторные чертежи (*.dxf;*.svg)|*.dxf;*.svg|DXF (*.dxf)|*.dxf|SVG (*.svg)|*.svg"
        };

        if (dlg.ShowDialog() != true) return;

        try
        {
            List<PartDefinition> imported = Path.GetExtension(dlg.FileName).Equals(".svg", StringComparison.OrdinalIgnoreCase)
                ? _svgService.Import(dlg.FileName).Parts
                : _dxfService.Import(dlg.FileName).Parts;

            var largest = imported.OrderByDescending(p => p.OuterContour.Area).FirstOrDefault();
            if (largest == null || largest.OuterContour.Points.Count < 3)
                throw new InvalidOperationException("В файле не найден замкнутый контур обрезка.");

            var b = largest.OuterContour.GetBounds();
            var shiftedPts = largest.OuterContour.Points.Select(pt => pt.Offset(-b.MinX, -b.MinY)).ToList();

            ActiveSheet.RemnantBoundary = new Contour { Points = shiftedPts, IsClosed = true };
            SheetWidthMm = Math.Ceiling(b.Width);
            SheetHeightMm = Math.Ceiling(b.Height);
            MarginLeftMm = 0;
            MarginRightMm = 0;
            MarginTopMm = 0;
            MarginBottomMm = 0;
            ApplySheetDimensions();
            RequestFitToSheet?.Invoke(this, EventArgs.Empty);
            StatusMessage = $"Задан деловой обрезок ({b.Width:0.0}×{b.Height:0.0} мм, площадь {ActiveSheet.RemnantBoundary.Area / 1_000_000.0:0.000} м²).";
        }
        catch (Exception ex)
        {
            MessageBox.Show($"Ошибка загрузки обрезка:\n{ex.Message}", "NestFlow CNC", MessageBoxButton.OK, MessageBoxImage.Error);
        }
    }

    [RelayCommand]
    private void ClearRemnantBoundary()
    {
        ActiveSheet.RemnantBoundary = null;
        ApplySheetDimensions();
        StatusMessage = "Граница листа возвращена к прямоугольнику.";
    }

    [RelayCommand]
    private async Task ImportFromCorelAsync()
    {
        CancelBackgroundWork();
        _workerCts = new CancellationTokenSource();
        var token = _workerCts.Token;

        IsBusy = true;
        StatusMessage = "Подключение к активному окну CorelDRAW (COM Late Binding)...";

        try
        {
            var res = await _corelBridge.ImportFromActiveCorelAsync(GeometryConstants.DefaultChordToleranceMm, token);

            PartDefinitions.Clear();
            Sheets.Clear();
            var sheet0 = new SheetModel
            {
                Index = 0,
                WidthMm = SheetWidthMm,
                HeightMm = SheetHeightMm,
                MarginLeftMm = MarginLeftMm,
                MarginRightMm = MarginRightMm,
                MarginTopMm = MarginTopMm,
                MarginBottomMm = MarginBottomMm
            };
            Sheets.Add(sheet0);
            ActiveSheet = sheet0;

            PreflightIssueItems.Clear();
            PreflightIssues = Array.Empty<PreflightIssue>();
            GuideCurvePoints = Array.Empty<Point2D>();

            foreach (var part in res.Parts)
            {
                ClipperBridge.EnsurePartHaloCache(part, PartGapMm);
                PartDefinitions.Add(part);
            }

            PlacePartsInitialGrid(res.Parts);
            _collisionSolver.UpdateAllCollisionFlags(ActiveSheet, PartGapMm);
            RebuildToolpath(preserveStepIndex: false);
            RequestFitToSheet?.Invoke(this, EventArgs.Empty);

            string sourceKind = res.UsedSelection ? "из выделения" : "с активного слоя";
            StatusMessage = $"Забрано из CorelDRAW ({res.CorelVersion}, «{res.DocumentName}», {sourceKind}): деталей {res.Parts.Count}, объектов {res.ShapesProcessed} (пропущено: {res.SkippedShapes}).";
            _ = RunPreflightCheckAsync();
        }
        catch (OperationCanceledException)
        {
            StatusMessage = "Импорт из CorelDRAW отменён.";
        }
        catch (Exception ex)
        {
            MessageBox.Show(ex.Message, "NestFlow CNC — CorelDRAW", MessageBoxButton.OK, MessageBoxImage.Warning);
            StatusMessage = $"CorelDRAW: {ex.Message}";
        }
        finally
        {
            IsBusy = false;
        }
    }

    [RelayCommand]
    private async Task ExportToCorelAsync()
    {
        if (Sheets.All(s => s.Placements.Count == 0))
        {
            MessageBox.Show("На листах нет деталей для возврата в CorelDRAW.", "NestFlow CNC", MessageBoxButton.OK, MessageBoxImage.Information);
            return;
        }

        CancelBackgroundWork();
        _workerCts = new CancellationTokenSource();
        var token = _workerCts.Token;

        IsBusy = true;
        StatusMessage = "Возврат раскладки и Z-порядка реза в CorelDRAW (BeginCommandGroup)...";

        try
        {
            var options = new CorelExportOptions
            {
                CreateRouteLayer = CreateCorelRouteLayer,
                ReorderCutZOrder = true,
                DrawSheetFrames = true
            };

            var res = await _corelBridge.ExportToActiveCorelAsync(Sheets.ToList(), ToolpathSteps, options, token);
            StatusMessage = $"Возвращено в CorelDRAW («{res.DocumentName}»): листов {res.SheetsExported}, оригиналов {res.OriginalObjectsTransformed}, дублей {res.CopiesDuplicated}, новых кривых {res.NewCurvesDrawn}. Отмена: Ctrl+Z.";
        }
        catch (OperationCanceledException)
        {
            StatusMessage = "Возврат в CorelDRAW отменён.";
        }
        catch (Exception ex)
        {
            MessageBox.Show(ex.Message, "NestFlow CNC — CorelDRAW", MessageBoxButton.OK, MessageBoxImage.Warning);
            StatusMessage = $"CorelDRAW экспорт: {ex.Message}";
        }
        finally
        {
            IsBusy = false;
        }
    }

    [RelayCommand]
    private async Task RunNestingAsync()
    {
        if (PartDefinitions.Count == 0)
        {
            StatusMessage = "Нет деталей для раскладки. Заберите из CorelDRAW, загрузите DXF/SVG или «Демо-набор».";
            return;
        }

        CancelBackgroundWork();
        _workerCts = new CancellationTokenSource();
        var token = _workerCts.Token;

        StopPlayback();
        IsBusy = true;

        INestingEngine engine = SelectedAlgorithm switch
        {
            NestingAlgorithmType.BoundingBox => _bboxEngine,
            NestingAlgorithmType.GridTrueShape => _gridEngine,
            _ => _nfpEngine
        };

        var options = new NestingOptions
        {
            PartGapMm = Math.Max(0.5, PartGapMm),
            AllowNestInHoles = AllowNestInHoles,
            MaxNfpIterations = 8
        };

        var defsSnapshot = PartDefinitions.ToList();
        var templateSnapshot = ActiveSheet;
        var progress = new Progress<NestingProgress>(p => StatusMessage = p.StageText);

        StatusMessage = $"Запуск раскладки «{engine.DisplayName}»...";

        try
        {
            var nestResult = await Task.Run(() => engine.Nest(defsSnapshot, templateSnapshot, options, progress, token), token);

            Sheets.Clear();
            foreach (var s in nestResult.Sheets)
                Sheets.Add(s);

            if (Sheets.Count == 0)
                Sheets.Add(new SheetModel { Index = 0, WidthMm = SheetWidthMm, HeightMm = SheetHeightMm });

            ActiveSheet = Sheets[0];
            _collisionSolver.UpdateAllCollisionFlags(ActiveSheet, PartGapMm);
            RebuildToolpath(preserveStepIndex: false);
            RequestFitToSheet?.Invoke(this, EventArgs.Empty);

            string unplacedMsg = nestResult.UnplacedParts.Count > 0
                ? $" | Не поместилось: {nestResult.UnplacedParts.Count}"
                : string.Empty;
            string cancelMsg = nestResult.WasCancelled ? " (остановлено, показан лучший результат)" : string.Empty;

            StatusMessage = $"Раскладка «{nestResult.AlgorithmName}» завершена за {nestResult.ElapsedMilliseconds:0} мс: " +
                            $"уложено {nestResult.TotalPlacedCount}/{nestResult.TotalRequestedCount} дет., листов: {Sheets.Count}, КПД Листа 1: {ActiveSheet.FillEfficiencyPercent:0.1}%{unplacedMsg}{cancelMsg}.";
        }
        catch (OperationCanceledException)
        {
            StatusMessage = "Операция отменена пользователем.";
        }
        finally
        {
            IsBusy = false;
            TriggerCanvasRedraw();
        }
    }

    [RelayCommand]
    private void CancelBackgroundWork()
    {
        _workerCts?.Cancel();
    }

    [RelayCommand]
    private void RebuildToolpathCommandAction()
    {
        RebuildToolpath(preserveStepIndex: false);
        if (IsToolpathStage && ToolpathSteps.Count > 0)
            ActiveStepIndex = 0;
        StatusMessage = $"Маршрут пересчитан ({SelectedSortMode}): {ToolpathSteps.Count} контуров, изнутри наружу.";
    }

    [RelayCommand]
    private void ClearGuideCurve()
    {
        GuideCurvePoints = Array.Empty<Point2D>();
        IsDrawingGuideCurveMode = false;
        TriggerCanvasRedraw();
    }

    [RelayCommand]
    private void PlayPause()
    {
        if (ToolpathSteps.Count == 0) return;

        if (IsPlaying)
        {
            StopPlayback();
            return;
        }

        if (ActiveStepIndex < 0 || ActiveStepIndex >= ToolpathSteps.Count - 1)
            ActiveStepIndex = 0;

        IsPlaying = true;
        _playbackTimer.Start();
    }

    [RelayCommand]
    private void StepFirst()
    {
        StopPlayback();
        if (ToolpathSteps.Count > 0) ActiveStepIndex = 0;
    }

    [RelayCommand]
    private void StepPrev() => StepTimelineByDelta(-1);

    [RelayCommand]
    private void StepNext() => StepTimelineByDelta(1);

    [RelayCommand]
    private void StepLast()
    {
        StopPlayback();
        if (ToolpathSteps.Count > 0) ActiveStepIndex = ToolpathSteps.Count - 1;
    }

    [RelayCommand]
    private void SetTrailWindowPreset(string valueStr)
    {
        if (int.TryParse(valueStr, NumberStyles.Integer, CultureInfo.InvariantCulture, out int val))
            TrailWindowSize = Math.Max(0, val);
    }

    private void AdvancePlaybackStep()
    {
        if (ToolpathSteps.Count == 0 || ActiveStepIndex >= ToolpathSteps.Count - 1)
        {
            StopPlayback();
            return;
        }

        if (PlaybackGranularity == PlaybackGranularity.ByContours)
        {
            ActiveStepIndex++;
        }
        else
        {
            Guid currentPartId = ToolpathSteps[Math.Max(0, ActiveStepIndex)].PlacementId;
            int next = ActiveStepIndex + 1;
            while (next < ToolpathSteps.Count && ToolpathSteps[next].PlacementId == currentPartId)
                next++;
            ActiveStepIndex = Math.Min(next, ToolpathSteps.Count - 1);
        }
    }

    private void StopPlayback()
    {
        IsPlaying = false;
        _playbackTimer.Stop();
    }

    private void RebuildToolpath(bool preserveStepIndex)
    {
        if (ActiveSheet == null) return;

        var built = _toolpathEngine.BuildToolpath(
            ActiveSheet,
            SelectedSortMode,
            GuideCurvePoints,
            CuttingFeedMmPerMin,
            RapidFeedMmPerMin,
            AccelerationFactor);

        ToolpathSteps = built.Steps;

        if (!preserveStepIndex)
        {
            ActiveStepIndex = IsToolpathStage && ToolpathSteps.Count > 0 ? 0 : -1;
        }
        else if (ActiveStepIndex >= ToolpathSteps.Count)
        {
            ActiveStepIndex = ToolpathSteps.Count - 1;
        }

        UpdateStats(built.Metrics);
        TriggerCanvasRedraw();
    }

    [RelayCommand]
    private void RotateSelected(string deltaStr)
    {
        if (SelectedPlacement == null) return;
        if (!double.TryParse(deltaStr, NumberStyles.Float, CultureInfo.InvariantCulture, out double delta))
            return;

        bool useStep = Math.Abs(Math.Abs(delta) - 1.0) < 1e-6;
        bool ignoreCollisions = !EnableCollisionStop;
        if (_collisionSolver.TryRotatePart(SelectedPlacement, delta, ActiveSheet, PartGapMm, ignoreCollisions, out string msg, usePartStep: useStep))
        {
            SelectedPartAngleText = $"{SelectedPlacement.AngleDeg:0.#}°";
            RebuildToolpath(preserveStepIndex: true);
        }
        StatusMessage = msg;
    }

    [RelayCommand]
    private async Task RunPreflightCheckAsync()
    {
        if (ActiveSheet.Placements.Count == 0)
        {
            PreflightIssues = Array.Empty<PreflightIssue>();
            PreflightIssueItems.Clear();
            PreflightSummaryText = "На листе нет деталей для проверки.";
            return;
        }

        CancelBackgroundWork();
        _workerCts = new CancellationTokenSource();
        var token = _workerCts.Token;

        IsBusy = true;
        StatusMessage = $"Выполняется Pre-flight анализ (Clipper2, фреза Ø{BitDiameterMm:0.#} мм)...";

        try
        {
            var sheetSnapshot = ActiveSheet;
            double bitDia = BitDiameterMm;

            var report = await Task.Run(() => _preflightValidator.AnalyzeSheet(sheetSnapshot, bitDia, ct: token), token);
            ApplyPreflightReport(report, wasAutoFix: false);
        }
        catch (OperationCanceledException)
        {
        }
        finally
        {
            IsBusy = false;
        }
    }

    [RelayCommand]
    private async Task AutoFixPreflightAsync()
    {
        if (ActiveSheet.Placements.Count == 0) return;

        CancelBackgroundWork();
        _workerCts = new CancellationTokenSource();
        var token = _workerCts.Token;

        IsBusy = true;
        StatusMessage = "Удаление дублей сегментов, сшивка микроразрывов и повторный анализ фрезы...";

        try
        {
            var sheetSnapshot = ActiveSheet;
            double bitDia = BitDiameterMm;

            var report = await Task.Run(() => _preflightValidator.AutoFixSheet(sheetSnapshot, bitDia, ct: token), token);
            _collisionSolver.UpdateAllCollisionFlags(ActiveSheet, PartGapMm);
            ApplyPreflightReport(report, wasAutoFix: true);
        }
        catch (OperationCanceledException)
        {
        }
        finally
        {
            IsBusy = false;
        }
    }

    private void ApplyPreflightReport(PreflightReport report, bool wasAutoFix)
    {
        PreflightIssueItems.Clear();
        foreach (var issue in report.Issues)
            PreflightIssueItems.Add(issue);

        PreflightIssues = report.Issues;
        VisibilityState.ShowPreflightErrors = true;

        string fixPrefix = wasAutoFix
            ? $"Исправлено: дублей -{report.DuplicateSegmentsRemoved}, сшито разрывов +{report.StitchedGapsCount}. "
            : string.Empty;

        PreflightSummaryText = report.Issues.Count == 0
            ? $"{fixPrefix}Отлично! Ошибок и непрорезаемых углов под фрезу Ø{BitDiameterMm:0.#} мм не найдено."
            : $"{fixPrefix}Найдено: ошибок {report.ErrorCount}, предупреждений {report.WarningCount} (углов фрезы: {report.UncuttableZonesCount}). Кликните по строке для зума.";

        StatusMessage = PreflightSummaryText;
        TriggerCanvasRedraw();
    }

    [RelayCommand]
    private void ToggleTheme()
    {
        IsDarkTheme = !IsDarkTheme;
        ThemeManager.ApplyTheme(IsDarkTheme);
        TriggerCanvasRedraw();
    }

    [RelayCommand]
    private void ShowAllLayers()
    {
        VisibilityState.SetAll(true);
        TriggerCanvasRedraw();
    }

    [RelayCommand]
    private void HideAllLayers()
    {
        VisibilityState.SetAll(false);
        TriggerCanvasRedraw();
    }

    [RelayCommand]
    private void ClearKeepOutZones()
    {
        ActiveSheet.KeepOutZones.Clear();
        _collisionSolver.UpdateAllCollisionFlags(ActiveSheet, PartGapMm);
        StatusMessage = "Все зоны прижима на активном листе очищены.";
        TriggerCanvasRedraw();
    }

    [RelayCommand]
    private void AddNewSheet()
    {
        var newSheet = new SheetModel
        {
            Index = Sheets.Count,
            WidthMm = SheetWidthMm,
            HeightMm = SheetHeightMm,
            MarginLeftMm = MarginLeftMm,
            MarginRightMm = MarginRightMm,
            MarginTopMm = MarginTopMm,
            MarginBottomMm = MarginBottomMm
        };
        Sheets.Add(newSheet);
        ActiveSheet = newSheet;
        TriggerCanvasRedraw();
        UpdateStats();
    }

    [RelayCommand]
    private void OpenVectorFile()
    {
        var dlg = new OpenFileDialog
        {
            Title = "Открыть чертёж DXF или SVG",
            Filter = "Векторные чертежи (*.dxf;*.svg)|*.dxf;*.svg|DXF чертежи (*.dxf)|*.dxf|SVG файлы (*.svg)|*.svg|Все файлы (*.*)|*.*"
        };

        if (dlg.ShowDialog() != true) return;

        try
        {
            List<PartDefinition> importedParts;
            int rawCount;
            string formatLabel;

            if (Path.GetExtension(dlg.FileName).Equals(".svg", StringComparison.OrdinalIgnoreCase))
            {
                var svgRes = _svgService.Import(dlg.FileName);
                importedParts = svgRes.Parts;
                rawCount = svgRes.RawContoursCount;
                formatLabel = "SVG";
            }
            else
            {
                var dxfRes = _dxfService.Import(dlg.FileName);
                importedParts = dxfRes.Parts;
                rawCount = dxfRes.RawContoursCount;
                formatLabel = dxfRes.FormatDetected;
            }

            PartDefinitions.Clear();
            ActiveSheet.Placements.Clear();
            PreflightIssueItems.Clear();
            PreflightIssues = Array.Empty<PreflightIssue>();
            GuideCurvePoints = Array.Empty<Point2D>();

            foreach (var part in importedParts)
            {
                ClipperBridge.EnsurePartHaloCache(part, PartGapMm);
                PartDefinitions.Add(part);
            }

            PlacePartsInitialGrid(importedParts);
            _collisionSolver.UpdateAllCollisionFlags(ActiveSheet, PartGapMm);
            RebuildToolpath(preserveStepIndex: false);
            RequestFitToSheet?.Invoke(this, EventArgs.Empty);

            StatusMessage = $"Загружено деталей: {importedParts.Count} (PolyTree64, контуров: {rawCount}) [{formatLabel}].";
            _ = RunPreflightCheckAsync();
        }
        catch (Exception ex)
        {
            MessageBox.Show($"Ошибка загрузки файла:\n{ex.Message}", "NestFlow CNC", MessageBoxButton.OK, MessageBoxImage.Error);
            StatusMessage = $"Ошибка импорта: {ex.Message}";
        }
    }

    [RelayCommand]
    private void ExportVectorFile()
    {
        if (ActiveSheet.Placements.Count == 0)
        {
            MessageBox.Show("На активном листе нет деталей для экспорта.", "NestFlow CNC", MessageBoxButton.OK, MessageBoxImage.Information);
            return;
        }

        var dlg = new SaveFileDialog
        {
            Title = "Экспорт листа в DXF / SVG",
            Filter = "DXF AutoCAD 2000 (*.dxf)|*.dxf|DXF R12 Универсальный ЧПУ (*.dxf)|*.dxf|SVG вектор (мм) (*.svg)|*.svg",
            FileName = $"NestFlow_Sheet_{ActiveSheet.Index + 1}.dxf"
        };

        if (dlg.ShowDialog() != true) return;

        try
        {
            if (dlg.FilterIndex == 3 || Path.GetExtension(dlg.FileName).Equals(".svg", StringComparison.OrdinalIgnoreCase))
            {
                _svgService.ExportSheet(dlg.FileName, ActiveSheet);
                StatusMessage = $"Экспорт SVG завершён: {dlg.FileName}";
            }
            else
            {
                var version = dlg.FilterIndex == 2 ? DxfExportVersion.AutoCadR12 : DxfExportVersion.AutoCad2000;
                _dxfService.ExportSheet(dlg.FileName, ActiveSheet, version);
                StatusMessage = $"Экспорт завершён ({version}): {dlg.FileName}";
            }
        }
        catch (Exception ex)
        {
            MessageBox.Show($"Ошибка экспорта:\n{ex.Message}", "NestFlow CNC", MessageBoxButton.OK, MessageBoxImage.Error);
        }
    }

    [RelayCommand]
    private void LoadDemoParts()
    {
        PartDefinitions.Clear();
        Sheets.Clear();
        var sheet0 = new SheetModel
        {
            Index = 0,
            WidthMm = SheetWidthMm,
            HeightMm = SheetHeightMm,
            MarginLeftMm = MarginLeftMm,
            MarginRightMm = MarginRightMm,
            MarginTopMm = MarginTopMm,
            MarginBottomMm = MarginBottomMm
        };
        Sheets.Add(sheet0);
        ActiveSheet = sheet0;

        PreflightIssueItems.Clear();
        PreflightIssues = Array.Empty<PreflightIssue>();
        GuideCurvePoints = Array.Empty<Point2D>();

        var demoParts = new List<PartDefinition>
        {
            CreateDemoFramePart("Вензель_Наличник_01", 460, 290, RotationMode.Locked0, qty: 2),
            CreateDemoFramePart("Вензель_Наличник_02", 420, 260, RotationMode.Grain180, qty: 2),
            CreateDemoBracketPart("Кронштейн_ЧПУ_03", 310, 210, RotationMode.Free, qty: 3),
            CreateDemoRosettePart("Розетка_Крупная_04", 210, RotationMode.Free, qty: 2),
            CreateDemoRosettePart("Розетка_Мини_Вкладыш_05", 72, RotationMode.Free, qty: 4)
        };

        foreach (var p in demoParts)
        {
            ClipperBridge.EnsurePartHaloCache(p, PartGapMm);
            PartDefinitions.Add(p);
        }

        ActiveSheet.KeepOutZones.Add(new KeepOutZone
        {
            Shape = KeepOutShapeType.Circle,
            CenterX = 85,
            CenterY = SheetHeightMm - 85,
            WidthMm = 45,
            HeightMm = 45,
            Label = "Саморез"
        });
        ActiveSheet.KeepOutZones.Add(new KeepOutZone
        {
            Shape = KeepOutShapeType.Rectangle,
            CenterX = SheetWidthMm - 90,
            CenterY = 90,
            WidthMm = 60,
            HeightMm = 35,
            Label = "Прижим"
        });

        PlacePartsInitialGrid(demoParts);
        _collisionSolver.UpdateAllCollisionFlags(ActiveSheet, PartGapMm);
        RebuildToolpath(preserveStepIndex: false);
        RequestFitToSheet?.Invoke(this, EventArgs.Empty);
        StatusMessage = "Загружен демо-набор (13 копий). Запустите раскладку или проверьте возврат в CorelDRAW.";
        _ = RunPreflightCheckAsync();
    }

    [RelayCommand]
    private void FitView() => RequestFitToSheet?.Invoke(this, EventArgs.Empty);

    [RelayCommand]
    private void ZoomIn() => RequestZoomByFactor?.Invoke(this, 1.25);

    [RelayCommand]
    private void ZoomOut() => RequestZoomByFactor?.Invoke(this, 1.0 / 1.25);

    [RelayCommand]
    private async Task RunCurrentStageActionAsync()
    {
        switch (CurrentStage)
        {
            case WorkflowStage.Preflight:
                await RunPreflightCheckAsync();
                break;
            case WorkflowStage.Nesting:
                await RunNestingAsync();
                break;
            case WorkflowStage.Toolpath:
                RebuildToolpathCommandAction();
                break;
        }
    }

    private void PlacePartsInitialGrid(IEnumerable<PartDefinition> parts)
    {
        var usable = ActiveSheet.UsableBounds;
        double gap = Math.Max(4.0, PartGapMm + 8.0);
        double curX = usable.MinX + gap;
        double curY = usable.MinY + gap;
        double rowHeight = 0;
        int order = 1;

        foreach (var def in parts)
        {
            var b = def.LocalBounds;
            if (curX + b.Width > usable.MaxX - gap)
            {
                curX = usable.MinX + gap;
                curY += rowHeight + gap;
                rowHeight = 0;
            }

            var placement = new PartPlacement(def, 0, ActiveSheet.Index)
            {
                OffsetX = curX + b.Width * 0.5,
                OffsetY = curY + b.Height * 0.5,
                AngleDeg = 0,
                CutOrderIndex = order++
            };

            ActiveSheet.Placements.Add(placement);
            curX += b.Width + gap;
            rowHeight = Math.Max(rowHeight, b.Height);
        }

        TriggerCanvasRedraw();
    }

    private void UpdateStats(ToolpathMetrics? metrics = null)
    {
        if (ActiveSheet == null) return;

        double cutMeters;
        double rapidMeters;
        double totalMin;

        if (metrics != null)
        {
            cutMeters = metrics.CutLengthMeters;
            rapidMeters = metrics.RapidLengthMeters;
            totalMin = metrics.TotalTimeMinutes;
        }
        else
        {
            double cutLengthMm = ActiveSheet.Placements.Sum(p =>
                p.Definition.OuterContour.Perimeter + p.Definition.Holes.Sum(h => h.Perimeter));
            cutMeters = cutLengthMm / 1000.0;
            rapidMeters = ToolpathSteps.Sum(s => s.RapidFromPreviousMm) / 1000.0;
            double cutMin = CuttingFeedMmPerMin > 1 ? cutLengthMm / CuttingFeedMmPerMin : 0;
            double rapidMin = RapidFeedMmPerMin > 1 ? (rapidMeters * 1000.0) / RapidFeedMmPerMin : 0;
            totalMin = (cutMin + rapidMin) * Math.Max(1.0, AccelerationFactor);
        }

        double areaM2 = ActiveSheet.UsedPartsAreaMm2 / 1_000_000.0;
        int collisions = ActiveSheet.Placements.Count(p => p.HasCollision);
        string colSuffix = collisions > 0 ? $" | ⚠ Пересечений: {collisions}" : string.Empty;

        StatsSummaryText =
            $"КПД: {ActiveSheet.FillEfficiencyPercent:0.1}% | Площадь: {areaM2:0.000} м² | " +
            $"Деталей: {ActiveSheet.Placements.Count} | Рез: {cutMeters:0.1} м | " +
            $"Холостой: {rapidMeters:0.1} м | Время: {totalMin:0.1} мин{colSuffix}";
    }

    private void TriggerCanvasRedraw() => CanvasRenderVersion++;

    private static PartDefinition CreateDemoFramePart(string name, double w, double h, RotationMode rot, int qty = 1)
    {
        double hw = w * 0.5;
        double hh = h * 0.5;
        double bevel = 28;
        var outer = new Contour
        {
            IsClosed = true,
            Points = new List<Point2D>
            {
                new(-hw + bevel, -hh),
                new(hw - bevel, -hh),
                new(hw, -hh + bevel),
                new(hw, hh - bevel),
                new(hw - bevel, hh),
                new(-hw + bevel, hh),
                new(-hw, hh - bevel),
                new(-hw, -hh + bevel)
            }
        };

        var hole1 = CreateCircleContour(-hw * 0.44, 0, Math.Min(w, h) * 0.24, isHole: true);
        var rectHole = new Contour
        {
            IsClosed = true,
            IsHole = true,
            Points = new List<Point2D>
            {
                new(hw * 0.10, -68),
                new(hw * 0.10, 68),
                new(hw * 0.78, 68),
                new(hw * 0.78, -68)
            }
        };

        var part = new PartDefinition
        {
            Name = name,
            OuterContour = outer,
            RotationMode = rot,
            Quantity = qty
        };
        part.Holes.Add(hole1);
        part.Holes.Add(rectHole);
        return part;
    }

    private static PartDefinition CreateDemoBracketPart(string name, double w, double h, RotationMode rot, int qty = 1)
    {
        double hw = w * 0.5;
        double hh = h * 0.5;
        var outer = new Contour
        {
            IsClosed = true,
            Points = new List<Point2D>
            {
                new(-hw, -hh),
                new(hw, -hh),
                new(hw, -hh * 0.15),
                new(-hw * 0.15, -hh * 0.15),
                new(-hw * 0.15, hh),
                new(-hw, hh)
            }
        };

        var part = new PartDefinition
        {
            Name = name,
            OuterContour = outer,
            RotationMode = rot,
            Quantity = qty
        };
        part.Holes.Add(CreateCircleContour(-hw * 0.58, hh * 0.55, 18, isHole: true));
        part.Holes.Add(CreateCircleContour(hw * 0.62, -hh * 0.58, 18, isHole: true));
        return part;
    }

    private static PartDefinition CreateDemoRosettePart(string name, double diameter, RotationMode rot, int qty = 1)
    {
        double r = diameter * 0.5;
        var outerPts = new List<Point2D>();
        int petals = 48;
        for (int i = 0; i < petals; i++)
        {
            double ang = (2.0 * Math.PI * i) / petals;
            double mod = r * (0.88 + 0.12 * Math.Cos(6 * ang));
            outerPts.Add(new Point2D(mod * Math.Cos(ang), mod * Math.Sin(ang)));
        }

        var part = new PartDefinition
        {
            Name = name,
            OuterContour = new Contour { IsClosed = true, Points = outerPts },
            RotationMode = rot,
            Quantity = qty
        };
        if (r >= 45)
            part.Holes.Add(CreateCircleContour(0, 0, r * 0.35, isHole: true));
        return part;
    }

    private static Contour CreateCircleContour(double cx, double cy, double r, bool isHole)
    {
        var pts = new List<Point2D>();
        const int segs = 32;
        for (int i = 0; i < segs; i++)
        {
            double ang = (2.0 * Math.PI * i) / segs;
            pts.Add(new Point2D(cx + r * Math.Cos(ang), cy + r * Math.Sin(ang)));
        }
        if (isHole) pts.Reverse();
        return new Contour { IsClosed = true, IsHole = isHole, Points = pts };
    }
}
