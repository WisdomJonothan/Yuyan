using System;
using System.Collections.Generic;
using System.IO;
using System.Runtime.InteropServices;
using System.Text;

namespace Yuyan;

// All librime calls, including finalization, stay on the UI thread. Use the
// versioned C layout from librime 1.19 (x64). Do not expose pointers to the UI.
internal sealed class Rime : IDisposable
{
    private const string Lib = "rime.dll";
    [StructLayout(LayoutKind.Sequential)]
    private struct Traits
    {
        internal int Size;
        internal IntPtr Shared, User, Distribution, Code, Version, Application, Modules;
        internal int MinLogLevel;
        internal IntPtr Log, Built, Staging;
    }
    [StructLayout(LayoutKind.Sequential)]
    private struct Composition
    {
        internal int Length, Cursor, Start, End;
        internal IntPtr Preedit;
    }
    [StructLayout(LayoutKind.Sequential)]
    private struct Menu
    {
        internal int PageSize, Page, Last, Selected, Count;
        internal IntPtr Choices, Keys;
    }
    [StructLayout(LayoutKind.Sequential)]
    private struct Context
    {
        internal int Size;
        internal Composition Composition;
        internal Menu Menu;
        internal IntPtr Preview, Labels;
    }
    [StructLayout(LayoutKind.Sequential)]
    private struct Commit { internal int Size; internal IntPtr Text; }
    [StructLayout(LayoutKind.Sequential)]
    private struct Iterator
    {
        internal IntPtr Ptr;
        internal int Index;
        internal IntPtr Text, Comment, Reserved;
    }

    [DllImport(Lib)] private static extern void RimeSetup(ref Traits traits);
    [DllImport(Lib)] private static extern void RimeInitialize(ref Traits traits);
    [DllImport(Lib)] private static extern void RimeFinalize();
    [DllImport(Lib)] private static extern UIntPtr RimeCreateSession();
    [DllImport(Lib)] private static extern int RimeDestroySession(UIntPtr id);
    [DllImport(Lib)] private static extern int RimeSelectSchema(UIntPtr id, string name);
    [DllImport(Lib)] private static extern int RimeSetInput(UIntPtr id, string input);
    [DllImport(Lib)] private static extern int RimeProcessKey(UIntPtr id, int key, int mask);
    [DllImport(Lib)] private static extern int RimeGetContext(UIntPtr id, ref Context ctx);
    [DllImport(Lib)] private static extern int RimeFreeContext(ref Context ctx);
    [DllImport(Lib)] private static extern void RimeClearComposition(UIntPtr id);
    [DllImport(Lib)] private static extern int RimeCandidateListBegin(UIntPtr id, ref Iterator iter);
    [DllImport(Lib)] private static extern int RimeCandidateListNext(ref Iterator iter);
    [DllImport(Lib)] private static extern void RimeCandidateListEnd(ref Iterator iter);
    [DllImport(Lib)] private static extern int RimeSelectCandidate(UIntPtr id, UIntPtr index);
    [DllImport(Lib)] private static extern int RimeGetCommit(UIntPtr id, ref Commit commit);
    [DllImport(Lib)] private static extern int RimeFreeCommit(ref Commit commit);

    private UIntPtr session;
    private UIntPtr auxiliary;
    private string scheme = "yuyan";
    private readonly List<IntPtr> strings = new();
    private IntPtr Utf8(string value)
    {
        byte[] bytes = Encoding.UTF8.GetBytes(value + "\0");
        IntPtr ptr = Marshal.AllocHGlobal(bytes.Length);
        Marshal.Copy(bytes, 0, ptr, bytes.Length);
        strings.Add(ptr);
        return ptr;
    }

    private static string Read(IntPtr ptr)
    {
        if (ptr == IntPtr.Zero) return "";
        int n = 0;
        while (n < 4096 && Marshal.ReadByte(ptr, n) != 0) n++;
        var bytes = new byte[n];
        Marshal.Copy(ptr, bytes, 0, n);
        return Encoding.UTF8.GetString(bytes);
    }

