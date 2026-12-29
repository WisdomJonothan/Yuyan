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
    private int active, over = -99, header, controls, tagWidth;
    private float scale = 1;
    private Font textFont, smallFont, titleFont;
    private bool large;
    private int D(int n) => (int)Math.Round(n * scale);
    private Color Tone(int light, int dark) => Color.FromArgb(unchecked((int)0xFF000000) | (options.Dark ? dark : light));
    private Color Surface => Tone(0xFDFEFE,0x222B35);
    private Color Ink => Tone(0x182833,0xF0F5F8);
    private Color Subtle => Tone(0x596B7B,0xA4B4C2);
    private Color Accent => Tone(0x096A66,0x8CDFCD);
    private Color Hover => Tone(0xE5F1F0,0x30454D);
    private int Prefix => D(large ? 23 : 19);
    private bool Paging => options.Page > 0 || options.HasMore;
    private bool Toast => options.Toast.Length != 0;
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
        textFont = Style.Font((large ? 22 : 16) * scale);
        titleFont = Style.Font((large ? 15 : 13) * scale);
        smallFont = new Font("Segoe UI", (large ? 13 : 11.5f) * scale, GraphicsUnit.Pixel);
    }
    internal void Present(Frame frame)
    {
        var caret=frame.Caret;
        if (!frame.Composing && frame.Hint == "" && frame.Toast.Length == 0) { Hide(); return; }
        var work=Screen.FromPoint(caret.Location).WorkingArea;
        var bounds=LayoutPopup(frame,work,ScreenScale(caret.Location));
        bool changed = Size!=bounds.Size || Region==null;
        Bounds = bounds;
        if (changed)
        {
            using var path = Style.Round(new Rectangle(Point.Empty,bounds.Size),D(9));
            var old = Region; Region = new Region(path); old?.Dispose();
        }
        BackColor = Surface;
        if (!Visible) Show();
        Invalidate();
    }

    // Keep measurement and hit-testing in the same monitor's physical pixels.
    internal Rectangle LayoutPopup(Frame frame, Rectangle work, float dpi)
    {
        options=frame;
        SetupFonts(dpi);
        // The .NET Framework overload without a device context adds side
        // bearings even with NoPadding, unlike the actual DrawText call.
        using var metrics=CreateGraphics();
        int Measure(string s, Font font) => TextRenderer.MeasureText(metrics,s,font,Size.Empty,
            TextFormatFlags.NoPadding | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix).Width;
        cells.Clear(); over=-99; active=frame.Highlight;
        title = Toast ? frame.Toast : frame.Title;
        hint = frame.Hint;
        bool list = !Toast && frame.Composing;
        tag = list && frame.Items.Length!=0 ? frame.Tag : "";
        int margin=D(5), gap=D(3), row=D(large ? 37 : 29);
        int available=Math.Min(D(780),work.Width-4);
        int w=0, h=0;
        header=D(large ? 31 : 25);
        controls=list && Paging ? D(60) : 0;
        tagWidth=tag.Length==0 ? 0 : Measure(tag,smallFont)+D(tag=="语境" ? 19 : 8);
        if (Toast)
        {
            w=Measure(title,textFont)+D(20); h=D(large ? 38 : 32);
        }
        else if (list)
        {
            int x=margin,y=header;
            foreach (var display in frame.Items)
            {
                int width=Math.Min(Measure(display,textFont)+Prefix+D(10),available-2*margin);
                if (x+width>available-margin && x>margin) { x=margin; y+=row+gap; }
                cells.Add((new Rectangle(x,y,width,row),cells.Count,display));
                w=Math.Max(w,x+width+margin);
                x+=width+gap;
            }
            int room=available-controls-tagWidth-D(29);
            if (Measure(title,titleFont)>room && room>D(60))
            {
                // Keep the editing position visible on narrow screens.
                int cursor=title.IndexOf('│');
                if (cursor<0) cursor=title.Length;
                int start=0,end=title.Length;
                while (end>start && Measure(title.Substring(start,end-start),titleFont)>room-D(30))
                {
                    if (cursor-start>=end-cursor) start++;
                    else end--;
                }
                title=(start>0 ? "…" : "")+title.Substring(start,end-start)+(end<title.Length ? "…" : "");
            }
            w=Math.Max(w,Measure(title,titleFont)+controls+tagWidth+D(29));
            if(frame.Items.Length==0) h=header=D(large ? 38 : 32);
            else h=y+row+margin;
        }
        if (hint.Length>0) w=Math.Max(w,Measure(hint,textFont)+D(57));
        w=Math.Min(w,available);
        if (hint.Length>0)
        {
            int top=list ? h : margin;
            cells.Add((new Rectangle(margin,top,w-2*margin,row),-1,hint));
            h=top+row+margin;
        }
        if (controls>0)
        {
            if(frame.Page>0) cells.Add((new Rectangle(w-D(60),0,D(22),header),-2,""));
            if(frame.HasMore) cells.Add((new Rectangle(w-D(26),0,D(22),header),-3,""));
        }
        var caret=frame.Caret;
        int left=Math.Max(work.Left+2,Math.Min(caret.Left,work.Right-w-2));
        int topY=caret.Bottom+D(5);
        if (topY+h>work.Bottom) topY=caret.Top-h-D(5);
        int topBound=Math.Max(work.Top,Math.Min(topY,work.Bottom-h));
        return new Rectangle(left,topBound,w,h);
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

    private const TextFormatFlags Center = Style.Format | TextFormatFlags.HorizontalCenter;
    private void Panel(Graphics g, Rectangle r, int radius, Color start, Color end, Color edge)
    {
        using var path=Style.Round(r,D(radius));
        using var brush=new LinearGradientBrush(r,start,end,LinearGradientMode.Vertical);
        using var pen=new Pen(edge);
        g.FillPath(brush,path);
        g.DrawPath(pen,path);
    }

    private void Chevron(Graphics g, int x, bool next, bool enabled)
    {
        int y=header/2, d=D(3)*(next ? 1 : -1);
        using var pen=new Pen(enabled ? Subtle : Tone(0xCCD5DC,0x4A5866),1.25f*scale)
            { StartCap=LineCap.Round,EndCap=LineCap.Round,LineJoin=LineJoin.Round };
        g.DrawLines(pen,new Point[]{new(x-d/2,y-D(3)),new(x+d/2,y),new(x-d/2,y+D(3))});
    }

    private void Heading(Graphics g)
    {
        int left=D(12), right=Width-controls-tagWidth-D(8);
        var rect=new Rectangle(left,0,Math.Max(1,right-left),header);
        TextRenderer.DrawText(g,title,titleFont,rect,Tone(0x344857,0xC1D0DB),Style.Format);
        if (tag.Length!=0)
        {
            if (tag=="语境")
            {
                int x=right+D(6), y=header/2, r=D(5), inset=D(2);
                using var sparkle=new SolidBrush(Accent);
                g.FillPolygon(sparkle,new Point[]{new(x,y-r),new(x+inset,y-inset),new(x+r,y),
                    new(x+inset,y+inset),new(x,y+r),new(x-inset,y+inset),new(x-r,y),new(x-inset,y-inset)});
            }
            TextRenderer.DrawText(g,tag,smallFont,new Rectangle(right,0,tagWidth-D(3),header),
                Accent,Style.Format|TextFormatFlags.Right);
        }
        if (controls==0) return;
        foreach (var cell in cells)
            if (cell.Index < -1 && cell.Index==over)
            {
                var area=cell.Area;
                area.Inflate(-D(1),-D(3));
                Style.Fill(g,area,D(5),Hover);
            }
        Chevron(g,Width-D(49),false,options.Page>0);
        Chevron(g,Width-D(15),true,options.HasMore);
        TextRenderer.DrawText(g,(options.Page+1).ToString(),smallFont,
            new Rectangle(Width-D(42),0,D(20),header),Subtle,Center);
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        var g=e.Graphics;
        g.SmoothingMode=SmoothingMode.AntiAlias;
        Panel(g,new Rectangle(0,0,Width-1,Height-1),9,Surface,Tone(0xF5F8FA,0x19212B),Tone(0xCCD6DD,0x42505F));
        if (Toast)
        {
            TextRenderer.DrawText(g,title,textFont,ClientRectangle,Accent,Center);
            return;
        }
        if (options.Composing) Heading(g);
        foreach (var cell in cells)
        {
            if (cell.Index < -1) continue;
            var r=cell.Area;
            bool selected=cell.Index==active;
            if (selected)
                Panel(g,r,6,Tone(0x127D77,0x9BE8D6),Tone(0x09635F,0x75CFBF),Tone(0x096864,0x9FE8D8));
            else if (cell.Index==over) Style.Fill(g,r,D(6),Hover);
            if (cell.Index==-1)
            {
                if (options.Composing)
                {
                    using var rule=new Pen(Tone(0xDCE4E9,0x374551));
                    g.DrawLine(rule,D(11),r.Top-D(2),Width-D(11),r.Top-D(2));
                }
                var key=new Rectangle(r.X+D(6),r.Y+(r.Height-D(19))/2,D(30),D(19));
                Style.Fill(g,key,D(4),Tone(0xF0F4F6,0x273541),Tone(0xCFDADF,0x455563));
                TextRenderer.DrawText(g,"Tab",smallFont,key,Subtle,Center);
                TextRenderer.DrawText(g,cell.Text,textFont,new Rectangle(r.X+D(43),r.Y,r.Width-D(46),r.Height),Accent,Style.Format);
                continue;
            }
            TextRenderer.DrawText(g,(cell.Index+1).ToString(),smallFont,new Rectangle(r.X,r.Y,Prefix,r.Height),
                selected ? Tone(0xDAF9F2,0x145052) : Subtle,Center);
            TextRenderer.DrawText(g,cell.Text,textFont,
                new Rectangle(r.X+Prefix,r.Y,r.Width-Prefix-D(2),r.Height),
                selected ? Tone(0xFFFFFF,0x082F33) : Ink,Style.Format);
        }
    }

    internal int Hit(Point pt)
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
