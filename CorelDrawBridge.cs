using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Threading;
using System.Threading.Tasks;
using NestFlowCnc.Core.Geometry;
using NestFlowCnc.Core.Models;

namespace NestFlowCnc.Core.IO;

public sealed class CorelImportResult
{
    public List<PartDefinition> Parts { get; } = new();
    public string DocumentName { get; set; } = string.Empty;
    public string CorelVersion { get; set; } = string.Empty;
    public int ShapesProcessed { get; set; }
    public int SkippedShapes { get; set; }
    public bool UsedSelection { get; set; }
}

public sealed class CorelExportOptions
{
    public bool CreateRouteLayer { get; set; } = true;
    public bool ReorderCutZOrder { get; set; } = true;
    public bool DrawSheetFrames { get; set; } = true;
    public string RouteLayerName { get; set; } = "NestFlow_Route";
}

public sealed class CorelExportResult
{
    public int SheetsExported { get; set; }
    public int OriginalObjectsTransformed { get; set; }
    public int CopiesDuplicated { get; set; }
    public int NewCurvesDrawn { get; set; }
    public string DocumentName { get; set; } = string.Empty;
}

/// <summary>
/// Мост связи с открытым окном CorelDRAW (X7–2025) строго через позднее связывание (Late Binding COM)
/// без жёсткой привязки к VGCore.dll. Все COM-вызовы выполняются на выделенном STA-потоке с
/// детерминированным освобождением COM-ссылок через Marshal.FinalReleaseComObject.
/// </summary>
public sealed class CorelDrawBridge
{
    private const int CdrMillimeter = 3;
    private const int CdrCenter = 9;
    private const int CdrGroupShape = 7;
    private const int CdrCurveSegment = 1;

    private static readonly string[] ProgIds =
    {
        "CorelDRAW.Application",
        "CorelDRAW.Application.26",
        "CorelDRAW.Application.25",
        "CorelDRAW.Application.24",
        "CorelDRAW.Application.23",
        "CorelDRAW.Application.22",
        "CorelDRAW.Application.21",
        "CorelDRAW.Application.20",
        "CorelDRAW.Application.19",
        "CorelDRAW.Application.18",
        "CorelDRAW.Application.17"
    };

    [DllImport("ole32.dll", CharSet = CharSet.Unicode)]
    private static extern int CLSIDFromProgID(string lpszProgID, out Guid pclsid);

    [DllImport("oleaut32.dll")]
    private static extern int GetActiveObject(
        ref Guid rclsid,
        IntPtr pvReserved,
        [MarshalAs(UnmanagedType.IUnknown)] out object ppunk);

    public Task<CorelImportResult> ImportFromActiveCorelAsync(
        double chordToleranceMm = GeometryConstants.DefaultChordToleranceMm,
        CancellationToken ct = default)
    {
        return RunOnStaThreadAsync(() => ImportFromActiveCorelCore(chordToleranceMm, ct), ct);
    }

    public Task<CorelExportResult> ExportToActiveCorelAsync(
        IReadOnlyList<SheetModel> sheets,
        IReadOnlyList<ToolpathStep> activeSheetToolpath,
        CorelExportOptions options,
        CancellationToken ct = default)
    {
        return RunOnStaThreadAsync(() => ExportToActiveCorelCore(sheets, activeSheetToolpath, options, ct), ct);
    }

