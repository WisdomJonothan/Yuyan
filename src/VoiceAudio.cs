using System;
using System.Collections.Generic;
using System.IO;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Text;
using System.Threading;
using System.Threading.Tasks;
using System.Web.Script.Serialization;

namespace Yuyan;

// The optional voice package is independent of the text input service.
// Pin the executable files even when a package has already been installed.
internal static class VoiceFiles
{
    internal const int Rate=16000, Limit=Rate*2*60;
    private static readonly Dictionary<string,string> Digests=new(StringComparer.Ordinal)
    {
        ["NAudio.dll"]="BC4BACC3B8B28D898F1671B79F216CCA439F95EB60CD32D3E3ECAFBECAC42780",
        ["libwinpthread-1.dll"]="92CAEB8A4EA281C674003462A233F3B445B685B0A6F93EB11254FEDA2DDA9CDE",
        ["libgcc_s_seh-1.dll"]="201BF8A54EBB490F93EA4BEB20740A483BF67036B90B5720F32D0C746A72D1E9",
        ["libstdc++-6.dll"]="A1D96A848A567D7657E152CFE92E2FD62DA412968CC11EC8BDB04BF20EBC5747",
        ["libvosk.dll"]="9331C2F6A32CF77141AF27C9750E79532718F51BBC2E3CEA3C60F14CA4251E4E"
    };
    internal static string Folder(string dir)
    {
        if(string.IsNullOrWhiteSpace(dir))throw new ArgumentException(nameof(dir));
        var path=Path.GetFullPath(dir);
        if(path.StartsWith(@"\\",StringComparison.Ordinal) || !Directory.Exists(path))
            throw new DirectoryNotFoundException("找不到本地语音包。");
        return path;
    }
    private static FileStream CheckedFile(string dir,string name)
    {
        var file=new FileStream(Path.Combine(dir,name),FileMode.Open,FileAccess.Read,FileShare.Read);
        try
        {
            using var sha=SHA256.Create();
            if(BitConverter.ToString(sha.ComputeHash(file)).Replace("-","")!=Digests[name])
                throw new InvalidDataException("语音组件校验失败，请重新安装语音包。");
            file.Position=0;
            return file;
        }
        catch { file.Dispose();throw; }
    }

    private static readonly object Loader=new();
    private static Assembly naudio;
    internal static Assembly NAudio(string dir)
    {
        lock(Loader)
        {
            using var file=CheckedFile(Folder(dir),"NAudio.dll");
            if(naudio==null)
            {
                // The net35 assembly references only .NET Framework assemblies.
                // Load the exact bytes checked above, once per AppDomain.
                using var reader=new BinaryReader(file);
                naudio=Assembly.Load(reader.ReadBytes(checked((int)file.Length)));
            }
            return naudio;
        }
    }

    [DllImport("kernel32.dll",CharSet=CharSet.Unicode,SetLastError=true)]
    private static extern IntPtr LoadLibraryEx(string file,IntPtr reserved,uint flags);
    [DllImport("kernel32.dll",CharSet=CharSet.Unicode)]
    private static extern IntPtr GetModuleHandle(string name);
    [DllImport("kernel32.dll",CharSet=CharSet.Unicode)]
    private static extern uint GetModuleFileName(IntPtr module,StringBuilder path,int capacity);
    [DllImport("kernel32.dll")]
    internal static extern bool FreeLibrary(IntPtr library);

    internal static IntPtr Vosk(string dir)
    {
        if(!Environment.Is64BitProcess)throw new PlatformNotSupportedException("本地语音组件需要 64 位进程。");
        lock(Loader)
        {
            var locks=new List<FileStream>();
            try
            {
                foreach(string name in Digests.Keys)
                {
                    if(name=="NAudio.dll")continue;
                    locks.Add(CheckedFile(dir,name));
                    // Windows can reuse an already loaded dependency by base name.
                    IntPtr prior=GetModuleHandle(name);
                    if(prior==IntPtr.Zero)continue;
                    var actual=new StringBuilder(32768);
                    if(GetModuleFileName(prior,actual,actual.Capacity)==0 ||
                       !string.Equals(actual.ToString(),Path.Combine(dir,name),StringComparison.OrdinalIgnoreCase))
                        throw new InvalidOperationException("已有同名语音组件，请退出语燕后重新打开。");
                }
                // LOAD_LIBRARY_SEARCH_DLL_LOAD_DIR | LOAD_LIBRARY_SEARCH_SYSTEM32
                IntPtr library=LoadLibraryEx(Path.Combine(dir,"libvosk.dll"),IntPtr.Zero,0x100|0x800);
                if(library==IntPtr.Zero)throw new System.ComponentModel.Win32Exception(Marshal.GetLastWin32Error());
                return library;
            }
            finally { foreach(var file in locks)file.Dispose(); }
        }
    }
}

