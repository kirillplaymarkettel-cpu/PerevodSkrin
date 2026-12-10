using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Text;
using netDxf;
using netDxf.Entities;
using netDxf.Header;
using netDxf.Tables;
using netDxf.Units;
using NestFlowCnc.Core.Geometry;
using NestFlowCnc.Core.Models;

namespace NestFlowCnc.Core.IO;

public enum DxfExportVersion
{
    AutoCad2000,
    AutoCadR12
}

public sealed class DxfImportResult
{
    public List<PartDefinition> Parts { get; } = new();
    public int RawContoursCount { get; set; }
    public int OpenContoursCount { get; set; }
    public string FormatDetected { get; set; } = "DXF";
}

public sealed class DxfService
{
    private readonly double _chordToleranceMm;
    private readonly double _stitchToleranceMm;

    public DxfService(
        double chordToleranceMm = GeometryConstants.DefaultChordToleranceMm,
        double stitchToleranceMm = GeometryConstants.DefaultStitchToleranceMm)
    {
        _chordToleranceMm = Math.Max(0.005, chordToleranceMm);
        _stitchToleranceMm = Math.Max(0.001, stitchToleranceMm);
    }

    public DxfImportResult Import(string filePath)
    {
        if (!File.Exists(filePath))
            throw new FileNotFoundException("DXF-файл не найден.", filePath);

        List<Contour> contours;
        string formatInfo;

        DxfVersion version = DxfDocument.CheckDxfFileVersion(filePath, out bool isBinary);
        if (version >= DxfVersion.AutoCad2000)
        {
            var doc = DxfDocument.Load(filePath)
                ?? throw new InvalidDataException("Не удалось разобрать DXF-документ через netDxf.");
            contours = ExtractContoursFromNetDxf(doc);
            formatInfo = $"DXF {version} ({(isBinary ? "Binary" : "ASCII")}, netDxf)";
        }
        else
        {
            if (isBinary)
                throw new NotSupportedException("Бинарный DXF версии ниже AutoCAD 2000 не поддерживается. Сохраните файл в ASCII DXF.");

            contours = ParseLegacyAsciiDxf(filePath);
            formatInfo = $"DXF {version} (ASCII R12/R14 Parser)";
        }

        var stitched = StitchOpenChains(contours, _stitchToleranceMm);
        var parts = ClipperBridge.BuildPartHierarchy(stitched, Path.GetFileNameWithoutExtension(filePath));

        var result = new DxfImportResult
        {
            RawContoursCount = stitched.Count,
            OpenContoursCount = stitched.Count(c => !c.IsClosed),
            FormatDetected = formatInfo
        };
        result.Parts.AddRange(parts);
        return result;
    }

    public void ExportSheet(string filePath, SheetModel sheet, DxfExportVersion exportVersion = DxfExportVersion.AutoCad2000)
    {
        if (exportVersion == DxfExportVersion.AutoCadR12)
        {
            ExportSheetAsR12Ascii(filePath, sheet);
            return;
        }

        var doc = new DxfDocument(DxfVersion.AutoCad2000);
        doc.DrawingVariables.InsUnits = DrawingUnits.Millimeters;

        var layerSheet = new Layer("SHEET_FRAME") { Color = AciColor.Default };
        var layerOuter = new Layer("OUTER_CONTOURS") { Color = AciColor.Cyan };
        var layerHoles = new Layer("INNER_HOLES") { Color = AciColor.Yellow };
        var layerKeepOut = new Layer("KEEP_OUT") { Color = AciColor.Red };

        if (sheet.RemnantBoundary is { Points.Count: >= 3 })
        {
            AddPolyline(doc, sheet.RemnantBoundary.Points, true, layerSheet);
        }
        else
        {
            var frame = new List<Point2D>
            {
                new(0, 0),
                new(sheet.WidthMm, 0),
                new(sheet.WidthMm, sheet.HeightMm),
                new(0, sheet.HeightMm)
            };
            AddPolyline(doc, frame, true, layerSheet);
        }

        foreach (var zone in sheet.KeepOutZones)
        {
            AddPolyline(doc, zone.ToPolygon(), true, layerKeepOut);
        }

        var ordered = sheet.Placements
            .OrderBy(p => p.CutOrderIndex <= 0 ? int.MaxValue : p.CutOrderIndex)
            .ToList();

        foreach (var placement in ordered)
        {
            foreach (var holePts in placement.GetWorldHolePoints())
            {
                AddPolyline(doc, holePts, true, layerHoles);
            }

            AddPolyline(doc, placement.GetWorldOuterPoints(), placement.Definition.OuterContour.IsClosed, layerOuter);
        }

        doc.Save(filePath);
    }

