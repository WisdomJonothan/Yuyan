#import <UIKit/UIKit.h>
#import <dispatch/dispatch.h>
#include "Editing.hpp"
#include "Chat.hpp"
#include "Idioms.hpp"
#include <memory>

static NSString *stringOf(const std::string &s) {
    return [NSString stringWithUTF8String:s.c_str()] ?: @"";
}
static NSData *asset(NSString *name) {
    NSURL *url=[NSBundle.mainBundle URLForResource:name withExtension:nil];
    return url ? [NSData dataWithContentsOfURL:url options:NSDataReadingMappedAlways error:nil] : nil;
}
struct YYPalette {
    unsigned board,key,modifier,ink,accent,accentInk=0xffffff;
};
static constexpr NSInteger YYCloud=5,YYBay=6,YYPalace=7,YYOrbit=8,YYBamboo=9,YYMist=10;
static NSArray<NSString *> *skinNames() {
    return @[@"跟随系统",@"浅色",@"深色",@"青瓷",@"暮紫",@"云岫",@"星湾",@"丹阙",@"星轨",@"竹笺",@"烟汀"];
}
static YYPalette colors(NSInteger skin,UITraitCollection *traits) {
    static constexpr YYPalette schemes[]={
        {0xe5e9ef,0xffffff,0xcbd4df,0x1b2837,0x13695e},
        {0x171b21,0x363e49,0x262e38,0xf4f7fb,0x147466},
        {0xd4ebe3,0xf7fffa,0xb7d9cc,0x113d35,0x066856},
        {0x241f33,0x453a57,0x332c45,0xfff6ff,0x7950ac},
        {0xfff7e7,0xfffdf3,0xd4ede1,0x103c36,0x116354},
        {0x161936,0x273466,0x202949,0xf0efff,0xc2cbff,0x172145},
        {0x30272a,0x594646,0x403536,0xfff7ed,0xdec3a3,0x302527},
        {0x0c1031,0x342b73,0x171940,0xf7f7ff,0x66f1ec,0x101739},
        {0xf5ecd3,0xfffbea,0xd4dfc4,0x193f34,0x245c46,0xfffbe8},
        {0x262729,0x3d3f3e,0x2d3031,0xf1ece2,0xd9c6a7,0x262729}
    };
    if(skin<=0 || skin>YYMist)skin=traits.userInterfaceStyle==UIUserInterfaceStyleDark?2:1;
    return schemes[skin-1];
}
static UIColor *rgb(unsigned value) {
    return [UIColor colorWithRed:(value>>16)/255. green:((value>>8)&255)/255. blue:(value&255)/255. alpha:1];
}

