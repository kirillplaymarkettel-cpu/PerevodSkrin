using System.Windows;
using NestFlowCnc.UI.ViewModels;

namespace NestFlowCnc.UI;

public partial class MainWindow : Window
{
    private readonly MainViewModel _viewModel;

    public MainWindow()
    {
        InitializeComponent();
        _viewModel = new MainViewModel();
        DataContext = _viewModel;

        CncCanvas.CursorWorldMoved += (_, pt) => _viewModel.UpdateCursorWorldPosition(pt);
        CncCanvas.PartSelected += (_, part) => _viewModel.OnPartSelectedFromCanvas(part);
        CncCanvas.KeepOutZoneClicked += (_, pt) => _viewModel.AddKeepOutZoneAt(pt);
        CncCanvas.InteractionStatusChanged += (_, msg) => _viewModel.SetInteractionStatus(msg);
        CncCanvas.LayoutModified += (_, _) => _viewModel.OnCanvasLayoutModified();
        CncCanvas.GuideCurveCompleted += (_, pts) => _viewModel.OnGuideCurveDrawn(pts);
        CncCanvas.PartManualOrderClicked += (_, part) => _viewModel.OnPartManualOrderClicked(part);
        CncCanvas.ToolpathStepJumpRequested += (_, idx) => _viewModel.JumpToToolpathStep(idx);
        CncCanvas.StepDeltaKeyRequested += (_, delta) => _viewModel.StepByKeyboardDelta(delta);

        _viewModel.RequestFitToSheet += (_, _) => CncCanvas.FitToSheet();
        _viewModel.RequestZoomByFactor += (_, factor) => CncCanvas.ZoomByFactor(factor);
        _viewModel.RequestFocusPoint += (_, pt) => CncCanvas.FocusOnWorldPoint(pt);
    }
}
