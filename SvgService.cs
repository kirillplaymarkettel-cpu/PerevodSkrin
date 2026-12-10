using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Text;
using System.Text.RegularExpressions;
using System.Xml.Linq;
using NestFlowCnc.Core.Geometry;
using NestFlowCnc.Core.Models;

namespace NestFlowCnc.Core.IO;

public sealed class SvgImportResult
{
    public List<PartDefinition> Parts { get; } = new();
    public int RawContoursCount { get; set; }
    public int OpenContoursCount { get; set; }
}

/// <summary>
/// Автономный парсер и экспортёр SVG в миллиметрах (без сторонних библиотек).
/// Поддерживает: path (M,L,H,V,C,S,Q,T,A,Z), rect, circle, ellipse, polygon, polyline, line и вложенные transform.
/// </summary>
public sealed class SvgService
{
    private readonly double _chordToleranceMm;

    private readonly record struct Matrix2D(double A, double B, double C, double D, double E, double F)
    {
        public static Matrix2D Identity => new(1, 0, 0, 1, 0, 0);

        public Point2D Apply(Point2D p) => new(A * p.X + C * p.Y + E, B * p.X + D * p.Y + F);

        public Matrix2D Multiply(Matrix2D m) => new(
            A * m.A + C * m.B,
            B * m.A + D * m.B,
            A * m.C + C * m.D,
            B * m.C + D * m.D,
            A * m.E + C * m.F + E,
            B * m.E + D * m.F + F);
    }

    public SvgService(double chordToleranceMm = GeometryConstants.DefaultChordToleranceMm)
    {
        _chordToleranceMm = Math.Max(0.01, chordToleranceMm);
    }

    public SvgImportResult Import(string filePath)
    {
        if (!File.Exists(filePath))
            throw new FileNotFoundException("SVG-файл не найден.", filePath);

        var doc = XDocument.Load(filePath);
        var root = doc.Root ?? throw new InvalidDataException("Пустой SVG-документ.");

        var (scaleX, scaleY, offsetX, offsetY, totalHeightMm) = ResolveCoordinateScale(root);

        var contours = new List<Contour>();
        WalkElement(root, Matrix2D.Identity, contours);

        foreach (var contour in contours)
        {
            for (int i = 0; i < contour.Points.Count; i++)
            {
                var p = contour.Points[i];
                double xMm = (p.X - offsetX) * scaleX;
                double yMm = totalHeightMm - ((p.Y - offsetY) * scaleY);
                contour.Points[i] = new Point2D(xMm, yMm);
            }
            contour.Points = RemoveDuplicates(contour.Points, contour.IsClosed);
        }

        var parts = ClipperBridge.BuildPartHierarchy(contours, Path.GetFileNameWithoutExtension(filePath));
        var result = new SvgImportResult
        {
            RawContoursCount = contours.Count,
            OpenContoursCount = contours.Count(c => !c.IsClosed)
        };
        result.Parts.AddRange(parts);
        return result;
    }

