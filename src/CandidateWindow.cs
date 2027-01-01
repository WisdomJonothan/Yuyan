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
    private readonly List<Rectangle> syllables = new();
    private string title = "", hint = "", tag = "";
    private int active, over = -99, header, controls, tagWidth;
    private Rectangle illustration;
    private Bitmap ornament;
    private Bitmap wallpaper,source;
    private Palette painted;
    private bool bottom;
    private Rectangle orderSwitch;
    private float scale = 1;
    private Font textFont, smallFont, titleFont;
    private Palette palette;
    private int fontSize;
    private readonly PopupEntrance entrance;
    private int headerTop;
    private Rectangle layoutArea;
    private readonly Bitmap scratch=new Bitmap(1,1);
    private readonly Graphics metrics;
    private int D(int n) => (int)Math.Round(n * scale);
    private int Step => (fontSize-16)/3;
    private int Prefix => D(19+Step*2);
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
        // Fonts are sized in physical pixels. Reuse a private memory DC
        // instead of acquiring the window's graphics on every keystroke.
        metrics=Graphics.FromImage(scratch);
        entrance = new PopupEntrance(this);
    }

    protected override bool ShowWithoutActivation => true;
    protected override CreateParams CreateParams
    {
        // CS_DROPSHADOW creates a separate window which has to be shown,
        // moved and hidden in lockstep with this one. Keep the drawn border.
        get { var cp = base.CreateParams; cp.ExStyle |= 0x08000080; return cp; }
    }
    protected override void WndProc(ref Message m)
    {
        if (m.Msg == 0x21) { m.Result = new IntPtr(3); return; } // MA_NOACTIVATE
        base.WndProc(ref m);
    }

    private void SetupFonts(float ratio)
    {
        if (textFont != null && Math.Abs(ratio - scale) < .01 && fontSize == options.FontSize) return;
        scale = ratio;
        fontSize = options.FontSize;
        textFont?.Dispose(); smallFont?.Dispose(); titleFont?.Dispose();
        textFont = Style.Font(fontSize * scale);
        titleFont = Style.Font((13+Step) * scale);
        smallFont = new Font("Segoe UI", (11.5f+Step*.75f) * scale, GraphicsUnit.Pixel);
    }
    // Render once into a throwaway bitmap on the presentation thread. No
    // window is shown, and only fonts and text-free artwork are reused.
    internal void Warm(Frame sample)
    {
        if(Visible || options!=null)return;
        var work=Screen.PrimaryScreen?.WorkingArea ?? Rectangle.Empty;
        if(work.Width<320 || work.Height<240)return;
        ApplyLayout(sample,work,ScreenScale(work.Location),0);
        using var buffer=new Bitmap(Width,Height);
        DrawToBitmap(buffer,ClientRectangle);
        // Initialize the transparency style off screen. Present checks the
        // current accessibility settings again and starts the actual fade.
        entrance.Prepare();
    }

    internal void Present(Frame frame)
    {
        var caret=frame.Caret;
        if (!frame.Composing && frame.Hint == "" && frame.Toast.Length == 0) { Hide(); return; }
        var work=Screen.FromPoint(caret.Location).WorkingArea;
        var dpi=ScreenScale(caret.Location);
        if(Visible && dpi==scale && work==layoutArea && frame.SameDisplay(options) &&
           palette==Palette.Resolve(frame.Skin) && (!palette.Painting || source==PalaceArtwork.Get(palette.Lakeside)))
            return;
        bool continuing=Visible && options!=null && frame.Composing && options.Composing &&
            frame.Skin==options.Skin && options.Vertical==frame.Vertical && scale==dpi &&
            frame.FontSize==options.FontSize && frame.Caret==options.Caret;
        ApplyLayout(frame,work,dpi,continuing ? Width : 0);
        if (!Visible)
        {
            entrance.Prepare();
            Show();
            entrance.Start();
        }
        Invalidate();
    }

    private void ApplyLayout(Frame frame,Rectangle work,float dpi,int previousWidth)
    {
        bool scaleChanged=scale!=dpi;
        var bounds=LayoutPopup(frame,work,dpi,previousWidth);
        layoutArea=work;
        bool changed=scaleChanged || Size!=bounds.Size || Region==null;
        if(Bounds!=bounds)Bounds=bounds;
        if(changed)
        {
            using var path=Style.Round(new Rectangle(Point.Empty,bounds.Size),D(9));
            var old=Region;Region=new Region(path);old?.Dispose();
        }
        BackColor=palette.Surface;
    }

    protected override void OnVisibleChanged(EventArgs e)
    {
        if(!Visible)entrance?.Cancel();
        base.OnVisibleChanged(e);
    }

    // Keep measurement and hit-testing in the same monitor's physical pixels.
    internal Rectangle LayoutPopup(Frame frame, Rectangle work, float dpi,int previousWidth=0)
    {
        options=frame;
        palette=Palette.Resolve(frame.Skin);
        SetupFonts(dpi);
        // The .NET Framework overload without a device context adds side
        // bearings even with NoPadding, unlike the actual DrawText call.
        int Measure(string s, Font font) => TextRenderer.MeasureText(metrics,s,font,Size.Empty,
            TextFormatFlags.NoPadding | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix).Width;
        cells.Clear(); over=-99; active=frame.Highlight;
        syllables.Clear();
        illustration=Rectangle.Empty;
        orderSwitch=Rectangle.Empty;
        title = Toast ? frame.Toast : frame.Title;
        hint = frame.Hint;
        bool list = !Toast && frame.Composing;
        tag = list && (frame.Items.Length!=0 || frame.Tag=="无替换") ? frame.Tag : "";
        int margin=D(5), gap=D(3), row=D(29+Step*4);
        int available=Math.Min(D(780),work.Width-4);
        int w=0, h=0;
        header=D(25+Step*3);
        controls=list && Paging ? D(60) : 0;
        tagWidth=tag.Length==0 ? 0 : Measure(tag,smallFont)+D(tag=="语境" ? 19 : 8);
        if (Toast)
        {
            w=Measure(title,textFont)+D(20); h=D(32+Step*3);
        }
        else if (list)
        {
            int x=margin,y=header,longest=0;
            bool vertical=frame.Vertical && header+margin+(row+gap)*
                (frame.Items.Length+(hint.Length>0 ? 1 : 0))<=work.Height;
            foreach (var display in frame.Items)
            {
                int width=Math.Min(Measure(display,textFont)+Prefix+D(10),available-2*margin);
                longest=Math.Max(longest,width);
                if ((vertical || x+width>available-margin) && x>margin) { x=margin; y+=row+gap; }
                cells.Add((new Rectangle(x,y,width,row),cells.Count,display));
                w=Math.Max(w,x+width+margin);
                x+=width+gap;
            }
            int room=available-controls-tagWidth-D(29);
            int titleWidth=Measure(title,titleFont);
            if (titleWidth>room && room>D(60))
            {
                // Keep the editing position visible on narrow screens.
                int cursor=title.IndexOf('│');
                if (cursor<0) cursor=title.IndexOf('【');
                if (cursor<0) cursor=title.Length;
                int start=0,end=title.Length;
                while (end>start && Measure(title.Substring(start,end-start),titleFont)>room-D(30))
                {
                    if (cursor-start>=end-cursor) start++;
                    else end--;
                }
                title=(start>0 ? "…" : "")+title.Substring(start,end-start)+(end<title.Length ? "…" : "");
                titleWidth=Measure(title,titleFont);
            }
            w=Math.Max(w,titleWidth+controls+tagWidth+D(29));
            if (frame.Syllables!=null && title==frame.Title && titleWidth<=room)
            {
                int x0=D(10),offset=0;
                foreach (string part in frame.Syllables)
                {
                    offset+=part.Length;
                    int x1=D(14)+Measure(title.Substring(0,offset),titleFont);
                    syllables.Add(new Rectangle(x0,0,x1-x0,header));
                    x0=x1;
                    offset++;
                }
            }
            if(frame.Items.Length==0) h=header=D(32+Step*3);
            else h=y+row+margin;
            if (vertical)
            {
                // The full row is clickable, including the space past shorter words.
                w=Math.Min(available,Math.Max(w,Math.Max(D(158),Measure(hint,textFont)+D(57))));
                for (int i=0;i<cells.Count;i++)
                {
                    var cell=cells[i];
                    cell.Area.Width=w-2*margin;
                    cells[i]=cell;
                }
            }
            if (palette.Illustrated && frame.Items.Length!=0)
            {
                // Draw only in measured whitespace. No extra rows, smaller
                // click targets or hidden text, even with a long preedit.
                int leftEdge=titleWidth+D(22);
                int space=Math.Min(w,available)-leftEdge-controls-tagWidth-D(13);
                int band=Math.Min(D(145),space);
                if (band>=D(57))
                    illustration=new Rectangle(leftEdge+(space-band)/2,D(1),band,header-D(2));
                else if (vertical && frame.Items.Length>=3 && w-longest>D(48))
                {
                    band=w-longest-D(9);
                    int height=Math.Min(band/2,row*2);
                    illustration=new Rectangle(longest+D(4),h-height-D(6),band,height);
                }
            }
        }
        if (hint.Length>0) w=Math.Max(w,Measure(hint,textFont)+D(57));
        w=Math.Min(w,available);
        // Modest contractions between consecutive keystrokes should not
        // resize the native window, move its arrows or rescale the paper.
        if(list && !frame.Vertical && previousWidth>w && previousWidth<=available &&
            previousWidth-w<=Math.Min(D(164),w*2/3))w=previousWidth;
        if(list && frame.OrderHint!="")
        {
            int span=Measure(frame.OrderHint,smallFont)+D(8);
            orderSwitch=new Rectangle(w-controls-span-D(8),0,span,header);
        }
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
        // A Tab suggestion can appear after a pause. Reserve its footprint
        // only for choosing an anchor, never an invisible clickable row.
        int footprint=h;
        if(list && frame.MaySuggest && hint.Length==0 && frame.Items.Length!=0)footprint+=row+margin;
        headerTop=0;
        if(topY+h>work.Bottom || (topY+footprint>work.Bottom && caret.Top-D(5)-footprint>=work.Top))
        {
            topY=caret.Top-h-D(5);
            // Expand away from the caret. The candidate, preedit and buttons
            // retain their screen coordinates when the suggestion comes in.
            if(list && hint.Length!=0)
            {
                headerTop=row+margin;
                for(int i=0;i<cells.Count;i++)
                {
                    var cell=cells[i];
                    cell.Area.Y=cell.Index==-1 ? margin : cell.Area.Y+headerTop;
                    cells[i]=cell;
                }
                if(!orderSwitch.IsEmpty)orderSwitch.Offset(0,headerTop);
                for(int i=0;i<syllables.Count;i++)
                {
                    var box=syllables[i];
                    box.Offset(0,headerTop);
                    syllables[i]=box;
                }
            }
        }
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
        int y=headerTop+header/2, d=D(3)*(next ? 1 : -1);
        using var pen=new Pen(enabled ? palette.Subtle : palette.Edge,1.25f*scale)
            { StartCap=LineCap.Round,EndCap=LineCap.Round,LineJoin=LineJoin.Round };
        g.DrawLines(pen,new Point[]{new(x-d/2,y-D(3)),new(x+d/2,y),new(x-d/2,y+D(3))});
    }

    private void Heading(Graphics g)
    {
        int left=D(12), right=Width-controls-tagWidth-D(8);
        if(!orderSwitch.IsEmpty && over==-2)
        {
            var area=orderSwitch;
            area.Inflate(0,-D(2));
            Style.Fill(g,area,D(4),palette.Hover);
        }
        if (over>=Engine.EditPickBase && over-Engine.EditPickBase<syllables.Count)
        {
            var area=syllables[over-Engine.EditPickBase];
            area.Inflate(0,-D(2));
            Style.Fill(g,area,D(4),palette.Hover);
        }
        var rect=new Rectangle(left,headerTop,Math.Max(1,right-left),header);
        TextRenderer.DrawText(g,title,titleFont,rect,palette.Ink,Style.Format);
        if (tag.Length!=0)
        {
            if (tag=="语境")
            {
                int x=right+D(6), y=headerTop+header/2, r=D(5), inset=D(2);
                using var sparkle=new SolidBrush(palette.Accent);
                g.FillPolygon(sparkle,new Point[]{new(x,y-r),new(x+inset,y-inset),new(x+r,y),
                    new(x+inset,y+inset),new(x,y+r),new(x-inset,y+inset),new(x-r,y),new(x-inset,y-inset)});
            }
            TextRenderer.DrawText(g,tag,smallFont,new Rectangle(right,headerTop,tagWidth-D(3),header),
                palette.Accent,Style.Format|TextFormatFlags.Right);
        }
        if (controls==0) return;
        foreach (var cell in cells)
            if (cell.Index < -1 && cell.Index==over)
            {
                var area=cell.Area;
                area.Inflate(-D(1),-D(3));
                Style.Fill(g,area,D(5),palette.Hover);
            }
        Chevron(g,Width-D(49),false,options.Page>0);
        Chevron(g,Width-D(15),true,options.HasMore);
        TextRenderer.DrawText(g,(options.Page+1).ToString(),smallFont,
            new Rectangle(Width-D(42),headerTop,D(20),header),palette.Subtle,Center);
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        var g=e.Graphics;
        g.SmoothingMode=SmoothingMode.AntiAlias;
        Panel(g,new Rectangle(0,0,Width-1,Height-1),9,palette.Surface,palette.Base,palette.Edge);
        var photo=palette.Painting ? PalaceArtwork.Get(palette.Lakeside) : null;
        if(photo!=null)
        {
            if(wallpaper==null || wallpaper.Size!=Size || source!=photo)
            {
                wallpaper?.Dispose();
                wallpaper=new Bitmap(Width,Height,System.Drawing.Imaging.PixelFormat.Format32bppPArgb);
                using var layer=Graphics.FromImage(wallpaper);
                PalaceArtwork.Cover(layer,photo,Width,Height,true,palette.Lakeside);
                source=photo;
            }
            var state=g.Save();
            using var path=Style.Round(new Rectangle(1,1,Width-2,Height-2),D(9));
            g.SetClip(path,CombineMode.Intersect);
            g.DrawImageUnscaled(wallpaper,0,0);
            g.Restore(state);
        }
        if (Toast)
        {
            TextRenderer.DrawText(g,title,textFont,ClientRectangle,palette.Accent,Center);
            return;
        }
        if (!illustration.IsEmpty && photo==null)
        {
            // Cache a single text-free drawing for this size and palette.
            // Moving it with the preedit or hovering does not repaint the art.
            bool lower=illustration.Y>=header;
            if(ornament==null || ornament.Size!=illustration.Size || painted!=palette || lower!=bottom)
            {
                ornament?.Dispose();
                ornament=new Bitmap(illustration.Width,illustration.Height,
                    System.Drawing.Imaging.PixelFormat.Format32bppPArgb);
                using var brush=Graphics.FromImage(ornament);
                Scenery.Draw(brush,new Rectangle(Point.Empty,illustration.Size),palette,lower:lower);
                painted=palette;bottom=lower;
            }
            g.DrawImageUnscaled(ornament,illustration.X,illustration.Y+headerTop);
        }
        if (options.Composing) Heading(g);
        foreach (var cell in cells)
        {
            if (cell.Index < -1) continue;
            var r=cell.Area;
            bool selected=cell.Index==active;
            if (selected)
                Panel(g,r,palette.Pixels ? 2 : 6,palette.Selection,palette.Shade,palette.Shade);
            else if (cell.Index==over) Style.Fill(g,r,D(6),palette.Hover);
            if (cell.Index==-1)
            {
                if (options.Composing)
                {
                    using var rule=new Pen(palette.Edge);
                    int line=headerTop==0 ? r.Top-D(2) : r.Bottom+D(2);
                    g.DrawLine(rule,D(11),line,Width-D(11),line);
                }
                var key=new Rectangle(r.X+D(6),r.Y+(r.Height-D(19))/2,D(30),D(19));
                Style.Fill(g,key,D(4),palette.Surface,palette.Edge);
                TextRenderer.DrawText(g,"Tab",smallFont,key,palette.Subtle,Center);
                TextRenderer.DrawText(g,cell.Text,textFont,new Rectangle(r.X+D(43),r.Y,r.Width-D(46),r.Height),palette.Accent,Style.Format);
                continue;
            }
            TextRenderer.DrawText(g,(cell.Index+1).ToString(),smallFont,new Rectangle(r.X,r.Y,Prefix,r.Height),
                selected ? palette.SelectedInk : palette.Subtle,Center);
            TextRenderer.DrawText(g,cell.Text,textFont,
                new Rectangle(r.X+Prefix,r.Y,r.Width-Prefix-D(2),r.Height),
                selected ? palette.SelectedInk : palette.Ink,Style.Format);
            // Keep whole sentences readable. Mark only the different
            // characters, using the same font metrics as the candidate.
            string head=options.CompareWith;
            if(head!=null && cell.Text.Length==head.Length && cell.Text!=head)
            {
                int Measure(int length)=>length==0 ? 0 :
                    TextRenderer.MeasureText(g,cell.Text.Substring(0,length),textFont,Size.Empty,
                        TextFormatFlags.NoPadding|TextFormatFlags.SingleLine|TextFormatFlags.NoPrefix).Width;
                using var ink=new Pen(selected ? palette.SelectedInk : palette.Accent,Math.Max(1,scale*1.4f));
                int y=r.Bottom-D(4);
                for(int i=0;i<head.Length;i++)
                {
                    if(head[i]==cell.Text[i])continue;
                    int x=r.Left+Prefix+Measure(i),end=r.Left+Prefix+Measure(i+1);
                    if(end<r.Right)g.DrawLine(ink,x+D(1),y,end-D(1),y);
                }
            }
        }
    }

    internal int Hit(Point pt)
    {
        if(orderSwitch.Contains(pt))return -2;
        for (int i=0;i<syllables.Count;i++)
            if (syllables[i].Contains(pt))return Engine.EditPickBase+i;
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
        if (e.Button == MouseButtons.Right && hit>=0 && hit<Engine.PageSize) Chosen?.Invoke(100+hit);
    }
    protected override void Dispose(bool disposing)
    {
        if (disposing)
        {
            entrance?.Dispose();
            metrics?.Dispose();scratch.Dispose();
            textFont?.Dispose(); titleFont?.Dispose(); smallFont?.Dispose();
            ornament?.Dispose(); wallpaper?.Dispose();
        }
        base.Dispose(disposing);
    }
}
