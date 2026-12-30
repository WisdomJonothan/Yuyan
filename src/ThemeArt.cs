using System;
using System.Drawing;
using System.Drawing.Drawing2D;

namespace Yuyan;

internal static partial class Scenery
{
    private static void Sky(Graphics g,float w,float h,int top,int bottom)
    {
        using var fill=new LinearGradientBrush(new PointF(0,-1),new PointF(0,h+1),C(top),C(bottom));
        g.FillRectangle(fill,0,0,w,h);
    }

    // A low-resolution landscape in square screen pixels. The grid follows
    // DPI without stretching the swallow or softening the stepped skyline.
    private static void Arcade(Graphics g,float w,float h,bool full)
    {
        if(full)Sky(g,w,h,0x171940,0x9D51AB);
        var state=g.Save();
        g.SmoothingMode=SmoothingMode.None;
        int cell=Math.Max(1,(int)Math.Round(Math.Min(h/42,w/88)));
        int width=(int)Math.Ceiling(w/cell),height=(int)Math.Ceiling(h/cell);
        using var ink=new SolidBrush(Color.White);
        void Block(int x,int y,int a,int b,int rgb,int alpha=255)
        {
            ink.Color=C(rgb,alpha);
            g.FillRectangle(ink,x*cell,y*cell,a*cell,b*cell);
        }
        void Star(int x,int y,int radius,int color)
        {
            Block(x-radius,y,2*radius+1,1,color);
            Block(x,y-radius,1,2*radius+1,color);
            if(radius>=3)Block(x-1,y-1,3,3,color);
            Block(x,y,1,1,0xFFFFFF);
        }
        int X(float x)=>(int)(width*x);
        int Y(float y)=>(int)(height*y);
        for(int i=0;i<Math.Min(width,62);i++)
            Block((i*73+7)%width,(i*i*7+9)%Math.Max(1,Y(.66f)),1,1,0xD6ECFF,85+(i%6)*25);
        Star(X(.21f),Y(.16f),1,0xFD9ED7);
        Star(X(.55f),Y(.16f),1,0x94EDFF);
        Star(X(.87f),Y(.43f),1,0xFFF0CA);
        // Cyan and violet trails curve toward the leading star.
        for(int i=0;i<X(.75f);i++)
        {
            float t=i/(width*.75f);
            int y=Y(.60f-.31f*t-.09f*(float)Math.Sin(t*Math.PI));
            if(i%9!=0)Block(i,y,1,1,0x70F2FF,70+(int)(t*165));
            if(i%7<4)Block(i,y+3,1,1,0xCB96FF,165);
            if(i%11<5)Block(i,y+5,1,1,0xFF83C7,100);
        }
        int sun=X(.75f),row=Y(.29f),r=Math.Max(2,Math.Min(4,height/11));
        Star(sun,row,r,0xFFDF76);
        for(int i=0;i<4;i++)
        {
            int sign=i%2==0?1:-1,step=i>=2?1:-1;
            Block(sun+sign*(r-1),row+step*(r-1),1,1,0xFFD16F);
        }
        void Ridge(int background,int lit,int edge,params float[] levels)
        {
            for(int i=0;i<width;i++)
            {
                float x=(levels.Length-1)*i/(float)width;
                int k=(int)x;
                float slope=levels[k+1]-levels[k];
                int y=Y(levels[k]+slope*(x-k));
                Block(i,y,1,height-y,slope<0 ? lit : background);
                if(slope<0)Block(i,y,1,1,edge);
            }
        }
        Ridge(0x442D80,0x744CAC,0xCF83EB,.65f,.56f,.69f,.7f,.51f,.67f,.63f,.48f,.68f,.66f,.54f);
        Ridge(0x222454,0x434493,0x668FED,.58f,.74f,.66f,.82f,.75f,.86f,.70f,.77f,.6f,.77f,.69f);
        Ridge(0x111431,0x232360,0x38A5C0,.95f,.77f,.94f,.86f,1,.91f,.85f,.98f,.86f,.72f,.86f);
        for(int k=0;k<width/4;k++)
            Block((k*31)%width,Y(.92f)+(k%3),1,1,k%3==0 ? 0xFFA379 : 0x7DF7FA);

        // Forward-swept wings, a pale breast, and two tapered tail feathers.
        string[] bird={
            "    cc            ",
            "     wc           ",
            "     wwc     c    ",
            "      wwcc  wc    ",
            "      wwwccwc www ",
            "oo     wwcwwwwdwwy",
            "  ooo  cwwwwwww   ",
            "    owoowwwww     ",
            "  oo   wwwc       ",
            "o     wwwc        ",
            "     wccc         ",
            "    cc            "
        };
        int stepSize=Math.Max(1,Math.Min(width/52,height/(full ? 24 : 17)));
        int left=X(.40f)-9*stepSize,top=Y(.39f)-6*stepSize;
        for(int j=0;j<bird.Length;j++)
        for(int i=0;i<bird[j].Length;i++)
        {
            int value=bird[j][i] switch { 'c'=>0x128699,'w'=>0xFBFFFF,'d'=>0x102B50,
                'o'=>0xFF8A61,'y'=>0xFFDD8C,_=>0 };
            if(value!=0)Block(left+i*stepSize,top+j*stepSize,stepSize,stepSize,value);
        }
        g.Restore(state);
    }