    private CorelImportResult ImportFromActiveCorelCore(double chordToleranceMm, CancellationToken ct)
    {
        using var bag = new ComReleaseBag();
        dynamic app = bag.Track(ConnectToRunningCorelDraw());

        dynamic? doc = bag.TrackNullable(GetActiveDocument(app));
        if (doc == null)
            throw new InvalidOperationException("В CorelDRAW не открыт ни один документ. Откройте макет и повторите попытку.");

        int prevUnit = CdrMillimeter;
        int prevRefPoint = CdrCenter;

        try
        {
            prevUnit = (int)doc.Unit;
            prevRefPoint = (int)doc.ReferencePoint;
            doc.Unit = CdrMillimeter;
            doc.ReferencePoint = CdrCenter;

            string docName = SafeGetString(() => (string)doc.Name, "CorelDocument");
            string version = SafeGetString(() => (string)app.Version, "CorelDRAW");

            dynamic selection = bag.Track(doc.SelectionRange);
            int selCount = (int)selection.Count;
            bool usedSelection = selCount > 0;

            var topShapes = new List<dynamic>();
            if (usedSelection)
            {
                for (int i = 1; i <= selCount; i++)
                    topShapes.Add(bag.Track(selection.Item(i)));
            }
            else
            {
                dynamic activeLayer = bag.Track(doc.ActiveLayer);
                dynamic layerShapes = bag.Track(activeLayer.Shapes);
                int layerCount = (int)layerShapes.Count;
                for (int i = 1; i <= layerCount; i++)
                    topShapes.Add(bag.Track(layerShapes.Item(i)));
            }

            if (topShapes.Count == 0)
                throw new InvalidOperationException("В CorelDRAW не выделено ни одного объекта, а активный слой пуст.");

            var rawContours = new List<Contour>();
            var contourOwners = new List<(Contour Contour, int TopStaticId)>();
            int skipped = 0;

            foreach (dynamic shape in topShapes)
            {
                ct.ThrowIfCancellationRequested();
                int topStaticId = SafeGetInt(() => (int)shape.StaticID, 0);
                int beforeCount = rawContours.Count;

                ExtractContoursRecursive(shape, topStaticId, chordToleranceMm, rawContours, bag);

                if (rawContours.Count == beforeCount)
                {
                    skipped++;
                }
                else
                {
                    for (int k = beforeCount; k < rawContours.Count; k++)
                        contourOwners.Add((rawContours[k], topStaticId));
                }
            }

            if (rawContours.Count == 0)
                throw new InvalidOperationException("Не удалось извлечь векторные контуры из выбранных объектов CorelDRAW.");

            var parts = ClipperBridge.BuildPartHierarchy(rawContours, Path.GetFileNameWithoutExtension(docName));
            AttachCorelStaticIds(parts, contourOwners);

            var result = new CorelImportResult
            {
                DocumentName = docName,
                CorelVersion = version,
                ShapesProcessed = topShapes.Count,
                SkippedShapes = skipped,
                UsedSelection = usedSelection
            };
            result.Parts.AddRange(parts);
            return result;
        }
        finally
        {
            TryInvoke(() => doc.Unit = prevUnit);
            TryInvoke(() => doc.ReferencePoint = prevRefPoint);
        }
    }