    private static void AddPolyline(DxfDocument doc, List<Point2D> pts, bool isClosed, Layer layer)
    {
        if (pts.Count < 2) return;
        var vertices = pts.Select(p => new Vector2(p.X, p.Y));
        var poly = new Polyline2D(vertices, isClosed) { Layer = layer };
        doc.Entities.Add(poly);
    }

    private static void ExportSheetAsR12Ascii(string filePath, SheetModel sheet)
    {
        var inv = CultureInfo.InvariantCulture;
        var sb = new StringBuilder(32768);

        sb.AppendLine("0");
        sb.AppendLine("SECTION");
        sb.AppendLine("2");
        sb.AppendLine("HEADER");
        sb.AppendLine("9");
        sb.AppendLine("$ACADVER");
        sb.AppendLine("1");
        sb.AppendLine("AC1009");
        sb.AppendLine("9");
        sb.AppendLine("$INSUNITS");
        sb.AppendLine("70");
        sb.AppendLine("4");
        sb.AppendLine("0");
        sb.AppendLine("ENDSEC");

        sb.AppendLine("0");
        sb.AppendLine("SECTION");
        sb.AppendLine("2");
        sb.AppendLine("ENTITIES");

        void WriteR12Polyline(IReadOnlyList<Point2D> pts, bool isClosed, string layerName, int colorIndex)
        {
            if (pts.Count < 2) return;
            sb.AppendLine("0");
            sb.AppendLine("POLYLINE");
            sb.AppendLine("8");
            sb.AppendLine(layerName);
            sb.AppendLine("62");
            sb.AppendLine(colorIndex.ToString(inv));
            sb.AppendLine("66");
            sb.AppendLine("1");
            sb.AppendLine("70");
            sb.AppendLine(isClosed ? "1" : "0");

            foreach (var p in pts)
            {
                sb.AppendLine("0");
                sb.AppendLine("VERTEX");
                sb.AppendLine("8");
                sb.AppendLine(layerName);
                sb.AppendLine("10");
                sb.AppendLine(p.X.ToString("0.####", inv));
                sb.AppendLine("20");
                sb.AppendLine(p.Y.ToString("0.####", inv));
                sb.AppendLine("30");
                sb.AppendLine("0.0");
            }

            sb.AppendLine("0");
            sb.AppendLine("SEQEND");
            sb.AppendLine("8");
            sb.AppendLine(layerName);
        }

        if (sheet.RemnantBoundary is { Points.Count: >= 3 })
        {
            WriteR12Polyline(sheet.RemnantBoundary.Points, true, "SHEET_FRAME", 7);
        }
        else
        {
            WriteR12Polyline(new[]
            {
                new Point2D(0, 0),
                new Point2D(sheet.WidthMm, 0),
                new Point2D(sheet.WidthMm, sheet.HeightMm),
                new Point2D(0, sheet.HeightMm)
            }, true, "SHEET_FRAME", 7);
        }

        foreach (var zone in sheet.KeepOutZones)
        {
            WriteR12Polyline(zone.ToPolygon(), true, "KEEP_OUT", 1);
        }

        var ordered = sheet.Placements
            .OrderBy(p => p.CutOrderIndex <= 0 ? int.MaxValue : p.CutOrderIndex);

        foreach (var placement in ordered)
        {
            foreach (var holePts in placement.GetWorldHolePoints())
            {
                WriteR12Polyline(holePts, true, "INNER_HOLES", 2);
            }
            WriteR12Polyline(placement.GetWorldOuterPoints(), placement.Definition.OuterContour.IsClosed, "OUTER_CONTOURS", 4);
        }

        sb.AppendLine("0");
        sb.AppendLine("ENDSEC");
        sb.AppendLine("0");
        sb.AppendLine("EOF");

        File.WriteAllText(filePath, sb.ToString(), Encoding.ASCII);
    }