// Construct and transcribe on a worker. The model is reusable, while each
// utterance has an independent recognizer and independent endpoint state.
internal sealed class VoiceAudio : IDisposable
{
    [UnmanagedFunctionPointer(CallingConvention.Cdecl)] private delegate IntPtr NewModel(byte[] path);
    [UnmanagedFunctionPointer(CallingConvention.Cdecl)] private delegate IntPtr NewRecognizer(IntPtr model,float rate);
    [UnmanagedFunctionPointer(CallingConvention.Cdecl)] private delegate int Accept(IntPtr recognizer,IntPtr data,int bytes);
    [UnmanagedFunctionPointer(CallingConvention.Cdecl)] private delegate IntPtr Result(IntPtr recognizer);
    [UnmanagedFunctionPointer(CallingConvention.Cdecl)] private delegate void Release(IntPtr handle);
    [UnmanagedFunctionPointer(CallingConvention.Cdecl)] private delegate void LogLevel(int level);
    [DllImport("kernel32.dll",CharSet=CharSet.Ansi,ExactSpelling=true)]
    private static extern IntPtr GetProcAddress(IntPtr library,string name);
    [DllImport("kernel32.dll",CharSet=CharSet.Unicode)]
    private static extern uint GetShortPathName(string path,StringBuilder output,int capacity);
    [DllImport("kernel32.dll")] private static extern uint GetACP();

    private readonly object gate=new();
    private IntPtr library,model;
    private readonly NewRecognizer create;
    private readonly Accept accept;
    private readonly Result result,final;
    private readonly Release releaseRecognizer,releaseModel;

    private T Bind<T>(string name) where T:Delegate
    {
        var address=GetProcAddress(library,name);
        if(address==IntPtr.Zero)throw new EntryPointNotFoundException(name);
        return Marshal.GetDelegateForFunctionPointer<T>(address);
    }
    private static byte[] ModelPath(string path)
    {
        if(!Directory.Exists(path))throw new DirectoryNotFoundException("未找到中文语音模型。");
        // The Windows Vosk 0.3.45 build uses narrow paths with the system CRT.
        var shortPath=new StringBuilder(32768);
        uint size=GetShortPathName(path,shortPath,shortPath.Capacity);
        if(size>0 && size<shortPath.Capacity)path=shortPath.ToString();
        var ansi=Encoding.GetEncoding((int)GetACP(),EncoderFallback.ExceptionFallback,DecoderFallback.ExceptionFallback);
        return ansi.GetBytes(path+"\0");
    }
    internal VoiceAudio(string dir)
    {
        dir=VoiceFiles.Folder(dir);
        byte[] path=ModelPath(Path.Combine(dir,"vosk-model-small-cn-0.22"));
        library=VoiceFiles.Vosk(dir);
        try
        {
            releaseModel=Bind<Release>("vosk_model_free");
            releaseRecognizer=Bind<Release>("vosk_recognizer_free");
            create=Bind<NewRecognizer>("vosk_recognizer_new");
            accept=Bind<Accept>("vosk_recognizer_accept_waveform");
            result=Bind<Result>("vosk_recognizer_result");
            final=Bind<Result>("vosk_recognizer_final_result");
            Bind<LogLevel>("vosk_set_log_level")(-1);
            model=Bind<NewModel>("vosk_model_new")(path);
            if(model==IntPtr.Zero)throw new InvalidDataException("中文语音模型加载失败。");
        }
        catch { Dispose();throw; }
    }

