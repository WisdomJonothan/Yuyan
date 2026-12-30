using System;
using System.Drawing;
using System.Drawing.Drawing2D;

namespace Yuyan;

// Original vector artwork. The sky is transparent in the popup so the
// ornament can sit between the preedit and page controls without a seam.
internal static partial class Scenery
{
    private static Color C(int hex,int a=255) => Color.FromArgb(a,(hex>>16)&255,(hex>>8)&255,hex&255);

    internal static void Draw(Graphics g, Rectangle box, Palette palette, bool full=false, bool lower=false)
    {
        if (!palette.Illustrated || box.Width<8 || box.Height<6) return;
        var state=g.Save();
        g.SetClip(box,CombineMode.Intersect);
        g.TranslateTransform(box.X,box.Y);
        g.SmoothingMode=SmoothingMode.AntiAlias;
        float w=box.Width,h=box.Height;
        if(palette.Painting)Palace(g,w,h,full,palette.Lakeside);
        else if(palette.Pixels)Arcade(g,w,h,full);
        else if(palette.InkWash)Bamboo(g,w,h,full);
        else Landscape(g,w,h,palette,full);
        if (!full)
        {
            Color sky=lower ? palette.Base : palette.Surface;
            float edge=Math.Min(w*.18f,h*.75f);
            using var haze=new LinearGradientBrush(new PointF(0,0),new PointF(edge,0),sky,Color.FromArgb(0,sky));
            haze.WrapMode=WrapMode.TileFlipX;
            g.FillRectangle(haze,0,0,edge,h);
            g.TranslateTransform(w,0);
            g.ScaleTransform(-1,1);
            g.FillRectangle(haze,0,0,edge,h);
        }
        g.Restore(state);
    }