    private List<Contour> ExtractContoursFromNetDxf(DxfDocument doc)
    {
        var raw = new List<Contour>();
        foreach (var entity in doc.Entities.All)
        {
            ExtractEntity(entity, raw);
        }
        return raw;
    }

    private void ExtractEntity(EntityObject entity, List<Contour> output)
    {
        string layerName = entity.Layer?.Name ?? "0";

        switch (entity)
        {
            case Line line:
                output.Add(new Contour
                {
                    Points = new List<Point2D>
                    {
                        new(line.StartPoint.X, line.StartPoint.Y),
                        new(line.EndPoint.X, line.EndPoint.Y)
                    },
                    IsClosed = false,
                    SourceLayer = layerName
                });
                break;

            case Polyline2D poly2D:
                output.Add(ConvertPolyline2D(poly2D, layerName));
                break;

            case Polyline3D poly3D:
                if (poly3D.Vertexes.Count >= 2)
                {
                    var pts = poly3D.Vertexes.Select(v => new Point2D(v.X, v.Y)).ToList();
                    output.Add(new Contour
                    {
                        Points = RemoveConsecutiveDuplicates(pts),
                        IsClosed = poly3D.IsClosed,
                        SourceLayer = layerName
                    });
                }
                break;

            case Circle circle:
                output.Add(new Contour
                {
                    Points = SampleArc(circle.Center.X, circle.Center.Y, circle.Radius, 0, 360, true),
                    IsClosed = true,
                    SourceLayer = layerName
                });
                break;

            case Arc arc:
                output.Add(new Contour
                {
                    Points = SampleArc(arc.Center.X, arc.Center.Y, arc.Radius, arc.StartAngle, arc.EndAngle, false),
                    IsClosed = false,
                    SourceLayer = layerName
                });
                break;

            case Ellipse ellipse:
                output.Add(new Contour
                {
                    Points = SampleEllipse(
                        ellipse.Center.X, ellipse.Center.Y,
                        ellipse.MajorAxis * 0.5, ellipse.MinorAxis * 0.5,
                        ellipse.Rotation, ellipse.StartAngle, ellipse.EndAngle, ellipse.IsFullEllipse),
                    IsClosed = ellipse.IsFullEllipse,
                    SourceLayer = layerName
                });
                break;

            case Spline spline:
                var splinePts = spline.PolygonalVertexes(CalculateSplineSegments(spline))
                    .Select(v => new Point2D(v.X, v.Y))
                    .ToList();
                if (splinePts.Count >= 2)
                {
                    bool closed = spline.IsClosed || splinePts[0].DistanceTo(splinePts[^1]) <= _stitchToleranceMm;
                    if (closed && splinePts.Count > 2 && splinePts[0].DistanceTo(splinePts[^1]) <= _stitchToleranceMm)
                        splinePts.RemoveAt(splinePts.Count - 1);

                    output.Add(new Contour
                    {
                        Points = RemoveConsecutiveDuplicates(splinePts),
                        IsClosed = closed,
                        SourceLayer = layerName
                    });
                }
                break;

            case Insert insert:
                foreach (var child in insert.Explode())
                {
                    ExtractEntity(child, output);
                }
                break;
        }
    }

    private Contour ConvertPolyline2D(Polyline2D poly, string layerName)
    {
        var pts = new List<Point2D>();
        var verts = poly.Vertexes;
        if (verts.Count == 0)
            return new Contour { IsClosed = poly.IsClosed, SourceLayer = layerName };

        int segCount = poly.IsClosed ? verts.Count : verts.Count - 1;
        for (int i = 0; i < segCount; i++)
        {
            var v1 = verts[i];
            var v2 = verts[(i + 1) % verts.Count];
            var p1 = new Point2D(v1.Position.X, v1.Position.Y);
            var p2 = new Point2D(v2.Position.X, v2.Position.Y);

            if (Math.Abs(v1.Bulge) < 1e-7)
                pts.Add(p1);
            else
                AppendBulgeSegment(pts, p1, p2, v1.Bulge);
        }

        if (!poly.IsClosed)
        {
            var last = verts[^1];
            pts.Add(new Point2D(last.Position.X, last.Position.Y));
        }

        return new Contour
        {
            Points = RemoveConsecutiveDuplicates(pts),
            IsClosed = poly.IsClosed,
            SourceLayer = layerName
        };
    }

