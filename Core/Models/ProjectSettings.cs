using System;
using System.Collections.Generic;
using CommunityToolkit.Mvvm.ComponentModel;

namespace NestFlowCnc.Core.Models;

public enum WorkflowStage
{
    Preflight = 1,
    Nesting = 2,
    Toolpath = 3
}

public enum NestingAlgorithmType
{
    BoundingBox,
    GridTrueShape,
    NfpTrueShape
}

public enum ToolpathSortMode
{
    SnakeX,
    SnakeY,
    NearestNeighbor,
    GuideCurve,
    Manual
}

public enum TrailWindowMode
{
    Trail,
    Bracketing
}

public enum PlaybackGranularity
{
    ByContours,
    ByParts
}

public enum PreflightIssueSeverity
{
    Warning,
    Error
}

public sealed class PreflightIssue
{
    public Guid Id { get; init; } = Guid.NewGuid();
    public string Code { get; set; } = string.Empty;
    public string Title { get; set; } = string.Empty;
    public string Description { get; set; } = string.Empty;
    public string PartName { get; set; } = string.Empty;
    public PreflightIssueSeverity Severity { get; set; } = PreflightIssueSeverity.Error;
    public Point2D LocationMm { get; set; }
    public List<Point2D> HighlightPolygon { get; set; } = new();

    public string SeverityBadge => Severity == PreflightIssueSeverity.Error ? "ОШИБКА" : "ВНИМАНИЕ";
}

public sealed class PreflightReport
{
    public List<PreflightIssue> Issues { get; } = new();
    public int DuplicateSegmentsRemoved { get; set; }
    public int StitchedGapsCount { get; set; }
    public int OpenContoursCount { get; set; }
    public int UncuttableZonesCount { get; set; }
    public int SelfIntersectionsCount { get; set; }
    public int MicroContoursCount { get; set; }

    public int ErrorCount => Issues.FindAll(i => i.Severity == PreflightIssueSeverity.Error).Count;
    public int WarningCount => Issues.FindAll(i => i.Severity == PreflightIssueSeverity.Warning).Count;
}

public sealed class ToolpathStep
{
    public int StepIndex { get; set; }
    public int PartOrderIndex { get; set; }
    public Guid PlacementId { get; set; }
    public string PartName { get; set; } = string.Empty;
    public bool IsHole { get; set; }
    public List<Point2D> WorldPoints { get; set; } = new();
    public Point2D EntryPoint => WorldPoints.Count > 0 ? WorldPoints[0] : Point2D.Zero;
    public Point2D ExitPoint => WorldPoints.Count > 0 ? WorldPoints[0] : Point2D.Zero;
    public double CutLengthMm { get; set; }
    public double RapidFromPreviousMm { get; set; }
    public Point2D RapidStartPoint { get; set; }
}

public sealed class ToolpathBuildResult
{
    public List<ToolpathStep> Steps { get; } = new();
    public double TotalCutLengthMm { get; set; }
    public double TotalRapidLengthMm { get; set; }
    public double CutTimeMinutes { get; set; }
    public double RapidTimeMinutes { get; set; }
    public double TotalTimeMinutes { get; set; }
    public bool HierarchyValid { get; set; } = true;
}

public sealed class MachineSpeedSettings
{
    public bool UseStandardMaterialSpeed { get; set; } = true;
    public double CuttingFeedMmPerMin { get; set; } = 3200.0;
    public double RapidFeedMmPerMin { get; set; } = 10000.0;
    public double AccelerationFactor { get; set; } = 1.25;
}

public sealed class NestingOptions
{
    public double PartGapMm { get; set; } = 8.0;
    public bool AllowNestInHoles { get; set; } = true;
    public int MaxNfpIterations { get; set; } = 8;
    public double GridResolutionMm { get; set; } = 4.0;
}

public sealed record NestingProgress(
    double Percent,
    string StatusText,
    int PlacedCount,
    int TotalCount,
    int SheetsUsed,
    double BestFillPercent);

public sealed class NestingResult
{
    public List<SheetModel> Sheets { get; } = new();
    public int PlacedInstances { get; set; }
    public int UnplacedInstances { get; set; }
    public string AlgorithmName { get; set; } = string.Empty;
    public TimeSpan Elapsed { get; set; }
    public bool WasCancelled { get; set; }
}

public sealed partial class LayerVisibilityState : ObservableObject
{
    /// <summary>1. Внешние контуры (бирюзовый).</summary>
    [ObservableProperty] private bool _showOuterContours = true;

    /// <summary>2. Внутренние выборки (янтарный).</summary>
    [ObservableProperty] private bool _showInnerHoles = true;

    /// <summary>3. Ореол зазора / границы упора.</summary>
    [ObservableProperty] private bool _showClearanceHalo = true;

    /// <summary>4. Холостые переезды (зелёный пунктир).</summary>
    [ObservableProperty] private bool _showRapidMoves = true;

    /// <summary>5. Номера и стрелки порядка реза.</summary>
    [ObservableProperty] private bool _showCutNumbers = true;

    /// <summary>6. Ошибки и непрорезаемые углы фрезы (красный).</summary>
    [ObservableProperty] private bool _showPreflightErrors = true;

    /// <summary>7. Поля обрезки и зоны саморезов (красная штриховка).</summary>
    [ObservableProperty] private bool _showMarginsAndKeepOut = true;

    /// <summary>8. Иконки замка текстуры / направления волокон (фиолетовый).</summary>
    [ObservableProperty] private bool _showGrainLocks = true;

    public void SetAll(bool visible)
    {
        ShowOuterContours = visible;
        ShowInnerHoles = visible;
        ShowClearanceHalo = visible;
        ShowRapidMoves = visible;
        ShowCutNumbers = visible;
        ShowPreflightErrors = visible;
        ShowMarginsAndKeepOut = visible;
        ShowGrainLocks = visible;
    }
}
