using System;
using System.Diagnostics;
using System.IO;
using System.IO.Pipes;
using System.Runtime.InteropServices;
using System.Security.AccessControl;
using System.Security.Principal;
using System.Text;
using System.Threading;
using System.Windows.Forms;
using Microsoft.Win32.SafeHandles;

namespace Yuyan;

internal readonly struct Request
{
    internal const uint Magic = 0x59590101;
    internal readonly uint Pid, Callback, Operation, Serial;
    internal readonly int X, Top, Bottom;
    internal readonly Keys Key;
    internal readonly bool Shift;
    internal readonly string Letters;
    internal Request(byte[] data)
    {
        Letters=null;
        Pid = BitConverter.ToUInt32(data, 4);
        Callback = BitConverter.ToUInt32(data, 8);
        Operation = BitConverter.ToUInt32(data, 12);
        Key = (Keys)BitConverter.ToInt32(data, 16);
        Shift = BitConverter.ToUInt32(data, 20) == 1;
        X = BitConverter.ToInt32(data, 24);
        Top = BitConverter.ToInt32(data, 28);
        Bottom = BitConverter.ToInt32(data, 32);
        Serial = BitConverter.ToUInt32(data, 36);
    }
    internal Request(Request last,string letters)
    {
        this=last;
        Letters=letters;
    }
    internal IntPtr Window => new(unchecked((int)Callback));
    internal bool Same(Request other) => Pid == other.Pid && Callback == other.Callback;
    internal bool IsFront
    {
        get
        {
            GetWindowThreadProcessId(GetForegroundWindow(), out uint front);
            return Pid != 0 && front == Pid;
        }
    }
    internal bool ValidWindow()
    {
        GetWindowThreadProcessId(Window, out uint pid);
        return pid == Pid && Pid != 0;
    }
    internal void NotifyPick() => PostMessage(Window, 0x8000 + 0x6A3, new IntPtr(Serial), IntPtr.Zero);

    [DllImport("user32")] private static extern uint GetWindowThreadProcessId(IntPtr window, out uint pid);
    [DllImport("user32")] private static extern IntPtr GetForegroundWindow();
    [DllImport("user32")] private static extern bool PostMessage(IntPtr h, uint msg, IntPtr w, IntPtr l);
}

// Only a key, modifiers and caret coordinates cross the boundary. Clients
// cannot submit a prompt or arbitrary text, and cannot name a target window
// in a different process. Replies go back to the original TSF caller.
internal sealed class Channel : IDisposable
{
    private readonly CancellationTokenSource stop = new();
    private readonly Func<Request,byte[]> handle;
    private readonly Control target;
    private readonly PipeSecurity acl = new();
#if YUYAN_QA
    private readonly string pipeName = "Yuyan.Test.1." + Process.GetCurrentProcess().SessionId;
#else
    private readonly string pipeName = "Yuyan.1." + Process.GetCurrentProcess().SessionId;
#endif

    [DllImport("kernel32", SetLastError=true)]
    private static extern bool GetNamedPipeClientProcessId(SafePipeHandle pipe, out uint pid);

    internal Channel(Control dispatch, Func<Request,byte[]> callback)
    {
        target = dispatch;
        handle = callback;
        acl.SetAccessRuleProtection(true, false);
        var sid = WindowsIdentity.GetCurrent().User;
        acl.SetOwner(sid);
        acl.AddAccessRule(new PipeAccessRule(new SecurityIdentifier(WellKnownSidType.NetworkSid, null),
            PipeAccessRights.FullControl, AccessControlType.Deny));
        acl.AddAccessRule(new PipeAccessRule(sid, PipeAccessRights.FullControl, AccessControlType.Allow));
        for (int i=0; i<4; i++)
            new Thread(Serve) { IsBackground=true, Name="Yuyan pipe "+i }.Start();
    }

    internal static byte[] Reply(Result result, Engine engine)
    {
        if (result.Text == null || result.Text.Length > 256) result = new Result(false);
        var bytes = new byte[12 + result.Text.Length * 2];
        Buffer.BlockCopy(BitConverter.GetBytes(Request.Magic), 0, bytes, 0, 4);
        bytes[4] = (byte)((result.Eaten ? 1 : 0) | (engine.Composing ? 2 : 0) | (engine.CanSuggest ? 4 : 0)
                         | (engine.Calculator ? 8 : 0)
                         | (engine.Composing && !engine.Partial && !engine.Ascii ? 16 : 0));
        Buffer.BlockCopy(BitConverter.GetBytes(result.Text.Length), 0, bytes, 8, 4);
        Encoding.Unicode.GetBytes(result.Text, 0, result.Text.Length, bytes, 12);
        return bytes;
    }

