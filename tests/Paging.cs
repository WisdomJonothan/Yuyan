using System;
using System.IO;
using System.Linq;
using System.Windows.Forms;

namespace Yuyan;

// Compile this same entry point against either 0.1.2 or the current sources
// with the same dictionary. This measures recall after an explicit selection,
// not general typing accuracy. No live model or system IME is required.
//
// 用 PowerShell 7 在当前仓库根目录执行。先按 docs/build.md 构建 Windows 词库，
// 确认 out\data 和 out\rime.dll 齐备。旧版源码取自单独的 0.1.2 仓库目录。
// 两个程序写在同一个 out 里，确保词库和运行库相同，不安装或切换输入法。
//
// $old = Read-Host '输入 0.1.2 源码目录'
// $out = (Resolve-Path .\out).Path
// $test = (Resolve-Path .\tests\Paging.cs).Path
// & "$old\scripts\compile.ps1" -Output $out -Name PagingBefore.exe -Entry Yuyan.Paging -Console -Extra $test
// & .\scripts\compile.ps1 -Output $out -Name PagingAfter.exe -Entry Yuyan.Paging -Console -Extra $test
// & "$out\PagingBefore.exe"
// & "$out\PagingAfter.exe"
//
// Repeated 是 15 个拼音在本次运行中重打时，之前明确选择的字回到首位的次数。
// 末两行比较同一条模拟建议晚到后，翻页往返前后的候选顺序与 Tab 提示。
internal static class Paging
{
    [STAThread]
    public static void Main()
    {
        using var rime=new Rime(Path.Combine(Path.GetTempPath(),"YuyanPaging"));
        var engine=new Engine(rime,new Options(),null);
        var codes="shi zhi yi yu ji wei li xin wu qi zhang shen shang qin zheng".Split(' ');
        int hits=0;
        foreach (var code in codes)
        {
            engine.Example("",code);
            engine.Handle(Keys.PageDown);
            engine.Handle(Keys.PageDown);
            if (engine.Page!=2) throw new InvalidOperationException("Missing third page: "+code);
            string text=engine.Handle(Keys.Space).Text;
            if (text.Length==0) throw new InvalidOperationException("Incomplete selection: "+code);
            engine.Example("",code);
            string first=engine.Choices[0].Text;
            Console.WriteLine($"{code} selected: {text} repeated: {first}");
            if (text==first) hits++;
        }
        Console.WriteLine($"Repeated: {hits}/{codes.Length}");

        engine.Example("身体","huifu");
        string Page() => string.Join(" ",engine.Choices.Take(Engine.PageSize).Select(c=>c.Text));
        Console.WriteLine("Before page: "+Page());
        engine.Apply(new Prediction(engine.Context,"恢复正常",new(){{"恢复",.91}},1));
        engine.Handle(Keys.PageDown);
        engine.Handle(Keys.PageUp);
        Console.WriteLine($"After page: {Page()} hint={engine.Hint}");
    }
}