    private static string ReadResult(IntPtr json)
    {
        if(json==IntPtr.Zero)throw new InvalidDataException("语音识别结果为空。");
        int n=0;
        while(n<1048576 && Marshal.ReadByte(json,n)!=0)n++;
        if(n==1048576)throw new InvalidDataException("语音识别结果异常。");
        var bytes=new byte[n];
        Marshal.Copy(json,bytes,0,n);
        var row=new JavaScriptSerializer().Deserialize<Dictionary<string,object>>(Encoding.UTF8.GetString(bytes));
        if(row==null || !row.TryGetValue("text",out var value) || !(value is string text))
            throw new InvalidDataException("无法读取语音识别结果。");
        return text;
    }
    internal static string Normalize(string text)
    {
        static bool Word(char c)=>(c>='a' && c<='z') || (c>='A' && c<='Z') || (c>='0' && c<='9');
        var buffer=new StringBuilder(text.Length);
        bool space=false;
        foreach(char c in text)
        {
            if(char.IsWhiteSpace(c)){space=true;continue;}
            if(space && buffer.Length>0 && Word(buffer[buffer.Length-1]) && Word(c))buffer.Append(' ');
            buffer.Append(c);
            space=false;
        }
        return buffer.ToString();
    }
    internal string Transcribe(byte[] pcm)
    {
        if(pcm==null)throw new ArgumentNullException(nameof(pcm));
        if((pcm.Length&1)!=0 || pcm.Length>VoiceFiles.Limit)throw new ArgumentException("需要 60 秒以内的单声道 16 kHz、16 位 PCM。",nameof(pcm));
        lock(gate)
        {
            if(model==IntPtr.Zero)throw new ObjectDisposedException(nameof(VoiceAudio));
            if(pcm.Length==0)return "";
            IntPtr recognizer=create(model,VoiceFiles.Rate);
            if(recognizer==IntPtr.Zero)throw new InvalidOperationException("无法创建语音识别会话。");
            GCHandle pin=default;
            try
            {
                pin=GCHandle.Alloc(pcm,GCHandleType.Pinned);
                var text=new StringBuilder();
                const int chunk=4000;
                for(int offset=0;offset<pcm.Length;offset+=chunk)
                {
                    int status=accept(recognizer,IntPtr.Add(pin.AddrOfPinnedObject(),offset),Math.Min(chunk,pcm.Length-offset));
                    if(status<0)throw new InvalidDataException("音频处理失败。");
                    if(status==1)text.Append(ReadResult(result(recognizer))).Append(' ');
                }
                text.Append(ReadResult(final(recognizer)));
                return Normalize(text.ToString());
            }
            finally
            {
                if(pin.IsAllocated)pin.Free();
                releaseRecognizer(recognizer);
            }
        }
    }
    public void Dispose()
    {
        lock(gate)
        {
            if(model!=IntPtr.Zero){releaseModel(model);model=IntPtr.Zero;}
            if(library!=IntPtr.Zero){VoiceFiles.FreeLibrary(library);library=IntPtr.Zero;}
        }
    }
}

// Binding a recorder never opens a microphone. Only Start does that.
// A stop completes after RecordingStopped has delivered the final buffer.
internal sealed class VoiceRecorder : IDisposable
{
    private readonly object gate=new();
    private readonly Type waveType;
    private readonly object format;
    private readonly EventInfo dataEvent,stopEvent;
    private readonly Delegate dataHandler,stopHandler;
    private readonly PropertyInfo bufferProperty,countProperty,errorProperty;
    private readonly MethodInfo startRecording,stopRecording;
    private object input;
    private TaskCompletionSource<byte[]> done;
    private byte[] audio;
    private int used;
    private bool stopping,disposed;
    private Timer timeout;

    internal VoiceRecorder(string dir)
    {
        var assembly=VoiceFiles.NAudio(dir);
        waveType=assembly.GetType("NAudio.Wave.WaveInEvent",true);
        format=Activator.CreateInstance(assembly.GetType("NAudio.Wave.WaveFormat",true),VoiceFiles.Rate,16,1);
        startRecording=waveType.GetMethod("StartRecording");
        stopRecording=waveType.GetMethod("StopRecording");
        dataEvent=waveType.GetEvent("DataAvailable");
        stopEvent=waveType.GetEvent("RecordingStopped");
        const BindingFlags flags=BindingFlags.Instance|BindingFlags.NonPublic;
        dataHandler=Delegate.CreateDelegate(dataEvent.EventHandlerType,this,typeof(VoiceRecorder).GetMethod(nameof(Data),flags));
        stopHandler=Delegate.CreateDelegate(stopEvent.EventHandlerType,this,typeof(VoiceRecorder).GetMethod(nameof(Stopped),flags));
        Type dataArgs=dataEvent.EventHandlerType.GetGenericArguments()[0];
        bufferProperty=dataArgs.GetProperty("Buffer");
        countProperty=dataArgs.GetProperty("BytesRecorded");
        errorProperty=stopEvent.EventHandlerType.GetGenericArguments()[0].GetProperty("Exception");
        Open();
    }