    private void AppendBulgeSegment(List<Point2D> target, Point2D p1, Point2D p2, double bulge)
    {
        double chord = p1.DistanceTo(p2);
        if (chord < 1e-6)
        {
            target.Add(p1);
            return;
        }

        double theta = 4.0 * Math.Atan(bulge);
        double halfTheta = theta * 0.5;
        double sinHalf = Math.Sin(halfTheta);
        if (Math.Abs(sinHalf) < 1e-9)
        {
            target.Add(p1);
            return;
        }

        double radius = Math.Abs(chord / (2.0 * sinHalf));
        double sagittaFactor = (1.0 - bulge * bulge) / (2.0 * bulge);
        double mx = (p1.X + p2.X) * 0.5;
        double my = (p1.Y + p2.Y) * 0.5;
        double dx = p2.X - p1.X;
        double dy = p2.Y - p1.Y;

        double cx = mx - dy * 0.5 * sagittaFactor;
        double cy = my + dx * 0.5 * sagittaFactor;

        double startAngle = Math.Atan2(p1.Y - cy, p1.X - cx);
        int steps = ComputeArcSteps(radius, Math.Abs(theta));

        for (int s = 0; s < steps; s++)
        {
            double a = startAngle + theta * (s / (double)steps);
            target.Add(new Point2D(cx + radius * Math.Cos(a), cy + radius * Math.Sin(a)));
        }
    }

    private List<Point2D> SampleArc(double cx, double cy, double radius, double startDeg, double endDeg, bool fullCircle)
    {
        var pts = new List<Point2D>();
        if (radius <= 1e-6) return pts;

        double sweepDeg = fullCircle ? 360.0 : endDeg - startDeg;
        if (!fullCircle && sweepDeg <= 0)
            sweepDeg += 360.0;

        double startRad = startDeg * (Math.PI / 180.0);
        double sweepRad = sweepDeg * (Math.PI / 180.0);
        int steps = ComputeArcSteps(radius, Math.Abs(sweepRad));

        int count = fullCircle ? steps : steps + 1;
        for (int i = 0; i < count; i++)
        {
            double a = startRad + sweepRad * (i / (double)steps);
            pts.Add(new Point2D(cx + radius * Math.Cos(a), cy + radius * Math.Sin(a)));
        }

        return pts;
    }

    private List<Point2D> SampleEllipse(
        double cx, double cy,
        double rx, double ry,
        double rotationDeg,
        double startDeg, double endDeg,
        bool fullEllipse)
    {
        var pts = new List<Point2D>();
        double maxR = Math.Max(rx, ry);
        if (maxR <= 1e-6) return pts;

        double sweepDeg = fullEllipse ? 360.0 : endDeg - startDeg;
        if (!fullEllipse && sweepDeg <= 0)
            sweepDeg += 360.0;

        double rotRad = rotationDeg * (Math.PI / 180.0);
        double cosRot = Math.Cos(rotRad);
        double sinRot = Math.Sin(rotRad);

        double startRad = startDeg * (Math.PI / 180.0);
        double sweepRad = sweepDeg * (Math.PI / 180.0);
        int steps = ComputeArcSteps(maxR, Math.Abs(sweepRad));
        int count = fullEllipse ? steps : steps + 1;

        for (int i = 0; i < count; i++)
        {
            double t = startRad + sweepRad * (i / (double)steps);
            double lx = rx * Math.Cos(t);
            double ly = ry * Math.Sin(t);
            pts.Add(new Point2D(
                cx + lx * cosRot - ly * sinRot,
                cy + lx * sinRot + ly * cosRot));
        }

        return pts;
    }

