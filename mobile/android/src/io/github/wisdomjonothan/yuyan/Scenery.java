package io.github.wisdomjonothan.yuyan;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import java.util.Random;

/** Original artwork. Only the empty keyboard background is cached, never keys or typed content. */
final class Scenery extends Drawable {
    private final boolean mini;
    private final Skin skin;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private Bitmap layer;
    private final Bitmap painting;
    private final Path shape=new Path();

    Scenery(Skin skin,boolean mini){this(skin,mini,null);}
    Scenery(Skin skin,boolean mini,Bitmap image){
        this.skin=skin;this.mini=mini;painting=skin.photo!=null?image:null;
    }
    @Override public void draw(Canvas canvas){
        Rect b=getBounds();
        if(b.isEmpty())return;
        // Set a pixel budget in landscape and on tablets.
        float ratio=Math.min(1,Math.min(1440f/b.width(),1120f/b.height()));
        int w=Math.max(1,Math.round(b.width()*ratio)),h=Math.max(1,Math.round(b.height()*ratio));
        if(layer==null || layer.getWidth()!=w || layer.getHeight()!=h){
            layer=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            Canvas c=new Canvas(layer);
            if(painting!=null)photo(c,w,h);
            else{
                c.scale(w/400f,h/310f);
                paintScene(c,(float)w/h);
            }
        }
        if(mini){
            canvas.save();
            shape.reset();shape.addRoundRect(b.left,b.top,b.right,b.bottom,b.height()*.2f,b.height()*.2f,Path.Direction.CW);
            canvas.clipPath(shape);
        }
        canvas.drawBitmap(layer,null,b,null);
        if(mini)canvas.restore();
    }
    private void photo(Canvas c,int width,int height){
        // Preserve the upper part of the painting across different key heights.
        int w=painting.getWidth(),h=painting.getHeight();
        int visible=Math.max(1,Math.round((float)w*height/width));
        Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
        // Desaturate the bundled painting once when building the cached layer.
        // Keep warm pigment in the midtones while protecting the highlights.
        if(skin==Skin.PALACE){
            ColorMatrix ink=new ColorMatrix();
            ink.setSaturation(.68f);
            ColorMatrix daylight=new ColorMatrix(new float[]{
                .965f,0,0,0,13, 0,.96f,0,0,12, 0,0,.95f,0,11, 0,0,0,1,0
            });
            ink.postConcat(daylight);
            paint.setColorFilter(new ColorMatrixColorFilter(ink));
        }
        if(visible<h){
            // Landscape: keep the pine, moon and boat at their natural aspect.
            // Only widen the mist between the left and right shores.
            int a=w*37/100,b=w*69/100;
            int left=Math.round((float)a*height/h),right=width-Math.round((float)(w-b)*height/h);
            c.drawBitmap(painting,new Rect(0,0,a,h),new Rect(0,0,left,height),paint);
            c.drawBitmap(painting,new Rect(a,0,b,h),new Rect(left,0,right,height),paint);
            c.drawBitmap(painting,new Rect(b,0,w,h),new Rect(right,0,width,height),paint);
        }else{
            int y=h/3,split=Math.round((float)y*width/w);
            c.drawBitmap(painting,new Rect(0,0,w,y),new Rect(0,0,width,split),paint);
            c.drawBitmap(painting,new Rect(0,y,w,h),new Rect(0,split,width,height),paint);
        }
        // Keep the transparent candidate rows legible above the pale mist.
        if(skin==Skin.MIST)fade(0,height*.34f,0x88191b1d,0x701c1e20,0x821d1f20,0x13262829);
        else fade(0,height*.34f,0x9d371f1d,0x902e1918,0x9e351e1b,0x1e392521);
        c.drawRect(0,0,width,height,p);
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
        swallow(c,x,y,scale,rotation,0xe3244f52);
    }
    private void swallow(Canvas c,float x,float y,float scale,float rotation,int color){
        c.save();c.translate(x,y);c.rotate(rotation);c.scale(scale,scale);
        shape.reset();shape.moveTo(-12,-6);shape.quadTo(-3,-5,0,-1);
        shape.quadTo(5,-5,13,-4);shape.quadTo(4,-2,1,1);
        shape.lineTo(2,4);shape.lineTo(-1,2);shape.lineTo(-4,4);shape.lineTo(-2,1);
        shape.quadTo(-4,-2,-12,-6);shape.close();
        solid(color);c.drawPath(shape,p);c.restore();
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
    // The full keyboard exposes the top 84 design units between the keys.
    // Keep the main illustration there and carry its texture below the caps.
    private void paintScene(Canvas c,float aspect){
        if(skin==Skin.PEAKS){peaks(c,aspect);return;}
        if(skin==Skin.ORBIT){orbit(c,aspect);return;}
        float scale=mini?2.7f:1;
        c.save();c.scale(1,scale);
        float unit=Math.min(2.4f,aspect*310/(400*scale));
        if(skin.photo!=null)inkLandscape(c,unit);
        else if(skin==Skin.PIXEL)pixel(c,unit);
        else bamboo(c,unit);
        // Narrow bands support the number and candidate rows. Leave a
        // clear window between the rows for the artwork and the seal.
        if(!mini && skin==Skin.BAMBOO){
            fade(0,83,0x12fffbe8,0x9efffbe8,0x00fffbe8,0xa3fffbe8,0x09fffbe8);
            c.drawRect(0,0,400,83,p);
        }else if(!mini && skin==Skin.PIXEL){
            fade(0,83,0x000c1031,0x480c1031,0x000c1031,0x610c1031,0x000c1031);
            c.drawRect(0,0,400,83,p);
        }
        c.restore();
        if(mini){
            // Fade behind the name, leaving the right side as a preview.
            int base=skin==Skin.PALACE?0xff30272a:skin==Skin.MIST?0xff262729:skin==Skin.PIXEL?0xff141441:0xfff5ecd3;
            solid(Color.WHITE);
            p.setShader(new LinearGradient(86,0,265,0,base,base&0xffffff,Shader.TileMode.CLAMP));
            c.drawRect(0,0,400,310,p);
        }
    }
    private void grain(Canvas c,int count,int bright,int dark){
        Random r=new Random(74);
        for(int i=0;i<count;i++){
            solid(i%2==0?bright:dark);
            float x=r.nextFloat()*400,y=r.nextFloat()*(mini?116:310);
            c.drawRect(x,y,x+.25f+r.nextFloat()*1.2f,y+.45f,p);
        }
    }
    private void pine(Canvas c,float x,float y,float k,Random rng){
        c.save();c.translate(x,y);c.scale(k,k);
        for(int j=0;j<4;j++){
            float dx=j*6-10,dy=rng.nextFloat()*4-1;
            for(int i=0;i<17;i++){
                double theta=(i+1.3)*Math.PI/20;
                float r=4+rng.nextFloat()*5;
                solid(i%7==0?0x70a8aba2:0xe5222627);
                p.setStrokeWidth(.6f+rng.nextFloat()*.75f);
                c.drawLine(dx,dy,dx+(float)Math.cos(theta)*r,dy-(float)Math.sin(theta)*r,p);
            }
        }
        c.restore();
    }
    // A small ink landscape while the photo loads and in both skin pickers.
    private void inkLandscape(Canvas c,float unit){
        boolean silk=skin==Skin.MIST;
        if(silk)fade(0,310,0xff534c43,0xff7d7161,0xff504f48,0xff292826);
        else fade(0,310,0xff4e3338,0xff91615b,0xff554246,0xff302328);
        c.drawRect(0,0,400,310,p);
        glow(c,285,46,107,0x4ccec1a9);
        c.save();c.translate(mini?292:280,mini?39:28);c.scale(1,unit);
        float r=mini?(silk?14:23):11;
        glow(c,0,0,r*3.7f,0x48d9c6a7);
        fade(-r,r,0xffddd1bd,0xffba9d83);c.drawCircle(0,0,r,p);c.restore();
        if(silk)fade(30,89,0x98a6a69c,0x3d818382);
        else fade(30,89,0x98bd8571,0x3d906f65);
        ridge(c,52,19,43,35,68,64,55,87,40,112,34,139,42,167,48,177,37,204,53,
             228,68,245,46,263,43,279,36,286,46,300,40,336,19,369,52,400,32);
        if(silk)fade(37,86,0xe14d5659,0x506f7979);
        else fade(37,86,0xe15b3a42,0x506a4b4f);
        ridge(c,32,21,39,45,53,71,49,110,45,126,74,151,63,182,59,196,50,222,60,
              253,77,262,51,303,52,322,52,340,26,357,42,380,61,394,47,400,42);
        fade(52,133,0xe02c3336,0x492c3131);
        ridge(c,45,26,55,43,73,79,70,98,64,112,68,128,74,159,88,189,58,222,68,
              256,85,288,71,324,66,350,61,376,60,400,39);
        line(c,0x5fbfc7c2,.55f,261,73,297,73,361,70,400,39);
        swallow(c,229,27,.73f,-13,0xff262729);swallow(c,210,34,.45f,14,0xff262729);
        // A broken pine branch and needle fans frame the left edge.
        Random rng=new Random(46);
        line(c,0xff222628,3.2f,-9,39,16,22,19,42,42,21,53,14,76,32,90,11);
        line(c,0xff222628,1.6f,20,31,42,15,26,19,52,11);
        line(c,0xff222628,1.5f,44,21,65,21,40,38,73,34);
        pine(c,46,12,1.35f,rng);pine(c,90,14,1.14f,rng);pine(c,68,35,.93f,rng);
        pine(c,14,26,1.4f,rng);pine(c,107,11,.68f,rng);
        if(!mini){
            fade(143,310,0x67313636,0xd61c2021);
            ridge(c,103,85,175,96,229,142,235,215,245,282,133,329,151,365,170,369,139,400,109);
        }
        grain(c,mini?320:1700,0x35d7d4c9,0x33232527);
        if(!mini){
            fade(0,105,0x82191b1d,0x6a191b1d,0x861d1e1f,0x001d1e1f);
            c.drawRect(0,0,400,105,p);
        }
    }
    private void spark(Canvas c,float x,float y,float size,int color){
        solid(color);
        c.drawRect(x-size*.5f,y-2.5f*size,x+size*.5f,y+2.5f*size,p);
        c.drawRect(x-size*2.5f,y-size*.5f,x+size*2.5f,y+size*.5f,p);
        solid(0xfff5feff);c.drawRect(x-size*.6f,y-size*.6f,x+size*.6f,y+size*.6f,p);
    }
    private void pixel(Canvas c,float unit){
        fade(0,310,0xff0c1031,0xff382572,0xff1e2859,0xff0c1031);
        c.drawRect(0,0,400,310,p);
        glow(c,268,54,102,0xb2582d9b);glow(c,114,71,114,0x694939cc);
        Random rng=new Random(26);
        p.setAntiAlias(false);
        for(int i=0;i<185;i++){
            float x=rng.nextInt(200)*2,y=rng.nextInt(156)*2;
            solid(i%3==0?0xaea58aff:0xbf8ce2ff);c.drawRect(x,y,x+1,y+1,p);
        }
        // A pixel planet, its ring and two moving points on a stepped orbit.
        c.save();c.translate(mini?297:280,mini?38:34);c.scale(1,Math.min(unit,1.36f));
        float s=mini?3.2f:1.3f;
        glow(c,0,0,s*17,0x787c72ff);
        for(int j=-8;j<=8;j++){
            int half=(int)Math.sqrt(73-j*j);
            solid(j<-4?0xffb9fbff:j<-2?0xff5acbe6:j==0||j==1?0xff8786fa:j<4?0xff7052ce:0xff452d9a);
            c.drawRect(-half*s,j*s,(half+1)*s,(j+1)*s,p);
        }
        solid(0xff5bfff7);
        for(int i=-14;i<=14;i++){
            float v=(float)Math.sqrt(1-i*i/196f);
            float y=Math.round(-i*.34f+v*3f);
            c.drawRect(i*s,y*s,(i+1)*s,(y+1)*s,p);
            if(Math.abs(i)>8){y=Math.round(-i*.34f-v*3);c.drawRect(i*s,y*s,(i+1)*s,(y+1)*s,p);}
        }
        c.restore();
        for(int i=0;i<200;i++){
            float x=i*2,y=Math.round((63-47*Math.sin((x-65)*.008)-x*.025)/2)*2;
            solid(0x5541ecff);c.drawRect(x,y,x+2,y+1,p);
            if(i%3!=0){solid(0x57678fff);c.drawRect(x,y+4,x+2,y+5,p);}
        }
        for(int i=0;i<3;i++){
            float start=49+i*15;
            for(int j=0;j<200;j++){
                float x=j*2;
                float value=start+Math.abs((x+i*28)%105-58)*.38f+4*(float)Math.sin(x*.12+i*38)+rng.nextInt(4);
                float y=Math.round(value/3)*3;
                solid(i==0?0xff53358e:i==1?0xff242357:0xff101434);
                c.drawRect(x,y,x+2,310,p);
                solid(i==0?0xff9174de:i==1?0xff3d68bd:0xff2576a1);
                c.drawRect(x,y,x+2,y+1.5f,p);
            }
        }
        // Original 19 x 11 sprite. The cyan wing and forked tail remain
        // distinct from the stars even at small preview sizes.
        c.save();c.translate(mini?212:191,mini?42:37);
        float zoom=mini?2.7f:1.65f;
        c.scale(zoom,zoom*Math.min(unit,1.32f));
        String[] bird={"     aa", "      baa","       bbaa  www"," aa     bbbaawwkwr",
                "   rr   bbbwwwwww","     rraawwwww","       awww","    rraabb","  rr  abb"," r    ab","     a"};
        for(int j=0;j<bird.length;j++)for(int i=0;i<bird[j].length();i++){
            char mark=bird[j].charAt(i);
            if(mark==' ')continue;
            solid(mark=='a'?0xff5ef7f7:mark=='b'?0xff076783:mark=='r'?0xffffac6c:mark=='k'?0xff162348:0xfffffff5);
            c.drawRect(i-9,j-5,i-8,j-4,p);
        }
        c.restore();
        spark(c,216,34,1.5f,0xffffdf79);
        spark(c,42,28,2,0xff64ffff);spark(c,127,41,1.6f,0xfffc91f1);
        spark(c,238,12,1.8f,0xffa8f6ff);spark(c,327,33,2,0xff6ae6ff);
        spark(c,386,20,1.2f,0xfff88bfb);spark(c,159,10,1.1f,0xffffeda1);
        if(!mini){
            for(int i=0;i<64;i++){
                float x=i*6.3f,y=200+rng.nextInt(63);
                solid(0xff302a68);c.drawRect(x,y,x+5.5f,310,p);
                for(float t=y+5;t<309;t+=7){
                    solid(rng.nextBoolean()?0xff58eeff:0xffdf65ff);c.drawRect(x+2,t,x+4,t+2,p);
                }
            }
        }
        p.setAntiAlias(true);
    }
    private void leaf(Canvas c,float x,float y,float angle,float length,int color){
        c.save();c.translate(x,y);c.rotate(angle);c.scale(length/40,length/40);
        shape.reset();shape.moveTo(0,0);shape.cubicTo(8,-6,21,-5,40,4);
        shape.cubicTo(20,1,15,5,0,0);shape.close();
        solid(color);c.drawPath(shape,p);c.restore();
    }
    private void leaves(Canvas c,float x,float y,float size,float angle){
        c.save();c.translate(x,y);c.rotate(angle);c.scale(size,size);
        line(c,0x9c24624b,1,0,0,14,-4,32,-2,49,2);
        leaf(c,4,-1,-58,28,0x9f2d5c42);leaf(c,9,-2,52,38,0x8d58753e);
        leaf(c,21,-2,26,42,0xb2245139);leaf(c,25,-2,-33,35,0x954e713e);
        leaf(c,36,0,2,41,0xba184d3a);leaf(c,44,2,34,27,0x99477249);c.restore();
    }
    private void stalk(Canvas c,float x,float y,float angle,float scale){
        c.save();c.translate(x,y);c.rotate(angle);c.scale(scale,scale);
        for(int i=-1;i<6;i++){
            float h=i*58;
            solid(Color.WHITE);
            p.setShader(new LinearGradient(0,0,11,0,new int[]{0xb339684b,0x6b78965e,0x86486a43},null,Shader.TileMode.CLAMP));
            c.drawRoundRect(0,h,11,h+57,2,2,p);
            line(c,0xbf365d3f,1.4f,-1,h,2,h+1,7,h+.2f,12,h-1);
            line(c,0x87fffee1,.7f,3,h+1,1,h+17,4,h+44,3,h+51);
        }
        c.restore();
    }
    private void bamboo(Canvas c,float unit){
        fade(0,310,0xfff5ecd3,0xfffffae9,0xffede6ca,0xffbac9a7);
        c.drawRect(0,0,400,310,p);
        grain(c,mini?900:5500,0x96fffef0,0x388d7c50);
        fade(46,102,0x8c9fb69f,0x069ab9a3);
        ridge(c,59,60,34,69,86,138,61,189,37,192,79,255,66,281,62,330,36,400,62);
        fade(65,125,0x66859e8c,0x1a84997c);
        ridge(c,70,65,39,102,88,150,80,227,69,263,100,299,88,337,69,355,55,400,63);
        stalk(c,394,56,-15,1.35f);stalk(c,360,7,-8,1);
        leaves(c,369,57,-1,34);leaves(c,360,7,-.96f,-11);
        leaves(c,390,60,-.82f,-12);
        stalk(c,14,42,13,.96f);leaves(c,24,39,.9f,-26);leaves(c,20,41,.62f,19);
        line(c,0x77548962,.8f,45,29,70,21,93,32,121,9);
        leaf(c,88,23,-25,32,0x854a773c);leaf(c,79,24,7,42,0x91316042);
        c.save();c.translate(mini?256:280,mini?39:38);c.scale(mini?1.9f:1,Math.min(unit,1.2f)*(mini?1.9f:1));c.rotate(-5);
        solid(0xffb74830);c.drawRoundRect(-8,-9,8,9,1.6f,1.6f,p);
        solid(0xfffbe9c7);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(.8f);
        c.drawRect(-6.5f,-7.5f,6.5f,7.5f,p);
        c.drawLines(new float[]{-3,-6,-5,0,-4,-3,-1,-3,-2,-3,-2,6,
                3,-6,1,0,2,-3,5,-3,4,-3,4,5,4,5,2,5},p);c.restore();
        if(!mini){
            stalk(c,54,155,14,1.38f);leaves(c,56,156,1.65f,8);leaves(c,360,206,-1.7f,8);
            leaves(c,318,245,-1.4f,-43);leaves(c,34,240,1,-44);
        }
    }
    @Override public void setAlpha(int alpha){ }
    @Override public void setColorFilter(ColorFilter value){ }
    @Override public int getOpacity(){return mini?PixelFormat.TRANSLUCENT:PixelFormat.OPAQUE;}
}
