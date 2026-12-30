using System;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.IO;
using System.Runtime.InteropServices;
using System.Threading;

namespace Yuyan;

// The settings page and the popup have separate drawing threads. Each owns
// one decoded image and reads the file only when a new theme is requested.
internal static class PalaceArtwork
{
    private static string directory;
    private static int revision=1;
    [ThreadStatic] private static int seen;
    [ThreadStatic] private static Bitmap decoded;
    [ThreadStatic] private static Bitmap mist;
    [ThreadStatic] private static bool mistLoaded;
    [ThreadStatic] private static bool custom;

    internal static void Configure(string home)
    {
        directory=home;
        Reload();
    }
    internal static void Reload()=>Interlocked.Increment(ref revision);

    private static Bitmap Read(Func<Stream> open,bool soften=true)
    {
        try
        {
            using var stream=open();
            if(stream==null || stream.Length<4 || stream.Length>16*1024*1024 ||
               stream.ReadByte()!=255 || stream.ReadByte()!=216)return null;
            stream.Position=0;
            using var source=Image.FromStream(stream,true,false);
            if(source.RawFormat.Guid!=ImageFormat.Jpeg.Guid || source.Width<32 || source.Height<32 ||
               (long)source.Width*source.Height>24000000)return null;
            double k=Math.Min(1,1440.0/Math.Max(source.Width,source.Height));
            var copy=new Bitmap(Math.Max(1,(int)(source.Width*k)),Math.Max(1,(int)(source.Height*k)),
                PixelFormat.Format32bppPArgb);
            try
            {
                using var g=Graphics.FromImage(copy);
                g.InterpolationMode=InterpolationMode.HighQualityBicubic;
                var bounds=new Rectangle(0,0,copy.Width,copy.Height);
                if(!soften)g.DrawImage(source,bounds);
                else
                {
                    // Warm paper highlights and muted vermilion. Apply once to
                    // the cached drawing surface, never to the user's file.
                    using var tint=new ImageAttributes();
                    tint.SetColorMatrix(new ColorMatrix(new[]{
                        new[]{.721f,.080f,.079f,0f,0f},
                        new[]{.178f,.811f,.171f,0f,0f},
                        new[]{.030f,.029f,.644f,0f,0f},
                        new[]{0f,0f,0f,1f,0f},
                        new[]{.055f,.046f,.044f,0f,1f}
                    }));
                    g.DrawImage(source,bounds,0,0,source.Width,source.Height,GraphicsUnit.Pixel,tint);
                }
                return copy;
            }
            catch { copy.Dispose();throw; }
        }
        catch(Exception ex) when(ex is IOException || ex is UnauthorizedAccessException ||
            ex is ArgumentException || ex is OutOfMemoryException || ex is ExternalException)
        { return null; }
    }

    internal static Bitmap Get(bool lake=false)
    {
        if(lake)
        {
            if(!mistLoaded)
            {
                mist=Read(()=>typeof(PalaceArtwork).Assembly.GetManifestResourceStream("Yuyan.Mist.jpg"),false);
                mistLoaded=true;
            }
            return mist;
        }
        int current=Volatile.Read(ref revision);
        if(seen==current)return decoded;
        decoded?.Dispose();
        decoded=directory==null ? null : Read(()=>new FileStream(Path.Combine(directory,"palace.jpg"),
            FileMode.Open,FileAccess.Read,FileShare.ReadWrite|FileShare.Delete));
        custom=decoded!=null;
        decoded??=Read(()=>typeof(PalaceArtwork).Assembly.GetManifestResourceStream("Yuyan.Palace.jpg"));
        seen=current;
        return decoded;
    }

    internal static void Cover(Graphics g,Bitmap art,int w,int h,bool dim,bool lake=false)
    {
        float ratio=Math.Max((float)w/art.Width,(float)h/art.Height);
        float sw=w/ratio,sh=h/ratio;
        // Keep the public painting's moon and swallows in a wide, shallow
        // band. A personal picture uses its centre, independent of content.
        float anchorX=lake ? .21f : custom ? .5f : .93f,anchorY=lake ? .64f : custom ? .5f : .16f;
        // The candidate strip can change width with every keystroke.
        if(dim)
        {
            g.CompositingMode=CompositingMode.SourceCopy;
            g.InterpolationMode=InterpolationMode.NearestNeighbor;
            g.PixelOffsetMode=PixelOffsetMode.Half;
        }
        g.DrawImage(art,new Rectangle(0,0,w,h),(art.Width-sw)*anchorX,(art.Height-sh)*anchorY,
            sw,sh,GraphicsUnit.Pixel);
        if(!dim)return;
        g.CompositingMode=CompositingMode.SourceOver;
        using var shade=new LinearGradientBrush(new Point(0,-1),new Point(0,h+1),
            lake ? Color.FromArgb(119,26,28,29) : Color.FromArgb(130,58,24,23),
            lake ? Color.FromArgb(142,23,24,25) : Color.FromArgb(157,46,23,23));
        g.FillRectangle(shade,0,0,w,h);
    }
}