    private int ComputeArcSteps(double radius, double sweepRad)
    {
        if (radius <= _chordToleranceMm)
            return Math.Max(8, (int)Math.Ceiling(sweepRad / (Math.PI / 4.0)));

        double cosVal = Math.Clamp(1.0 - (_chordToleranceMm / radius), -1.0, 1.0);
        double maxAngleStep = 2.0 * Math.Acos(cosVal);
        if (maxAngleStep < 1e-4) maxAngleStep = 1e-4;

        int steps = (int)Math.Ceiling(sweepRad / maxAngleStep);
        return Math.Clamp(steps, 6, 720);
    }

    private int CalculateSplineSegments(Spline spline)
    {
        int controlCount = Math.Max(4, spline.ControlPoints.Count());
        int precision = (int)Math.Clamp(controlCount * (0.5 / _chordToleranceMm), 32, 512);
        return precision;
    }

    private List<Contour> ParseLegacyAsciiDxf(string filePath)
    {
        var lines = File.ReadAllLines(filePath);
        var pairs = new List<(int Code, string Value)>(lines.Length / 2);
        for (int i = 0; i + 1 < lines.Length; i += 2)
        {
            if (int.TryParse(lines[i].Trim(), NumberStyles.Integer, CultureInfo.InvariantCulture, out int code))
            {
                pairs.Add((code, lines[i + 1].Trim()));
            }
        }

        var contours = new List<Contour>();
        bool inEntities = false;
        int idx = 0;

        while (idx < pairs.Count)
        {
            var (code, val) = pairs[idx];
            if (code == 0 && val == "SECTION" && idx + 1 < pairs.Count && pairs[idx + 1].Code == 2)
            {
                inEntities = pairs[idx + 1].Value.Equals("ENTITIES", StringComparison.OrdinalIgnoreCase);
                idx += 2;
                continue;
            }
            if (code == 0 && val == "ENDSEC")
            {
                inEntities = false;
                idx++;
                continue;
            }

            if (!inEntities || code != 0)
            {
                idx++;
                continue;
            }

            string entityType = val.ToUpperInvariant();
            idx++;

            switch (entityType)
            {
                case "LINE":
                    idx = ReadLegacyLine(pairs, idx, contours);
                    break;
                case "CIRCLE":
                    idx = ReadLegacyCircle(pairs, idx, contours);
                    break;
                case "ARC":
                    idx = ReadLegacyArc(pairs, idx, contours);
                    break;
                case "LWPOLYLINE":
                    idx = ReadLegacyLwPolyline(pairs, idx, contours);
                    break;
                case "POLYLINE":
                    idx = ReadLegacyPolyline(pairs, idx, contours);
                    break;
                default:
                    while (idx < pairs.Count && pairs[idx].Code != 0) idx++;
                    break;
            }
        }

        return contours;
    }

    private static double ParseDouble(string s) =>
        double.TryParse(s, NumberStyles.Float, CultureInfo.InvariantCulture, out double v) ? v : 0.0;

    private static int ParseInt(string s) =>
        int.TryParse(s, NumberStyles.Integer, CultureInfo.InvariantCulture, out int v) ? v : 0;

    private static int ReadLegacyLine(List<(int Code, string Value)> pairs, int idx, List<Contour> output)
    {
        double x1 = 0, y1 = 0, x2 = 0, y2 = 0;
        string layer = "0";

        while (idx < pairs.Count && pairs[idx].Code != 0)
        {
            var (c, v) = pairs[idx++];
            switch (c)
            {
                case 8: layer = v; break;
                case 10: x1 = ParseDouble(v); break;
                case 20: y1 = ParseDouble(v); break;
                case 11: x2 = ParseDouble(v); break;
                case 21: y2 = ParseDouble(v); break;
            }
        }

        output.Add(new Contour
        {
            Points = new List<Point2D> { new(x1, y1), new(x2, y2) },
            IsClosed = false,
            SourceLayer = layer
        });
        return idx;
    }