    private CorelExportResult ExportToActiveCorelCore(
        IReadOnlyList<SheetModel> sheets,
        IReadOnlyList<ToolpathStep> activeSheetToolpath,
        CorelExportOptions options,
        CancellationToken ct)
    {
        if (sheets.Count == 0)
            throw new InvalidOperationException("Нет листов для экспорта в CorelDRAW.");

        using var bag = new ComReleaseBag();
        dynamic app = bag.Track(ConnectToRunningCorelDraw());

        dynamic? doc = bag.TrackNullable(GetActiveDocument(app));
        if (doc == null)
            throw new InvalidOperationException("В CorelDRAW не открыт документ. Откройте исходный макет (или создайте новый) и повторите.");

        int prevUnit = (int)doc.Unit;
        int prevRefPoint = (int)doc.ReferencePoint;
        bool commandGroupStarted = false;
        bool prevOptimization = false;

        var result = new CorelExportResult
        {
            DocumentName = SafeGetString(() => (string)doc.Name, "CorelDocument")
        };

        try
        {
            prevOptimization = SafeGetBool(() => (bool)app.Optimization, false);
            TryInvoke(() => app.Optimization = true);

            doc.Unit = CdrMillimeter;
            doc.ReferencePoint = CdrCenter;
            doc.BeginCommandGroup("NestFlow CNC — Раскладка и маршрут");
            commandGroupStarted = true;

            var shapeIndex = BuildStaticIdLookup(doc, bag);
            var consumedOriginals = new HashSet<int>();

            dynamic basePage = bag.Track(doc.ActivePage);
            var targetPages = new List<dynamic> { basePage };

            for (int s = 1; s < sheets.Count; s++)
            {
                dynamic addedPage = bag.Track(doc.AddPages(1));
                targetPages.Add(addedPage);
            }

            for (int sIdx = 0; sIdx < sheets.Count; sIdx++)
            {
                ct.ThrowIfCancellationRequested();
                var sheet = sheets[sIdx];
                dynamic page = targetPages[sIdx];

                TryInvoke(() => page.Activate());
                TryInvoke(() =>
                {
                    page.SizeWidth = sheet.WidthMm;
                    page.SizeHeight = sheet.HeightMm;
                });

                dynamic cutLayer = bag.Track(page.ActiveLayer);

                var orderedPlacements = sheet.Placements
                    .OrderBy(p => p.CutOrderIndex <= 0 ? int.MaxValue : p.CutOrderIndex)
                    .ToList();

                var exportedShapesInCutOrder = new List<dynamic>();

                foreach (var placement in orderedPlacements)
                {
                    ct.ThrowIfCancellationRequested();
                    dynamic? placedShape = PlacePartInCorel(
                        app,
                        doc,
                        cutLayer,
                        placement,
                        shapeIndex,
                        consumedOriginals,
                        bag,
                        result);

                    if (placedShape != null)
                        exportedShapesInCutOrder.Add(placedShape);
                }

                if (options.ReorderCutZOrder && exportedShapesInCutOrder.Count > 1)
                {
                    foreach (dynamic shp in exportedShapesInCutOrder)
                    {
                        TryInvoke(() => shp.OrderToFront());
                    }
                }

                if (options.CreateRouteLayer)
                {
                    var stepsForPage = sIdx == 0 ? activeSheetToolpath : Array.Empty<ToolpathStep>();
                    CreateNonPrintableRouteLayer(page, sheet, orderedPlacements, stepsForPage, options, bag);
                }

                result.SheetsExported++;
            }

            return result;
        }
        finally
        {
            if (commandGroupStarted)
                TryInvoke(() => doc.EndCommandGroup());

            TryInvoke(() => doc.Unit = prevUnit);
            TryInvoke(() => doc.ReferencePoint = prevRefPoint);
            TryInvoke(() => app.Optimization = prevOptimization);
            TryInvoke(() => app.Refresh());
        }
    }

    private dynamic? PlacePartInCorel(
        dynamic app,
        dynamic doc,
        dynamic targetLayer,
        PartPlacement placement,
        Dictionary<int, dynamic> shapeIndex,
        HashSet<int> consumedOriginals,
        ComReleaseBag bag,
        CorelExportResult stats)
    {
        var def = placement.Definition;
        var staticIds = def.SourceCorelStaticIds.Count > 0
            ? def.SourceCorelStaticIds
            : (def.CorelStaticId.HasValue ? new List<int> { def.CorelStaticId.Value } : new List<int>());

        var matchedShapes = new List<dynamic>();
        foreach (int sid in staticIds)
        {
            if (shapeIndex.TryGetValue(sid, out dynamic? found) && found != null)
                matchedShapes.Add(found);
        }

        if (matchedShapes.Count == 0)
        {
            dynamic? drawn = DrawPartCurvesInCorel(app, doc, targetLayer, placement, bag);
            if (drawn != null) stats.NewCurvesDrawn++;
            return drawn;
        }

        bool isFirstUseOfOriginals = staticIds.All(id => !consumedOriginals.Contains(id));
        double origX = def.OriginalOriginMm.X;
        double origY = def.OriginalOriginMm.Y;
        double dx = placement.OffsetX - origX;
        double dy = placement.OffsetY - origY;

        dynamic workingShape;
        if (matchedShapes.Count == 1)
        {
            dynamic orig = matchedShapes[0];
            if (isFirstUseOfOriginals)
            {
                workingShape = orig;
                consumedOriginals.Add(staticIds[0]);
                stats.OriginalObjectsTransformed++;
            }
            else
            {
                workingShape = bag.Track(orig.Duplicate(0.0, 0.0));
                stats.CopiesDuplicated++;
            }
        }
        else
        {
            dynamic sr = bag.Track(app.CreateShapeRange());
            foreach (dynamic m in matchedShapes)
                sr.Add(m);

            if (isFirstUseOfOriginals)
            {
                workingShape = bag.Track(sr.Group());
                foreach (int sid in staticIds) consumedOriginals.Add(sid);
                shapeIndex[staticIds[0]] = workingShape;
                def.SourceCorelStaticIds = new List<int> { staticIds[0] };
                stats.OriginalObjectsTransformed++;
            }
            else
            {
                dynamic dupRange = bag.Track(sr.Duplicate(0.0, 0.0));
                workingShape = bag.Track(dupRange.Group());
                stats.CopiesDuplicated++;
            }
        }

        TryInvoke(() => workingShape.MoveToLayer(targetLayer));

        if (Math.Abs(placement.AngleDeg) > 1e-4)
        {
            TryInvoke(
                () => workingShape.RotateEx(placement.AngleDeg, origX, origY),
                fallback: () => workingShape.Rotate(placement.AngleDeg));
        }

        if (Math.Abs(dx) > 1e-4 || Math.Abs(dy) > 1e-4)
        {
            workingShape.Move(dx, dy);
        }

        return workingShape;
    }

