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
    public bool IsClosed { get; set; } = true;
    public List<Point2D> WorldPoints { get; set; } = new();
    public Point2D EntryPoint => WorldPoints.Count > 0 ? WorldPoints[0] : Point2D.Zero;
    public Point2D ExitPoint => WorldPoints.Count > 0 ? (IsClosed ? WorldPoints[0] : WorldPoints[^1]) : Point2D.Zero;
    public double CutLengthMm { get; set; }
    public double RapidFromPreviousMm { get; set; }
    public Point2D RapidStartPoint { get; set; }
}

public sealed class ToolpathMetrics
{
    public double CutLengthMm { get; set; }
    public double RapidLengthMm { get; set; }
    public double CutTimeMinutes { get; set; }
    public double RapidTimeMinutes { get; set; }
    public double TotalTimeMinutes { get; set; }
    public int TotalContours { get; set; }
    public int TotalHoles { get; set; }
    public int TotalParts { get; set; }

    public double CutLengthMeters => CutLengthMm / 1000.0;
    public double RapidLengthMeters => RapidLengthMm / 1000.0;
}

public sealed record NestingProgress(int PlacedCount, int TotalCount, int SheetsUsed, string StageText);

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