// Draw at the keyboard's actual size. The sky and water can stretch across
// a landscape keyboard, but the small ornaments keep their point sizes.
static void wash(CGContextRef ctx,CGFloat y0,CGFloat y1,unsigned top,unsigned bottom,
                 CGFloat startAlpha=1,CGFloat endAlpha=1) {
    CGFloat stops[]={(top>>16)/255.,((top>>8)&255)/255.,(top&255)/255.,startAlpha,
                     (bottom>>16)/255.,((bottom>>8)&255)/255.,(bottom&255)/255.,endAlpha};
    CGColorSpaceRef space=CGColorSpaceCreateDeviceRGB();
    CGGradientRef gradient=CGGradientCreateWithColorComponents(space,stops,nullptr,2);
    CGContextDrawLinearGradient(ctx,gradient,{0,y0},{0,y1},0);
    CGGradientRelease(gradient);CGColorSpaceRelease(space);
}
static void landscape(CGContextRef ctx,CGSize size,BOOL night,BOOL preview) {
    CGFloat w=size.width,h=size.height;
    if(w<=0 || h<=0)return;
    wash(ctx,0,h,night?0x12152f:0xfff5e2,night?0x616aae:0xc4e4d8);
    auto tint=[](unsigned color,CGFloat alpha){[[rgb(color) colorWithAlphaComponent:alpha] setFill];};
    auto dot=[&](CGFloat x,CGFloat y,CGFloat r){CGContextFillEllipseInRect(ctx,CGRectMake(x-r,y-r,2*r,2*r));};
    // The sun or moon rests above the last column of keys.
    CGFloat x=w-(preview?12:29),y=preview?10:21,r=preview?5:12;
    tint(night?0xb8d4ff:0xfda654,.12);dot(x,y,r*1.6);
    tint(night?0xbcceff:0xf29235,.17);dot(x,y,r*1.25);
    if(night) {
        tint(0xfff3cf,1);
        CGContextMoveToPoint(ctx,x+.44*r,y-r);
        CGContextAddCurveToPoint(ctx,x-1.28*r,y-1.3*r,x-1.42*r,y+.85*r,x,y+r);
        CGContextAddCurveToPoint(ctx,x+.65*r,y+1.08*r,x+1.04*r,y+.51*r,x+1.05*r,y+.16*r);
        CGContextAddCurveToPoint(ctx,x-.13*r,y+.83*r,x-.58*r,y-.46*r,x+.44*r,y-r);
        CGContextFillPath(ctx);
        // Deterministic specks stay in place when the preedit opens.
        for(int i=0;i<(preview?10:55);i++) {
            CGFloat sx=std::fmod(27.+i*127.,w),sy=std::fmod(9.+i*i*13.+i*7.,preview?28.:111.);
            tint(0xe0eaff,.35+.15*(i%4));dot(sx,sy,.45+.23*(i%3));
        }
        if(!preview)for(CGPoint p:std::array<CGPoint,4>{{{w-54,13},{w-70,29},{.27*w,58},{.53*w,95}}}){
            tint(0xfff2d9,.93);
            CGContextMoveToPoint(ctx,p.x,p.y-4.5);
            for(CGPoint q:std::array<CGPoint,7>{{{.85,-1},{3.4,0},{.85,1},{0,4.5},{-.85,1},{-3.4,0},{-.85,-1}}})
                CGContextAddLineToPoint(ctx,p.x+q.x,p.y+q.y);
            CGContextFillPath(ctx);
        }
    }else{
        CGContextSaveGState(ctx);
        CGContextAddEllipseInRect(ctx,CGRectMake(x-r,y-r,r*2,r*2));CGContextClip(ctx);
        wash(ctx,y-r,y+r,0xffbb62,0xe67743);
        CGContextRestoreGState(ctx);
        auto swallow=[&](CGFloat sx,CGFloat sy,CGFloat scale){
            CGContextSaveGState(ctx);CGContextTranslateCTM(ctx,sx,sy);CGContextScaleCTM(ctx,scale,scale);
            tint(0x21483e,.92);
            CGContextMoveToPoint(ctx,-11,-6);
            CGContextAddCurveToPoint(ctx,-6,-5,-2,-4,0,-1);
            CGContextAddCurveToPoint(ctx,2,-4,7,-5,12,-4);
            CGContextAddCurveToPoint(ctx,7,-3,3,-2,1,1);
            CGContextAddLineToPoint(ctx,2,5);CGContextAddLineToPoint(ctx,-.3,2);
            CGContextAddLineToPoint(ctx,-3,5);CGContextAddLineToPoint(ctx,-1,1);
            CGContextAddCurveToPoint(ctx,-4,-3,-7,-4,-11,-6);
            CGContextFillPath(ctx);CGContextRestoreGState(ctx);
        };
        if(!preview){swallow(w-58,16,.76);swallow(w-73,27,.46);}
    }
    // One path per ridge or wave. Leave the header clear of dark shapes.
    auto begin=[&](CGFloat v){CGContextMoveToPoint(ctx,0,h*v);};
    auto curve=[&](CGFloat a,CGFloat b,CGFloat c,CGFloat d,CGFloat e,CGFloat f){
        CGContextAddCurveToPoint(ctx,a*w,b*h,c*w,d*h,e*w,f*h);
    };
    auto layer=[&](unsigned a,unsigned b){
        CGContextSaveGState(ctx);
        CGContextAddLineToPoint(ctx,w,h);CGContextAddLineToPoint(ctx,0,h);CGContextClip(ctx);
        wash(ctx,0,h,a,b);
        CGContextRestoreGState(ctx);
    };
    auto trace=[&](unsigned color,CGFloat opacity,CGFloat thickness){
        [[rgb(color) colorWithAlphaComponent:opacity] setStroke];
        CGContextSetLineWidth(ctx,thickness);CGContextStrokePath(ctx);
    };
    if(night) {
        if(!preview) {
            CGContextMoveToPoint(ctx,.25*w,0);curve(.47,.22,.68,.24,1,.11);
            trace(0xd5abff,.37,.58);
            begin(.42);curve(.37,.26,.77,-.03,1,.02);trace(0xbcdfff,.4,.66);
        }
        begin(.39);curve(.2,.19,.53,.62,1,.29);layer(0x45578b,0x7670c4);
        begin(.52);curve(.24,.74,.61,.23,1,.54);layer(0x99cdf9,0x363f86);
        begin(.56);curve(.24,.78,.61,.26,1,.55);layer(0x525fa1,0x181d51);
        begin(.62);curve(.33,.45,.62,.95,1,.68);layer(0x4d528c,0x232858);
        if(!preview)for(int i=0;i<5;i++){
            CGFloat t=.023*i;
            begin(.36+t);curve(.26,.19+t,.71,.58+t,1,.27+t);trace(0x9fd5ff,.48,.65);
            begin(.63+t);curve(.26,.92+t,.64,.49+t,1,.64+t);trace(0xb9a6ff,.57,.7);
            begin(.69+t);curve(.43,.54+t,.65,.97-t,1,.85+t);trace(0x95d7f7,.42,.7);
        }
        if(!preview)for(int i=0;i<10;i++){
            CGFloat len=4+(i*11)%27;
            tint(0xd2ebff,.33);
            CGContextFillRect(ctx,CGRectMake(x-len*.5+(i%3-1)*5,h*.48+i*4,len,.85));
        }
    }else{
        begin(.22);curve(.06,.25,.12,.13,.17,.17);curve(.23,.21,.23,.26,.29,.23);
        curve(.4,.16,.42,.31,.56,.26);curve(.67,.23,.68,.1,.77,.16);
        curve(.88,.2,.94,.1,1,.13);
        layer(0xafd0bd,0xfff6dc);
        begin(.3);curve(.16,.48,.22,.2,.33,.24);curve(.42,.25,.48,.38,.57,.36);
        curve(.74,.34,.75,.24,.84,.26);curve(.91,.28,.92,.2,1,.18);
        layer(0x6da598,0xeef4d9);
        wash(ctx,.23*h,.36*h,0xfff6dd,0xfff6dd,0,.63);
        wash(ctx,.36*h,.45*h,0xfff6dd,0xfff6dd,.63,0);
        begin(.39);curve(.15,.27,.22,.68,.42,.56);curve(.63,.45,.77,.64,1,.36);
        layer(0x28776a,0xc0dac2);
        begin(.79);curve(.32,.51,.52,1.09,1,.61);layer(0x97baa6,0x256c61);
        if(!preview){
            begin(.17);curve(.42,.12,.61,.25,1,.12);trace(0xfffce6,.94,1.1);
            begin(.27);curve(.13,.3,.21,.19,.33,.22);trace(0xbd955a,.65,.64);
            for(int i=0;i<4;i++){
                CGFloat t=.022*i;
                begin(.69+t);curve(.33,.98-t,.75,.54+t,1,.64+t);trace(0xfce3b0,.72,.7);
            }
        }
    }
}
// The crown of each scene sits in the free space at the right of the
// toolbar. Draw the same scene for the picker at a smaller point scale.
struct YYBrush {
    CGContextRef ctx;
    CGFloat w,h;
    void move(CGFloat x,CGFloat y)const{CGContextMoveToPoint(ctx,x,y);}
    void line(CGFloat x,CGFloat y)const{CGContextAddLineToPoint(ctx,x,y);}
    void curve(CGFloat a,CGFloat b,CGFloat c,CGFloat d,CGFloat e,CGFloat f)const{
        CGContextAddCurveToPoint(ctx,a,b,c,d,e,f);
    }
    void color(unsigned c,CGFloat alpha=1)const{
        CGContextSetRGBFillColor(ctx,(c>>16)/255.,((c>>8)&255)/255.,(c&255)/255.,alpha);
    }
    void fill(unsigned c,CGFloat alpha=1)const{color(c,alpha);CGContextFillPath(ctx);}
    void stroke(unsigned c,CGFloat alpha,CGFloat width)const{
        CGContextSetRGBStrokeColor(ctx,(c>>16)/255.,((c>>8)&255)/255.,(c&255)/255.,alpha);
        CGContextSetLineWidth(ctx,width);CGContextStrokePath(ctx);
    }
    void disc(CGFloat x,CGFloat y,CGFloat r,unsigned c,CGFloat alpha)const{
        color(c,alpha);CGContextFillEllipseInRect(ctx,CGRectMake(x-r,y-r,r*2,r*2));
    }
    void rect(CGFloat x,CGFloat y,CGFloat a,CGFloat b,unsigned c,CGFloat alpha=1)const{
        color(c,alpha);CGContextFillRect(ctx,CGRectMake(x,y,a,b));
    }
    void ridge(CGFloat top,unsigned light,unsigned dark)const{
        line(w,h);line(0,h);CGContextSaveGState(ctx);CGContextClip(ctx);
        wash(ctx,top,h,light,dark);CGContextRestoreGState(ctx);
    }
};
static void orbit(const YYBrush &p){
    const CGFloat w=p.w,h=p.h;
    wash(p.ctx,0,.59*h,0x0c1031,0x913ca4);wash(p.ctx,.59*h,h,0x913ca4,0x181b45);
    auto star=[&](CGFloat x,CGFloat y,CGFloat s,unsigned c){
        p.rect(x-2*s,y,5*s,s,c,.8);p.rect(x,y-2*s,s,5*s,c,.8);
        p.rect(x-s,y-s,3*s,3*s,c,.35);p.rect(x,y,s,s,0xfffffc);
    };
    for(int i=1;i<=74;i++){
        CGFloat x=floor(std::fmod(29.+i*101.,w)),y=floor(std::fmod(11.+i*i*17.+i*5.,h*.52));
        if(x>w-51 && y<42)continue;
        unsigned c=i%3?0x78f6ff:0xf8a7ff;
        if(!(i%11))star(x,y,2,c);else p.rect(x,y,1+i%2,1+i%2,c,.38+.25*(i%3));
    }
    // A small striped planet. Draw the back of its ring before the disc.
    const CGFloat cx=floor(w*.71),cy=floor(h*.32);
    auto ring=[&](int start,int end,CGFloat dy){
        for(int i=start;i<=end;++i){
            CGFloat offset=std::floor(std::sqrt(121.-i*i)*.25);
            CGFloat y=cy+2*std::round(-i*.4+dy*offset);
            p.rect(cx+2*i,y,2,2,0x77fff6);
            p.rect(cx+2*i,y+2,2,2,0x7e94ff,.67);
        }
    };
    ring(-11,11,-1);
    constexpr int widths[]={3,5,6,6,7,7,7,7,7,6,6,5,3};
    for(int i=0;i<13;i++){
        int radius=widths[i]*2;
        unsigned c=i<2?0xffcafa:i<4?0xf586dc:i==4?0xffbbeb:i<8?0xbd63df:i<10?0x7540ca:0x5b3daf;
        p.rect(cx-radius,cy-13+2*i,2*radius,2,c);
    }
    ring(-11,11,1);star(cx-23,cy-10,1,0xffdf84);
    // Steps stay on a fixed grid even in landscape. Draw whole ridges
    // as a single clipped path to keep the pixel edges crisp.
    auto mountains=[&](CGFloat baseline,CGFloat amplitude,CGFloat shift,unsigned top,unsigned bottom){
        p.move(0,h);
        for(int i=0;i<w;i+=4){
            auto triangle=[](CGFloat v){return std::abs(v-std::floor(v+.5))*2;};
            CGFloat u=i/w+shift;
            CGFloat y=baseline-amplitude*(triangle(u*3.4)+.4*triangle(u*9.1)+.15*triangle(u*22.));
            y=4*std::floor(y*h*.25);
            p.line(i,y);p.line(i+4,y);
        }
        p.ridge((baseline-1.6*amplitude)*h,top,bottom);
    };
    mountains(.68,.24,.04,0x9466d7,0x25225a);
    mountains(.78,.21,.2,0x454bab,0x201c54);
    mountains(.91,.20,.02,0x233275,0x100e36);
    for(int trail=0;trail<3;trail++){
        unsigned c=trail==1?0xb39aff:0x6efbfb;
        for(int i=0;i<w;i+=3){
            CGFloat u=i/w;
            CGFloat y=h*(.60-.56*u+.16*std::sin(5*u+.5*trail))+trail*7;
            y=2*std::floor(y*.5);
            p.rect(i,y-2,3,6,c,.11);p.rect(i,y,3,2,c,trail==0?.89:.55);
            if((i+trail*69)%123==0)star(i,y,2,c);
        }
    }
    for(int i=0;i<30;i++){
        CGFloat x=floor(std::fmod(31.+i*71.,w)),y=floor(h*(.81+.021*(i%8)));
        p.rect(x,y,2+i%3,2,i%3?0x66f1ec:0xffb4ff,.87);
    }
    // The split orange tail, white breast and dark teal wing read clearly
    // even in the last 50 points of the toolbar on a compact phone.
    static constexpr const char *sprite[]={
        "...W.............","...WW............","...WCC...........",
        "....WCCC.........","....WCTTC..WWW...",".....WCTTCWWTWY..",
        "......WTTWWWW....","....CWWWWWW......","..YCTTTWWC.......",
        "OO...YCCCT.......","....YO..WC.......","...O.....WT......",
        "..........C......"
    };
    for(int y=0;y<13;y++)for(int x=0;x<17;x++){
        char pixel=sprite[y][x];
        if(pixel=='.')continue;
        unsigned c=pixel=='W'?0xfffffb:pixel=='T'?0x11536b:pixel=='C'?0x41eee6:pixel=='Y'?0xffdf7a:0xff805b;
        p.rect(floor(w)-52+2*x,8+2*y,2,2,c);
    }
    star(floor(w)-12,14,2,0xffe48c);
}
static void bamboo(const YYBrush &p){
    const CGFloat w=p.w,h=p.h;
    wash(p.ctx,0,h,0xfff7dd,0xd8dfc3);
    // Flecks of hand-laid paper. Deterministic so input never moves them.
    for(int i=0;i<165;i++){
        CGFloat x=std::fmod(53.+i*131.,w),y=std::fmod(17.+i*i*37.+i*5.,h);
        p.move(x,y);p.line(x+1+i%6,y+(i%5-2)*.4);
    }
    p.stroke(0x996331,.16,.53);
    auto leaves=[&](CGFloat x,CGFloat y,CGFloat s){
        // A tapered brush stroke with an asymmetric tip and central fold.
        for(auto v:std::array<CGPoint,6>{{{-22,21},{-29,3},{-8,38},{13,34},{31,25},{34,-6}}}){
            CGFloat a=v.x*s,b=v.y*std::abs(s),dx=b*.18,dy=-a*.18;
            p.move(x,y);
            p.curve(x+a*.28-dx,y+b*.3-dy,x+a*.54,y+b*.9,x+a,y+b);
            p.curve(x+a*.62+dx,y+b*.55+dy,x+a*.42+dx,y+b*.31+dy,x,y);
            p.fill(a<0?0x326949:0x16452f,a<0?.74:.87);
            p.move(x,y);p.line(x+a*.8,y+b*.78);p.stroke(0xf6f3c7,.43,.45);
        }
    };
    auto cane=[&](CGFloat x,CGFloat lean,CGFloat width,CGFloat alpha){
        for(int i=0;i<5;i++){
            CGFloat y=h*(1.12-.28*i),u=x+lean*i;
            CGFloat v=u+lean,t=y-.28*h;
            p.move(u-width,y);p.line(u+width,y);p.line(v+width,t+2);
            p.curve(v+width*.6,t,v-width*.6,t,v-width,t+2);
            p.fill(0x326b46,alpha);
            p.move(u-width*.56,y);p.line(v-width*.5,t+4);p.stroke(0xf7ffc2,.46,width*.38);
            p.move(v-width-2,t+2);p.curve(v-width,t-1,v+width,t-1,v+width+2,t+2);
            p.stroke(0x113c2d,alpha,1.8);
        }
    };
    cane(w*.31,12,5,.17);cane(w*.84,-9,4,.2);
    cane(8,10,7,.72);cane(w-9,-14,6,.67);
    p.move(38,.28*h);p.curve(61,.22*h,97,.13*h,142,.22*h);
    p.move(82,.19*h);p.line(107,.09*h);
    p.move(w-37,.56*h);p.curve(w-64,.53*h,w-125,.35*h,w-166,.41*h);
    p.move(w-77,.49*h);p.line(w-92,.57*h);p.stroke(0x214d31,.84,1.9);
    leaves(78,.19*h,.86);leaves(135,.21*h,.82);leaves(107,.09*h,.65);
    leaves(w-157,.4*h,-1);leaves(w-94,.56*h,-.82);leaves(w-65,.5*h,-.55);
    leaves(18,.84*h,1.08);leaves(w-22,.24*h,-.85);
    // An engraved 竹 seal, with unprinted breaks in its vermilion frame.
    CGFloat x=w-39,y=9;
    p.rect(x,y,24,26,0xa53622,.95);
    for(int i=0;i<2;i++){
        CGFloat u=x+4+i*9;
        p.move(u+2,y+5);p.line(u,y+11);p.move(u+1,y+8);p.line(u+8,y+8);
        p.move(u+4,y+8);p.line(u+4,y+21);
        if(i)p.line(u+1,y+19);
    }
    p.stroke(0xfff2ca,.98,1.6);
    p.move(x+2,y+17);p.line(x+2,y+2);p.line(x+22,y+2);
    p.line(x+22,y+24);p.line(x+2,y+24);p.line(x+2,y+20);p.stroke(0xfff4d6,.92,.85);
}
static bool paintedSkin(NSInteger skin){return skin==YYPalace || skin==YYMist;}
static UIImage *painting(NSInteger skin){
    if(!paintedSkin(skin))return nil;
    NSData *bytes=asset(skin==YYMist?@"mist.jpg":@"palace.jpg");
    return bytes.length?[UIImage imageWithData:bytes]:nil;
}
// Preserve the pine, moon and boat. Only the centre stretches to fill space.
static void paintLandscape(CGContextRef ctx,CGSize size,UIImage *paper,BOOL silk){
    CGFloat w=size.width,h=size.height;
    if(!paper || paper.size.width<=0 || paper.size.height<=0){
        if(silk)wash(ctx,0,h,0x645b4e,0x262729);
        else wash(ctx,0,h,0x715256,0x403536);
        return;
    }
    CGFloat aspect=paper.size.width/paper.size.height;
    BOOL tall=w/h<aspect;
    CGFloat length=tall?h:w,natural=tall?w/aspect:h*aspect;
    CGFloat a=tall?.32:.37,b=tall?.74:.69;
    auto draw=[&](CGFloat from,CGFloat to,CGFloat start,CGFloat span){
        CGContextSaveGState(ctx);
        CGContextClipToRect(ctx,tall?CGRectMake(0,from,w,to-from):CGRectMake(from,0,to-from,h));
        [paper drawInRect:tall?CGRectMake(0,start,w,span):CGRectMake(start,0,span,h)];
        CGContextRestoreGState(ctx);
    };
    CGFloat first=round(a*natural),last=length-round((1-b)*natural);
    CGFloat middle=(last-first)/(b-a);
    draw(0,first,0,first/a);
    draw(first,last,first-a*middle,middle);
    draw(last,length,length-(length-last)/(1-b),(length-last)/(1-b));
    if(!silk){
        // Reduce the saturation of the red painting in the cached background.
        CGContextSaveGState(ctx);
        CGContextSetBlendMode(ctx,kCGBlendModeSaturation);
        [[UIColor.whiteColor colorWithAlphaComponent:.28] setFill];
        CGContextFillRect(ctx,CGRectMake(0,0,w,h));
        CGContextRestoreGState(ctx);
    }
}
static void scene(CGContextRef ctx,CGSize size,NSInteger skin,UIImage *paper,BOOL preview){
    CGFloat w=size.width,h=size.height;
    if(w<=0 || h<=0)return;
    if(paintedSkin(skin)){
        paintLandscape(ctx,size,paper,skin==YYMist);
        if(skin==YYMist)wash(ctx,0,h,0x202224,0x262729,.23,.08);
        // Fold the warmer exposure into the wash while keeping the candidate edge dark.
        else wash(ctx,0,h,0x433634,0x645652,.22,.09);
    }else if(skin==YYOrbit || skin==YYBamboo){
        CGFloat s=preview?.36:1;
        CGContextSaveGState(ctx);CGContextScaleCTM(ctx,s,s);
        YYBrush p{ctx,w/s,h/s};
        if(skin==YYOrbit)orbit(p);else bamboo(p);
        CGContextRestoreGState(ctx);
    }else landscape(ctx,size,skin==YYBay,preview);
}
@interface YYLandscape : UIView
@property NSInteger skin;
@property(nonatomic,strong) UIImage *paper;
@end
@implementation YYLandscape
- (void)drawRect:(CGRect)rect {
    scene(UIGraphicsGetCurrentContext(),self.bounds.size,self.skin,self.paper,NO);
}
@end