    private static dynamic? DrawPartCurvesInCorel(
        dynamic app,
        dynamic doc,
        dynamic layer,
        PartPlacement placement,
        ComReleaseBag bag)
    {
        dynamic curve = bag.Track(app.CreateCurve(doc));

        void AppendLoop(IReadOnlyList<Point2D> pts, bool closed)
        {
            if (pts.Count < 2) return;
            dynamic sp = bag.Track(curve.CreateSubPath(pts[0].X, pts[0].Y));
            for (int i = 1; i < pts.Count; i++)
                sp.AppendLineSegment(pts[i].X, pts[i].Y);
            if (closed)
                sp.Closed = true;
        }

        foreach (var hole in placement.GetWorldHolePoints())
            AppendLoop(hole, true);

        AppendLoop(placement.GetWorldOuterPoints(), placement.Definition.OuterContour.IsClosed);

        dynamic shape = bag.Track(layer.CreateCurve(curve));
        TryInvoke(() => shape.Name = $"{placement.Definition.Name}_#{placement.CutOrderIndex}");
        return shape;
    }

    private static void CreateNonPrintableRouteLayer(
        dynamic page,
        SheetModel sheet,
        List<PartPlacement> orderedPlacements,
        IReadOnlyList<ToolpathStep> steps,
        CorelExportOptions options,
        ComReleaseBag bag)
    {
        try
        {
            dynamic? routeLayer = null;
            dynamic layers = bag.Track(page.Layers);
            int lCount = (int)layers.Count;
            for (int i = 1; i <= lCount; i++)
            {
                dynamic existing = bag.Track(layers.Item(i));
                if (string.Equals((string)existing.Name, options.RouteLayerName, StringComparison.OrdinalIgnoreCase))
                {
                    routeLayer = existing;
                    break;
                }
            }

            if (routeLayer == null)
            {
                routeLayer = bag.Track(page.CreateLayer(options.RouteLayerName));
            }
            else
            {
                TryInvoke(() => routeLayer.Shapes.All().Delete());
            }

            TryInvoke(() => routeLayer.Printable = false);
            TryInvoke(() => routeLayer.Editable = true);
            TryInvoke(() => routeLayer.Visible = true);

            if (options.DrawSheetFrames)
            {
                dynamic rectSheet = bag.Track(routeLayer.CreateRectangle2(0.0, 0.0, sheet.WidthMm, sheet.HeightMm));
                TryInvoke(() => rectSheet.Name = $"Sheet_{sheet.Index + 1}_Frame");

                var ub = sheet.UsableBounds;
                if (ub.Width > 1 && ub.Height > 1)
                {
                    dynamic rectUsable = bag.Track(routeLayer.CreateRectangle2(ub.MinX, ub.MinY, ub.Width, ub.Height));
                    TryInvoke(() => rectUsable.Name = "Usable_Area");
                }
            }

            foreach (var p in orderedPlacements)
            {
                var c = p.GetWorldBounds().Center;
                TryInvoke(() =>
                {
                    dynamic txt = bag.Track(routeLayer.CreateArtisticText(c.X, c.Y, $"#{p.CutOrderIndex}"));
                    txt.Text.Story.Size = 24;
                });
            }

            if (steps.Count > 0)
            {
                foreach (var step in steps)
                {
                    if (step.RapidFromPreviousMm > 1.0)
                    {
                        TryInvoke(() =>
                        {
                            dynamic line = bag.Track(routeLayer.CreateLineSegment(
                                step.RapidStartPoint.X, step.RapidStartPoint.Y,
                                step.EntryPoint.X, step.EntryPoint.Y));
                            line.Name = $"Rapid_{step.StepIndex + 1}";
                        });
                    }
                }
            }
        }
        catch
        {
            // Ошибки вспомогательного слоя визуализации не прерывают основной экспорт деталей
        }
    }

