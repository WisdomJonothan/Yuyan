package io.github.wisdomjonothan.yuyan;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import java.util.Random;

/** Original artwork. Only the empty keyboard background is cached, never keys or typed content. */
final class Scenery extends Drawable {
    private final boolean night,mini;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private Bitmap layer;
    private final Path shape=new Path();

    Scenery(Skin skin,boolean mini){this.night=skin==Skin.ORBIT;this.mini=mini;}
    @Override public void draw(Canvas canvas){
        Rect b=getBounds();
        if(b.isEmpty())return;
        // Set a pixel budget in landscape and on tablets.
        int w=Math.min(1440,b.width()), h=Math.min(1120,b.height());
        if(layer==null || layer.getWidth()!=w || layer.getHeight()!=h){
            layer=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            Canvas c=new Canvas(layer);
            c.scale(w/400f,h/310f);
            if(night)orbit(c,(float)w/h);else peaks(c,(float)w/h);
        }
        if(mini){
            canvas.save();
            shape.reset();shape.addRoundRect(new RectF(b),b.height()*.2f,b.height()*.2f,Path.Direction.CW);
            canvas.clipPath(shape);
        }
        canvas.drawBitmap(layer,null,b,null);
        if(mini)canvas.restore();
    }
    private void solid(int color){
        p.setStyle(Paint.Style.FILL);p.setShader(null);p.setColor(color);
    }
    private void fade(float y,float bottom,int... colors){
        solid(Color.WHITE);
        p.setShader(new LinearGradient(0,y,0,bottom,colors,null,Shader.TileMode.CLAMP));
    }
    private void glow(Canvas c,float x,float y,float radius,int color){
        solid(Color.WHITE);
        p.setShader(new RadialGradient(x,y,radius,color,color&0xffffff,Shader.TileMode.CLAMP));
        c.drawCircle(x,y,radius,p);
    }
    private void ridge(Canvas c,float base,float... points){
        shape.reset();shape.moveTo(0,base);
        for(int i=0;i<points.length;i+=6)shape.cubicTo(points[i],points[i+1],points[i+2],points[i+3],points[i+4],points[i+5]);
        shape.lineTo(400,310);shape.lineTo(0,310);shape.close();
        c.drawPath(shape,p);
    }
    private void line(Canvas c,int color,float width,float... pts){
        shape.reset();shape.moveTo(pts[0],pts[1]);
        for(int i=2;i<pts.length;i+=6)shape.cubicTo(pts[i],pts[i+1],pts[i+2],pts[i+3],pts[i+4],pts[i+5]);
        solid(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(width);c.drawPath(shape,p);
    }
    private void swallow(Canvas c,float x,float y,float scale,float rotation){
        c.save();c.translate(x,y);c.rotate(rotation);c.scale(scale,scale);
        shape.reset();shape.moveTo(-12,-6);shape.quadTo(-3,-5,0,-1);
        shape.quadTo(5,-5,13,-4);shape.quadTo(4,-2,1,1);
        shape.lineTo(2,4);shape.lineTo(-1,2);shape.lineTo(-4,4);shape.lineTo(-2,1);
        shape.quadTo(-4,-2,-12,-6);shape.close();
        solid(0xe3244f52);c.drawPath(shape,p);c.restore();
    }
    private void peaks(Canvas c,float aspect){
        fade(0,310,0xfff9f0db,0xfffdf7e9,0xffbfd7cd,0xff659f98);
        c.drawRect(0,0,400,310,p);
        c.save();c.translate(mini?313:271,mini?93:27);c.scale(1,aspect*310/400);
        glow(c,0,0,51,0x55ffd39e);
        float r=mini?24:16;
        fade(-r,r,0xffffac6d,0xffe5724f);c.drawCircle(0,0,r,p);
        solid(0xaafff4d9);p.setStrokeWidth(.7f);p.setStyle(Paint.Style.STROKE);c.drawCircle(0,0,r+4,p);
        c.restore();
        if(mini)c.scale(1,2.85f);
        // Travelling mist and three overlapping ridgelines.
        line(c,0xaafffff9,1,239,37,278,32,305,43,354,35);
        line(c,0xddfff6e4,2,290,40,306,38,341,44,400,35);
        fade(24,84,0x9c94b7b4,0x2cf6f0dc);
        ridge(c,47,24,57,37,24,60,40,79,44,79,51,105,50,119,50,135,41,154,52,
            205,71,231,57,258,47,273,35,284,49,314,44,339,40,350,21,358,26,374,31,385,40,400,34);
        fade(35,88,0xbb6c9e98,0x59f8f4e2);
        ridge(c,32,16,36,19,47,35,49,51,54,62,65,93,60,125,55,154,48,190,65,
            232,75,260,54,290,61,328,63,327,48,346,46,362,47,377,30,400,26);
        fade(47,114,0xb546857d,0x6fa1c1b4,0x11eae9d9);
        ridge(c,72,20,76,28,59,46,64,80,70,116,87,150,75,190,62,194,66,210,72,
            251,89,279,67,307,69,334,73,343,56,365,60,375,61,393,48,400,46);
        line(c,0x92fff4d5,.85f,238,77,264,79,302,62,324,69,346,69,380,65,400,49);
        line(c,0x8dbe9258,.65f,0,71,47,52,105,95,162,72);
        swallow(c,218,21,.73f,-15);swallow(c,198,29,.4f,11);swallow(c,239,14,.33f,8);
        if(mini)return;
        fade(94,198,0x7facccc2,0x99e4ecda);
        ridge(c,98,54,133,81,102,116,114,196,126,228,174,306,121,346,78,377,109,400,102);
        fade(147,306,0x7373a39b,0xff1d625e);
        ridge(c,131,62,162,55,202,124,213,193,228,221,182,261,174,284,170,336,193,400,127);
        fade(218,310,0x42548278,0xff184c4e);
        ridge(c,203,35,185,97,308,179,283,248,278,292,225,339,221,364,211,378,194,400,169);
        for(int i=0;i<4;i++)line(c,0x99e6c695,.7f,0,242+i*5,151,305+i*4,294,203+i*7,400,191+i*12);
    }
    private void star(Canvas c,float x,float y,float r){
        shape.reset();shape.moveTo(x,y-r);
        shape.quadTo(x,y,x+r*.74f,y);shape.quadTo(x,y,x,y+r);
        shape.quadTo(x,y,x-r*.74f,y);shape.quadTo(x,y,x,y-r);shape.close();
        solid(0xffffedba);c.drawPath(shape,p);
    }
    private void orbit(Canvas c,float aspect){
        fade(0,310,0xff151533,0xff343463,0xff695292,0xff204f78,0xff111b3c);c.drawRect(0,0,400,310,p);
        if(mini)c.scale(1,2.8f);
        glow(c,310,44,102,0x895f5696);glow(c,30,84,110,0x493971a3);
        Random rng=new Random(17);
        for(int i=0;i<220;i++){
            solid(Color.argb(60+rng.nextInt(125),228,226,255));
            c.drawCircle(rng.nextInt(400),rng.nextInt(300),.18f+rng.nextFloat()*.65f,p);
        }
        line(c,0x65bcabed,.65f,103,0,160,49,316,89,400,25);
        line(c,0x75a2caff,.7f,117,81,191,56,308,-20,412,9);
        line(c,0x45a2caff,.6f,114,85,210,45,317,-18,412,12);
        float x=mini?310:271,y=26;
        c.save();c.translate(x,y);c.scale(1,aspect*310/(mini?1120:400));
        glow(c,0,0,40,0x50ffe3a1);
        shape.reset();shape.moveTo(4,-14);shape.cubicTo(-17,-19,-23,10,-4,15);
        shape.cubicTo(6,18,14,10,15,4);shape.cubicTo(1,12,-8,-6,4,-14);shape.close();
        fade(-15,16,0xfffff5d2,0xffffc587);c.drawPath(shape,p);
        c.restore();
        star(c,238,23,3.5f);star(c,309,12,2.8f);star(c,285,18,1.6f);
        star(c,202,38,2.6f);star(c,351,54,2.6f);star(c,73,14,2);
        for(int i=0;i<4;i++){
            int height=61+i*10;
            fade(height-10,height+50,0x474cb2d2,0x236458ac);
            ridge(c,height+12,79,41+i*10,154,107+i*12,228,84+i*5,299,54+i*9,367,94+i*10,400,51+i*9);
            line(c,0x888cd1ec,.65f,0,height+12,79,41+i*10,154,107+i*12,228,84+i*5,299,54+i*9,367,94+i*10,400,51+i*9);
        }
        if(mini)return;
        for(int i=0;i<9;i++){
            float t=i*5;
            line(c,0x808baae9,.8f,0,159+t,75,252-t,134,279+t,233,228+t,319,177+t,351,138+t,400,174+t);
            line(c,0x77dfb9e7,.75f,0,220+t,146,162+t,278,310-t,400,262+t);
        }
        star(c,88,196,4);star(c,306,251,4);star(c,125,252,3);star(c,276,140,4);
    }
    @Override public void setAlpha(int alpha){ }
    @Override public void setColorFilter(ColorFilter value){ }
    @Override public int getOpacity(){return mini?PixelFormat.TRANSLUCENT:PixelFormat.OPAQUE;}
}