    private static void Landscape(Graphics g,float w,float h,Palette palette,bool full)
    {
        float unit=Math.Min(w/240f,h/100f);
        bool night=palette.Night;
        if (full)
        {
            using var sky=new LinearGradientBrush(new PointF(0,-1),new PointF(0,h+1),
                C(night ? 0x13143C : 0xFFF8E9),C(night ? 0x7762AC : 0xF9DEB8));
            sky.WrapMode=WrapMode.TileFlipY;
            g.FillRectangle(sky,0,0,w,h);
        }
        float x=w*(night ? .70f : .63f),y=h*(full ? .31f : .42f);
        float radius=unit*(full ? 18 : 23);
        // Retain circular details at different window aspect ratios.
        void Disc(float cx,float cy,float r,Color color)
        {
            using var fill=new SolidBrush(color);
            g.FillEllipse(fill,cx-r,cy-r,r*2,r*2);
        }
        void Line(Color color,float width,params float[] xy)
        {
            using var pen=new Pen(color,Math.Max(.65f,unit*width)) {StartCap=LineCap.Round,EndCap=LineCap.Round};
            g.DrawLine(pen,xy[0]*w,xy[1]*h,xy[2]*w,xy[3]*h);
        }
        void Layer(int top,int bottom,float rim,params float[] shape)
        {
            var points=new PointF[shape.Length/2];
            for(int i=0;i<points.Length;i++) points[i]=new PointF(shape[i*2]*w,shape[i*2+1]*h);
            using var path=new GraphicsPath();
            path.AddBeziers(points);
            path.AddLine(w,h,0,h);
            path.CloseFigure();
            using var brush=new LinearGradientBrush(new PointF(0,h*.35f),new PointF(0,h),
                C(top),C(bottom,full ? 255 : 0));
            brush.WrapMode=WrapMode.TileFlipY;
            g.FillPath(brush,path);
            if (rim<=0) return;
            using var pen=new Pen(C(night ? 0xCABDFF : 0xD3A765,full ? 150 : 90),Math.Max(.65f,rim*unit));
            g.DrawBeziers(pen,points);
        }
        Disc(x,y,radius*1.9f,C(night ? 0xBAAEFF : 0xEB9C43,17));
        Disc(x,y,radius*1.4f,C(night ? 0xE4D9FF : 0xF0AF58,26));
        if (night)
        {
            void Star(float sx,float sy,float size)
            {
                float a=sx*w,b=sy*h,d=size*unit;
                using var star=new SolidBrush(C(0xFFF1C8));
                g.FillPolygon(star,new PointF[]{new(a,b-d),new(a+.2f*d,b-.2f*d),new(a+.8f*d,b),
                    new(a+.2f*d,b+.2f*d),new(a,b+d),new(a-.2f*d,b+.2f*d),new(a-.8f*d,b),new(a-.2f*d,b-.2f*d)});
            }
            for(int i=1;i<=32;i++)
                Disc(w*((i*43)%101)/101f,h*((i*i*17)%61)/100f,
                    Math.Max(.43f,(.5f+i%4*.26f)*unit),C(0xEEF1FF,100+i%5*30));
            Star(.22f,.37f,7); Star(.43f,.17f,4); Star(.88f,.45f,5); Star(.57f,.53f,4);
            using var moon=new GraphicsPath();
            float r=radius;
            moon.AddBezier(x-.1f*r,y-r,x-1.55f*r,y-.88f*r,x-1.1f*r,y+1.7f*r,x+.55f*r,y+.8f*r);
            moon.AddBezier(x+.55f*r,y+.8f*r,x+.76f*r,y+.69f*r,x+.96f*r,y+.34f*r,x+r,y+.18f*r);
            moon.AddBezier(x+r,y+.18f*r,x+.29f*r,y+.67f*r,x-.62f*r,y-.16f*r,x-.1f*r,y-r);
            using var glow=new SolidBrush(C(0xFFE5B1));
            g.FillPath(glow,moon);
            Line(C(0xC5D7FF,150),.9f,.25f,.49f,.41f,.25f);
            Line(C(0xE7DDFF,110),.6f,.14f,.31f,.23f,.18f);
            Layer(0x8671D6,0x453F8C,0, 0,.79f, .2f,.32f,.34f,.69f,.58f,.69f, .83f,.69f,.83f,.42f,1,.61f);
            Layer(0x5571B3,0x293A7D,1.2f, 0,.73f, .28f,.48f,.35f,.99f,.67f,.76f, .83f,.64f,.89f,.62f,1,.72f);
            Layer(0x414995,0x182355,.8f, 0,.91f, .18f,.94f,.22f,.59f,.48f,.79f, .74f,.99f,.85f,.78f,1,.67f);
            for(int i=0;i<4;i++)
                Line(C(0xFFE8B9,180-24*i),1.2f,.65f+i*.009f,.72f+i*.048f,.74f-i*.01f,.72f+i*.048f);
        }
        else
        {
            using var sun=new LinearGradientBrush(new PointF(x,y-radius),new PointF(x,y+radius),
                C(0xEB884C),C(0xF8BA56));
            g.FillEllipse(sun,x-radius,y-radius,radius*2,radius*2);
            Line(C(0xFFF7DC,200),2,.60f,.46f,.84f,.46f);
            Line(C(0xDE9F59,148),1,.08f,.37f,.22f,.37f);
            Line(C(0xDE9F59,130),1,.13f,.32f,.28f,.32f);
            Layer(0x96B9AF,0xE6E8D5,0, 0,.74f, .10f,.74f,.23f,.36f,.33f,.48f,
                .38f,.53f,.43f,.26f,.49f,.43f, .57f,.65f,.75f,.69f,.8f,.51f, .88f,.37f,.93f,.53f,1,.39f);
            Layer(0x598F88,0xC2DAD0,0, 0,.54f, .12f,.41f,.13f,.62f,.22f,.59f,
                .34f,.55f,.36f,.77f,.52f,.73f, .61f,.69f,.72f,.57f,.77f,.62f, .88f,.73f,.89f,.34f,1,.45f);
            Layer(0x327471,0x629691,1, 0,.69f, .11f,.49f,.17f,.89f,.3f,.73f,
                .38f,.61f,.46f,.96f,.63f,.85f, .82f,.74f,.89f,.81f,1,.55f);
            Layer(0x17504F,0x24595A,0, 0,.72f, .17f,.94f,.35f,.77f,.49f,.95f,
                .63f,1.08f,.81f,.77f,.89f,.82f, .94f,.86f,.97f,.7f,1,.71f);
            void Swallow(float cx,float cy,float size)
            {
                var saved=g.Save();
                g.TranslateTransform(cx*w,cy*h);
                g.ScaleTransform(unit*size,unit*size);
                using var ink=new SolidBrush(C(0x173F3E));
                g.FillPolygon(ink,new PointF[]{new(-14,-4),new(-3,-3),new(0,0),new(4,-6),
                    new(14,-11),new(6,-3),new(5,0),new(10,0),new(4,2),new(0,4),
                    new(-10,10),new(-5,4),new(-13,6),new(-4,1)});
                g.Restore(saved);
            }
            Swallow(.29f,.23f,.88f);
            Swallow(.42f,.14f,.50f);
        }
    }
}
