using System;
using System.Collections.Generic;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Windows.Forms;

namespace Yuyan;

// The pop-up never takes focus. Mouse selection is confirmed by the original
// TSF thread, which also performs all insertion into the application.
internal sealed class CandidateWindow : Form
{
    private Frame options;
    private readonly List<(Rectangle Area, int Index, string Text)> cells = new();
    private string title = "", hint = "", tag = "";
    private int active, over = -99;
    private float scale = 1;
    private Font textFont, smallFont, titleFont;
    private bool large;
    private int D(int n) => (int)Math.Round(n * scale);
    private Color Tint => options.Dark ? Color.FromArgb(41,54,58) : Style.Mint;
    private Color Surface => options.Dark ? Color.FromArgb(28,34,39) : Color.White;
    private Color Ink => options.Dark ? Color.FromArgb(242,246,247) : Style.Ink;
    private Color Subtle => options.Dark ? Color.FromArgb(162,180,185) : Style.Quiet;
    private Color Accent => options.Dark ? Color.FromArgb(112,228,199) : Style.Teal;
    internal event Action<int> Chosen;
    internal CandidateWindow()
    {
        FormBorderStyle = FormBorderStyle.None;
        ShowInTaskbar = false;
        StartPosition = FormStartPosition.Manual;
        AutoScaleMode = AutoScaleMode.None;
        TopMost = true; DoubleBuffered = true;
        AccessibleName = "语燕候选";
        Cursor = Cursors.Hand;
    }

    protected override bool ShowWithoutActivation => true;
    protected override CreateParams CreateParams
    {
        get { var cp = base.CreateParams; cp.ExStyle |= 0x08000080; cp.ClassStyle |= 0x20000; return cp; }
    }
    protected override void WndProc(ref Message m)
    {
        if (m.Msg == 0x21) { m.Result = new IntPtr(3); return; } // MA_NOACTIVATE
        base.WndProc(ref m);
    }

    private void SetupFonts(float ratio)
    {
        if (textFont != null && Math.Abs(ratio - scale) < .01 && large == options.Large) return;
        scale = ratio;
        large = options.Large;
        textFont?.Dispose(); smallFont?.Dispose(); titleFont?.Dispose();
        textFont = Style.Font((large ? 22 : 18) * scale);
        titleFont = Style.Font(15 * scale);
        smallFont = Style.Font(12 * scale);
    }
    private int Measure(string s, Font font) => TextRenderer.MeasureText(s,font,Size.Empty,
        TextFormatFlags.NoPadding | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix).Width;

    internal void Present(Frame frame)
    {
        options=frame;
        var caret=frame.Caret;
        string toast=frame.Toast;
        if (!frame.Composing && frame.Hint == "" && toast.Length == 0) { Hide(); return; }
        var work = Screen.FromPoint(caret.Location).WorkingArea;
        float dpi = ScreenScale(caret.Location);
        SetupFonts(dpi);
        cells.Clear(); over = -99; active = frame.Highlight;
        title = toast;
        hint = frame.Hint;
        tag = "";
        int w = D(36), h = D(44);
        if (toast.Length > 0) w = Measure(title,titleFont) + D(32);
        else if (frame.Composing)
        {
            title = frame.Title;
            tag = frame.Tag;
            var items = frame.Items;
            int available = Math.Max(D(180), Math.Min(D(940), work.Width - D(32)));
            int x = D(8), y = D(34), row = D(large ? 43 : 37);
            for (int i = 0; i < items.Length; i++)
            {
                string display = items[i];
                int width = Math.Min(Measure(display, textFont)+D(38), available - D(22));
                if (x + width > available - D(8) && x > D(8)) { x = D(8); y += row + D(2); }
                cells.Add((new Rectangle(x, y, width, row), i, display));
                x += width + D(2); w = Math.Max(w, x + D(6));
            }
            w = Math.Max(w, Math.Min(available, Measure(title,titleFont)+D(134)));
            w = Math.Max(w,D(228));
            h = items.Length == 0 ? D(42) : y + row + D(8);
            if (frame.Page > 0 || frame.HasMore)
            {
                // The page controls are positioned relative to the final width below.
                tag = (tag.Length > 0 ? tag + "  " : "") + (frame.Page + 1).ToString();
            }
        }
        if (hint.Length > 0)
        {
            int row = D(42);
            w = Math.Max(w, Measure(hint,textFont)+D(96));
            int top = frame.Composing ? h : D(4);
            cells.Add((new Rectangle(D(7),top,w-D(14),row),-1,hint));
            h = top + row + D(4);
        }
        w = Math.Min(w, work.Width - 4);
        if (frame.Composing && toast.Length == 0)
        {
            if (frame.Page > 0) cells.Add((new Rectangle(w-D(62),D(3),D(26),D(27)), -2, "‹"));
            if (frame.HasMore) cells.Add((new Rectangle(w-D(34),D(3),D(26),D(27)), -3, "›"));
        }
        int left = Math.Max(work.Left+2,Math.Min(caret.Left, work.Right-w-2));
        int topY = caret.Bottom + D(6);
        if (topY + h > work.Bottom) topY = caret.Top - h - D(6);
        int topBound = Math.Max(work.Top,Math.Min(topY,work.Bottom-h));
        bool changed = Width!=w || Height!=h || Region==null;
        Bounds = new Rectangle(left,topBound,w,h);
        if (changed)
        {
            using var path = Style.Round(new Rectangle(0,0,w,h),D(12));
            var old = Region; Region = new Region(path); old?.Dispose();
        }
        BackColor = Surface;
        if (!Visible) Show();
        Invalidate();
    }