    private static void ExtractContoursRecursive(
        dynamic shape,
        int topStaticId,
        double chordToleranceMm,
        List<Contour> output,
        ComReleaseBag bag)
    {
        int shapeType = SafeGetInt(() => (int)shape.Type, 0);
        if (shapeType == CdrGroupShape)
        {
            dynamic childShapes = bag.Track(shape.Shapes);
            int count = (int)childShapes.Count;
            for (int i = 1; i <= count; i++)
            {
                dynamic child = bag.Track(childShapes.Item(i));
                ExtractContoursRecursive(child, topStaticId, chordToleranceMm, output, bag);
            }
            return;
        }

        dynamic? curve = null;
        try { curve = bag.TrackNullable(shape.DisplayCurve); } catch { }
        if (curve == null)
        {
            try { curve = bag.TrackNullable(shape.Curve); } catch { }
        }
        if (curve == null) return;

        dynamic subPaths = bag.Track(curve.SubPaths);
        int spCount = (int)subPaths.Count;

        for (int spIdx = 1; spIdx <= spCount; spIdx++)
        {
            dynamic sp = bag.Track(subPaths.Item(spIdx));
            bool isClosed = SafeGetBool(() => (bool)sp.Closed, false);
            dynamic segs = bag.Track(sp.Segments);
            int segCount = (int)segs.Count;
            if (segCount == 0) continue;

            var pts = new List<Point2D>();
            for (int s = 1; s <= segCount; s++)
            {
                dynamic seg = bag.Track(segs.Item(s));
                dynamic startNode = bag.Track(seg.StartNode);
                dynamic endNode = bag.Track(seg.EndNode);

                var p0 = new Point2D((double)startNode.PositionX, (double)startNode.PositionY);
                var p3 = new Point2D((double)endNode.PositionX, (double)endNode.PositionY);

                if (pts.Count == 0)
                    pts.Add(p0);

                int segType = SafeGetInt(() => (int)seg.Type, 0);
                if (segType == CdrCurveSegment)
                {
                    var p1 = new Point2D((double)seg.StartingControlPointX, (double)seg.StartingControlPointY);
                    var p2 = new Point2D((double)seg.EndingControlPointX, (double)seg.EndingControlPointY);
                    SvgService.FlattenCubicBezier(p0, p1, p2, p3, pts, chordToleranceMm);
                }
                else
                {
                    pts.Add(p3);
                }
            }

            if (isClosed && pts.Count > 2 && pts[0].DistanceSquaredTo(pts[^1]) <= 1e-6)
                pts.RemoveAt(pts.Count - 1);

            if (pts.Count >= 2)
            {
                output.Add(new Contour
                {
                    Points = pts,
                    IsClosed = isClosed,
                    CorelStaticId = topStaticId
                });
            }
        }
    }

    private static void AttachCorelStaticIds(
        List<PartDefinition> parts,
        List<(Contour Contour, int TopStaticId)> contourOwners)
    {
        foreach (var part in parts)
        {
            var worldOuter = part.OuterContour.GetTransformedPoints(new Transform2D(part.OriginalOriginMm.X, part.OriginalOriginMm.Y, 0));
            var worldContour = new Contour { Points = worldOuter, IsClosed = true };
            var worldBounds = worldContour.GetBounds().Inflate(0.5);

            var ids = new HashSet<int>();
            foreach (var (raw, sid) in contourOwners)
            {
                if (sid <= 0 || raw.Points.Count == 0) continue;
                var probe = raw.Points[0];
                if (!worldBounds.Contains(probe)) continue;

                bool onBorder = worldOuter.Any(p => p.DistanceSquaredTo(probe) <= 0.25);
                if (onBorder || worldContour.ContainsPoint(probe))
                {
                    ids.Add(sid);
                }
            }

            if (ids.Count > 0)
            {
                part.SourceCorelStaticIds = ids.ToList();
                part.CorelStaticId = part.SourceCorelStaticIds[0];
            }
        }
    }