    private static void Bamboo(Graphics g,float w,float h,bool full)
    {
        if(full)Sky(g,w,h,0xFFFBEA,0xE8DFC2);
        float unit=Math.Min(w/230,h/100);
        void Wash(float baseY,int color,float phase)
        {
            var pt=new PointF[42];
            for(int i=0;i<40;i++)
            {
                float t=i/39f;
                float slope=(float)(.09*Math.Sin(t*9+phase)+.064*Math.Sin(t*17+phase)+.02*Math.Sin(t*48));
                pt[i]=new PointF(t*w,(baseY+slope)*h);
            }
            pt[40]=new PointF(w,h);pt[41]=new PointF(0,h);
            using var wash=new LinearGradientBrush(new PointF(0,h*.46f),new PointF(0,h),
                C(color,full?86:66),C(color,0));
            g.FillPolygon(wash,pt);
        }
        Wash(.67f,0x799778,1.3f);
        Wash(.78f,0x4B765B,3);
        if(full)
        {
            using var paper=new Pen(C(0xB4976A,38),.7f);
            for(int i=0;i<170;i++)
            {
                float x=w*((i*67)%211)/211f,y=h*((i*i+13*i)%179)/179f;
                g.DrawLine(paper,x,y,x+unit*(.7f+i%4),y+unit*(.35f-i%3*.2f));
            }
        }
        void Stem(float x,float slope,float thickness,int tint,int alpha)
        {
            float width=Math.Max(1.3f,thickness*unit);
            for(int i=-1;i<4;i++)
            {
                float a=.09f+i*.32f,b=a+.309f,xa=(x+slope*a)*w,xb=(x+slope*b)*w;
                using var stalk=new LinearGradientBrush(new PointF(xa,a*h),new PointF(xb,b*h),
                    C(tint,alpha),C(tint,(int)(alpha*.56f)));
                g.FillPolygon(stalk,new PointF[]{new(xa-width*.5f,a*h),new(xa+width*.5f,a*h),
                    new(xb+width*.47f,b*h),new(xb-width*.47f,b*h)});
                using var joint=new Pen(C(0x1D4B37,alpha),Math.Max(.65f,unit*1.35f));
                g.DrawBezier(joint,xa-width*.68f,a*h-unit,xa,a*h,xa,a*h+unit,xa+width*.7f,a*h-unit);
                using var light=new Pen(C(0xF8F7CB,85),Math.Max(.45f,unit*.7f));
                g.DrawLine(light,xa-width*.25f,a*h+unit,xb-width*.25f,b*h);
            }
        }
        void Leaf(float x,float y,float tx,float ty,float thick,int color,int alpha)
        {
            float dx=(tx-x)*w,dy=(ty-y)*h;
            float length=Math.Max(1,(float)Math.Sqrt(dx*dx+dy*dy));
            float nx=-dy*unit*thick/length,ny=dx*unit*thick/length;
            x*=w;y*=h;
            using var blade=new GraphicsPath();
            blade.AddBezier(x,y,x+.3f*dx-nx,y+.3f*dy-ny,x+.65f*dx-.7f*nx,y+.65f*dy-.7f*ny,x+dx,y+dy);
            blade.AddBezier(x+dx,y+dy,x+.5f*dx+.2f*nx,y+.5f*dy+.2f*ny,x+.2f*dx+.8f*nx,y+.2f*dy+.8f*ny,x,y);
            using var brush=new LinearGradientBrush(new PointF(x,y),new PointF(x+dx,y+dy),
                C(color,alpha),C(color,alpha*2/3));
            g.FillPath(brush,blade);
        }
        void Spray(float x,float y,float span,float rise,int color,int alpha)
        {
            using var twig=new Pen(C(color,alpha),Math.Max(.7f,unit*1.35f));
            g.DrawBezier(twig,x*w,y*h,(x+span*.46f)*w,(y+rise*.95f)*h,
                (x+span*.78f)*w,(y+rise*1.15f)*h,(x+span)*w,(y+rise)*h);
            for(int i=1;i<=5;i++)
            {
                float at=i*.18f,xx=x+span*at,yy=y+rise*(1-(1-at)*(1-at));
                float wing=(i%2==0 ? -.26f : .32f)*(1-at*.34f);
                Leaf(xx,yy,xx+span*(.42f-.05f*i),yy+wing,5.6f,color,alpha);
                Leaf(xx,yy,xx+span*.38f,yy+wing*.48f,4.4f,color,alpha*3/4);
            }
        }
        Stem(.91f,-.11f,6,0x658765,94);
        Spray(.92f,.53f,-.27f,-.32f,0x447858,125);
        Stem(.74f,.10f,7,0x2A5539,207);
        Spray(.78f,.41f,-.34f,-.19f,0x224E36,231);
        Spray(.81f,.72f,.17f,-.3f,0x1A4830,210);
        Stem(.08f,.12f,6,0x4B7141,165);
        Spray(.17f,.74f,.19f,-.29f,0x244E38,208);
        // A tiny hand-drawn bamboo seal, with the strokes left uninked.
        float size=Math.Max(6,unit*15);
        var saved=g.Save();
        g.TranslateTransform(.56f*w,.74f*h);
        g.RotateTransform(-4);
        g.ScaleTransform(size/16,size/16);
        using var stamp=new SolidBrush(C(0xB6422C,221));
        g.FillRectangle(stamp,-8,-9,16,18);
        using var cut=new Pen(C(0xFFF2D2),1.1f);
        g.DrawRectangle(cut,-6.6f,-7.5f,13.2f,15);
        for(int i=-5;i<=1;i+=6)
        {
            g.DrawLine(cut,i+1,-6,i,-2);
            g.DrawLine(cut,i,-4,i+4,-4);
            g.DrawLine(cut,i+2,-4,i+2,5);
        }
        g.DrawLine(cut,3,5,1,5);
        g.Restore(saved);
    }