    internal Rime(string workDir)
    {
        string shared = Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "data");
        string built = Path.Combine(shared, "build");
        if (!File.Exists(Path.Combine(built, "yuyan.table.bin")))
            throw new FileNotFoundException("没有找到语燕词库。请先完整解压安装包。");
        Directory.CreateDirectory(workDir);
        var traits = new Traits {
            Size = Marshal.SizeOf<Traits>() - 4,
            Shared = Utf8(shared), User = Utf8(workDir), Built = Utf8(built),
            Application = Utf8("rime.yuyan"), Code = Utf8("Yuyan"),
            Distribution = Utf8("Yuyan"), Version = Utf8("1.0"),
            MinLogLevel = 3, Log = Utf8("")
        };
        RimeSetup(ref traits);
        RimeInitialize(ref traits);
        session = RimeCreateSession();
        if (session == UIntPtr.Zero || RimeSelectSchema(session, "yuyan") == 0)
        {
            Dispose();
            throw new InvalidOperationException("语燕拼音方案加载失败。请检查 data 文件夹。");
        }
    }

    internal void Clear()
    {
        RimeClearComposition(session);
        TakeCommit();
    }
    internal void Use(string name)
    {
        Clear();
        if (RimeSelectSchema(session, name) == 0)
            throw new InvalidOperationException("无法打开拼音方案 " + name);
        scheme = name;
        if (auxiliary != UIntPtr.Zero) RimeSelectSchema(auxiliary, name);
    }
    internal void Set(string ascii)
    {
        Clear();
        if (ascii.Length != 0) RimeSetInput(session, ascii);
    }
    internal bool Key(int key) => RimeProcessKey(session, key, 0) != 0;

    internal string Preedit()
    {
        var ctx = new Context { Size = Marshal.SizeOf<Context>() - 4 };
        if (RimeGetContext(session, ref ctx) == 0) return "";
        try { return Read(ctx.Composition.Preedit); }
        finally { RimeFreeContext(ref ctx); }
    }

    internal List<Choice> List(int limit)
        => Candidates(session,limit);

    internal List<Choice> Suffix(string input, int limit)
    {
        if (auxiliary == UIntPtr.Zero)
        {
            auxiliary = RimeCreateSession();
            if (auxiliary == UIntPtr.Zero || RimeSelectSchema(auxiliary, scheme) == 0) return new();
        }
        RimeClearComposition(auxiliary);
        if (RimeSetInput(auxiliary,input)==0) return new();
        return Candidates(auxiliary,limit);
    }

    private static List<Choice> Candidates(UIntPtr session,int limit)
    {
        var items = new List<Choice>();
        var iter = new Iterator();
        if (RimeCandidateListBegin(session, ref iter) == 0) return items;
        try
        {
            while (items.Count < limit && RimeCandidateListNext(ref iter) != 0)
            {
                string value = Read(iter.Text);
                if (value.Length > 0) items.Add(new Choice(value, iter.Index));
            }
        }
        finally { RimeCandidateListEnd(ref iter); }
        return items;
    }

    internal string Select(int index)
    {
        if (index < 0 || RimeSelectCandidate(session, (UIntPtr)(uint)index) == 0) return "";
        return TakeCommit();
    }

    internal string TakeCommit()
    {
        var c = new Commit { Size = Marshal.SizeOf<Commit>() - 4 };
        if (RimeGetCommit(session, ref c) == 0) return "";
        try { return Read(c.Text); }
        finally { RimeFreeCommit(ref c); }
    }

    private bool disposed;
    public void Dispose()
    {
        if (disposed) return;
        disposed = true;
        if (auxiliary != UIntPtr.Zero) RimeDestroySession(auxiliary);
        if (session != UIntPtr.Zero) RimeDestroySession(session);
        RimeFinalize();
        foreach (IntPtr p in strings) Marshal.FreeHGlobal(p);
    }
}

internal sealed class Choice
{
    internal const int Sentence = -2; // Complete, pronunciation-constrained local alternative.
    internal const int Term = -3;
    internal const int Variant = -4;
    internal const int CombinedEdit = -5;
    internal const int Preferred = -6;
    internal readonly string Text;
    // -1 is a local, explicitly configured phrase.
    internal readonly int Index;
    internal Choice(string text, int index) { Text = text; Index = index; }
}