    private static Dictionary<int, dynamic> BuildStaticIdLookup(dynamic doc, ComReleaseBag bag)
    {
        var map = new Dictionary<int, dynamic>();
        dynamic pages = bag.Track(doc.Pages);
        int pageCount = (int)pages.Count;

        for (int p = 1; p <= pageCount; p++)
        {
            dynamic page = bag.Track(pages.Item(p));
            dynamic layers = bag.Track(page.Layers);
            int layerCount = (int)layers.Count;

            for (int l = 1; l <= layerCount; l++)
            {
                dynamic layer = bag.Track(layers.Item(l));
                dynamic shapes = bag.Track(layer.Shapes);
                int sCount = (int)shapes.Count;

                for (int s = 1; s <= sCount; s++)
                {
                    dynamic shp = bag.Track(shapes.Item(s));
                    int sid = SafeGetInt(() => (int)shp.StaticID, 0);
                    if (sid > 0 && !map.ContainsKey(sid))
                        map[sid] = shp;
                }
            }
        }

        return map;
    }

    private static object ConnectToRunningCorelDraw()
    {
        foreach (string progId in ProgIds)
        {
            if (CLSIDFromProgID(progId, out Guid clsid) != 0)
                continue;

            int hr = GetActiveObject(ref clsid, IntPtr.Zero, out object obj);
            if (hr == 0 && obj != null)
                return obj;
        }

        throw new InvalidOperationException(
            "Запущенный экземпляр CorelDRAW не найден.\n" +
            "Откройте CorelDRAW (версии X7–2025) с нужным макетом, выделите детали и повторите попытку.\n" +
            "(Если CorelDRAW запущен от имени администратора, запустите NestFlow CNC с теми же правами.)");
    }

    private static object? GetActiveDocument(dynamic app)
    {
        try
        {
            return app.ActiveDocument;
        }
        catch
        {
            return null;
        }
    }

    private static Task<T> RunOnStaThreadAsync<T>(Func<T> action, CancellationToken ct)
    {
        var tcs = new TaskCompletionSource<T>(TaskCreationOptions.RunContinuationsAsynchronously);

        var thread = new Thread(() =>
        {
            try
            {
                ct.ThrowIfCancellationRequested();
                T res = action();
                tcs.TrySetResult(res);
            }
            catch (OperationCanceledException)
            {
                tcs.TrySetCanceled(ct);
            }
            catch (Exception ex)
            {
                tcs.TrySetException(ex);
            }
        })
        {
            IsBackground = true,
            Name = "NestFlow-CorelCOM-STA"
        };

        thread.SetApartmentState(ApartmentState.STA);
        thread.Start();

        return tcs.Task;
    }

    private static void TryInvoke(Action primary, Action? fallback = null)
    {
        try
        {
            primary();
        }
        catch
        {
            if (fallback != null)
            {
                try { fallback(); } catch { }
            }
        }
    }

    private static int SafeGetInt(Func<int> getter, int fallback)
    {
        try { return getter(); } catch { return fallback; }
    }

    private static bool SafeGetBool(Func<bool> getter, bool fallback)
    {
        try { return getter(); } catch { return fallback; }
    }

    private static string SafeGetString(Func<string> getter, string fallback)
    {
        try { return getter() ?? fallback; } catch { return fallback; }
    }

    private sealed class ComReleaseBag : IDisposable
    {
        private readonly List<object> _objects = new();

        public dynamic Track(object comObj)
        {
            if (comObj != null && Marshal.IsComObject(comObj))
                _objects.Add(comObj);
            return comObj!;
        }

        public dynamic? TrackNullable(object? comObj)
        {
            if (comObj != null && Marshal.IsComObject(comObj))
                _objects.Add(comObj);
            return comObj;
        }

        public void Dispose()
        {
            for (int i = _objects.Count - 1; i >= 0; i--)
            {
                try
                {
                    if (Marshal.IsComObject(_objects[i]))
                        Marshal.FinalReleaseComObject(_objects[i]);
                }
                catch
                {
                }
            }
            _objects.Clear();
        }
    }
}
