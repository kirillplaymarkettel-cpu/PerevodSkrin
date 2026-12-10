using System;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.Globalization;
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
    private readonly PreflightValidator _preflightValidator = new();
    private readonly CollisionSolver _collisionSolver = new();
    private readonly ToolpathPlanner _toolpathPlanner = new();

    private readonly INestingEngine _bboxEngine = new BoundingBoxNestingEngine();
    private readonly INestingEngine _gridEngine = new GridTrueShapeNestingEngine();
    private readonly INestingEngine _nfpEngine = new NfpTrueShapeNestingEngine();

    private readonly DispatcherTimer _playbackTimer;
    private readonly List<Guid> _manualOrderIds = new();

    private CancellationTokenSource? _preflightCts;
    private CancellationTokenSource? _nestingCts;

    public ObservableCollection<MaterialPreset> MaterialPresets { get; } = new(MaterialPreset.CreateDefaults());
    public ObservableCollection<SheetModel> Sheets { get; } = new();
    public ObservableCollection<PartDefinition> PartDefinitions { get; } = new();
    public ObservableCollection<PreflightIssue> PreflightIssueItems { get; } = new();

    public LayerVisibilityState VisibilityState { get; } = new();

    [ObservableProperty] private bool _isDarkTheme = true;
    [ObservableProperty] private bool _isVisibilityPanelExpanded = true;
    [ObservableProperty] private bool _isPreflightExpanded = false;
    [ObservableProperty] private bool _isToolpathExpanded = false;

    [ObservableProperty] private bool _isBusy;
    [ObservableProperty] private double _operationProgressPercent;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(IsToolpathStage))]
    private WorkflowStage _currentStage = WorkflowStage.Nesting;

    public bool IsToolpathStage => CurrentStage == WorkflowStage.Toolpath;

    [ObservableProperty] private MaterialPreset? _selectedPreset;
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
    [ObservableProperty] private bool _useStandardMaterialSpeed = true;
    [ObservableProperty] private double _cuttingFeedMmPerMin = 3200.0;
    [ObservableProperty] private double _rapidFeedMmPerMin = 10000.0;
    [ObservableProperty] private double _accelerationFactor = 1.25;

    [ObservableProperty] private bool _isDrawingGuideCurve;
    [ObservableProperty] private bool _isManualNumberingMode;
    [ObservableProperty] private IReadOnlyList<Point2D> _guideCurvePoints = Array.Empty<Point2D>();

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(HasToolpathSteps))]
    [NotifyPropertyChangedFor(nameof(TimelineMaxIndex))]
    [NotifyPropertyChangedFor(nameof(TimelineStepLabel))]
    private IReadOnlyList<ToolpathStep> _toolpathSteps = Array.Empty<ToolpathStep>();

    [ObservableProperty] private IReadOnlyList<PreflightIssue> _preflightIssues = Array.Empty<PreflightIssue>();

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(TimelineStepLabel))]
    private int _activeStepIndex = -1;

    [ObservableProperty] private int _trailWindowSize = 7;
    [ObservableProperty] private TrailWindowMode _trailMode = TrailWindowMode.Trail;
    [ObservableProperty] private PlaybackGranularity _playbackGranularity = PlaybackGranularity.ByContours;
    [ObservableProperty] private bool _dimOutsideWindow = true;
    [ObservableProperty] private double _playbackSpeed = 1.0;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(PlayPauseButtonText))]
    private bool _isPlaying;

    public bool HasToolpathSteps => ToolpathSteps.Count > 0;
    public int TimelineMaxIndex => Math.Max(0, ToolpathSteps.Count - 1);
    public string PlayPauseButtonText => IsPlaying ? "⏸" : "▶";

    public string TimelineStepLabel
    {
        get
        {
            if (ToolpathSteps.Count == 0) return "Шаг 0 / 0 (0%)";
            int current = ActiveStepIndex < 0 ? ToolpathSteps.Count : Math.Clamp(ActiveStepIndex + 1, 1, ToolpathSteps.Count);
            double pct = (current * 100.0) / ToolpathSteps.Count;
            string kind = ActiveStepIndex >= 0 && ActiveStepIndex < ToolpathSteps.Count
                ? (ToolpathSteps[ActiveStepIndex].IsHole ? "выборка" : "внешний")
                : "весь маршрут";
            return $"Шаг {current} / {ToolpathSteps.Count} ({pct:0}% • {kind})";
        }
    }

    private ToolpathBuildResult _lastToolpathResult = new();

    [ObservableProperty] private string _statusMessage = "Готов к работе. Загрузите DXF или нажмите «Демо-набор».";
    [ObservableProperty] private string _cursorCoordinatesText = "X: 0.0 мм  Y: 0.0 мм";
    [ObservableProperty] private string _statsSummaryText = "КПД: 0.0% | Площадь: 0.00 м² | Деталей: 0 | Рез: 0.0 м | Холостой: 0.0 м | Время: 0.0 мин";

    [ObservableProperty] private int _canvasRenderVersion;

    public double[] AvailableRotationSteps { get; } = { 1.0, 5.0, 15.0, 45.0, 90.0 };
    public double[] AvailablePlaybackSpeeds { get; } = { 0.5, 1.0, 2.0, 5.0 };

    public event EventHandler? RequestFitToSheet;
    public event EventHandler<double>? RequestZoomByFactor;
    public event EventHandler<Point2D>? RequestFocusPoint;

    public MainViewModel()
    {
        _playbackTimer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(450) };
        _playbackTimer.Tick += OnPlaybackTick;

        var firstSheet = new SheetModel { Index = 0 };
        Sheets.Add(firstSheet);
        _activeSheet = firstSheet;
        SelectedPreset = MaterialPresets.First();
        UpdateStats();
    }

    partial void OnCurrentStageChanged(WorkflowStage value)
    {
        if (value == WorkflowStage.Preflight)
            IsPreflightExpanded = true;
        if (value == WorkflowStage.Toolpath)
            IsToolpathExpanded = true;

        if (value != WorkflowStage.Toolpath)
        {
            StopPlayback();
            IsDrawingGuideCurve = false;
            IsManualNumberingMode = false;
            ActiveStepIndex = -1;
        }
        else if (ActiveSheet.Placements.Count > 0)
        {
            RebuildToolpath(activateFirstStep: true);
        }

        TriggerCanvasRedraw();
    }

    partial void OnActiveSheetChanged(SheetModel value)
    {
        if (value == null) return;
        StopPlayback();
        _manualOrderIds.Clear();
        SelectedPlacement = null;
        RebuildToolpath(activateFirstStep: CurrentStage == WorkflowStage.Toolpath);
        TriggerCanvasRedraw();
        UpdateStats();
    }

    partial void OnSelectedPresetChanged(MaterialPreset? value)
    {
        if (value == null) return;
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
        RebuildToolpath(activateFirstStep: false);
    }

    partial void OnCuttingFeedMmPerMinChanged(double value) => RebuildToolpath(activateFirstStep: false);
    partial void OnRapidFeedMmPerMinChanged(double value) => RebuildToolpath(activateFirstStep: false);
    partial void OnAccelerationFactorChanged(double value) => RebuildToolpath(activateFirstStep: false);

    partial void OnSelectedSortModeChanged(ToolpathSortMode value)
    {
        if (value != ToolpathSortMode.GuideCurve) IsDrawingGuideCurve = false;
        if (value != ToolpathSortMode.Manual) IsManualNumberingMode = false;
        RebuildToolpath(activateFirstStep: CurrentStage == WorkflowStage.Toolpath);
    }

    partial void OnIsDrawingGuideCurveChanged(bool value)
    {
        if (value)
        {
            IsManualNumberingMode = false;
            IsPlacingKeepOut = false;
            SelectedSortMode = ToolpathSortMode.GuideCurve;
            StatusMessage = "Зажмите ЛКМ и нарисуйте направляющую стрелку поверх листа — детали отсортируются вдоль неё.";
        }
    }

    partial void OnIsManualNumberingModeChanged(bool value)
    {
        if (value)
        {
            IsDrawingGuideCurve = false;
            IsPlacingKeepOut = false;
            SelectedSortMode = ToolpathSortMode.Manual;
            StatusMessage = "Кликайте по деталям на холсте в нужном порядке реза (1 → 2 → 3...).";
        }
    }

    partial void OnPlaybackSpeedChanged(double value)
    {
        double speed = Math.Clamp(value, 0.25, 10.0);
        _playbackTimer.Interval = TimeSpan.FromMilliseconds(Math.Max(55, 450.0 / speed));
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
            StatusMessage = $"Выбрана деталь: {placement.Definition.Name} (копии ×{placement.Definition.Quantity}, {placement.Definition.LocalBounds.Width:0.0}×{placement.Definition.LocalBounds.Height:0.0} мм).";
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

        RebuildToolpath(activateFirstStep: false);
        if (PreflightIssues.Count > 0)
            _ = RunPreflightCheckAsync();
    }

    public void SetInteractionStatus(string message) => StatusMessage = message;

    public void OnGuideCurveDrawn(List<Point2D> curvePoints)
    {
        GuideCurvePoints = curvePoints;
        IsDrawingGuideCurve = false;
        SelectedSortMode = ToolpathSortMode.GuideCurve;
        RebuildToolpath(activateFirstStep: CurrentStage == WorkflowStage.Toolpath);
        StatusMessage = $"Направляющая стрелка применена ({curvePoints.Count} точек). Детали отсортированы строго вдоль маршрута.";
    }

    public void OnPartManualOrderClicked(PartPlacement placement)
    {
        _manualOrderIds.Remove(placement.Id);
        _manualOrderIds.Add(placement.Id);
        SelectedSortMode = ToolpathSortMode.Manual;
        RebuildToolpath(activateFirstStep: false);
        StatusMessage = $"Детали «{placement.Definition.Name}» назначен порядковый номер #{_manualOrderIds.Count}.";
    }

    public void JumpToToolpathStep(int stepIndex)
    {
        if (ToolpathSteps.Count == 0) return;
        StopPlayback();
        CurrentStage = WorkflowStage.Toolpath;
        ActiveStepIndex = Math.Clamp(stepIndex, 0, ToolpathSteps.Count - 1);
        TriggerCanvasRedraw();
    }

    public void StepByKeyboardDelta(int delta)
    {
        if (CurrentStage != WorkflowStage.Toolpath || ToolpathSteps.Count == 0) return;
        if (delta > 0) StepForward();
        else StepBackward();
    }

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
    private async Task RunNestingAsync()
    {
        if (PartDefinitions.Count == 0)
        {
            StatusMessage = "Нет деталей для раскладки. Загрузите DXF или нажмите «Демо-набор».";
            return;
        }

        StopPlayback();
        _nestingCts?.Cancel();
        _nestingCts = new CancellationTokenSource();
        var token = _nestingCts.Token;

        INestingEngine engine = SelectedAlgorithm switch
        {
            NestingAlgorithmType.BoundingBox => _bboxEngine,
            NestingAlgorithmType.GridTrueShape => _gridEngine,
            _ => _nfpEngine
        };

        var defsSnapshot = PartDefinitions.ToList();
        var templateSnapshot = ActiveSheet;
        var options = new NestingOptions
        {
            PartGapMm = Math.Max(0.0, PartGapMm),
            AllowNestInHoles = AllowNestInHoles,
            MaxNfpIterations = 8,
            GridResolutionMm = 4.0
        };

        IsBusy = true;
        OperationProgressPercent = 2;
        StatusMessage = $"Запуск раскладки: {engine.Name}...";

        var progress = new Progress<NestingProgress>(p =>
        {
            OperationProgressPercent = p.Percent;
            StatusMessage = p.StatusText;
        });

        try
        {
            var result = await Task.Run(() => engine.Nest(defsSnapshot, templateSnapshot, options, progress, token), token);

            Sheets.Clear();
            foreach (var s in result.Sheets)
            {
                _collisionSolver.UpdateAllCollisionFlags(s, options.PartGapMm);
                Sheets.Add(s);
            }

            if (Sheets.Count > 0)
                ActiveSheet = Sheets[0];

            RebuildToolpath(activateFirstStep: CurrentStage == WorkflowStage.Toolpath);
            RequestFitToSheet?.Invoke(this, EventArgs.Empty);

            string unplacedInfo = result.UnplacedInstances > 0
                ? $" (не поместилось: {result.UnplacedInstances})"
                : string.Empty;
            string cancelInfo = result.WasCancelled ? " [остановлено пользователем]" : string.Empty;

            StatusMessage = $"{result.AlgorithmName}: уложено {result.PlacedInstances} шт. на {result.Sheets.Count} лист(ах) за {result.Elapsed.TotalSeconds:0.2} с{unplacedInfo}{cancelInfo}.";
        }
        catch (OperationCanceledException)
        {
            StatusMessage = "Раскладка отменена пользователем.";
        }
        finally
        {
            IsBusy = false;
            OperationProgressPercent = 0;
            TriggerCanvasRedraw();
            UpdateStats();
        }
    }

    [RelayCommand]
    private void CancelOperation()
    {
        _nestingCts?.Cancel();
        _preflightCts?.Cancel();
        StatusMessage = "Остановка текущей операции...";
    }

    [RelayCommand]
    private void RebuildToolpathNow()
    {
        RebuildToolpath(activateFirstStep: CurrentStage == WorkflowStage.Toolpath);
        StatusMessage = $"Маршрут перестроен ({SelectedSortMode}): {ToolpathSteps.Count} контуров, рез {_lastToolpathResult.TotalCutLengthMm / 1000.0:0.1} м, холостой {_lastToolpathResult.TotalRapidLengthMm / 1000.0:0.1} м, время {_lastToolpathResult.TotalTimeMinutes:0.1} мин.";
    }

    private void RebuildToolpath(bool activateFirstStep)
    {
        if (ActiveSheet == null) return;

        var speed = new MachineSpeedSettings
        {
            UseStandardMaterialSpeed = UseStandardMaterialSpeed,
            CuttingFeedMmPerMin = CuttingFeedMmPerMin,
            RapidFeedMmPerMin = RapidFeedMmPerMin,
            AccelerationFactor = AccelerationFactor
        };

        _lastToolpathResult = _toolpathPlanner.BuildToolpath(
            ActiveSheet,
            SelectedSortMode,
            speed,
            GuideCurvePoints,
            _manualOrderIds);

        ToolpathSteps = _lastToolpathResult.Steps;

        if (ToolpathSteps.Count == 0)
        {
            ActiveStepIndex = -1;
        }
        else if (activateFirstStep)
        {
            ActiveStepIndex = 0;
        }
        else if (ActiveStepIndex >= ToolpathSteps.Count)
        {
            ActiveStepIndex = ToolpathSteps.Count - 1;
        }

        OnPropertyChanged(nameof(TimelineStepLabel));
        UpdateStats();
        TriggerCanvasRedraw();
    }

    [RelayCommand]
    private void ClearGuideCurve()
    {
        GuideCurvePoints = Array.Empty<Point2D>();
        IsDrawingGuideCurve = false;
        StatusMessage = "Направляющая стрелка очищена.";
        TriggerCanvasRedraw();
    }

    [RelayCommand]
    private void ResetManualOrder()
    {
        _manualOrderIds.Clear();
        RebuildToolpath(activateFirstStep: false);
        StatusMessage = "Ручная нумерация сброшена.";
    }

    [RelayCommand]
    private void TogglePlayPause()
    {
        if (ToolpathSteps.Count == 0) return;
        if (IsPlaying)
        {
            StopPlayback();
        }
        else
        {
            if (ActiveStepIndex < 0 || ActiveStepIndex >= ToolpathSteps.Count - 1)
                ActiveStepIndex = 0;
            IsPlaying = true;
            _playbackTimer.Start();
        }
    }

    private void StopPlayback()
    {
        IsPlaying = false;
        _playbackTimer.Stop();
    }

    private void OnPlaybackTick(object? sender, EventArgs e)
    {
        if (ToolpathSteps.Count == 0)
        {
            StopPlayback();
            return;
        }

        int next = ComputeNextStepIndex(ActiveStepIndex, +1);
        if (next <= ActiveStepIndex)
        {
            StopPlayback();
            return;
        }

        ActiveStepIndex = next;
    }

    [RelayCommand]
    private void StepToStart()
    {
        StopPlayback();
        if (ToolpathSteps.Count > 0) ActiveStepIndex = 0;
    }

    [RelayCommand]
    private void StepToEnd()
    {
        StopPlayback();
        if (ToolpathSteps.Count > 0) ActiveStepIndex = ToolpathSteps.Count - 1;
    }

    [RelayCommand]
    private void StepBackward()
    {
        StopPlayback();
        if (ToolpathSteps.Count == 0) return;
        ActiveStepIndex = ComputeNextStepIndex(ActiveStepIndex < 0 ? ToolpathSteps.Count - 1 : ActiveStepIndex, -1);
    }

    [RelayCommand]
    private void StepForward()
    {
        StopPlayback();
        if (ToolpathSteps.Count == 0) return;
        ActiveStepIndex = ComputeNextStepIndex(ActiveStepIndex < 0 ? -1 : ActiveStepIndex, +1);
    }

    [RelayCommand]
    private void SetTrailWindowPreset(string sizeStr)
    {
        if (int.TryParse(sizeStr, NumberStyles.Integer, CultureInfo.InvariantCulture, out int val))
        {
            TrailWindowSize = Math.Max(0, val);
        }
    }

    private int ComputeNextStepIndex(int currentIndex, int direction)
    {
        int total = ToolpathSteps.Count;
        if (total == 0) return -1;

        if (PlaybackGranularity == PlaybackGranularity.ByContours)
        {
            return Math.Clamp(currentIndex + direction, 0, total - 1);
        }

        if (currentIndex < 0) return 0;
        var currentPartId = ToolpathSteps[Math.Clamp(currentIndex, 0, total - 1)].PlacementId;

        if (direction > 0)
        {
            for (int i = currentIndex + 1; i < total; i++)
            {
                if (ToolpathSteps[i].PlacementId != currentPartId)
                    return i;
            }
            return total - 1;
        }
        else
        {
            for (int i = currentIndex - 1; i >= 0; i--)
            {
                if (ToolpathSteps[i].PlacementId != currentPartId)
                {
                    var prevPartId = ToolpathSteps[i].PlacementId;
                    while (i > 0 && ToolpathSteps[i - 1].PlacementId == prevPartId) i--;
                    return i;
                }
            }
            return 0;
        }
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
            RebuildToolpath(activateFirstStep: false);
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

        _preflightCts?.Cancel();
        _preflightCts = new CancellationTokenSource();
        var token = _preflightCts.Token;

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

        _preflightCts?.Cancel();
        _preflightCts = new CancellationTokenSource();
        var token = _preflightCts.Token;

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
            : $"{fixPrefix}Найдено: ошибок {report.ErrorCount}, предупреждений {report.WarningCount} (углов фрезы: {report.UncuttableZonesCount}).";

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
    }

    [RelayCommand]
    private void OpenDxf()
    {
        var dlg = new OpenFileDialog
        {
            Title = "Открыть чертёж DXF",
            Filter = "DXF чертежи (*.dxf)|*.dxf|Все файлы (*.*)|*.*"
        };

        if (dlg.ShowDialog() != true) return;

        try
        {
            StopPlayback();
            var result = _dxfService.Import(dlg.FileName);
            PartDefinitions.Clear();
            ActiveSheet.Placements.Clear();
            PreflightIssueItems.Clear();
            PreflightIssues = Array.Empty<PreflightIssue>();
            _manualOrderIds.Clear();

            foreach (var part in result.Parts)
            {
                ClipperBridge.EnsurePartHaloCache(part, PartGapMm);
                PartDefinitions.Add(part);
            }

            PlacePartsInitialGrid(result.Parts);
            _collisionSolver.UpdateAllCollisionFlags(ActiveSheet, PartGapMm);
            RebuildToolpath(activateFirstStep: CurrentStage == WorkflowStage.Toolpath);
            RequestFitToSheet?.Invoke(this, EventArgs.Empty);

            StatusMessage = $"Загружено деталей: {result.Parts.Count} [{result.FormatDetected}]. Выберите алгоритм и нажмите «Запустить раскладку».";
            _ = RunPreflightCheckAsync();
        }
        catch (Exception ex)
        {
            MessageBox.Show($"Ошибка загрузки DXF:
{ex.Message}", "NestFlow CNC", MessageBoxButton.OK, MessageBoxImage.Error);
            StatusMessage = $"Ошибка импорта DXF: {ex.Message}";
        }
    }

    [RelayCommand]
    private void ExportDxf()
    {
        if (ActiveSheet.Placements.Count == 0)
        {
            MessageBox.Show("На активном листе нет деталей для экспорта.", "NestFlow CNC", MessageBoxButton.OK, MessageBoxImage.Information);
            return;
        }

        var dlg = new SaveFileDialog
        {
            Title = "Экспорт листа в DXF",
            Filter = "DXF AutoCAD 2000 (*.dxf)|*.dxf|DXF R12 Универсальный ЧПУ (*.dxf)|*.dxf",
            FileName = $"NestFlow_Sheet_{ActiveSheet.Index + 1}.dxf"
        };

        if (dlg.ShowDialog() != true) return;

        try
        {
            var version = dlg.FilterIndex == 2 ? DxfExportVersion.AutoCadR12 : DxfExportVersion.AutoCad2000;
            _dxfService.ExportSheet(dlg.FileName, ActiveSheet, version);
            StatusMessage = $"Экспорт завершён ({version}): {dlg.FileName}";
        }
        catch (Exception ex)
        {
            MessageBox.Show($"Ошибка экспорта DXF:
{ex.Message}", "NestFlow CNC", MessageBoxButton.OK, MessageBoxImage.Error);
        }
    }

    [RelayCommand]
    private void LoadDemoParts()
    {
        StopPlayback();
        PartDefinitions.Clear();
        Sheets.Clear();
        var sheet = new SheetModel
        {
            Index = 0,
            WidthMm = SheetWidthMm,
            HeightMm = SheetHeightMm,
            MarginLeftMm = MarginLeftMm,
            MarginRightMm = MarginRightMm,
            MarginTopMm = MarginTopMm,
            MarginBottomMm = MarginBottomMm
        };
        Sheets.Add(sheet);
        ActiveSheet = sheet;
        PreflightIssueItems.Clear();
        PreflightIssues = Array.Empty<PreflightIssue>();
        _manualOrderIds.Clear();
        GuideCurvePoints = Array.Empty<Point2D>();

        var demoParts = new List<PartDefinition>
        {
            CreateDemoFramePart("Вензель_Рама_01", 460, 320, RotationMode.Locked0, qty: 2),
            CreateDemoFramePart("Вензель_Рама_02", 420, 260, RotationMode.Grain180, qty: 2),
            CreateDemoBracketPart("Кронштейн_Г_03", 310, 210, RotationMode.Free, qty: 4),
            CreateDemoRosettePart("Розетка_Большая_04", 220, RotationMode.Free, qty: 3),
            CreateDemoRosettePart("Медальон_Малый_05", 75, RotationMode.Free, qty: 4)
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
        RebuildToolpath(activateFirstStep: CurrentStage == WorkflowStage.Toolpath);
        RequestFitToSheet?.Invoke(this, EventArgs.Empty);
        StatusMessage = "Загружен демо-набор (15 копий, включая малые медальоны для вложения в пустоты). Нажмите «▶ Запустить раскладку»!";
        _ = RunPreflightCheckAsync();
    }

    [RelayCommand]
    private void FitView() => RequestFitToSheet?.Invoke(this, EventArgs.Empty);

    [RelayCommand]
    private void ZoomIn() => RequestZoomByFactor?.Invoke(this, 1.25);

    [RelayCommand]
    private void ZoomOut() => RequestZoomByFactor?.Invoke(this, 1.0 / 1.25);

    [RelayCommand]
    private void ImportFromCorelInfo()
    {
        StatusMessage = "Модуль прямой синхронизации с CorelDRAW (COM Late Binding) подключается на Фазе 4.";
    }

    [RelayCommand]
    private void ExportToCorelInfo()
    {
        StatusMessage = "Возврат трансформаций и Z-порядка в CorelDRAW (BeginCommandGroup) подключается на Фазе 4.";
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

    private void UpdateStats()
    {
        if (ActiveSheet == null) return;

        double cutMeters = _lastToolpathResult.TotalCutLengthMm / 1000.0;
        double rapidMeters = _lastToolpathResult.TotalRapidLengthMm / 1000.0;
        double totalMin = _lastToolpathResult.TotalTimeMinutes;

        double areaM2 = ActiveSheet.UsedPartsAreaMm2 / 1_000_000.0;
        int collisions = ActiveSheet.Placements.Count(p => p.HasCollision);
        string colSuffix = collisions > 0 ? $" | ⚠ Пересечений: {collisions}" : string.Empty;

        StatsSummaryText =
            $"КПД: {ActiveSheet.FillEfficiencyPercent:0.1}% | Площадь: {areaM2:0.000} м² | " +
            $"Деталей: {ActiveSheet.Placements.Count} | Рез: {cutMeters:0.1} м | " +
            $"Холостой: {rapidMeters:0.1} м | Время: {totalMin:0.1} мин{colSuffix}";
    }

    private void TriggerCanvasRedraw() => CanvasRenderVersion++;

    private static PartDefinition CreateDemoFramePart(string name, double w, double h, RotationMode rot, int qty)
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
                new(hw * 0.12, -hh * 0.48),
                new(hw * 0.12, hh * 0.48),
                new(hw * 0.78, hh * 0.48),
                new(hw * 0.78, -hh * 0.48)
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

    private static PartDefinition CreateDemoBracketPart(string name, double w, double h, RotationMode rot, int qty)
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

    private static PartDefinition CreateDemoRosettePart(string name, double diameter, RotationMode rot, int qty)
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