    private int ReadLegacyCircle(List<(int Code, string Value)> pairs, int idx, List<Contour> output)
    {
        double cx = 0, cy = 0, r = 0;
        string layer = "0";

        while (idx < pairs.Count && pairs[idx].Code != 0)
        {
            var (c, v) = pairs[idx++];
            switch (c)
            {
                case 8: layer = v; break;
                case 10: cx = ParseDouble(v); break;
                case 20: cy = ParseDouble(v); break;
                case 40: r = ParseDouble(v); break;
            }
        }

        if (r > 1e-6)
        {
            output.Add(new Contour
            {
                Points = SampleArc(cx, cy, r, 0, 360, true),
                IsClosed = true,
                SourceLayer = layer
            });
        }
        return idx;
    }

    private int ReadLegacyArc(List<(int Code, string Value)> pairs, int idx, List<Contour> output)
    {
        double cx = 0, cy = 0, r = 0, sa = 0, ea = 0;
        string layer = "0";

        while (idx < pairs.Count && pairs[idx].Code != 0)
        {
            var (c, v) = pairs[idx++];
            switch (c)
            {
                case 8: layer = v; break;
                case 10: cx = ParseDouble(v); break;
                case 20: cy = ParseDouble(v); break;
                case 40: r = ParseDouble(v); break;
                case 50: sa = ParseDouble(v); break;
                case 51: ea = ParseDouble(v); break;
            }
        }

        if (r > 1e-6)
        {
            output.Add(new Contour
            {
                Points = SampleArc(cx, cy, r, sa, ea, false),
                IsClosed = false,
                SourceLayer = layer
            });
        }
        return idx;
    }

    private int ReadLegacyLwPolyline(List<(int Code, string Value)> pairs, int idx, List<Contour> output)
    {
        string layer = "0";
        bool isClosed = false;
        var rawVerts = new List<(double X, double Y, double Bulge)>();
        double curX = 0, curY = 0, curBulge = 0;
        bool hasX = false;

        while (idx < pairs.Count && pairs[idx].Code != 0)
        {
            var (c, v) = pairs[idx++];
            switch (c)
            {
                case 8: layer = v; break;
                case 70: isClosed = (ParseInt(v) & 1) != 0; break;
                case 10:
                    if (hasX)
                    {
                        rawVerts.Add((curX, curY, curBulge));
                        curBulge = 0;
                    }
                    curX = ParseDouble(v);
                    hasX = true;
                    break;
                case 20: curY = ParseDouble(v); break;
                case 42: curBulge = ParseDouble(v); break;
            }
        }

        if (hasX)
            rawVerts.Add((curX, curY, curBulge));

        EmitRawPolyline(rawVerts, isClosed, layer, output);
        return idx;
    }

    private int ReadLegacyPolyline(List<(int Code, string Value)> pairs, int idx, List<Contour> output)
    {
        string layer = "0";
        bool isClosed = false;
        while (idx < pairs.Count && pairs[idx].Code != 0)
        {
            var (c, v) = pairs[idx++];
            switch (c)
            {
                case 8: layer = v; break;
                case 70: isClosed = (ParseInt(v) & 1) != 0; break;
            }
        }

        var rawVerts = new List<(double X, double Y, double Bulge)>();
        while (idx < pairs.Count)
        {
            if (pairs[idx].Code == 0 && pairs[idx].Value.Equals("VERTEX", StringComparison.OrdinalIgnoreCase))
            {
                idx++;
                double vx = 0, vy = 0, bulge = 0;
                while (idx < pairs.Count && pairs[idx].Code != 0)
                {
                    var (c, v) = pairs[idx++];
                    switch (c)
                    {
                        case 10: vx = ParseDouble(v); break;
                        case 20: vy = ParseDouble(v); break;
                        case 42: bulge = ParseDouble(v); break;
                    }
                }
                rawVerts.Add((vx, vy, bulge));
            }
            else if (pairs[idx].Code == 0 && pairs[idx].Value.Equals("SEQEND", StringComparison.OrdinalIgnoreCase))
            {
                idx++;
                while (idx < pairs.Count && pairs[idx].Code != 0) idx++;
                break;
            }
            else
            {
                break;
            }
        }

        EmitRawPolyline(rawVerts, isClosed, layer, output);
        return idx;
    }