    [DllImport("kernel32", SetLastError=true)]
    private static extern bool CancelIoEx(SafePipeHandle pipe, IntPtr overlapped);

    // Keep synchronous, dedicated pipe workers. No thread pool scheduling
    // on the path between a TSF callback and the decoder's STA.
    private void Serve()
    {
        while (!stop.IsCancellationRequested)
        {
            try
            {
                using var pipe = new NamedPipeServerStream(pipeName, PipeDirection.InOut, 8,
                    PipeTransmissionMode.Message, PipeOptions.None, 1024, 1024, acl);
                var pipeHandle=pipe.SafePipeHandle;
                void Cancel() { if(!pipeHandle.IsClosed) CancelIoEx(pipeHandle,IntPtr.Zero); }
                using var close = stop.Token.Register(Cancel);
                pipe.WaitForConnection();
                if (!GetNamedPipeClientProcessId(pipe.SafePipeHandle, out var pid)) continue;
                byte[] data = new byte[40];
                using var timeout = new CancellationTokenSource(3500);
                using var cancel = timeout.Token.Register(Cancel);
                using var ready=new ManualResetEventSlim(false);
                Request req=default;
                byte[] reply=null;
                long start=0;
                Action decode=()=>{
                    try
                    {
                        if (!stop.IsCancellationRequested && !timeout.IsCancellationRequested &&
                            (Stopwatch.GetTimestamp()-start)*1000/Stopwatch.Frequency<=95)
                            reply=handle(req);
                    }
                    catch(Exception) { reply=null; }
                    finally { ready.Set(); }
                };
                // Keep at most one pending run of plain letters. The same
                // Control dispatches both callbacks in FIFO order. A commit
                // cannot overtake a run, and the reader blocks on every
                // non-letter until the decoder confirms it.
                var letters=new StringBuilder(Engine.MaxCode);
                Request last=default;
                Action flush=()=>{
                    Request batch;
                    lock(letters){
                        batch=new Request(last,letters.ToString());
                        letters.Clear();
                    }
                    if(stop.IsCancellationRequested || !batch.ValidWindow())return;
                    try { handle(batch); }
                    catch(Exception) { Cancel(); }
                };
                while (!stop.IsCancellationRequested && pipe.IsConnected)
                {
                    timeout.CancelAfter(3500);
                    int length = pipe.Read(data, 0, data.Length);
                    if (length != 40 || !pipe.IsMessageComplete || BitConverter.ToUInt32(data, 0) != Request.Magic) break;
                    req = new Request(data);
                    if (pid != req.Pid || req.Operation < 1 || req.Operation > 5 ||
                        (req.Operation==5 && (req.Key<Keys.A || req.Key>Keys.Z || req.Shift)) ||
                        (int)req.Key < 0 || (int)req.Key > 255 || !req.ValidWindow()) break;
                    if(req.Operation==5)
                    {
                        bool notify;
                        lock(letters){
                            notify=letters.Length==0;
                            if(!notify && !last.Same(req))break;
                            if(letters.Length<Engine.MaxCode)letters.Append((char)('a'+req.Key-Keys.A));
                            last=req;
                        }
                        if(notify)target.BeginInvoke(flush);
                        continue;
                    }
                    start=Stopwatch.GetTimestamp(); reply=null; ready.Reset();
                    target.BeginInvoke(decode);
                    ready.Wait();
                    if(reply==null || timeout.IsCancellationRequested)break;
                    pipe.Write(reply,0,reply.Length);
                    if ((reply[4]&6)==0 || req.Operation==2) break;
                }
            }
            catch (Exception ex) when (ex is IOException || ex is InvalidOperationException ||
                ex is OperationCanceledException || ex is UnauthorizedAccessException ||
                ex is System.ComponentModel.Win32Exception)
            {
                if (!stop.IsCancellationRequested) Thread.Sleep(10);
            }
        }
    }
    public void Dispose() => stop.Cancel();
}
