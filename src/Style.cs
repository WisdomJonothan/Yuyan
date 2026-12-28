using System;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Windows.Forms;

namespace Yuyan;

internal static class Style
{
    internal static readonly Color Ink = Color.FromArgb(24, 42, 51);
    internal static readonly Color Quiet = Color.FromArgb(91, 111, 118);
    internal static readonly Color Teal = Color.FromArgb(0, 113, 104);
    internal static readonly Color Mint = Color.FromArgb(222, 244, 238);
    internal static readonly Color Line = Color.FromArgb(219, 228, 227);
    internal static readonly Color Paper = Color.FromArgb(247, 250, 249);
    internal const TextFormatFlags Format = TextFormatFlags.NoPadding | TextFormatFlags.NoPrefix |
        TextFormatFlags.VerticalCenter | TextFormatFlags.SingleLine | TextFormatFlags.EndEllipsis;
    internal static Font Font(float px, bool bold = false) =>
        new("Microsoft YaHei UI", px, bold ? FontStyle.Bold : FontStyle.Regular, GraphicsUnit.Pixel);

    internal static GraphicsPath Round(Rectangle rect, int r)
    {
        var path = new GraphicsPath();
        int d = Math.Max(1, Math.Min(Math.Min(rect.Width, rect.Height), r*2));
        path.AddArc(rect.Left, rect.Top, d, d, 180, 90);
        path.AddArc(rect.Right-d, rect.Top, d, d, 270, 90);
        path.AddArc(rect.Right-d, rect.Bottom-d, d, d, 0, 90);
        path.AddArc(rect.Left, rect.Bottom-d, d, d, 90, 90);
        path.CloseFigure();
        return path;
    }

    internal static void Fill(Graphics g, Rectangle rect, int r, Color fill, Color? edge = null)
    {
        using var path = Round(rect,r);
        using var brush = new SolidBrush(fill);
        g.FillPath(brush,path);
        if (edge.HasValue) { using var pen = new Pen(edge.Value); g.DrawPath(pen,path); }
    }

    internal static void Mark(Graphics g, Rectangle square)
    {
        var state = g.Save();
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.TranslateTransform(square.Left, square.Top);
        g.ScaleTransform(square.Width / 100f, square.Height / 100f);
        using var surface = Round(new Rectangle(0,0,100,100), 24);
        using var grad = new LinearGradientBrush(new Point(5,0),new Point(95,100),
            Color.FromArgb(0,134,124), Color.FromArgb(0,78,77));
        g.FillPath(grad,surface);
        // The wings share a single diagonal, so the silhouette works at 16 px.
        using var wing = new SolidBrush(Color.FromArgb(144,237,207));
        g.FillPolygon(wing,new Point[]{new(12,28),new(47,37),new(71,17),new(55,54),new(34,50)});
        g.FillPolygon(Brushes.White,new Point[]{new(15,69),new(38,51),new(26,37),new(51,46),
            new(72,35),new(79,35),new(89,40),new(78,43),new(62,62),new(48,67),new(29,86),new(35,66)});
        g.Restore(state);
    }

    internal static Bitmap IconBitmap(int size)
    {
        var b = new Bitmap(size,size);
        using var g = Graphics.FromImage(b);
        Mark(g,new Rectangle(0,0,size-1,size-1));
        return b;
    }
}

internal sealed class ActionButton : Button
{
    internal bool Primary, Selected = false;
    internal bool AlignStart = false;
    private bool over;
    internal ActionButton(string text, bool primary = false)
    {
        Text = text;
        Primary = primary;
        FlatStyle = FlatStyle.Flat;
        FlatAppearance.BorderSize = 0;
        Font = Style.Font(14,primary);
        Cursor = Cursors.Hand;
        DoubleBuffered = true;
        AccessibleName = text;
    }
    protected override void OnMouseEnter(EventArgs e) { over = true; base.OnMouseEnter(e); Invalidate(); }
    protected override void OnMouseLeave(EventArgs e) { over = false; base.OnMouseLeave(e); Invalidate(); }
    protected override void OnPaint(PaintEventArgs e)
    {
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        var r = new Rectangle(0,0,Width-1,Height-1);
        var bg = Primary ? (over ? Color.FromArgb(0,87,81) : Style.Teal) :
            Selected ? Style.Mint : (over ? Color.FromArgb(234,241,239) : BackColor);
        Style.Fill(g,r,Math.Max(6,Height/5),bg,(!Primary && !AlignStart && !Selected) ? Style.Line : null);
        if (AlignStart) { r.X += Height/3; r.Width -= Height/3 + 1; }
        TextRenderer.DrawText(g,Text,Font,r,Primary ? Color.White : Selected ? Style.Teal : Style.Ink,
            Style.Format | (AlignStart ? TextFormatFlags.Left : TextFormatFlags.HorizontalCenter));
        if (Focused && ShowFocusCues) { r.Inflate(-4,-4); ControlPaint.DrawFocusRectangle(g,r); }
    }
}