// Stretch only the flat centre. The rounded lip and top highlight retain
// their thickness on a narrow letter, a 9-key tile and the wide space bar.
static UIImage *capImage(YYPalette palette,NSInteger kind,BOOL solid,NSInteger skin) {
    UIGraphicsImageRenderer *renderer=[[UIGraphicsImageRenderer alloc] initWithSize:CGSizeMake(30,30)];
    UIImage *tile=[renderer imageWithActions:^(UIGraphicsImageRendererContext *surface){
        BOOL pixel=skin==YYOrbit,painted=paintedSkin(skin),leaf=skin==YYBamboo,night=skin==YYBay;
        UIBezierPath *path=[UIBezierPath bezierPathWithRoundedRect:CGRectMake(.4,.4,29.2,29.2)
                                                     cornerRadius:pixel?2:leaf || painted?6:9];
        unsigned color=kind==2?palette.accent:kind==1?palette.modifier:palette.key;
        CGFloat alpha=solid || kind==2?1.:painted?(kind==1?.86:.73):pixel || leaf?.76:night?.79:.69;
        if(skin!=YYPalace){[[rgb(color) colorWithAlphaComponent:alpha] setFill];[path fill];}
        [path addClip];
        if(skin==YYPalace){
            if(kind==2)wash(surface.CGContext,0,30,0xe4ccad,0xd7ba99);
            else if(kind==1)wash(surface.CGContext,0,30,0x46393a,0x3a3031,solid?1:.835,solid?1:.878);
            else wash(surface.CGContext,0,30,0x624e4d,0x503e3e,solid?1:.80,solid?1:.80);
        }else if(pixel){
            YYBrush tile{surface.CGContext,30,30};
            tile.rect(0,0,30,2,kind==2?0xcafffa:0x9996ff,.68);
            tile.rect(0,27,30,3,0x0b113e,.52);
            tile.rect(2,2,2,2,0xcffffd,.82);
            tile.rect(26,25,2,2,0x77f4ff,.8);
        }else if(painted){
            wash(surface.CGContext,0,10,0xf1ece2,0xf1ece2,kind==2?.12:.044,0);
            wash(surface.CGContext,21,30,0x211c1c,0x211c1c,0,.065);
        }else{
            wash(surface.CGContext,0,10,0xffffff,0xffffff,kind==2?.16:night?.08:.32,0);
        }
        UIColor *edge=painted?rgb(skin==YYMist?0xded8c9:0xd6b894):pixel?rgb(0x85edff):leaf?rgb(0x3b7052):UIColor.whiteColor;
        [[edge colorWithAlphaComponent:painted?.24:pixel?.38:leaf?.32:night?.29:.78] setStroke];
        path.lineWidth=leaf || painted?1.:1.35;[path stroke];
    }];
    return [tile resizableImageWithCapInsets:UIEdgeInsetsMake(11,11,11,11) resizingMode:UIImageResizingModeStretch];
}
static void clearStack(UIStackView *s) {
    for (UIView *v in s.arrangedSubviews) [v removeFromSuperview];
}

typedef NS_ENUM(NSInteger, YYPage) { YYType, YYNumber, YYSymbol, YYEmoji, YYSettings, YYExpand, YYWords, YYRevise, YYMemory };
@interface YuyanKeyboard : UIInputViewController
@end

@implementation YuyanKeyboard {
    NSArray<NSData *> *_assets;
    std::unique_ptr<yuyan::Decoder> _decoder;
    std::vector<yuyan::Candidate> _choices;
    std::vector<yuyan::Text> _sounds;
    yuyan::Composition _draft;
    yuyan::Terminology _terms;
    yuyan::Chat _chat;
    yuyan::Idioms _idioms;
    yuyan::RecentInput _context;
    NSTimer *_expiry;
    BOOL _writing,_continuation;
    std::vector<yuyan::Text> _shortcuts;
    BOOL _noChat;
    NSInteger _chatVersion;
    yuyan::WordMemory _learned;
    yuyan::WordMemory::Suggestion _suggestion;
    yuyan::Revision _revision;
    std::vector<yuyan::Candidate> _alternatives,_editRows,_followUps;
    std::string _sound;
    size_t _pageStart,_wordPage,_mark;
    BOOL _linkEdits,_marking,_saved,_ordinary;
    unsigned _groups;
    BOOL _learning,_pair,_prior,_fromPage,_confirmForget;
    UIStackView *_strip,*_body;
    YYLandscape *_scene;
    NSArray<UIImage *> *_capImages;
    UIImage *_swatches[YYMist-YYCloud+1];
    UIImage *_paintings[2];
    BOOL _requested[2];
    UIButton *_reading;
    NSLayoutConstraint *_height;
    YYPage _page;
    UIKeyboardType _fieldType;
    BOOL _nine,_latin,_upper,_private,_large,_caps,_noSuggestions,_sensitive,_opaqueCaps;
    NSTimer *_repeater;
    NSInteger _hour,_skin;
    NSDate *_lastShift;
    NSString *_document;
}

