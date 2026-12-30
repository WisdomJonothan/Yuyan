using System;
using System.Drawing;
using System.Windows.Forms;
using Microsoft.Win32;

namespace Yuyan;

// Resolved only by the windows drawing the popup or its preview.
internal sealed class Palette
{
    internal static readonly (string Id, string Label)[] Skins = {
        ("system","跟随系统"), ("light","浅色"), ("dark","深色"), ("celadon","青瓷"), ("violet","暮紫"),
        ("peaks","云岫"), ("orbit","星湾"), ("palace","丹阙"), ("pixel","星轨"), ("bamboo","竹笺"),
        ("mist","烟汀")
    };

    internal readonly Color Surface, Base, Edge, Ink, Subtle, Accent, Hover, Selection, Shade, SelectedInk;
    private static Color Rgb(int rgb) => Color.FromArgb(unchecked((int)0xFF000000) | rgb);
    private Palette(int surface,int bottom,int edge,int ink,int subtle,int accent,int hover,
        int selection,int shade,int selectedInk)
    {
        Surface=Rgb(surface); Base=Rgb(bottom); Edge=Rgb(edge);
        Ink=Rgb(ink); Subtle=Rgb(subtle); Accent=Rgb(accent); Hover=Rgb(hover);
        Selection=Rgb(selection); Shade=Rgb(shade); SelectedInk=Rgb(selectedInk);
    }

    private Palette()
    {
        Surface=Base=SystemColors.Window;
        Edge=Ink=Subtle=Accent=SystemColors.WindowText;
        Hover=SystemColors.Window;
        Selection=Shade=SystemColors.Highlight;
        SelectedInk=SystemColors.HighlightText;
    }

    private static readonly Palette Light = new(0xFDFEFE,0xF5F8FA,0xCCD6DD,0x182833,0x516677,
        0x096A66,0xE5F1F0,0x107973,0x09635F,0xFFFFFF);
    private static readonly Palette Dark = new(0x222B35,0x19212B,0x42505F,0xF0F5F8,0xA4B4C2,
        0x8CDFCD,0x30454D,0x9BE8D6,0x75CFBF,0x082F33);
    private static readonly Palette Celadon = new(0xF1FAEF,0xDFEFE4,0xAECDBB,0x173E37,0x416354,
        0x215B4D,0xCBE6D6,0x34715D,0x205143,0xFFFFFF);
    private static readonly Palette Violet = new(0x30283F,0x201C30,0x5D526F,0xFAF6FF,0xC0B4D1,
        0xDCC5FF,0x4C405F,0xE2CBFF,0xC5A4F1,0x291542);
    private static readonly Palette Peaks = new(0xFFFAEE,0xF3F2E4,0xBDCCBB,0x173D3C,0x456360,
        0x82461E,0xE6E9D8,0x276863,0x134041,0xFFF8DD);
    private static readonly Palette Orbit = new(0x171840,0x292958,0x575791,0xF2EFFF,0xC1C8FA,
        0xFFDEA0,0x444379,0xE0D4FF,0xA2BBFF,0x171540);
    private static readonly Palette Palace = new(0x48312F,0x302626,0x876F62,0xFBF5EC,0xE2D6C7,
        0xE5C9A5,0x60423E,0xEADECB,0xD6BE9F,0x33251F);
    private static readonly Palette Mist = new(0x373330,0x282827,0x766E60,0xF6F2E9,0xDAD1C5,
        0xE1CAA5,0x514D47,0xE4DBCB,0xCEC1AC,0x272623);
    private static readonly Palette Arcade = new(0x171940,0x0C1031,0x6658AE,0xF7F7FF,0xCCC6FF,
        0x7DF7FA,0x342B73,0x97FAF5,0x66E2EC,0x101739);
    private static readonly Palette Bamboo = new(0xFFFBEA,0xF5ECD3,0xB9BF9E,0x193F34,0x485D42,
        0x7D2B1D,0xD4DFC4,0x346F53,0x245C46,0xFFFBE8);
    internal bool Illustrated => this==Peaks || this==Orbit || Painting || this==Arcade || this==Bamboo;
    internal bool Night => this==Orbit;
    internal bool Painting => this==Palace || this==Mist;
    internal bool Lakeside => this==Mist;
    internal bool Pixels => this==Arcade;
    internal bool InkWash => this==Bamboo;
    internal Color Sky => this==Orbit ? Rgb(0x13143C) : this==Peaks ? Rgb(0xFFF8E9) : Surface;
    private static readonly Palette Contrast = new();

    internal static Palette Resolve(string skin) => SystemInformation.HighContrast ? Contrast : skin switch
    {
        "light" => Light, "dark" => Dark, "celadon" => Celadon, "violet" => Violet,
        "peaks" => Peaks, "orbit" => Orbit, "palace" => Palace, "pixel" => Arcade, "bamboo" => Bamboo,
        "mist" => Mist,
        _ => SystemPalette()
    };

    // Refresh periodically so a system theme change is picked up even while
    // the popup is hidden. Never query the registry on the TSF key path.
    private static volatile Palette system;
    private static volatile int checkedAt;
    private static Palette SystemPalette()
    {
        int now=Environment.TickCount;
        if (system!=null && unchecked((uint)(now-checkedAt))<1500) return system;
        bool dark=false;
        try
        {
            dark=Registry.GetValue(@"HKEY_CURRENT_USER\Software\Microsoft\Windows\CurrentVersion\Themes\Personalize",
                "AppsUseLightTheme",1) is 0;
        }
        catch (Exception ex) when (ex is System.IO.IOException || ex is UnauthorizedAccessException ||
                                   ex is System.Security.SecurityException) { }
        system=dark ? Dark : Light;
        checkedAt=now;
        return system;
    }
}