    public void ExportSheet(string filePath, SheetModel sheet)
    {
        var inv = CultureInfo.InvariantCulture;
        double w = sheet.WidthMm;
        double h = sheet.HeightMm;

        string ToSvgPath(IReadOnlyList<Point2D> pts, bool closed)
        {
            if (pts.Count < 2) return string.Empty;
            var sb = new StringBuilder();
            for (int i = 0; i < pts.Count; i++)
            {
                double sx = pts[i].X;
                double sy = h - pts[i].Y;
                sb.Append(i == 0 ? "M " : " L ");
                sb.Append(sx.ToString("0.###", inv));
                sb.Append(' ');
                sb.Append(sy.ToString("0.###", inv));
            }
            if (closed) sb.Append(" Z");
            return sb.ToString();
        }

        var xml = new StringBuilder(32768);
        xml.AppendLine("<?xml version=\"1.0\" encoding=\"UTF-8\"?>");
        xml.AppendLine($"<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"{w.ToString("0.###", inv)}mm\" height=\"{h.ToString("0.###", inv)}mm\" viewBox=\"0 0 {w.ToString("0.###", inv)} {h.ToString("0.###", inv)}\">");

        xml.AppendLine("  <g id=\"SHEET_FRAME\" fill=\"none\" stroke=\"#64748B\" stroke-width=\"0.5\">");
        var framePts = sheet.RemnantBoundary is { Points.Count: >= 3 }
            ? sheet.RemnantBoundary.Points
            : new List<Point2D> { new(0, 0), new(w, 0), new(w, h), new(0, h) };
        xml.AppendLine($"    <path d=\"{ToSvgPath(framePts, true)}\" />");
        xml.AppendLine("  </g>");

        if (sheet.KeepOutZones.Count > 0)
        {
            xml.AppendLine("  <g id=\"KEEP_OUT\" fill=\"none\" stroke=\"#EF4444\" stroke-width=\"0.4\">");
            foreach (var z in sheet.KeepOutZones)
                xml.AppendLine($"    <path d=\"{ToSvgPath(z.ToPolygon(), true)}\" />");
            xml.AppendLine("  </g>");
        }

        var ordered = sheet.Placements
            .OrderBy(p => p.CutOrderIndex <= 0 ? int.MaxValue : p.CutOrderIndex)
            .ToList();

        xml.AppendLine("  <g id=\"CNC_CUT_ORDER\" fill=\"none\">");
        foreach (var placement in ordered)
        {
            xml.AppendLine($"    <g id=\"Part_{placement.CutOrderIndex}\" data-name=\"{System.Security.SecurityElement.Escape(placement.Definition.Name)}\">");
            foreach (var hole in placement.GetWorldHolePoints())
            {
                xml.AppendLine($"      <path d=\"{ToSvgPath(hole, true)}\" stroke=\"#F59E0B\" stroke-width=\"0.35\" />");
            }
            xml.AppendLine($"      <path d=\"{ToSvgPath(placement.GetWorldOuterPoints(), placement.Definition.OuterContour.IsClosed)}\" stroke=\"#06B6D4\" stroke-width=\"0.45\" />");
            xml.AppendLine("    </g>");
        }
        xml.AppendLine("  </g>");
        xml.AppendLine("</svg>");

        File.WriteAllText(filePath, xml.ToString(), Encoding.UTF8);
    }

    private static (double ScaleX, double ScaleY, double OffsetX, double OffsetY, double TotalHeightMm) ResolveCoordinateScale(XElement root)
    {
        const double pxToMm = 25.4 / 96.0;

        double? widthMm = ParseLengthMm(root.Attribute("width")?.Value);
        double? heightMm = ParseLengthMm(root.Attribute("height")?.Value);

        double vbX = 0, vbY = 0, vbW = 0, vbH = 0;
        bool hasViewBox = false;
        string? vbAttr = root.Attribute("viewBox")?.Value;
        if (!string.IsNullOrWhiteSpace(vbAttr))
        {
            var nums = ExtractNumbers(vbAttr);
            if (nums.Count >= 4 && nums[2] > 1e-6 && nums[3] > 1e-6)
            {
                vbX = nums[0];
                vbY = nums[1];
                vbW = nums[2];
                vbH = nums[3];
                hasViewBox = true;
            }
        }

        if (hasViewBox)
        {
            double sx = widthMm.HasValue ? widthMm.Value / vbW : pxToMm;
            double sy = heightMm.HasValue ? heightMm.Value / vbH : sx;
            double hMm = heightMm ?? (vbH * sy);
            return (sx, sy, vbX, vbY, hMm);
        }

        double fallbackH = heightMm ?? 1000.0;
        return (pxToMm, pxToMm, 0, 0, fallbackH);
    }

    private static double? ParseLengthMm(string? raw)
    {
        if (string.IsNullOrWhiteSpace(raw)) return null;
        string s = raw.Trim().ToLowerInvariant();
        if (s.EndsWith('%')) return null;

        double factor = 25.4 / 96.0;
        if (s.EndsWith("mm")) { factor = 1.0; s = s[..^2]; }
        else if (s.EndsWith("cm")) { factor = 10.0; s = s[..^2]; }
        else if (s.EndsWith("in")) { factor = 25.4; s = s[..^2]; }
        else if (s.EndsWith("pt")) { factor = 25.4 / 72.0; s = s[..^2]; }
        else if (s.EndsWith("pc")) { factor = 25.4 / 6.0; s = s[..^2]; }
        else if (s.EndsWith("px")) { factor = 25.4 / 96.0; s = s[..^2]; }

        return double.TryParse(s.Trim(), NumberStyles.Float, CultureInfo.InvariantCulture, out double val)
            ? val * factor
            : null;
    }

    private void WalkElement(XElement el, Matrix2D parentTransform, List<Contour> output)
    {
        string tag = el.Name.LocalName.ToLowerInvariant();
        if (tag is "defs" or "clippath" or "mask" or "pattern" or "marker" or "title" or "desc" or "metadata")
            return;

        var local = ParseTransform(el.Attribute("transform")?.Value);
        var current = parentTransform.Multiply(local);

        switch (tag)
        {
            case "path":
                string? d = el.Attribute("d")?.Value;
                if (!string.IsNullOrWhiteSpace(d))
                    ParsePathData(d, current, output);
                break;

            case "rect":
                ParseRect(el, current, output);
                break;

            case "circle":
                ParseCircle(el, current, output);
                break;

            case "ellipse":
                ParseEllipse(el, current, output);
                break;

            case "polygon":
                ParsePoly(el, current, isClosed: true, output);
                break;

            case "polyline":
                ParsePoly(el, current, isClosed: false, output);
                break;

            case "line":
                ParseLine(el, current, output);
                break;

            default:
                foreach (var child in el.Elements())
                    WalkElement(child, current, output);
                break;
        }
    }

    private void ParseRect(XElement el, Matrix2D m, List<Contour> output)
    {
        double x = AttrDouble(el, "x");
        double y = AttrDouble(el, "y");
        double w = AttrDouble(el, "width");
        double h = AttrDouble(el, "height");
        if (w <= 1e-6 || h <= 1e-6) return;

        double rx = Math.Min(AttrDouble(el, "rx"), w * 0.5);
        double ry = Math.Min(AttrDouble(el, "ry"), h * 0.5);
        if (rx > 0 && ry <= 0) ry = rx;
        if (ry > 0 && rx <= 0) rx = ry;

        var pts = new List<Point2D>();
        if (rx <= 1e-5 && ry <= 1e-5)
        {
            pts.Add(m.Apply(new Point2D(x, y)));
            pts.Add(m.Apply(new Point2D(x + w, y)));
            pts.Add(m.Apply(new Point2D(x + w, y + h)));
            pts.Add(m.Apply(new Point2D(x, y + h)));
        }
        else
        {
            const int cornerSegs = 6;
            void AddCorner(double cx, double cy, double startDeg, double endDeg)
            {
                for (int i = 0; i <= cornerSegs; i++)
                {
                    double ang = (startDeg + (endDeg - startDeg) * (i / (double)cornerSegs)) * (Math.PI / 180.0);
                    pts.Add(m.Apply(new Point2D(cx + rx * Math.Cos(ang), cy + ry * Math.Sin(ang))));
                }
            }
            AddCorner(x + w - rx, y + ry, -90, 0);
            AddCorner(x + w - rx, y + h - ry, 0, 90);
            AddCorner(x + rx, y + h - ry, 90, 180);
            AddCorner(x + rx, y + ry, 180, 270);
        }

        output.Add(new Contour { Points = pts, IsClosed = true });
    }

    private void ParseCircle(XElement el, Matrix2D m, List<Contour> output)
    {
        double cx = AttrDouble(el, "cx");
        double cy = AttrDouble(el, "cy");
        double r = AttrDouble(el, "r");
        if (r <= 1e-6) return;

        int segs = Math.Clamp((int)Math.Ceiling(2.0 * Math.PI * r / Math.Max(0.2, _chordToleranceMm * 4)), 24, 180);
        var pts = new List<Point2D>(segs);
        for (int i = 0; i < segs; i++)
        {
            double a = (2.0 * Math.PI * i) / segs;
            pts.Add(m.Apply(new Point2D(cx + r * Math.Cos(a), cy + r * Math.Sin(a))));
        }
        output.Add(new Contour { Points = pts, IsClosed = true });
    }

    private void ParseEllipse(XElement el, Matrix2D m, List<Contour> output)
    {
        double cx = AttrDouble(el, "cx");
        double cy = AttrDouble(el, "cy");
        double rx = AttrDouble(el, "rx");
        double ry = AttrDouble(el, "ry");
        if (rx <= 1e-6 || ry <= 1e-6) return;

        int segs = Math.Clamp((int)Math.Ceiling(2.0 * Math.PI * Math.Max(rx, ry) / Math.Max(0.2, _chordToleranceMm * 4)), 24, 180);
        var pts = new List<Point2D>(segs);
        for (int i = 0; i < segs; i++)
        {
            double a = (2.0 * Math.PI * i) / segs;
            pts.Add(m.Apply(new Point2D(cx + rx * Math.Cos(a), cy + ry * Math.Sin(a))));
        }
        output.Add(new Contour { Points = pts, IsClosed = true });
    }

    private static void ParsePoly(XElement el, Matrix2D m, bool isClosed, List<Contour> output)
    {
        var nums = ExtractNumbers(el.Attribute("points")?.Value ?? string.Empty);
        if (nums.Count < 4) return;
        var pts = new List<Point2D>(nums.Count / 2);
        for (int i = 0; i + 1 < nums.Count; i += 2)
            pts.Add(m.Apply(new Point2D(nums[i], nums[i + 1])));

        output.Add(new Contour { Points = pts, IsClosed = isClosed });
    }

    private static void ParseLine(XElement el, Matrix2D m, List<Contour> output)
    {
        var p1 = m.Apply(new Point2D(AttrDouble(el, "x1"), AttrDouble(el, "y1")));
        var p2 = m.Apply(new Point2D(AttrDouble(el, "x2"), AttrDouble(el, "y2")));
        output.Add(new Contour { Points = new List<Point2D> { p1, p2 }, IsClosed = false });
    }

    private void ParsePathData(string d, Matrix2D m, List<Contour> output)
    {
        var tokens = Regex.Matches(d, @"[A-Za-z]|[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?");
        int i = 0;

        char cmd = '\0';
        var cur = Point2D.Zero;
        var subStart = Point2D.Zero;
        var lastCtrl = Point2D.Zero;
        char lastCmd = '\0';

        List<Point2D>? active = null;

        void Flush(bool closed)
        {
            if (active is { Count: >= 2 })
            {
                output.Add(new Contour
                {
                    Points = active.Select(m.Apply).ToList(),
                    IsClosed = closed
                });
            }
            active = null;
        }

        double NextNum()
        {
            if (i >= tokens.Count) return 0;
            return double.TryParse(tokens[i++].Value, NumberStyles.Float, CultureInfo.InvariantCulture, out double v) ? v : 0;
        }

        bool IsNextNumber() => i < tokens.Count && !char.IsLetter(tokens[i].Value[0]);

        while (i < tokens.Count)
        {
            if (char.IsLetter(tokens[i].Value[0]))
            {
                cmd = tokens[i++].Value[0];
            }

            if (cmd is 'Z' or 'z')
            {
                cur = subStart;
                Flush(closed: true);
                lastCmd = cmd;
                continue;
            }

            if (!IsNextNumber())
                break;

            switch (cmd)
            {
                case 'M':
                case 'm':
                {
                    Flush(closed: false);
                    double x = NextNum();
                    double y = NextNum();
                    cur = cmd == 'm' ? new Point2D(cur.X + x, cur.Y + y) : new Point2D(x, y);
                    subStart = cur;
                    active = new List<Point2D> { cur };
                    cmd = cmd == 'm' ? 'l' : 'L';
                    lastCmd = 'M';
                    break;
                }
                case 'L':
                case 'l':
                {
                    double x = NextNum();
                    double y = NextNum();
                    cur = cmd == 'l' ? new Point2D(cur.X + x, cur.Y + y) : new Point2D(x, y);
                    active ??= new List<Point2D> { cur };
                    active.Add(cur);
                    lastCmd = cmd;
                    break;
                }
                case 'H':
                case 'h':
                {
                    double x = NextNum();
                    cur = new Point2D(cmd == 'h' ? cur.X + x : x, cur.Y);
                    active ??= new List<Point2D> { cur };
                    active.Add(cur);
                    lastCmd = cmd;
                    break;
                }
                case 'V':
                case 'v':
                {
                    double y = NextNum();
                    cur = new Point2D(cur.X, cmd == 'v' ? cur.Y + y : y);
                    active ??= new List<Point2D> { cur };
                    active.Add(cur);
                    lastCmd = cmd;
                    break;
                }
                case 'C':
                case 'c':
                {
                    double x1 = NextNum(), y1 = NextNum();
                    double x2 = NextNum(), y2 = NextNum();
                    double x = NextNum(), y = NextNum();
                    var p0 = cur;
                    var p1 = cmd == 'c' ? new Point2D(cur.X + x1, cur.Y + y1) : new Point2D(x1, y1);
                    var p2 = cmd == 'c' ? new Point2D(cur.X + x2, cur.Y + y2) : new Point2D(x2, y2);
                    var p3 = cmd == 'c' ? new Point2D(cur.X + x, cur.Y + y) : new Point2D(x, y);
                    active ??= new List<Point2D> { p0 };
                    FlattenCubicBezier(p0, p1, p2, p3, active, _chordToleranceMm);
                    cur = p3;
                    lastCtrl = p2;
                    lastCmd = cmd;
                    break;
                }
                case 'S':
                case 's':
                {
                    double x2 = NextNum(), y2 = NextNum();
                    double x = NextNum(), y = NextNum();
                    var p0 = cur;
                    var p1 = (lastCmd is 'C' or 'c' or 'S' or 's')
                        ? new Point2D(2 * cur.X - lastCtrl.X, 2 * cur.Y - lastCtrl.Y)
                        : cur;
                    var p2 = cmd == 's' ? new Point2D(cur.X + x2, cur.Y + y2) : new Point2D(x2, y2);
                    var p3 = cmd == 's' ? new Point2D(cur.X + x, cur.Y + y) : new Point2D(x, y);
                    active ??= new List<Point2D> { p0 };
                    FlattenCubicBezier(p0, p1, p2, p3, active, _chordToleranceMm);
                    cur = p3;
                    lastCtrl = p2;
                    lastCmd = cmd;
                    break;
                }
                case 'Q':
                case 'q':
                {
                    double x1 = NextNum(), y1 = NextNum();
                    double x = NextNum(), y = NextNum();
                    var p0 = cur;
                    var q1 = cmd == 'q' ? new Point2D(cur.X + x1, cur.Y + y1) : new Point2D(x1, y1);
                    var p2 = cmd == 'q' ? new Point2D(cur.X + x, cur.Y + y) : new Point2D(x, y);
                    var c1 = new Point2D(p0.X + (2.0 / 3.0) * (q1.X - p0.X), p0.Y + (2.0 / 3.0) * (q1.Y - p0.Y));
                    var c2 = new Point2D(p2.X + (2.0 / 3.0) * (q1.X - p2.X), p2.Y + (2.0 / 3.0) * (q1.Y - p2.Y));
                    active ??= new List<Point2D> { p0 };
                    FlattenCubicBezier(p0, c1, c2, p2, active, _chordToleranceMm);
                    cur = p2;
                    lastCtrl = q1;
                    lastCmd = cmd;
                    break;
                }
                case 'T':
                case 't':
                {
                    double x = NextNum(), y = NextNum();
                    var p0 = cur;
                    var q1 = (lastCmd is 'Q' or 'q' or 'T' or 't')
                        ? new Point2D(2 * cur.X - lastCtrl.X, 2 * cur.Y - lastCtrl.Y)
                        : cur;
                    var p2 = cmd == 't' ? new Point2D(cur.X + x, cur.Y + y) : new Point2D(x, y);
                    var c1 = new Point2D(p0.X + (2.0 / 3.0) * (q1.X - p0.X), p0.Y + (2.0 / 3.0) * (q1.Y - p0.Y));
                    var c2 = new Point2D(p2.X + (2.0 / 3.0) * (q1.X - p2.X), p2.Y + (2.0 / 3.0) * (q1.Y - p2.Y));
                    active ??= new List<Point2D> { p0 };
                    FlattenCubicBezier(p0, c1, c2, p2, active, _chordToleranceMm);
                    cur = p2;
                    lastCtrl = q1;
                    lastCmd = cmd;
                    break;
                }
                case 'A':
                case 'a':
                {
                    double rx = Math.Abs(NextNum());
                    double ry = Math.Abs(NextNum());
                    double xRot = NextNum();
                    bool largeArc = Math.Abs(NextNum()) > 0.5;
                    bool sweep = Math.Abs(NextNum()) > 0.5;
                    double x = NextNum(), y = NextNum();
                    var pEnd = cmd == 'a' ? new Point2D(cur.X + x, cur.Y + y) : new Point2D(x, y);
                    active ??= new List<Point2D> { cur };
                    SampleSvgArc(cur, pEnd, rx, ry, xRot, largeArc, sweep, active);
                    cur = pEnd;
                    lastCmd = cmd;
                    break;
                }
                default:
                    i++;
                    break;
            }
        }

        Flush(closed: false);
    }

    public static void FlattenCubicBezier(
        Point2D p0, Point2D p1, Point2D p2, Point2D p3,
        List<Point2D> target,
        double toleranceMm,
        int depth = 0)
    {
        if (depth >= 10 || IsBezierFlatEnough(p0, p1, p2, p3, toleranceMm))
        {
            target.Add(p3);
            return;
        }

        var p01 = Mid(p0, p1);
        var p12 = Mid(p1, p2);
        var p23 = Mid(p2, p3);
        var p012 = Mid(p01, p12);
        var p123 = Mid(p12, p23);
        var p0123 = Mid(p012, p123);

        FlattenCubicBezier(p0, p01, p012, p0123, target, toleranceMm, depth + 1);
        FlattenCubicBezier(p0123, p123, p23, p3, target, toleranceMm, depth + 1);
    }

    private static Point2D Mid(Point2D a, Point2D b) => new((a.X + b.X) * 0.5, (a.Y + b.Y) * 0.5);

    private static bool IsBezierFlatEnough(Point2D p0, Point2D p1, Point2D p2, Point2D p3, double tol)
    {
        double ux = 3.0 * p1.X - 2.0 * p0.X - p3.X;
        double uy = 3.0 * p1.Y - 2.0 * p0.Y - p3.Y;
        double vx = 3.0 * p2.X - 2.0 * p3.X - p0.X;
        double vy = 3.0 * p2.Y - 2.0 * p3.Y - p0.Y;
        double maxSq = Math.Max(ux * ux, vx * vx) + Math.Max(uy * uy, vy * vy);
        return maxSq <= 16.0 * tol * tol;
    }

    private static void SampleSvgArc(
        Point2D p1, Point2D p2,
        double rx, double ry,
        double xAxisRotDeg,
        bool largeArcFlag,
        bool sweepFlag,
        List<Point2D> target)
    {
        if (rx < 1e-6 || ry < 1e-6 || p1.DistanceTo(p2) < 1e-6)
        {
            target.Add(p2);
            return;
        }

        double phi = xAxisRotDeg * (Math.PI / 180.0);
        double cosPhi = Math.Cos(phi);
        double sinPhi = Math.Sin(phi);

        double dx2 = (p1.X - p2.X) * 0.5;
        double dy2 = (p1.Y - p2.Y) * 0.5;
        double x1p = cosPhi * dx2 + sinPhi * dy2;
        double y1p = -sinPhi * dx2 + cosPhi * dy2;

        double lambda = (x1p * x1p) / (rx * rx) + (y1p * y1p) / (ry * ry);
        if (lambda > 1.0)
        {
            double s = Math.Sqrt(lambda);
            rx *= s;
            ry *= s;
        }

        double rxSq = rx * rx;
        double rySq = ry * ry;
        double x1pSq = x1p * x1p;
        double y1pSq = y1p * y1p;

        double num = Math.Max(0.0, rxSq * rySq - rxSq * y1pSq - rySq * x1pSq);
        double den = rxSq * y1pSq + rySq * x1pSq;
        double coef = (largeArcFlag == sweepFlag ? -1.0 : 1.0) * Math.Sqrt(den > 1e-12 ? num / den : 0.0);

        double cxp = coef * ((rx * y1p) / ry);
        double cyp = coef * (-(ry * x1p) / rx);

        double cx = cosPhi * cxp - sinPhi * cyp + (p1.X + p2.X) * 0.5;
        double cy = sinPhi * cxp + cosPhi * cyp + (p1.Y + p2.Y) * 0.5;

        static double VecAngle(double ux, double uy, double vx, double vy)
        {
            double dot = ux * vx + uy * vy;
            double len = Math.Sqrt((ux * ux + uy * uy) * (vx * vx + vy * vy));
            double ang = Math.Acos(Math.Clamp(len > 1e-12 ? dot / len : 1.0, -1.0, 1.0));
            return (ux * vy - uy * vx) < 0 ? -ang : ang;
        }

        double ux1 = (x1p - cxp) / rx;
        double uy1 = (y1p - cyp) / ry;
        double ux2 = (-x1p - cxp) / rx;
        double uy2 = (-y1p - cyp) / ry;

        double theta1 = VecAngle(1, 0, ux1, uy1);
        double dTheta = VecAngle(ux1, uy1, ux2, uy2);

        if (!sweepFlag && dTheta > 0) dTheta -= 2.0 * Math.PI;
        else if (sweepFlag && dTheta < 0) dTheta += 2.0 * Math.PI;

        int segs = Math.Clamp((int)Math.Ceiling(Math.Abs(dTheta) / (Math.PI / 18.0)), 6, 96);
        for (int s = 1; s <= segs; s++)
        {
            double t = theta1 + dTheta * (s / (double)segs);
            double x = rx * Math.Cos(t);
            double y = ry * Math.Sin(t);
            target.Add(new Point2D(
                cx + cosPhi * x - sinPhi * y,
                cy + sinPhi * x + cosPhi * y));
        }
    }

    private static Matrix2D ParseTransform(string? raw)
    {
        var result = Matrix2D.Identity;
        if (string.IsNullOrWhiteSpace(raw)) return result;

        var matches = Regex.Matches(raw, @"([a-zA-Z]+)\s*\(([^)]*)\)");
        foreach (Match match in matches)
        {
            string fn = match.Groups[1].Value.ToLowerInvariant();
            var args = ExtractNumbers(match.Groups[2].Value);
            Matrix2D next = Matrix2D.Identity;

            switch (fn)
            {
                case "translate" when args.Count >= 1:
                    next = new Matrix2D(1, 0, 0, 1, args[0], args.Count >= 2 ? args[1] : 0);
                    break;
                case "scale" when args.Count >= 1:
                    next = new Matrix2D(args[0], 0, 0, args.Count >= 2 ? args[1] : args[0], 0, 0);
                    break;
                case "rotate" when args.Count >= 1:
                    double rad = args[0] * (Math.PI / 180.0);
                    double cos = Math.Cos(rad);
                    double sin = Math.Sin(rad);
                    if (args.Count >= 3)
                    {
                        var t1 = new Matrix2D(1, 0, 0, 1, args[1], args[2]);
                        var r = new Matrix2D(cos, sin, -sin, cos, 0, 0);
                        var t2 = new Matrix2D(1, 0, 0, 1, -args[1], -args[2]);
                        next = t1.Multiply(r).Multiply(t2);
                    }
                    else
                    {
                        next = new Matrix2D(cos, sin, -sin, cos, 0, 0);
                    }
                    break;
                case "matrix" when args.Count >= 6:
                    next = new Matrix2D(args[0], args[1], args[2], args[3], args[4], args[5]);
                    break;
            }

            result = result.Multiply(next);
        }

        return result;
    }

    private static double AttrDouble(XElement el, string name) =>
        double.TryParse(el.Attribute(name)?.Value, NumberStyles.Float, CultureInfo.InvariantCulture, out double v) ? v : 0.0;

    private static List<double> ExtractNumbers(string s)
    {
        var matches = Regex.Matches(s, @"[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?");
        var list = new List<double>(matches.Count);
        foreach (Match m in matches)
        {
            if (double.TryParse(m.Value, NumberStyles.Float, CultureInfo.InvariantCulture, out double v))
                list.Add(v);
        }
        return list;
    }

    private static List<Point2D> RemoveDuplicates(List<Point2D> pts, bool closed)
    {
        var res = new List<Point2D>(pts.Count);
        foreach (var p in pts)
        {
            if (res.Count == 0 || res[^1].DistanceSquaredTo(p) > 1e-6)
                res.Add(p);
        }
        if (closed && res.Count > 2 && res[0].DistanceSquaredTo(res[^1]) <= 1e-6)
            res.RemoveAt(res.Count - 1);
        return res;
    }
}