- (void)viewDidLoad {
    [super viewDidLoad];
    NSUserDefaults *prefs=NSUserDefaults.standardUserDefaults;
    _nine=[prefs boolForKey:@"nine"];
    _private=[prefs boolForKey:@"private"];
    _large=[prefs boolForKey:@"large"];
    _noSuggestions=[prefs boolForKey:@"noSuggestions"];
    _noChat=[prefs boolForKey:@"noChat"];
    _learning=[prefs boolForKey:@"learnSelections"];
    _learned.setLearnTwice([prefs boolForKey:@"learnTwice"]);
    _groups=(unsigned)[prefs integerForKey:@"termGroups"]&7;
    _skin=[prefs integerForKey:@"skin"];
    if(_skin<0 || _skin>=(NSInteger)skinNames().count)_skin=0;
    _strip=[UIStackView new]; _strip.axis=UILayoutConstraintAxisVertical;
    _body=[UIStackView new]; _body.axis=UILayoutConstraintAxisVertical;
    _body.distribution=UIStackViewDistributionFillEqually;
    _body.spacing=6;
    UIStackView *layout=[[UIStackView alloc] initWithArrangedSubviews:@[_strip,_body]];
    layout.axis=UILayoutConstraintAxisVertical;
    layout.spacing=5;
    layout.translatesAutoresizingMaskIntoConstraints=NO;
    self.view.backgroundColor=rgb(colors(_skin,self.traitCollection).board);
    _scene=[YYLandscape new];
    _scene.contentMode=UIViewContentModeRedraw;
    _scene.userInteractionEnabled=NO;_scene.isAccessibilityElement=NO;
    _scene.translatesAutoresizingMaskIntoConstraints=NO;_scene.hidden=YES;
    [self.view addSubview:_scene];
    [self.view addSubview:layout];
    [NSNotificationCenter.defaultCenter addObserver:self selector:@selector(contrastChanged:)
        name:UIAccessibilityReduceTransparencyStatusDidChangeNotification object:nil];
    UILayoutGuide *guide=self.view.safeAreaLayoutGuide;
    [NSLayoutConstraint activateConstraints:@[
        [_scene.topAnchor constraintEqualToAnchor:self.view.topAnchor],
        [_scene.leadingAnchor constraintEqualToAnchor:self.view.leadingAnchor],
        [_scene.trailingAnchor constraintEqualToAnchor:self.view.trailingAnchor],
        [_scene.bottomAnchor constraintEqualToAnchor:self.view.bottomAnchor],
        [layout.topAnchor constraintEqualToAnchor:guide.topAnchor constant:3],
        [layout.leadingAnchor constraintEqualToAnchor:guide.leadingAnchor constant:3],
        [layout.trailingAnchor constraintEqualToAnchor:guide.trailingAnchor constant:-3],
        [layout.bottomAnchor constraintEqualToAnchor:guide.bottomAnchor constant:-5]
    ]];
    NSArray *names=@[@"pinyin.yym",@"joins.bin",@"syllables.txt",@"follow.tsv",@"qwen-context.tsv",@"symbols.tsv",@"pairs.bin",@"triples.bin"];
    NSMutableArray *blocks=[NSMutableArray array];
    for(NSString *name in names) {
        NSData *block=asset(name);
        if(!block.length)break;
        [blocks addObject:block];
    }
    // Keep the optional sentence model mapped for the decoder's lifetime.
    // A missing or damaged model should leave ordinary typing available.
    BOOL validDictionary=blocks.count==names.count;
    NSData *model=asset(@"sentence.bin"),*association=asset(@"association.bin");
    NSData *gap=asset(@"gap.bin"),*usage=asset(@"usage.bin");
    if(model.length)[blocks addObject:model];
    if(association.length)[blocks addObject:association];
    if(gap.length)[blocks addObject:gap];
    if(usage.length)[blocks addObject:usage];
    _assets=blocks.copy;
    NSData *terms=asset(@"terms.tsv");
    if(terms.length)_terms.load(yuyan::View(static_cast<const char *>(terms.bytes),terms.length));
    NSData *chat=asset(@"chat.tsv");
    if(chat.length)_chat.load(yuyan::View(static_cast<const char *>(chat.bytes),chat.length));
    NSData *idioms=asset(@"idioms.tsv");
    if(idioms.length)_idioms.load(yuyan::View(static_cast<const char *>(idioms.bytes),idioms.length));
    if(validDictionary) {
        auto bytes=[](NSData *d){return yuyan::View(static_cast<const char *>(d.bytes),d.length);};
        try {
            _decoder=std::make_unique<yuyan::Decoder>(bytes(_assets[0]),bytes(_assets[1]),
                bytes(_assets[2]),bytes(_assets[3]),bytes(_assets[4]),bytes(_assets[5]));
            _decoder->loadLanguage(bytes(_assets[6]));
            _decoder->loadTriples(bytes(_assets[7]));
        }catch(const std::exception &) { _decoder.reset(); }
        if(_decoder && usage.length){
            try{_decoder->loadUsage(bytes(usage));}
            catch(const std::exception &){ /* Continue with dictionary weights. */ }
        }
        if(_decoder && model.length){
            try{
                _decoder->loadSentence(bytes(model));
                if(association.length)_decoder->loadAssociation(bytes(association));
                if(gap.length)_decoder->loadGap(bytes(gap));
            }
            catch(const std::exception &){ /* Use the dictionary and local tables. */ }
        }
    }
}
- (void)contrastChanged:(NSNotification *)event {
    if(_height && _skin>=YYCloud)[self render];
}
- (void)traitCollectionDidChange:(UITraitCollection *)previous {
    [super traitCollectionDidChange:previous];
    if(_height && (previous.userInterfaceStyle!=self.traitCollection.userInterfaceStyle ||
                   previous.accessibilityContrast!=self.traitCollection.accessibilityContrast ||
                   previous.verticalSizeClass!=self.traitCollection.verticalSizeClass))[self render];
}
- (void)viewWillAppear:(BOOL)animated {
    [super viewWillAppear:animated];
    if(!_height) {
        _height=[self.view.heightAnchor constraintEqualToConstant:270];
        _height.priority=999;
        _height.active=YES;
    }
    [self startField];
}
- (void)viewWillLayoutSubviews {
    [super viewWillLayoutSubviews];
    CGFloat next=self.traitCollection.verticalSizeClass==UIUserInterfaceSizeClassCompact ? 197 : (_large?316:273);
    if(_page==YYSettings && next>197)next=MAX(next,299);
    if(!_draft.code.empty())next+=30;
    if(_height.constant!=next)_height.constant=next;
}
- (void)viewWillDisappear:(BOOL)animated {
    [self stopDelete];[self reset];_learned.clear();
    clearStack(_strip);clearStack(_body);_reading=nil;
    _scene.paper=nil;
    if(_decoder)_decoder->releaseCache();
    [super viewWillDisappear:animated];
}
- (void)didReceiveMemoryWarning {
    [super didReceiveMemoryWarning];
    for(auto &image:_swatches)image=nil;
    for(int i=0;i<2;i++)if(_paintings[i] && _paintings[i]!=_scene.paper){
        _paintings[i]=nil;_requested[i]=NO;
    }
    if(_decoder) _decoder->releaseCache();
}
- (UIImage *)paperForSkin:(NSInteger)skin {
    if(!paintedSkin(skin))return nil;
    int slot=skin==YYMist?1:0;
    if(_requested[slot])return _paintings[slot];
    _requested[slot]=YES;
    __weak YuyanKeyboard *weakSelf=self;
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_USER_INITIATED,0),^{
        @autoreleasepool {
            UIImage *raw=painting(skin);
            if(!raw)return;
            UIImage *paper=[raw imageByPreparingForDisplay]?:raw;
            dispatch_async(dispatch_get_main_queue(),^{
                YuyanKeyboard *keyboard=weakSelf;
                if(!keyboard)return;
                keyboard->_paintings[slot]=paper;
                keyboard->_swatches[skin-YYCloud]=nil;
                if(keyboard->_skin==skin){
                    keyboard->_scene.paper=paper;
                    [keyboard->_scene setNeedsDisplay];
                }
                if(keyboard->_page==YYSettings)[keyboard renderKeys];
            });
        }
    });
    return nil;
}
- (void)clearContext {
    [_expiry invalidate];_expiry=nil;_context.clear();
}
- (void)endAssociation {
    if(_context.empty())return;
    [self clearContext];[self renderStrip];
}
- (void)selectionDidChange:(id<UITextInput>)input {
    [super selectionDidChange:input];
    if(!_writing)[self endAssociation];
}
- (void)textDidChange:(id<UITextInput>)input {
    [super textDidChange:input];
    if(!self.isViewLoaded || !_height)return;
    NSString *document=self.textDocumentProxy.documentIdentifier.UUIDString;
    if((document!=_document && ![document isEqualToString:_document]) ||
       self.textDocumentProxy.keyboardType!=_fieldType ||
       self.textDocumentProxy.isSecureTextEntry!=_sensitive) [self startField];
    else if(!_writing)[self endAssociation];
}
- (void)startField {
    [self reset];
    _confirmForget=NO;
    _document=self.textDocumentProxy.documentIdentifier.UUIDString;
    _sensitive=self.textDocumentProxy.isSecureTextEntry;
    if(_decoder && (_private || _sensitive))_decoder->forget();
    [self restoreWords];
    UIKeyboardType type=_fieldType=self.textDocumentProxy.keyboardType;
    _latin=_sensitive || !_decoder || type==UIKeyboardTypeEmailAddress || type==UIKeyboardTypeURL ||
           type==UIKeyboardTypeASCIICapable;
    _page=(type==UIKeyboardTypeNumberPad || type==UIKeyboardTypeASCIICapableNumberPad || type==UIKeyboardTypeDecimalPad ||
           type==UIKeyboardTypeNumbersAndPunctuation || type==UIKeyboardTypePhonePad)?YYNumber:YYType;
    _upper=_caps=NO;
    [self render];
}
- (void)restoreWords {
    _learned.clear();
    if(!_learning || _private || _sensitive)return;
    NSString *data=[NSUserDefaults.standardUserDefaults stringForKey:@"selectedWords"];
    if(data.length)_learned.restore(data.UTF8String);
}
- (BOOL)canLearn {
    return _learning && !_private && !_sensitive && !self.textDocumentProxy.isSecureTextEntry &&
           _document && [_document isEqualToString:self.textDocumentProxy.documentIdentifier.UUIDString];
}
- (void)saveWords {
    if(![self canLearn])return;
    if(!_learned.size())[NSUserDefaults.standardUserDefaults removeObjectForKey:@"selectedWords"];
    else [NSUserDefaults.standardUserDefaults setObject:stringOf(_learned.encode()) forKey:@"selectedWords"];
}
- (void)clearRevision {
    _revision.clear();_alternatives.clear();_editRows.clear();_followUps.clear();_sound.clear();
    _pair=_prior=_fromPage=_linkEdits=_marking=_saved=NO;
    if(_page==YYRevise)_page=YYType;
}
- (void)reset {
    [self clearRevision];
    _pageStart=0;
    _shortcuts.clear();
    _ordinary=NO;_suggestion={};
    _draft.clear(); [self clearContext]; _choices.clear(); _sounds.clear();
    if(_decoder)_decoder->clearPath();
    if(_page==YYExpand)_page=YYType;
}
- (UIButton *)button:(NSString *)title action:(NSString *)act size:(CGFloat)size kind:(NSInteger)kind {
    UIButton *b=[UIButton buttonWithType:UIButtonTypeSystem];
    b.accessibilityIdentifier=act;
    b.titleLabel.font=[UIFont systemFontOfSize:size weight:kind==2?UIFontWeightSemibold:UIFontWeightRegular];
    b.titleLabel.adjustsFontSizeToFitWidth=YES;
    b.titleLabel.minimumScaleFactor=.62;
    b.titleLabel.lineBreakMode=NSLineBreakByTruncatingTail;
    YYPalette c=colors(_skin,self.traitCollection);
    b.layer.cornerRadius=_skin==YYOrbit?2:kind==3?6:8;
    b.backgroundColor=kind==3?UIColor.clearColor:rgb(kind==2?c.accent:kind==1?c.modifier:c.key);
    if(_capImages && ![act hasPrefix:@"skin:"]) {
        if(kind==3){
            b.backgroundColor=[rgb(c.board) colorWithAlphaComponent:_opaqueCaps?1:paintedSkin(_skin)?.72:.81];
        }else{
            b.backgroundColor=UIColor.clearColor;
            [b setBackgroundImage:_capImages[kind] forState:UIControlStateNormal];
        }
    }
    [b setTitle:title forState:UIControlStateNormal];
    [b setTitleColor:rgb(kind==2?c.accentInk:c.ink) forState:UIControlStateNormal];
    if([act isEqualToString:@"space"])b.accessibilityHint=@"左右滑动移动拼音或正文光标";
    if([act isEqualToString:@"end"])b.accessibilityHint=@"轻点将光标移到拼音末尾";
    if([act isEqualToString:@"prevKey"])b.accessibilityLabel=@"拼音光标左移";
    if([act isEqualToString:@"nextKey"])b.accessibilityLabel=@"拼音光标右移";
    if([act isEqualToString:@"undoTone"])b.accessibilityLabel=@"撤回最后一个指定音节";
    if([act isEqualToString:@"clear"])b.accessibilityLabel=@"清空拼音和联想";
    if([act isEqualToString:@"more"])b.accessibilityLabel=_page==YYExpand?@"收起候选":@"展开候选";
    if([act isEqualToString:@"revise"])b.accessibilityHint=@"选择一个字，可更换同音字、相邻词或九键读音";
    if([act isEqualToString:@"revised"])b.accessibilityHint=@"保留修改并回到候选，尚未上屏";
    if([act isEqualToString:@"sendEdit"])b.accessibilityHint=@"把当前修改后的整句输入到正文";
    if([act isEqualToString:@"globe"]) {
        [b setImage:[UIImage systemImageNamed:@"globe"] forState:UIControlStateNormal];
        b.tintColor=rgb(c.ink);b.accessibilityLabel=@"切换输入法";
        [b addTarget:self action:@selector(handleInputModeListFromView:withEvent:) forControlEvents:UIControlEventAllTouchEvents];
    }else if([act isEqualToString:@"back"]) {
        b.accessibilityLabel=@"删除";
        [b addTarget:self action:@selector(beginDelete) forControlEvents:UIControlEventTouchDown];
        [b addTarget:self action:@selector(stopDelete) forControlEvents:UIControlEventTouchUpInside|UIControlEventTouchUpOutside|UIControlEventTouchCancel|UIControlEventTouchDragExit];
    }else{
        [b addTarget:self action:@selector(tap:) forControlEvents:UIControlEventTouchUpInside];
    }
    return b;
}
- (UIStackView *)row {
    UIStackView *row=[UIStackView new];
    row.distribution=UIStackViewDistributionFillEqually;row.spacing=4;
    [_body addArrangedSubview:row];return row;
}
- (void)add:(UIStackView *)row title:(NSString *)title id:(NSString *)key {
    BOOL text=[key hasPrefix:@"type:"] || [key hasPrefix:@"literal:"] || [key hasPrefix:@"pick:"] || [key hasPrefix:@"swap:"];
    NSInteger kind=([key isEqualToString:@"enter"] || [key isEqualToString:@"accept"])?2:(text?0:1);
    CGFloat size=title.length>1 ? (text?17:14) : 21;
    [row addArrangedSubview:[self button:title action:key size:size kind:kind]];
}
- (void)letters {
    NSArray *rows=@[@"qwertyuiop",@"asdfghjkl",@"zxcvbnm"];
    for(int i=0;i<3;i++) {
        UIStackView *r=[self row];
        if(i==1){r.layoutMarginsRelativeArrangement=YES;r.layoutMargins=UIEdgeInsetsMake(0,15,0,15);}
        if(i==2)[self add:r title:_latin?(_caps?@"⇪":_upper?@"⬆":@"⇧"):@"分词" id:_latin?@"shift":@"split"];
        NSString *line=rows[i];
        for(NSUInteger j=0;j<line.length;j++){
            NSString *s=[line substringWithRange:NSMakeRange(j,1)];
            if(_latin && _upper)s=s.uppercaseString;
            [self add:r title:s id:[@"type:" stringByAppendingString:s]];
        }
        if(i==2)[self add:r title:@"⌫" id:@"back"];
    }
}
- (void)keypad {
    NSArray *keys=@[@"分词",@"2 ABC",@"3 DEF",@"4 GHI",@"5 JKL",@"6 MNO",@"7 PQRS",@"8 TUV",@"9 WXYZ"];
    for(int i=0;i<3;i++){
        UIStackView *r=[self row];
        for(int j=0;j<3;j++){
            int n=i*3+j;
            [self add:r title:keys[n] id:n?[NSString stringWithFormat:@"type:%d",n+1]:@"split"];
        }
        [self add:r title:@[@"⌫",@"清空",@"确认"][i] id:@[@"back",@"clear",@"accept"][i]];
    }
}
- (NSString *)enterLabel {
    if(!_draft.code.empty())return _nine?@"选词":@"原文";
    switch(self.textDocumentProxy.returnKeyType){
        case UIReturnKeyGo:return @"前往";
        case UIReturnKeyNext:return @"下一个";
        case UIReturnKeySearch:return @"搜索";
        case UIReturnKeySend:return @"发送";
        case UIReturnKeyDone:return @"完成";
        default:return @"换行";
    }
}
- (void)bottom {
    UIStackView *r=[self row];
    r.distribution=UIStackViewDistributionFill;
    // The number panel always needs a decimal point, even when entered
    // from a Chinese layout. Preserve the user's language on return.
    BOOL ascii=_latin || _page==YYNumber;
    NSString *left=ascii?@",":@"，",*right=ascii?@".":@"。";
    if(_page==YYType && _latin){
        if(_fieldType==UIKeyboardTypeEmailAddress)left=@"@";
        if(_fieldType==UIKeyboardTypeURL)left=@"/";
    }
    NSArray *titles=@[@"",_page==YYType?@"123":@"返回",@"符",left,_latin?@"Space":@"空格",right,_latin?@"英":@"中",[self enterLabel]];
    NSArray *ids=@[@"globe",_page==YYType?@"num":@"home",@"mark",[@"literal:" stringByAppendingString:left],@"space",[@"literal:" stringByAppendingString:right],@"lang",@"enter"];
    double widths[]={1.1,1.22,.9,.85,2.85,.85,1,1.48};
    UIButton *unit=nil;
    for(int i=0;i<8;i++){
        UIButton *b=[self button:titles[i] action:ids[i] size:i==3||i==5?20:15 kind:i==7?2:(i==4?0:1)];
        [r addArrangedSubview:b];
        if(!unit)unit=b;
        else [b.widthAnchor constraintEqualToAnchor:unit.widthAnchor multiplier:widths[i]/widths[0]].active=YES;
        if(i==4) {
            UIPanGestureRecognizer *pan=[[UIPanGestureRecognizer alloc]initWithTarget:self action:@selector(pan:)];
            [b addGestureRecognizer:pan];
        }
        if(i==7)b.tag=431;
    }
}
- (void)pan:(UIPanGestureRecognizer *)sender {
    CGFloat x=[sender translationInView:self.view].x;
    if(fabs(x)>=13) {
        [sender setTranslation:CGPointZero inView:self.view];
        if(!_draft.code.empty()) {
            _draft.move((int)(x/13));
            [self updateCursor];
            return;
        }
        [self clearContext];
        [self.textDocumentProxy adjustTextPositionByCharacterOffset:x<0?-1:1];
        [self renderStrip];
    }
}
- (BOOL)paged {
    return _page==YYExpand && _draft.code.size()>=11 && !_choices.empty();
}
- (UIButton *)sentence:(const yuyan::Candidate &)item prefix:(NSString *)prefix compare:(yuyan::View)base action:(NSString *)action width:(CGFloat)width {
    auto palette=colors(_skin,self.traitCollection);
    NSString *title=[prefix stringByAppendingString:stringOf(item.text)];
    // Allow two lines on a narrow phone, including the rank and edit key.
    CGFloat available=width?width-8:MAX(320,self.view.bounds.size.width)-64;
    CGFloat size=title.length*16<=available?16:std::clamp(floor(available/ceil(title.length/2.)),9.,13.);
    UIButton *pick=[self button:title action:action size:size kind:width && base.empty()?2:0];
    pick.accessibilityLabel=title;
    if(width)[pick.widthAnchor constraintEqualToConstant:width].active=YES;
    else pick.contentHorizontalAlignment=UIControlContentHorizontalAlignmentLeading;
    pick.titleLabel.numberOfLines=2;pick.titleLabel.lineBreakMode=NSLineBreakByCharWrapping;
    if(!base.empty()){
        NSMutableAttributedString *label=[[NSMutableAttributedString alloc] initWithString:title
            attributes:@{NSForegroundColorAttributeName:rgb(palette.ink),NSFontAttributeName:pick.titleLabel.font}];
        for(size_t pos:yuyan::changedCharacters(base,item.text)){
            [label addAttributes:@{NSForegroundColorAttributeName:rgb(palette.accentInk),
                                   NSBackgroundColorAttributeName:rgb(palette.accent),
                                   NSFontAttributeName:[UIFont systemFontOfSize:size weight:UIFontWeightSemibold]}
                           range:NSMakeRange(prefix.length+pos,1)];
        }
        [pick setAttributedTitle:label forState:UIControlStateNormal];
    }
    return pick;
}
- (void)sentenceRows {
    yuyan::SentencePage page(_choices.size(),_pageStart,self.traitCollection.verticalSizeClass==UIUserInterfaceSizeClassCompact);
    for(size_t i=page.start;i<page.end;++i){
        const auto &item=_choices[i];
        BOOL complete=item.used==_draft.code.size();
        UIStackView *r=[self row];r.distribution=UIStackViewDistributionFill;
        NSString *kind=!complete?@"首段 · ":item.text==_suggestion.text?@"已学 · ":@"";
        NSString *prefix=[NSString stringWithFormat:@" %zu  %@",i+1,kind];
        yuyan::View base=i && complete && _choices.front().used==item.used?_choices.front().text:yuyan::View{};
        [r addArrangedSubview:[self sentence:item prefix:prefix compare:base action:[NSString stringWithFormat:@"pick:%zu",i] width:0]];
        if(yuyan::Revision::available(_draft.code,_draft.locked,item)){
            UIButton *edit=[self button:@"改" action:[NSString stringWithFormat:@"edit:%zu",i] size:16 kind:1];
            edit.accessibilityLabel=[NSString stringWithFormat:@"修改第 %zu 个候选",i+1];
            [edit.widthAnchor constraintEqualToConstant:44].active=YES;
            [r addArrangedSubview:edit];
        }
    }
    for(size_t i=page.end-page.start;i<page.step;++i)[_body addArrangedSubview:[UIView new]];
}
- (void)renderKeys {
    [self stopDelete];clearStack(_body);
    if(_page==YYType) {
        if(!_latin && _nine)[self keypad];else [self letters];
    }else if([self paged]){
        [self sentenceRows];return;
    }else if(_page==YYRevise && _marking){
        auto word=_revision.word(_mark);
        NSString *caption=word.used?[NSString stringWithFormat:@"记住「%@」",stringOf(word.text)]:@"再点另一端，选 2–6 个字";
        UIButton *save=[self button:caption action:@"saveWord" size:18 kind:word.used?2:1];
        save.enabled=word.used && [self canLearn];
        [_body addArrangedSubview:save];
        return;
    }else if(_page==YYExpand || _page==YYRevise) {
        BOOL editing=_page==YYRevise;
        if(editing && _alternatives.empty() && _followUps.empty()){
            UIStackView *r=[self row];
            if(_linkEdits)[self add:r title:@"没有可联改的字，返回单改" id:@"single"];
            else [self add:r title:@"没有其他候选，返回键盘" id:@"revised"];
            return;
        }
        const auto &choices=editing?_alternatives:_choices;
        UIScrollView *scroll=[UIScrollView new];
        [_body addArrangedSubview:scroll];
        UIStackView *list=[UIStackView new];
        list.axis=UILayoutConstraintAxisVertical;list.spacing=4;
        list.translatesAutoresizingMaskIntoConstraints=NO;
        [scroll addSubview:list];
        [NSLayoutConstraint activateConstraints:@[
            [list.leadingAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.leadingAnchor],
            [list.topAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.topAnchor],
            [list.trailingAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.trailingAnchor],
            [list.bottomAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.bottomAnchor],
            [list.widthAnchor constraintEqualToAnchor:scroll.frameLayoutGuide.widthAnchor]
        ]];
        if(editing)for(size_t i=0;i<_followUps.size();++i){
            NSString *action=[NSString stringWithFormat:@"continue:%zu",i];
            UIButton *b=[self sentence:_followUps[i] prefix:@" 联改 · " compare:_revision.preview().text action:action width:0];
            b.accessibilityHint=@"保留刚才的修改，再替换标色位置，可撤销";
            [b.heightAnchor constraintEqualToConstant:41].active=YES;
            [list addArrangedSubview:b];
        }
        for(size_t i=0;i<choices.size();) {
            UIStackView *r=[UIStackView new];r.spacing=4;r.distribution=UIStackViewDistributionFillEqually;
            [list addArrangedSubview:r];[r.heightAnchor constraintEqualToConstant:41].active=YES;
            if(editing && _linkEdits){
                NSString *action=[NSString stringWithFormat:@"swap:%zu",i];
                UIButton *option=[self sentence:choices[i] prefix:@"  " compare:_revision.preview().text action:action width:0];
                option.accessibilityHint=@"用这句预览替换标色的字，可撤销";
                [r addArrangedSubview:option];++i;continue;
            }
            // Size each row for its longest suggestion. A single-character
            // alternative must not squeeze the next full sentence into 1/4.
            size_t limit=editing && !_pair?7:4;
            for(size_t j=0;j<limit && i<choices.size();++j,++i) {
                size_t bytes=choices[i].text.size();
                size_t fit=bytes>18?1:bytes>9?2:bytes==3?7:4;
                if(j>=fit)break;
                limit=std::min(limit,fit);
                NSString *action=[NSString stringWithFormat:editing?@"swap:%zu":@"pick:%zu",i];
                [self add:r title:stringOf(choices[i].text) id:action];
            }
        }
        return;
    }else if(_page==YYSettings) {
        UIStackView *r=[self row];
        NSArray<NSString *> *names=skinNames();
        BOOL compact=self.traitCollection.verticalSizeClass==UIUserInterfaceSizeClassCompact;
        for(NSInteger i=0;i<(NSInteger)names.count;i++){
            if(compact?i==5:(i==3 || i==7))r=[self row];
            BOOL selected=i==_skin;
            NSString *title=selected?[@"✓ " stringByAppendingString:names[i]]:names[i];
            UIButton *b=[self button:title action:[NSString stringWithFormat:@"skin:%ld",(long)i] size:14 kind:selected?2:0];
            YYPalette sample=colors(i,self.traitCollection);
            if(i>=YYCloud){
                auto &sampleImage=_swatches[i-YYCloud];
                if(!sampleImage){
                    UIGraphicsImageRenderer *renderer=[[UIGraphicsImageRenderer alloc] initWithSize:CGSizeMake(90,48)];
                    UIImage *photo=[self paperForSkin:i];
                    sampleImage=[renderer imageWithActions:^(UIGraphicsImageRendererContext *ctx){
                        scene(ctx.CGContext,CGSizeMake(90,48),i,photo,YES);
                        wash(ctx.CGContext,5,20,sample.board,sample.board,0,.9);
                        wash(ctx.CGContext,20,30,sample.board,sample.board,.9,.9);
                        wash(ctx.CGContext,30,47,sample.board,sample.board,.9,0);
                    }];
                }
                [b setBackgroundImage:sampleImage forState:UIControlStateNormal];
                b.clipsToBounds=YES;
            }
            b.layer.cornerRadius=i==YYOrbit?2:8;
            b.backgroundColor=rgb(sample.key);
            [b setTitleColor:rgb(sample.ink) forState:UIControlStateNormal];
            b.layer.borderWidth=selected?2:.5;
            b.layer.borderColor=[rgb(sample.accent) colorWithAlphaComponent:selected?1:.42].CGColor;
            b.accessibilityLabel=[NSString stringWithFormat:@"%@皮肤",names[i]];
            if(i==YYPalace)b.accessibilityHint=@"朱红山水，浅金色首选";
            if(i==YYMist)b.accessibilityHint=@"茶灰绢本，墨色键帽，浅米色首选";
            if(i==YYOrbit)b.accessibilityHint=@"蓝紫像素夜空，青蓝方键";
            if(i==YYBamboo)b.accessibilityHint=@"米白纸色，青竹与朱印";
            if(selected)b.accessibilityTraits|=UIAccessibilityTraitSelected;
            [r addArrangedSubview:b];
        }
        r=[self row];
        [self add:r title:_private?@"隐私模式 开":@"隐私模式 关" id:@"privacy"];
        [self add:r title:_noSuggestions?@"联想 关":@"联想 开" id:@"suggest"];
        [self add:r title:_noChat?@"短句 关":@"短句 开" id:@"chatHints"];
        r=[self row];
        [self add:r title:_large?@"标准高度":@"加高键盘" id:@"large"];
        [self add:r title:@"词库与学习" id:@"words"];
        return;
    }else if(_page==YYMemory) {
        if(![self canLearn])return;
        yuyan::SentencePage page(_learned.size(),_wordPage,self.traitCollection.verticalSizeClass==UIUserInterfaceSizeClassCompact);
        for(size_t i=page.start;i<page.end;++i){
            const auto &entry=_learned.at(i);
            UIStackView *row=[self row];row.distribution=UIStackViewDistributionFill;
            NSString *label=[NSString stringWithFormat:@"%@  %@  %@",stringOf(entry.word),stringOf(entry.code),
                             entry.confirmed?@"优先":entry.spelling.empty()?@"短词":@"备选"];
            UIButton *title=[self button:label action:@"label" size:15 kind:0];
            title.userInteractionEnabled=NO;
            [row addArrangedSubview:title];
            UIButton *remove=[self button:@"忘记" action:[NSString stringWithFormat:@"remove:%zu",i] size:15 kind:1];
            remove.accessibilityLabel=[@"忘记" stringByAppendingString:stringOf(entry.word)];
            [remove.widthAnchor constraintEqualToConstant:64].active=YES;
            [row addArrangedSubview:remove];
        }
        for(size_t i=page.end-page.start;i<page.step;++i)[_body addArrangedSubview:[UIView new]];
        return;
    }else if(_page==YYWords) {
        UIStackView *r=[self row];
        NSArray *names=@[@"科技",@"办公",@"工程"];
        for(unsigned i=0;i<3;++i){
            BOOL enabled=(_groups&(1u<<i))!=0;
            NSString *label=[NSString stringWithFormat:@"%@ %@",names[i],enabled?@"开":@"关"];
            UIButton *b=[self button:label action:[NSString stringWithFormat:@"term:%u",i] size:16 kind:enabled?2:0];
            if(enabled)b.accessibilityTraits|=UIAccessibilityTraitSelected;
            b.enabled=_terms.size()>0;
            [r addArrangedSubview:b];
        }
        r=[self row];
        NSString *status=_private?@"隐私中 · 学习暂停":_learning?@"个人学习  开":@"个人学习  关";
        UIButton *learn=[self button:status action:@"learn" size:15 kind:(_learning && !_private)?2:1];
        learn.enabled=!_private;
        [r addArrangedSubview:learn];
        BOOL twice=_learned.learnTwice();
        UIButton *confirm=[self button:twice?@"选两次再记  开":@"选两次再记  关"
                                action:@"learnTwice" size:15 kind:twice && [self canLearn]?2:1];
        confirm.enabled=[self canLearn];
        if(twice)confirm.accessibilityTraits|=UIAccessibilityTraitSelected;
        [r addArrangedSubview:confirm];
        UILabel *hint=[UILabel new];hint.numberOfLines=2;hint.textAlignment=NSTextAlignmentCenter;
        hint.font=[UIFont systemFontOfSize:13 weight:UIFontWeightRegular];
        auto c=colors(_skin,self.traitCollection);
        hint.backgroundColor=rgb(c.board);hint.textColor=rgb(c.ink);
        hint.text=[self canLearn]?[NSString stringWithFormat:@"本机已记 %zu / 256 个短词，关闭后保留。\n%@",
                   _learned.size(),twice?@"同框同码手选同词两次才保存。记词立即生效。":@"手选一次保存，记词或再选一次可在句中优先。"]:
                   @"开启个人学习后可选择「选两次再记」。\n本机保存 2–6 字短词，最多 256 条。关闭后保留。";
        [_body addArrangedSubview:hint];
        r=[self row];
        if([self canLearn] && _learned.size() && !_confirmForget)[self add:r title:@"管理已学词" id:@"memory"];
        [self add:r title:_confirmForget?@"确认清除本次记忆及本机已学词":@"清除选词记忆" id:@"forget"];
        return;
    }else{
        NSArray *rows=_page==YYNumber?@[@[@"1",@"2",@"3",@"+"],@[@"4",@"5",@"6",@"-"],@[@"7",@"8",@"9",@"0"]]:
          (_page==YYEmoji?@[@[@"😀",@"😄",@"😂",@"🤣",@"😊",@"🥰",@"😍"],
                           @[@"😅",@"😭",@"😢",@"😎",@"🤔",@"🙃",@"😴"],
                           @[@"👍",@"👏",@"💪",@"🙏",@"🌹",@"❤️",@"🎉"]]:
                          @[@[@"，",@"。",@"？",@"！",@"、",@"：",@"；",@"…"],
                            @[@"“",@"”",@"（",@"）",@"《",@"》",@"【",@"】"],
                            @[@"@",@"#",@"$",@"%",@"&",@"*",@"_",@"~"]]);
        if(_page==YYSymbol && _latin)rows=@[@[@",",@".",@"?",@"!",@"'",@"\"",@":",@";"],
                                           @[@"(",@")",@"[",@"]",@"{",@"}",@"<",@">"],
                                           @[@"@",@"#",@"$",@"%",@"&",@"*",@"_",@"-"]];
        for(int i=0;i<3;i++){
            UIStackView *r=[self row];
            for(NSString *s in rows[i])[self add:r title:s id:[@"literal:" stringByAppendingString:s]];
            [self add:r title:@[@"⌫",@"/",@"="][i] id:@[@"back",@"literal:/",@"literal:="][i]];
        }
    }
    [self bottom];
}
- (UIStackView *)scrollRow:(CGFloat)height {
    UIScrollView *scroll=[UIScrollView new];scroll.showsHorizontalScrollIndicator=NO;
    [_strip addArrangedSubview:scroll];[scroll.heightAnchor constraintEqualToConstant:height].active=YES;
    UIStackView *line=[UIStackView new];line.spacing=3;
    line.translatesAutoresizingMaskIntoConstraints=NO;
    [scroll addSubview:line];
    [NSLayoutConstraint activateConstraints:@[
        [line.topAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.topAnchor],
        [line.bottomAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.bottomAnchor],
        [line.leadingAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.leadingAnchor],
        [line.trailingAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.trailingAnchor],
        [line.heightAnchor constraintEqualToAnchor:scroll.frameLayoutGuide.heightAnchor]
    ]];
    return line;
}
- (UIButton *)chip:(UIStackView *)line text:(NSString *)label action:(NSString *)act primary:(BOOL)primary size:(CGFloat)size {
    UIButton *b=[self button:label action:act size:size kind:[act hasPrefix:@"chat:"]?1:primary?2:3];
    BOOL compact=_capImages && _page==YYType && _draft.code.empty();
    CGFloat width=[label sizeWithAttributes:@{NSFontAttributeName:b.titleLabel.font}].width+(compact?9:20);
    CGFloat target=[act hasPrefix:@"char:"]?35:MAX(compact?36:40,ceil(width));
    if(!_shortcuts.empty() && !_draft.code.empty()){
        if([act isEqualToString:@"end"])target=std::min<CGFloat>(target,82);
        if([act hasPrefix:@"chat:"]){
            CGFloat room=(MAX(320,self.view.bounds.size.width)-145)/_shortcuts.size();
            target=std::min<CGFloat>(target,room);
        }
    }
    [b.widthAnchor constraintEqualToConstant:target].active=YES;
    [line addArrangedSubview:b];
    return b;
}
- (void)pageControls {
    UIStackView *line=[self scrollRow:39];
    yuyan::SentencePage page(_choices.size(),_pageStart,self.traitCollection.verticalSizeClass==UIUserInterfaceSizeClassCompact);
    _pageStart=page.start;
    [self chip:line text:@"⌃" action:@"more" primary:NO size:18];
    UIButton *prev=[self chip:line text:@"上页" action:[NSString stringWithFormat:@"page:%zu",page.previous()] primary:NO size:14];
    prev.enabled=page.start!=0;
    NSString *label=[NSString stringWithFormat:@"%zu–%zu / %zu",page.start+1,page.end,page.total];
    UIButton *home=[self chip:line text:label action:@"page:0" primary:YES size:14];
    home.accessibilityHint=@"轻点返回候选首页";
    UIButton *next=[self chip:line text:@"下页" action:[NSString stringWithFormat:@"page:%zu",page.next()] primary:NO size:14];
    next.enabled=page.end<page.total;
    [self chip:line text:@"原文" action:@"raw" primary:NO size:14];
}
- (NSString *)reading {
    // Keep the insertion point in view, even on a narrow phone. Tapping
    // the reading returns the cursor to the end without accepting a word.
    const auto &code=_draft.code;
    size_t at=_draft.cursor,first=at>9?at-9:0,end=std::min(code.size(),first+12);
    if(end-first<12 && end>12)first=end-12;
    if(code.size()<=12)first=0;
    std::string caption=first?"…":"";
    caption+=code.substr(first,at-first);
    if(at!=code.size())caption+="│";
    caption+=code.substr(at,end-at);
    if(end!=code.size())caption+="…";
    if(_shortcuts.empty() && _nine && _draft.locked.empty() && !_choices.empty() && at==code.size() && code.size()<=7)
        caption+="  "+_choices.front().spelling;
    return stringOf(caption);
}
- (void)updateCursor {
    if(_page==YYType && (!_shortcuts.empty() || _draft.cursor==_draft.code.size())){
        clearStack(_strip);[self renderOptions];return;
    }
    [_reading setTitle:[self reading] forState:UIControlStateNormal];
}
- (BOOL)canSuggestChat {
    return _document && _page==YYType && !_private && !_sensitive && !_noChat && !_ordinary &&
           !_revision.active() && _suggestion.text.empty() && !self.textDocumentProxy.isSecureTextEntry;
}
- (BOOL)canAssociate {
    return _decoder && !_noSuggestions && !_latin && !_private && !_sensitive &&
           _fieldType==UIKeyboardTypeDefault && _document &&
           self.textDocumentProxy.keyboardType==_fieldType && !self.textDocumentProxy.isSecureTextEntry &&
           [_document isEqualToString:self.textDocumentProxy.documentIdentifier.UUIDString];
}
- (yuyan::Text)idiomOffer {
    _context.expire(NSDate.timeIntervalSinceReferenceDate);
    BOOL allowed=!_context.empty() && _page==YYType && !_ordinary && !_revision.active() &&
                 _suggestion.text.empty() && [self canAssociate];
    return _context.offer(_idioms,_draft,allowed);
}
- (void)shortcut:(size_t)i inRow:(UIStackView *)line {
    NSString *title=stringOf(_shortcuts[i]);
    UIButton *b=[self chip:line text:[@"续 " stringByAppendingString:title] action:[NSString stringWithFormat:@"chat:%zu",i]
                   primary:NO size:_draft.code.empty()?18:14];
    b.tag=-_chatVersion;
    b.accessibilityLabel=[(_continuation?@"续写，":@"常用短句，") stringByAppendingString:title];
    b.accessibilityHint=_continuation?@"点选只输入后面的字":@"点选输入整句";
}
- (void)renderPreedit {
    UIStackView *line=[self scrollRow:33];
    if(_page==YYExpand)[self chip:line text:@"" action:@"globe" primary:NO size:15];
    [self chip:line text:@"×" action:@"clear" primary:NO size:19];
    if(!_shortcuts.empty()){
        _reading=[self chip:line text:[self reading] action:@"end" primary:NO size:14];
        for(size_t i=0;i<_shortcuts.size();++i)[self shortcut:i inRow:line];
    }
    if(!_suggestion.text.empty() && !_revision.pending()){
        UIButton *b=[self chip:line text:@"已学 · 还原" action:@"ordinary" primary:_suggestion.first size:14];
        b.accessibilityHint=@"本次恢复原始候选，不删除已学词";
    }
    if(!_choices.empty() && yuyan::Revision::available(_draft.code,_draft.locked,_choices.front())){
        [self chip:line text:@"纠错" action:@"revise" primary:_revision.pending() size:14];
        if(_revision.pending())[self chip:line text:@"还原" action:@"original" primary:NO size:14];
    }
    if(_shortcuts.empty())_reading=[self chip:line text:[self reading] action:@"end" primary:NO size:14];
    if(!_draft.locked.empty()) {
        auto lock=_draft.locked;
        if(lock.size()>12)lock="…"+lock.substr(lock.size()-11);
        [self chip:line text:[stringOf(lock) stringByAppendingString:@" ↶"] action:@"undoTone" primary:YES size:14];
    }
    for(const auto &s:_sounds)
        [self chip:line text:stringOf(s) action:[@"tone:" stringByAppendingString:stringOf(s)] primary:NO size:15];
    [self chip:line text:@"←" action:@"prevKey" primary:NO size:18];
    [self chip:line text:@"→" action:@"nextKey" primary:NO size:18];
}
- (void)renderRevisionStrip {
    UIStackView *tools=[self scrollRow:37];
    [self chip:tools text:@"" action:@"globe" primary:NO size:15];
    if(_marking){
        [self chip:tools text:@"取消记词" action:@"single" primary:NO size:15];
        [self chip:tools text:@"选择词的另一端" action:@"single" primary:NO size:15].enabled=NO;
    }else{
        [self chip:tools text:@"还原" action:@"original" primary:NO size:15];
        if(_revision.canUndo())[self chip:tools text:@"撤销" action:@"undoEdit" primary:NO size:15];
        [self chip:tools text:@"完成" action:@"revised" primary:NO size:15];
        [self chip:tools text:@"上屏" action:@"sendEdit" primary:YES size:15];
        if([self canLearn] && _revision.count()>1)
            [self chip:tools text:_saved?@"已记":@"记词" action:@"mark" primary:_saved size:15];
    }

    // Two rows expose up to sixteen characters without paging in portrait.
    size_t focus=_revision.index(),count=_revision.count();
    size_t perRow=self.traitCollection.verticalSizeClass==UIUserInterfaceSizeClassCompact?12:8;
    if(count>2*perRow)--perRow; // Leave space for navigation.
    size_t first=focus/(2*perRow)*(2*perRow);
    for(size_t row=0;row<2 && first+row*perRow<count;++row){
        UIStackView *chars=[self scrollRow:37];
        size_t begin=first+row*perRow,end=std::min(begin+perRow,count);
        if(!row && first)[self chip:chars text:@"‹" action:[NSString stringWithFormat:@"char:%zu",first-1] primary:NO size:21];
        for(size_t i=begin;i<end;++i){
            NSString *label=stringOf(_revision.preview().text.substr(i*3,3));
            BOOL selected=i==focus || (_marking && i>=std::min(_mark,focus) && i<=std::max(_mark,focus));
            UIButton *b=[self chip:chars text:label action:[NSString stringWithFormat:@"char:%zu",i] primary:selected size:19];
            b.accessibilityLabel=[NSString stringWithFormat:@"第 %zu 字，%@",i+1,label];
            if(selected)b.accessibilityTraits|=UIAccessibilityTraitSelected;
        }
        if(row && end<count)[self chip:chars text:@"›" action:[NSString stringWithFormat:@"char:%zu",end] primary:NO size:21];
    }
    if(_marking){_alternatives.clear();return;}
    UIStackView *sounds=[self scrollRow:36];
    [self chip:sounds text:@"换字" action:@"single" primary:!_linkEdits && !_pair && _sound.empty() size:14];
    if(_revision.canLink()){
        UIButton *b=[self chip:sounds text:@"联改" action:@"linked" primary:_linkEdits size:14];
        b.accessibilityHint=@"同时预览多处修改，保护手选过的字";
    }
    if(_linkEdits){
        [self chip:sounds text:@"点选后可撤销" action:@"single" primary:NO size:14].enabled=NO;
        _alternatives=_revision.linked(*_decoder,_editRows);
        return;
    }
    if(focus){
        NSString *title=[@"换 " stringByAppendingString:stringOf(_revision.selected(true,true))];
        [self chip:sounds text:title action:@"prior" primary:_pair && _prior size:14];
    }
    if(focus+1<count){
        NSString *title=[@"换 " stringByAppendingString:stringOf(_revision.selected(true))];
        [self chip:sounds text:title action:@"pair" primary:_pair && !_prior size:14];
    }
    if(_nine)for(const auto &s:_revision.sounds(*_decoder)){
        [self chip:sounds text:stringOf(s) action:[@"sound:" stringByAppendingString:stringOf(s)] primary:!_pair && _sound==s size:15];
    }
    _alternatives=_revision.options(*_decoder,_sound,_pair,_prior,_editRows);
}
- (void)renderOptions {
    ++_chatVersion;
    auto tail=[self idiomOffer];
    _continuation=!tail.empty();
    if(_continuation)_shortcuts={std::move(tail)};
    else _shortcuts=_chat.matches(_draft,[self canSuggestChat],_choices.empty()?yuyan::View{}:yuyan::View(_choices.front().text),_decoder.get());
    // Leave the spelling, clear and revision controls reachable. Offer a
    // continuation only when the complete text can be checked at a glance.
    if(_shortcuts.size()==1 && (_continuation || _draft.code.size()>=7)){
        NSString *title=[@"续 " stringByAppendingString:stringOf(_shortcuts.front())];
        CGFloat width=[title sizeWithAttributes:@{NSFontAttributeName:[UIFont systemFontOfSize:14]}].width;
        if(ceil(width)+20>self.view.bounds.size.width-195)_shortcuts.clear();
    }
    [self renderPreedit];
    if([self paged]){[self pageControls];return;}
    UIStackView *line=[self scrollRow:39];
    if(!_choices.empty() || _page==YYExpand)
        [self chip:line text:_page==YYExpand?@"⌃":@"⌄" action:@"more" primary:NO size:18];
    // Keep both leading sentences in reach and mark their differences.
    // Long rows wrap before the remaining horizontal suggestions.
    BOOL pair=_draft.code.size()>=11 && _choices.size()>=2 &&
              _choices[0].used==_draft.code.size() && _choices[1].used==_draft.code.size() &&
              _choices[0].text.size()>=12 && _choices[1].text.size()>=12;
    CGFloat width=floor((MAX(320,self.view.bounds.size.width)-60)/2);
    for(size_t i=0;i<std::min(size_t(20),_choices.size());++i) {
        NSString *action=[NSString stringWithFormat:@"pick:%zu",i];
        if(pair && i<2){
            yuyan::View base=i?yuyan::View(_choices.front().text):yuyan::View{};
            size_t count=_choices[i].text.size()/3;
            // Let the strip scroll when an exceptional phrase cannot fit
            // even at the minimum legible two-line size.
            CGFloat fit=std::max<CGFloat>(9*((count+1)/2)+8,std::min<CGFloat>(width,16*count+20));
            [line addArrangedSubview:[self sentence:_choices[i] prefix:@"" compare:base action:action width:fit]];
        }else{
            [self chip:line text:stringOf(_choices[i].text) action:action primary:i==0 size:19];
        }
    }
    [self chip:line text:stringOf(_draft.code) action:@"raw" primary:NO size:15];
}
- (void)renderStrip {
    [self.view setNeedsLayout];
    ++_chatVersion;
    _context.expire(NSDate.timeIntervalSinceReferenceDate);
    if(!_context.empty() && ![self canAssociate])[self clearContext];
    _reading=nil;
    clearStack(_strip);
    _choices.clear();
    _shortcuts.clear();
    _sounds.clear();
    if(_revision.active() && !_revision.matches(_draft.code,_draft.locked))[self clearRevision];
    UIButton *enter=(UIButton *)[_body viewWithTag:431];
    [enter setTitle:[self enterLabel] forState:UIControlStateNormal];
    if(!_draft.code.empty() && _decoder) {
        try {
            if(_page==YYRevise && _revision.active()){[self renderRevisionStrip];return;}
            _choices=_decoder->lookup(_draft.code,_draft.locked,_context.previous(),(int)_hour,!_private);
            _terms.apply(*_decoder,_draft.code,_draft.locked,_groups,_choices);
            BOOL personalize=[self canLearn] && !_ordinary && !_revision.pending();
            // Respect a deliberate selection of the unmodified sentence,
            // even when a confirmed name would otherwise outrank it.
            if(personalize && !_choices.empty() && _decoder->manuallyChosen(_draft.code,_choices.front().text))
                personalize=NO;
            _suggestion=_learned.rank(_draft.code,_choices,personalize,_draft.locked);
            _revision.promote(_choices);
            _sounds=_decoder->tones(_draft.remaining());
            [self renderOptions];
        }catch(const std::exception &){
            _decoder.reset();_latin=YES;[self reset];[self renderStrip];[self renderKeys];return;
        }
    }else if(_page==YYMemory){
        if(![self canLearn] || !_learned.size()){_page=YYWords;[self renderStrip];return;}
        UIStackView *line=[self scrollRow:42];
        [self chip:line text:@"" action:@"globe" primary:NO size:15];
        [self chip:line text:@"返回" action:@"words" primary:NO size:15];
        yuyan::SentencePage page(_learned.size(),_wordPage,self.traitCollection.verticalSizeClass==UIUserInterfaceSizeClassCompact);
        _wordPage=page.start;
        [self chip:line text:@"上页" action:[NSString stringWithFormat:@"words:%zu",page.previous()] primary:NO size:14].enabled=page.start!=0;
        NSString *label=[NSString stringWithFormat:@"%zu–%zu / %zu",page.start+1,page.end,page.total];
        [self chip:line text:label action:@"words:0" primary:YES size:14];
        [self chip:line text:@"下页" action:[NSString stringWithFormat:@"words:%zu",page.next()] primary:NO size:14].enabled=page.end<page.total;
    }else if(_page==YYWords){
        UIStackView *line=[self scrollRow:42];
        [self chip:line text:@"" action:@"globe" primary:NO size:15];
        [self chip:line text:@"返回设置" action:@"settings" primary:NO size:15];
        [self chip:line text:@"完成" action:@"home" primary:YES size:15];
        [self chip:line text:@"收起" action:@"hide" primary:NO size:15];
    }else if(_page==YYSettings){
        UIStackView *line=[self scrollRow:42];
        [self chip:line text:@"" action:@"globe" primary:NO size:15];
        [self chip:line text:@"完成" action:@"home" primary:NO size:15];
        if(_decoder) {
            [self chip:line text:@"九键" action:@"nine" primary:_nine && !_latin size:15];
            [self chip:line text:@"26 键" action:@"full" primary:!_nine && !_latin size:15];
        }
        [self chip:line text:@"收起" action:@"hide" primary:NO size:15];
    }else{
        UIStackView *line=[self scrollRow:42];
        if(_page==YYType && _context.canRestore()){
            [self chip:line text:@"×" action:@"clear" primary:NO size:18];
            UIButton *b=[self chip:line text:_nine?@"恢复按键":@"恢复拼音" action:@"restoreKeys" primary:YES size:16];
            b.tag=-_chatVersion;
            b.accessibilityHint=@"恢复续写前的按键，不更改正文";
            return;
        }
        if(_page==YYType && !_context.previous().empty()) {
            auto tail=[self idiomOffer];
            auto links=_decoder->after(_context.previous());
            if(!links.empty() || !tail.empty()){
                [self chip:line text:@"×" action:@"clear" primary:NO size:18];
                if(!tail.empty()){
                    _continuation=YES;_shortcuts={tail};
                    [self shortcut:0 inRow:line];
                }
                for(auto &item:links)if(item!=tail){
                    UIButton *b=[self chip:line text:stringOf(item) action:[@"link:" stringByAppendingString:stringOf(item)] primary:NO size:18];
                    b.tag=-_chatVersion;
                }
                return;
            }
        }
        if(!_decoder)[self chip:line text:@"词库不可用" action:@"home" primary:NO size:14];
        if(!_sensitive && _decoder) [self chip:line text:_nine?@"26 键":@"九键" action:_nine?@"full":@"nine" primary:NO size:15];
        [self chip:line text:@"表情" action:@"emoji" primary:NO size:15];
        [self chip:line text:@"←" action:@"left" primary:NO size:18];
        [self chip:line text:@"→" action:@"right" primary:NO size:18];
        if(!_sensitive)[self chip:line text:_private?@"隐私中":@"设置" action:@"settings" primary:_private size:15];
        [self chip:line text:@"收起" action:@"hide" primary:NO size:15];
    }
}
- (void)render {
    YYPalette c=colors(_skin,self.traitCollection);
    self.view.backgroundColor=rgb(c.board);
    BOOL solid=UIAccessibilityIsReduceTransparencyEnabled() ||
               self.traitCollection.accessibilityContrast==UIAccessibilityContrastHigh;
    _scene.hidden=_skin<YYCloud;
    if(!paintedSkin(_skin))_scene.paper=nil;
    else if(_scene.skin!=_skin || !_scene.paper){
        _scene.paper=[self paperForSkin:_skin];
        [_scene setNeedsDisplay];
    }
    if(_scene.hidden) {
        _capImages=nil;
    }else if(!_capImages || _scene.skin!=_skin || solid!=_opaqueCaps) {
        _scene.skin=_skin;_opaqueCaps=solid;
        [_scene setNeedsDisplay];
        _capImages=@[capImage(c,0,solid,_skin),capImage(c,1,solid,_skin),capImage(c,2,solid,_skin)];
    }
    [self renderStrip];[self renderKeys];
}