    private void Open()
    {
        // WaveInEvent captures the creating synchronization context. Keep
        // completion independent of a closing window's message loop.
        var previous=SynchronizationContext.Current;
        try
        {
            SynchronizationContext.SetSynchronizationContext(null);
            input=Activator.CreateInstance(waveType);
            waveType.GetProperty("WaveFormat").SetValue(input,format);
            waveType.GetProperty("DeviceNumber").SetValue(input,-1);
            waveType.GetProperty("BufferMilliseconds").SetValue(input,50);
            dataEvent.AddEventHandler(input,dataHandler);
            stopEvent.AddEventHandler(input,stopHandler);
        }
        catch { Close();throw; }
        finally { SynchronizationContext.SetSynchronizationContext(previous); }
    }

    internal void Start()
    {
        lock(gate)
        {
            if(disposed)throw new ObjectDisposedException(nameof(VoiceRecorder));
            if(audio!=null)throw new InvalidOperationException("录音尚未结束。");
            if(input==null)Open();
            done=new TaskCompletionSource<byte[]>(TaskCreationOptions.RunContinuationsAsynchronously);
            audio=new byte[VoiceFiles.Limit];
            used=0;stopping=false;
            try { startRecording.Invoke(input,null); }
            catch(Exception ex)
            {
                done=null;
                Close();
                throw new InvalidOperationException("无法打开麦克风，请检查设备和系统权限。",ex.InnerException??ex);
            }
        }
    }
    private void Data(object sender,EventArgs args)
    {
        lock(gate)
        {
            if(!ReferenceEquals(sender,input) || disposed || audio==null || used==audio.Length)return;
            var bytes=(byte[])bufferProperty.GetValue(args);
            int size=Math.Min((int)countProperty.GetValue(args),audio.Length-used)&~1;
            if(size<=0)return;
            Buffer.BlockCopy(bytes,0,audio,used,size);
            used+=size;
            if(used==audio.Length && !stopping)
                ThreadPool.QueueUserWorkItem(_=>{lock(gate)if(ReferenceEquals(input,sender))StopCore();});
        }
    }
    private void Stopped(object sender,EventArgs args)
    {
        lock(gate)
            if(ReferenceEquals(sender,input))Finish((Exception)errorProperty.GetValue(args));
    }
    private void Finish(Exception error)
    {
        var result=Array.Empty<byte>();
        if(!disposed && error==null && used>0)
        {
            result=new byte[used];
            Buffer.BlockCopy(audio,0,result,0,used);
        }
        try { Close(); }
        catch(Exception ex) { error??=ex; }
        if(error!=null)done.TrySetException(new InvalidOperationException("录音中断，请检查麦克风。",error));
        else done.TrySetResult(result);
    }
    private void Close()
    {
        timeout?.Dispose();timeout=null;
        if(audio!=null){Array.Clear(audio,0,used);audio=null;used=0;}
        object source=input;
        input=null;
        if(source==null)return;
        dataEvent.RemoveEventHandler(source,dataHandler);
        stopEvent.RemoveEventHandler(source,stopHandler);
        ((IDisposable)source).Dispose();
    }
    private void StopCore()
    {
        if(audio==null || stopping)return;
        stopping=true;
        var source=input;
        timeout=new Timer(_=>{
            lock(gate)if(ReferenceEquals(input,source))Finish(new TimeoutException("麦克风未能正常停止。"));
        },null,3000,Timeout.Infinite);
        try {stopRecording.Invoke(input,null);}
        catch(Exception ex) { if(ReferenceEquals(input,source))Finish(ex.InnerException??ex); }
    }
    internal Task<byte[]> StopAsync()
    {
        lock(gate)
        {
            StopCore();
            return done?.Task??Task.FromResult(Array.Empty<byte>());
        }
    }
    public void Dispose()
    {
        lock(gate)
        {
            if(disposed)return;
            disposed=true;
            if(audio!=null)StopCore();
            else { Close();done=null; }
        }
    }
}