    [System.Runtime.InteropServices.DllImport("user32.dll")]
    private static extern IntPtr MonitorFromPoint(Point pt, uint flags);
    [System.Runtime.InteropServices.DllImport("shcore.dll")]
    private static extern int GetDpiForMonitor(IntPtr monitor, int type, out uint x, out uint y);
    private static float ScreenScale(Point pt)
    {
        var monitor = MonitorFromPoint(pt, 2);
        return GetDpiForMonitor(monitor, 0, out uint dpi, out _) == 0 ? dpi / 96f : 1;
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        Style.Fill(g,new Rectangle(0,0,Width-1,Height-1),D(12), Surface,
            options.Dark ? Color.FromArgb(66,82,86) : Color.FromArgb(205,220,217));
        if (title.Length != 0)
        {
            bool list = cells.Count > 0;
            int margin = list ? D(14) : D(16);
            TextRenderer.DrawText(g,title,titleFont,new Rectangle(margin,0,
                Math.Max(1,Width-margin-(list ? D(120) : margin)),list ? D(34) : Height),Ink,Style.Format);
            if (list && tag != "")
                TextRenderer.DrawText(g,tag,smallFont,new Rectangle(Width-D(127),D(1),D(62),D(31)),Accent,
                    Style.Format|TextFormatFlags.Right);
        }
        foreach (var cell in cells)
        {
            var r = cell.Area;
            bool on = cell.Index == active || cell.Index == over;
            if (on || cell.Index == -1) Style.Fill(g,r,D(8),Tint);
            if (cell.Index < -1)
            {
                TextRenderer.DrawText(g,cell.Text,textFont,r,Subtle,Style.Format|TextFormatFlags.HorizontalCenter);
                continue;
            }
            var label = cell.Index >= 0 ? (cell.Index + 1).ToString() : "Tab";
            int offset = cell.Index >= 0 ? D(26) : D(50);
            TextRenderer.DrawText(g,label,smallFont,new Rectangle(r.X+D(3),r.Y,offset-D(4),r.Height),
                on || cell.Index == -1 ? Accent : Subtle,Style.Format|TextFormatFlags.HorizontalCenter);
            TextRenderer.DrawText(g,cell.Text,textFont,new Rectangle(r.X+offset,r.Y,r.Width-offset-D(5),r.Height),
                on || cell.Index == -1 ? Accent : Ink,Style.Format);
        }
    }

    private int Hit(Point pt)
    {
        foreach(var cell in cells) if (cell.Area.Contains(pt)) return cell.Index;
        return -99;
    }
    protected override void OnMouseMove(MouseEventArgs e)
    {
        int hit = Hit(e.Location);
        if (over != hit) { over = hit; Invalidate(); }
    }
    protected override void OnMouseLeave(EventArgs e) { over = -99; Invalidate(); }
    protected override void OnMouseDown(MouseEventArgs e)
    {
        int hit = Hit(e.Location);
        if (e.Button == MouseButtons.Left && hit != -99) Chosen?.Invoke(hit);
        if (e.Button == MouseButtons.Right && hit >= 0) Chosen?.Invoke(100+hit);
    }
    protected override void Dispose(bool disposing)
    {
        if (disposing) { textFont?.Dispose(); titleFont?.Dispose(); smallFont?.Dispose(); }
        base.Dispose(disposing);
    }
}