    private void EmitRawPolyline(List<(double X, double Y, double Bulge)> verts, bool isClosed, string layer, List<Contour> output)
    {
        if (verts.Count < 2) return;
        var pts = new List<Point2D>();
        int segCount = isClosed ? verts.Count : verts.Count - 1;
        for (int i = 0; i < segCount; i++)
        {
            var v1 = verts[i];
            var v2 = verts[(i + 1) % verts.Count];
            var p1 = new Point2D(v1.X, v1.Y);
            var p2 = new Point2D(v2.X, v2.Y);

            if (Math.Abs(v1.Bulge) < 1e-7)
                pts.Add(p1);
            else
                AppendBulgeSegment(pts, p1, p2, v1.Bulge);
        }

        if (!isClosed)
            pts.Add(new Point2D(verts[^1].X, verts[^1].Y));

        output.Add(new Contour
        {
            Points = RemoveConsecutiveDuplicates(pts),
            IsClosed = isClosed,
            SourceLayer = layer
        });
    }

    private static List<Point2D> RemoveConsecutiveDuplicates(List<Point2D> source)
    {
        var result = new List<Point2D>(source.Count);
        foreach (var pt in source)
        {
            if (result.Count == 0 || result[^1].DistanceSquaredTo(pt) > 1e-8)
                result.Add(pt);
        }

        if (result.Count > 2 && result[0].DistanceSquaredTo(result[^1]) <= 1e-8)
            result.RemoveAt(result.Count - 1);

        return result;
    }

    private static List<Contour> StitchOpenChains(List<Contour> input, double toleranceMm)
    {
        var closed = new List<Contour>();
        var open = new List<Contour>();
        double tolSq = toleranceMm * toleranceMm;

        foreach (var c in input)
        {
            if (c.Points.Count < 2) continue;

            if (c.IsClosed || (c.Points.Count >= 3 && c.Points[0].DistanceSquaredTo(c.Points[^1]) <= tolSq))
            {
                if (c.Points.Count > 3 && c.Points[0].DistanceSquaredTo(c.Points[^1]) <= tolSq)
                    c.Points.RemoveAt(c.Points.Count - 1);
                c.IsClosed = true;
                closed.Add(c);
            }
            else
            {
                open.Add(c);
            }
        }

        while (open.Count > 0)
        {
            var chain = open[0];
            open.RemoveAt(0);
            bool mergedAny;

            do
            {
                mergedAny = false;
                var start = chain.Points[0];
                var end = chain.Points[^1];

                for (int i = 0; i < open.Count; i++)
                {
                    var cand = open[i];
                    var cStart = cand.Points[0];
                    var cEnd = cand.Points[^1];

                    if (end.DistanceSquaredTo(cStart) <= tolSq)
                    {
                        chain.Points.AddRange(cand.Points.Skip(1));
                        open.RemoveAt(i);
                        mergedAny = true;
                        break;
                    }
                    if (end.DistanceSquaredTo(cEnd) <= tolSq)
                    {
                        for (int k = cand.Points.Count - 2; k >= 0; k--)
                            chain.Points.Add(cand.Points[k]);
                        open.RemoveAt(i);
                        mergedAny = true;
                        break;
                    }
                    if (start.DistanceSquaredTo(cEnd) <= tolSq)
                    {
                        cand.Points.AddRange(chain.Points.Skip(1));
                        chain.Points = cand.Points;
                        open.RemoveAt(i);
                        mergedAny = true;
                        break;
                    }
                    if (start.DistanceSquaredTo(cStart) <= tolSq)
                    {
                        var reversed = new List<Point2D>(cand.Points.Count + chain.Points.Count);
                        for (int k = cand.Points.Count - 1; k >= 0; k--)
                            reversed.Add(cand.Points[k]);
                        reversed.AddRange(chain.Points.Skip(1));
                        chain.Points = reversed;
                        open.RemoveAt(i);
                        mergedAny = true;
                        break;
                    }
                }
            } while (mergedAny);

            if (chain.Points.Count >= 3 && chain.Points[0].DistanceSquaredTo(chain.Points[^1]) <= tolSq)
            {
                chain.Points.RemoveAt(chain.Points.Count - 1);
                chain.IsClosed = true;
            }

            closed.Add(chain);
        }

        return closed;
    }
}