    private static void Palace(Graphics g,float w,float h,bool full,bool lake)
    {
        var art=PalaceArtwork.Get(lake);
        if(art!=null)
        {
            PalaceArtwork.Cover(g,art,(int)w,(int)h,false,lake);
            return;
        }
        if(full)Sky(g,w,h,0x711F2B,0xCA513A);
        float unit=Math.Min(w/240,h/100),r=unit*19;
        float x=.68f*w,y=.36f*h;
        using var gold=new LinearGradientBrush(new PointF(x,y-r),new PointF(x,y+r),C(0xFFF2AE),C(0xEA993E));
        g.FillEllipse(gold,x-r,y-r,r*2,r*2);
        using var glint=new Pen(C(0xFFD985,189),Math.Max(.65f,unit*.9f));
        g.DrawEllipse(glint,x-r*1.15f,y-r*1.15f,r*2.3f,r*2.3f);
        for(int layer=0;layer<3;layer++)
        {
            var points=new PointF[62];
            for(int i=0;i<60;i++)
            {
                float t=i/59f;
                float wave=(float)(.13*Math.Cos(t*11+layer)+.07*Math.Sin(t*21+layer)+.02*Math.Sin(t*72));
                points[i]=new PointF(t*w,h*(.54f+layer*.15f+wave));
            }
            points[60]=new PointF(w,h);points[61]=new PointF(0,h);
            using var fill=new LinearGradientBrush(new PointF(0,h*.34f),new PointF(0,h),
                C(layer==0 ? 0xD1704A : 0x671327),C(0x280F21,full?255:0));
            g.FillPolygon(fill,points);
            if(layer==1)
            {
                var rim=new PointF[60];
                Array.Copy(points,rim,rim.Length);
                g.DrawLines(glint,rim);
            }
        }
        void Cloud(float px,float py,float span)
        {
            px*=w;py*=h;span*=unit;
            g.DrawLine(glint,px-span*2.8f,py,px,py);
            g.DrawArc(glint,px-span,py-span*2,span*2,span*2,90,-292);
            g.DrawLine(glint,px-span*1.7f,py+3*unit,px+span*2,py+3*unit);
        }
        Cloud(.24f,.36f,7);Cloud(.82f,.5f,5);
        for(int i=0;i<3;i++)
        {
            float bx=w*(.38f+i*.06f),by=h*(.2f+i%2*.08f),d=unit*(7-i);
            g.DrawLines(glint,new PointF[]{new(bx-d,by-d*.25f),new(bx,by+d*.3f),new(bx+d,by-d*.6f)});
        }
    }
}
