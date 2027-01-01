using System;
using System.Collections.Generic;
using System.IO;
using System.Text;
using System.Text.RegularExpressions;
using System.Web.Script.Serialization;

namespace Yuyan;

internal sealed class Options
{
    internal static readonly string Home = Path.Combine(Environment.GetFolderPath(
        Environment.SpecialFolder.LocalApplicationData), Program.PracticeOnly ? "YuyanPreview" : "Yuyan");
    internal static string Config => Path.Combine(Home, "settings.json");
    public bool Model { get; set; } = true;
    public bool Completion { get; set; } = true;
    public bool ContextRank { get; set; } = true;
    public bool Remember { get; set; } = true;
    public bool RepeatChoice { get; set; }
    public bool Learn { get; set; }
    public bool Tech { get; set; }
    public bool Office { get; set; }
    public bool Engineering { get; set; }
    internal bool Domains => Tech || Office || Engineering;
    public bool ChinesePunctuation { get; set; } = true;
    public bool SemicolonSecond { get; set; }
    private string skin;
    private int? fontSize;
    public string CandidateSkin
    {
        get => skin ?? "system";
        set => skin = Array.Exists(Palette.Skins, s => s.Id == value) ? value : "system";
    }
    public int CandidateSize
    {
        get => fontSize ?? 16;
        set => fontSize = value is 16 or 19 or 22 ? value : 16;
    }
    public bool Vertical { get; set; }
    // Read the 0.1.2 settings once. The serializer omits write-only members.
    public bool Dark { set => skin ??= value ? "dark" : "light"; }
    public bool Large { set => fontSize ??= value ? 22 : 16; }
    public bool Traditional { get; set; }
    public bool English { get; set; } = true;
    public bool Emoji { get; set; } = true;
    public bool Sentence { get; set; } = true;
    internal static readonly (string Id,string Name)[] Schemes = {
        ("yuyan","全拼"), ("yy_fuzzy","全拼 · 模糊音"), ("yy_natural","自然码双拼"),
        ("yy_flypy","小鹤双拼"), ("yy_abc","智能 ABC 双拼"), ("yy_jiajia","拼音加加双拼"),
        ("yy_mspy","微软双拼"), ("yy_sogou","搜狗双拼"), ("yy_ziguang","紫光双拼")
    };
    private int schema;
    public int Scheme { get => schema; set => schema = value >= 0 && value < Schemes.Length ? value : 0; }
    internal string SchemeName => Schemes[Scheme].Name;
    internal string Schema => Schemes[Scheme].Id;
    internal bool Double => Scheme >= 2;
    public Dictionary<string, string> Phrases { get; set; } = new();
    public Dictionary<string, string> Pins { get; set; } = new();

    internal static bool ValidCode(string s) => s != null && Regex.IsMatch(s, @"\A[a-z]{2,24}\z");
    internal static bool ValidValue(string s) => !string.IsNullOrWhiteSpace(s) && s.Length <= 100 &&
                                               !Regex.IsMatch(s, @"[\p{Cc}\p{Zl}\p{Zp}]");
    internal static Options Load()
    {
        PalaceArtwork.Configure(Home);
        try
        {
            if (File.Exists(Config) && new FileInfo(Config).Length < 512 * 1024)
            {
                var settings = new JavaScriptSerializer().Deserialize<Options>(File.ReadAllText(Config));
                if (settings?.Phrases != null && settings.Phrases.Count <= 500)
                {
                    foreach (var p in settings.Phrases)
                        if (!ValidCode(p.Key) || !ValidValue(p.Value)) return new Options();
                    if(settings.Pins==null || settings.Pins.Count>500)settings.Pins=new();
                    foreach(var p in settings.Pins)
                        if(!Regex.IsMatch(p.Key,@"\A[0-8]/[a-z;']{1,24}\z") || !ValidValue(p.Value))
                        { settings.Pins=new();break; }
                    return settings;
                }
            }
        }
        catch (Exception e) when (e is IOException || e is ArgumentException || e is InvalidOperationException ||
                                  e is UnauthorizedAccessException || e is FormatException) { }
        return new Options();
    }

    internal void Save()
    {
        Directory.CreateDirectory(Home);
        File.WriteAllText(Config + ".tmp", new JavaScriptSerializer().Serialize(this), new UTF8Encoding(false));
        if (File.Exists(Config)) File.Replace(Config + ".tmp", Config, null);
        else File.Move(Config + ".tmp", Config);
    }
}