- (void)insert:(NSString *)value associate:(BOOL)associate {
    if(!value.length)return;
    NSString *document=_document;
    _writing=YES;
    [self.textDocumentProxy insertText:value];
    _writing=NO;
    if(!associate || ![document isEqualToString:_document] || ![self canAssociate]){
        [self clearContext];return;
    }
    _context.append(value.UTF8String,NSDate.timeIntervalSinceReferenceDate);
    if(_context.empty()){[self clearContext];return;}
    if(_expiry)_expiry.fireDate=[NSDate dateWithTimeIntervalSinceNow:yuyan::RecentInput::lifetime];
    else {
        __weak YuyanKeyboard *weakSelf=self;
        _expiry=[NSTimer scheduledTimerWithTimeInterval:yuyan::RecentInput::lifetime repeats:NO block:^(NSTimer *timer){
            YuyanKeyboard *keyboard=weakSelf;
            if(!keyboard || keyboard->_expiry!=timer)return;
            keyboard->_expiry=nil;[keyboard endAssociation];
        }];
    }
}
- (void)choose:(size_t)i tapped:(BOOL)manual {
    if(i>=_choices.size())return;
    auto w=_choices[i];
    auto input=_draft.code;
    BOOL suggested=w.text==_suggestion.text;
    BOOL edited=i>0 || _page==YYRevise || _ordinary;
    _ordinary=NO;_suggestion={};
    NSString *document=_document;
    _draft.consume(w.used);
    _decoder->clearPath();
    [self insert:stringOf(w.text) associate:YES];
    // insertText: has no acceptance result. Require a deliberate tap, no
    // document change during insertion, and the same non-sensitive field.
    BOOL eligible=manual && !suggested && _decoder && !_private && !_sensitive && !self.textDocumentProxy.isSecureTextEntry &&
       document && [document isEqualToString:self.textDocumentProxy.documentIdentifier.UUIDString] &&
       w.text.size()<=18 && (_decoder->lexical(input,w) || _terms.lexical(input,w,_groups));
    if(eligible && edited)_decoder->remember(input,w.text);
    if(manual){
        BOOL twice=_learned.learnTwice();
        if(![self canLearn] || ![document isEqualToString:_document] ||
           (twice && (_fieldType!=UIKeyboardTypeDefault || self.textDocumentProxy.keyboardType!=_fieldType)))
            _learned.clearPending();
        else if(!eligible || (twice && (_page==YYRevise || _revision.pending())))
            _learned.discardPending(input);
        else if(_learned.record(input,w,true))[self saveWords];
    }
    if(_page==YYExpand || _page==YYRevise){_page=YYType;[self render];}else [self renderStrip];
}
- (void)raw {
    NSString *s=stringOf(_draft.code);[self reset];[self insert:s associate:NO];[self render];
}
- (void)accept {
    while(!_draft.code.empty() && !_choices.empty())[self choose:0 tapped:NO];
    if(!_draft.code.empty())[self raw];
}
- (BOOL)deleteOne {
    if(!_draft.code.empty()) {
        _draft.erase();
        if(_draft.code.empty()){_ordinary=NO;_suggestion={};}
        if(_draft.code.empty() && _decoder)_decoder->clearPath();
        [self renderStrip];
        return NO;
    }else{
        BOOL active=!_context.empty();
        _context.expire(NSDate.timeIntervalSinceReferenceDate);
        if(!_context.empty() && ![self canAssociate])[self clearContext];
        BOOL stop=_context.backspace();
        _writing=YES;
        [self.textDocumentProxy deleteBackward];
        _writing=NO;
        if(active)[self renderStrip];
        return stop;
    }
}
- (void)beginDelete {
    BOOL inDraft=!_draft.code.empty();
    [self stopDelete];if([self deleteOne])return;
    if(inDraft && !_draft.cursor)return;
    __weak YuyanKeyboard *weakSelf=self;
    _repeater=[NSTimer scheduledTimerWithTimeInterval:.065 repeats:YES block:^(NSTimer *timer){
        YuyanKeyboard *keyboard=weakSelf;
        // A long press started on the preedit must never cross into host text.
        if(!keyboard || (inDraft && !keyboard->_draft.cursor)){[timer invalidate];return;}
        if([keyboard deleteOne])[timer invalidate];
    }];
    _repeater.fireDate=[NSDate dateWithTimeIntervalSinceNow:.43];
}
- (void)stopDelete { [_repeater invalidate];_repeater=nil; }
- (void)tap:(UIButton *)sender {
    NSString *key=sender.accessibilityIdentifier;
    if(![key isEqualToString:@"forget"])_confirmForget=NO;
    if([key isEqualToString:@"ordinary"]){
        _ordinary=YES;_pageStart=0;[self render];return;
    }
    if([key isEqualToString:@"memory"] || [key hasPrefix:@"words:"]){
        if(![self canLearn])return;
        _page=YYMemory;
        _wordPage=[key hasPrefix:@"words:"]?(size_t)[key substringFromIndex:6].integerValue:0;
        [self render];return;
    }
    if([key hasPrefix:@"remove:"]){
        size_t index=(size_t)[key substringFromIndex:7].integerValue;
        if(_page==YYMemory && [self canLearn] && index<_learned.size()){
            if(_decoder)_decoder->forgetChoice(_learned.at(index).code);
            _learned.remove(index);[self saveWords];[self render];
        }
        return;
    }
    if([key hasPrefix:@"page:"]){
        if(![self paged])return;
        _pageStart=(size_t)[key substringFromIndex:5].integerValue;
        // Flip within a fixed snapshot. No repeated search and no renumbering.
        clearStack(_strip);[self renderPreedit];[self pageControls];[self renderKeys];return;
    }
    if([key isEqualToString:@"revise"] || [key hasPrefix:@"edit:"]){
        size_t i=[key hasPrefix:@"edit:"]?(size_t)[key substringFromIndex:5].integerValue:0;
        if(!_decoder || i>=_choices.size())return;
        if(!_revision.active() || _choices[i].text!=_revision.preview().text){
            if(!_revision.begin(_draft.code,_draft.locked,_choices[i],i!=0))return;
        }
        _fromPage=_page==YYExpand;_editRows=_choices;
        _page=YYRevise;_pair=_prior=_marking=_linkEdits=_saved=NO;_sound.clear();[self render];return;
    }
    if([key isEqualToString:@"original"]){
        BOOL expanded=_page==YYRevise && _fromPage;
        [self clearRevision];if(expanded)_page=YYExpand;
        [self render];return;
    }
    if(_page==YYRevise){
        _saved=NO;
        if([key hasPrefix:@"continue:"]){
            size_t index=(size_t)[key substringFromIndex:9].integerValue;
            if(index<_followUps.size())_revision.replaceLinked(_followUps[index],true);
            _followUps.clear();[self render];return;
        }
        _followUps.clear();
        if([key isEqualToString:@"mark"] && [self canLearn]){
            _mark=_revision.index();_marking=YES;_linkEdits=NO;[self render];return;
        }
        if(_marking && [key hasPrefix:@"char:"]){
            _revision.select((size_t)[key substringFromIndex:5].integerValue);[self render];return;
        }
        if(_marking && [key isEqualToString:@"saveWord"] && [self canLearn] && _revision.matches(_draft.code,_draft.locked)){
            auto w=_revision.word(_mark);
            if(w.used){
                auto input=_nine?yuyan::Decoder::digits(w.spelling):yuyan::Decoder::letters(w.spelling);
                if(_learned.record(input,w,true,true))[self saveWords];
                _decoder->forgetChoice(input);
                _saved=YES;
            }
        }
        _marking=NO;
        if([key isEqualToString:@"linked"] && _revision.canLink()){
            _linkEdits=YES;_pair=_prior=NO;_sound.clear();[self render];return;
        }
        if([key isEqualToString:@"sendEdit"]){
            if(!_revision.matches(_draft.code,_draft.locked))return;
            _choices={_revision.preview()};[self choose:0 tapped:YES];return;
        }
        if([key isEqualToString:@"revised"]){
            _page=YYType;
            if(!_revision.pending())[self clearRevision];
        }else if([key hasPrefix:@"char:"]){
            _revision.select((size_t)[key substringFromIndex:5].integerValue);
        }else if([key isEqualToString:@"undoEdit"]){
            _revision.undo();
        }else if([key hasPrefix:@"swap:"]){
            size_t index=(size_t)[key substringFromIndex:5].integerValue;
            if(index<_alternatives.size()){
                if(_linkEdits)_revision.replaceLinked(_alternatives[index]);
                else if(_revision.replace(_alternatives[index],_pair,_prior))_followUps=_revision.followUps(_editRows);
            }
        }else if([key isEqualToString:@"pair"] || [key isEqualToString:@"prior"]){
            _pair=YES;_prior=[key isEqualToString:@"prior"];_sound.clear();[self render];return;
        }else if([key hasPrefix:@"sound:"]){
            _sound=[key substringFromIndex:6].UTF8String;_pair=_prior=NO;[self render];return;
        }
        _pair=_prior=_linkEdits=NO;_sound.clear();[self render];return;
    }
    if([key hasPrefix:@"type:"]) {
        NSString *s=[key substringFromIndex:5];
        if(_latin || !_decoder || _sensitive) {
            [self insert:s associate:NO];
            if(_upper && !_caps){_upper=NO;[self renderKeys];}
        }else {
            if(_draft.code.empty()) _hour=[NSCalendar.currentCalendar component:NSCalendarUnitHour fromDate:NSDate.date];
            if(_draft.insert(s.UTF8String[0])){_context.cancelUndo();[self renderStrip];}
        }
        return;
    }
    if([key isEqualToString:@"restoreKeys"]){
        if(sender.tag!=-_chatVersion)return;
        _context.expire(NSDate.timeIntervalSinceReferenceDate);
        if(_page==YYType && [self canAssociate] && _context.restore(_draft)){
            _hour=[NSCalendar.currentCalendar component:NSCalendarUnitHour fromDate:NSDate.date];
            _ordinary=YES;
        }
        [self clearContext];[self renderStrip];return;
    }
    if([key hasPrefix:@"chat:"]){
        size_t i=(size_t)[key substringFromIndex:5].integerValue;
        if(sender.tag!=-_chatVersion || i>=_shortcuts.size())return;
        if(_continuation){
            auto tail=[self idiomOffer];
            if(tail.empty() || tail!=_shortcuts[i]){[self renderStrip];return;}
            auto keys=_draft.code;
            _draft.clear();_decoder->clearPath();
            [self insert:stringOf(tail) associate:YES];
            _context.trackTail(tail.size()/3,keys);
            [self renderStrip];return;
        }
        if(![self canSuggestChat] || !_draft.locked.empty() ||
           _draft.cursor!=_draft.code.size() || ![_document isEqualToString:self.textDocumentProxy.documentIdentifier.UUIDString])return;
        NSString *text=stringOf(_shortcuts[i]);
        [self reset];[self insert:text associate:NO];[self render];return;
    }
    if([key hasPrefix:@"pick:"]){[self choose:(size_t)[key substringFromIndex:5].integerValue tapped:YES];return;}
    if([key hasPrefix:@"tone:"]){
        auto value=std::string([key substringFromIndex:5].UTF8String);
        if(_draft.pin(value)){_pageStart=0;[self render];}return;
    }
    if([key hasPrefix:@"link:"]){
        if(sender.tag!=-_chatVersion)return;
        _context.expire(NSDate.timeIntervalSinceReferenceDate);
        if([self canAssociate] && !_context.previous().empty())[self insert:[key substringFromIndex:5] associate:YES];
        [self renderStrip];return;
    }
    if([key hasPrefix:@"literal:"]){[self accept];[self insert:[key substringFromIndex:8] associate:NO];[self renderStrip];return;}
    if([key isEqualToString:@"space"]){
        if(!_choices.empty())[self choose:0 tapped:NO];
        else if(!_draft.code.empty())[self raw];
        else {[self insert:@" " associate:NO];[self renderStrip];}
        return;
    }
    if([key isEqualToString:@"enter"]){
        if(!_draft.code.empty()){if(_nine)[self accept];else [self raw];}
        else {[self insert:@"\n" associate:NO];[self renderStrip];}
        return;
    }
    if([key isEqualToString:@"accept"]){[self accept];return;}
    if([key isEqualToString:@"raw"]){[self raw];return;}
    if([key isEqualToString:@"clear"]){[self reset];[self render];return;}
    if([key isEqualToString:@"undoTone"]){_draft.undo();_pageStart=0;[self render];return;}
    if([key isEqualToString:@"end"]){_draft.cursor=_draft.code.size();[self updateCursor];return;}
    if([key isEqualToString:@"prevKey"] || [key isEqualToString:@"nextKey"]) {
        _draft.move([key isEqualToString:@"prevKey"]?-1:1);[self updateCursor];return;
    }
    if([key isEqualToString:@"more"]){_pageStart=0;_page=_page==YYExpand?YYType:YYExpand;[self render];return;}
    if([key isEqualToString:@"split"]){
        if(_draft.code.empty()){[self insert:@"'" associate:NO];[self renderStrip];return;}
        // Split at the cursor if possible. No speculative Han character is
        // committed to the document just because a boundary was requested.
        auto end=_draft.pinned();
        auto match=std::find_if(_sounds.begin(),_sounds.end(),[&](const auto &s){return end+s.size()==_draft.cursor;});
        if(match!=_sounds.end())_draft.pin(*match);
        else if(!_sounds.empty())_draft.pin(_sounds.front());
        [self render];
        return;
    }
    if([key isEqualToString:@"shift"]) {
        BOOL twice=_upper && _lastShift && -[_lastShift timeIntervalSinceNow]<.38;
        _caps=twice;_upper=_caps || !_upper;_lastShift=NSDate.date;[self renderKeys];return;
    }
    if([key isEqualToString:@"hide"]){[self dismissKeyboard];return;}
    [self accept];[self reset];
    NSUserDefaults *prefs=NSUserDefaults.standardUserDefaults;
    if([key hasPrefix:@"skin:"]){
        NSInteger skin=[key substringFromIndex:5].integerValue;
        if(skin>=0 && skin<(NSInteger)skinNames().count){
            _skin=skin;[prefs setInteger:_skin forKey:@"skin"];
        }
    }else if([key isEqualToString:@"lang"]){_learned.clearPending();_latin=_sensitive || !_decoder || !_latin;_caps=_upper=NO;_page=YYType;}
    else if([key isEqualToString:@"num"])_page=YYNumber;
    else if([key isEqualToString:@"mark"])_page=YYSymbol;
    else if([key isEqualToString:@"emoji"])_page=YYEmoji;
    else if([key isEqualToString:@"settings"]){_learned.clearPending();_page=_page==YYSettings?YYType:YYSettings;}
    else if([key isEqualToString:@"words"])_page=YYWords;
    else if([key hasPrefix:@"term:"]){
        NSInteger bit=[key substringFromIndex:5].integerValue;
        if(bit>=0 && bit<3){
            _groups^=1u<<bit;[prefs setInteger:_groups forKey:@"termGroups"];
        }
    }else if([key isEqualToString:@"learn"]){
        if(!_private && !_sensitive){
            _learning=!_learning;[prefs setBool:_learning forKey:@"learnSelections"];
            [self restoreWords];
        }
    }else if([key isEqualToString:@"learnTwice"]){
        if(_page==YYWords && [self canLearn]){
            _learned.setLearnTwice(!_learned.learnTwice());
            [prefs setBool:_learned.learnTwice() forKey:@"learnTwice"];
        }
    }
    else if([key isEqualToString:@"left"] || [key isEqualToString:@"right"]) {
        [self.textDocumentProxy adjustTextPositionByCharacterOffset:[key isEqualToString:@"left"]?-1:1];
    }else if([key isEqualToString:@"nine"] || [key isEqualToString:@"full"]){
        _learned.clearPending();
        _nine=[key isEqualToString:@"nine"];_latin=_sensitive || !_decoder;_page=YYType;
        [prefs setBool:_nine forKey:@"nine"];
    }else if([key isEqualToString:@"privacy"]){
        _private=!_private;[prefs setBool:_private forKey:@"private"];if(_decoder)_decoder->forget();
        [self restoreWords];
    }else if([key isEqualToString:@"suggest"]){
        _noSuggestions=!_noSuggestions;[prefs setBool:_noSuggestions forKey:@"noSuggestions"];
    }else if([key isEqualToString:@"chatHints"]){
        _noChat=!_noChat;[prefs setBool:_noChat forKey:@"noChat"];
    }else if([key isEqualToString:@"large"]){
        _large=!_large;[prefs setBool:_large forKey:@"large"];[self.view setNeedsLayout];
    }else if([key isEqualToString:@"forget"]){
        if(!_confirmForget){_confirmForget=YES;[self render];return;}
        _confirmForget=NO;
        if(_decoder)_decoder->forget();
        _learned.clear();[prefs removeObjectForKey:@"selectedWords"];
        _page=YYSettings;
    }else _page=YYType;
    [self render];
}
@end
