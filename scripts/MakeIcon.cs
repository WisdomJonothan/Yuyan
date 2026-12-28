using System;
using System.IO;
using System.Drawing.Imaging;
using System.Linq;
using Yuyan;

internal static class MakeIcon
{
    public static void Main()
    {
        Directory.CreateDirectory("assets");
        int[] sizes = {16, 20, 24, 32, 40, 48, 64, 128, 256};
        var images = sizes.Select(n => {
            using var stream = new MemoryStream();
            using var bitmap = Style.IconBitmap(n);
            bitmap.Save(stream,ImageFormat.Png);
            return stream.ToArray();
        }).ToArray();
        using var w = new BinaryWriter(File.Create("assets/yuyan.ico"));
        w.Write((short)0); w.Write((short)1); w.Write((short)sizes.Length);
        int offset = 6 + sizes.Length * 16;
        for (int i=0;i<sizes.Length;i++)
        {
            w.Write((byte)sizes[i]); w.Write((byte)sizes[i]); w.Write((short)0);
            w.Write((short)1); w.Write((short)32); w.Write(images[i].Length); w.Write(offset);
            offset += images[i].Length;
        }
        foreach (var image in images) w.Write(image);
    }
}
