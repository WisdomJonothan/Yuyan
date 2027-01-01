using System;
using System.Collections.Generic;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Net.Http;
using System.Security.Cryptography;
using System.Threading;
using System.Threading.Tasks;

namespace Yuyan;

// No runtime probing or DLL loading here. Only these authenticated files
// may enter the voice directory. Both the ZIP and each installed file are
// pinned so a later offline Verify does not need the original downloads.
internal static class VoiceAssets
{
    internal static string Folder => Path.Combine(Options.Home,"voice-v1");
    private const string Model="vosk-model-small-cn-0.22/";
    private sealed class Bundle
    {
        internal readonly string Name,Label,Url,Hash,Prefix;
        internal readonly int Size;
        internal readonly (string Path,int Size,string Hash)[] Files;
        internal Bundle(string name,string label,string url,int size,string hash,string prefix,
                        params (string Path,int Size,string Hash)[] files)
        { Name=name;Label=label;Url=url;Size=size;Hash=hash;Prefix=prefix;Files=files; }
    }

    private static readonly Bundle[] Packs={
        new("lib.zip","识别引擎","https://github.com/alphacep/vosk-api/releases/download/v0.3.45/vosk-win64-0.3.45.zip",
            14882445,"F1DCC9CCA460630F81EA8F71794F69C80BED6556D2A4E6237B5785E1D2DFF34B","vosk-win64-0.3.45/",
            ("libvosk.dll",26447872,"9331C2F6A32CF77141AF27C9750E79532718F51BBC2E3CEA3C60F14CA4251E4E"),
            ("libstdc++-6.dll",26619146,"A1D96A848A567D7657E152CFE92E2FD62DA412968CC11EC8BDB04BF20EBC5747"),
            ("libwinpthread-1.dll",366907,"92CAEB8A4EA281C674003462A233F3B445B685B0A6F93EB11254FEDA2DDA9CDE"),
            ("libgcc_s_seh-1.dll",606425,"201BF8A54EBB490F93EA4BEB20740A483BF67036B90B5720F32D0C746A72D1E9")),
        new("na.zip","录音组件","https://api.nuget.org/v3-flatcontainer/naudio/1.10.0/naudio.1.10.0.nupkg",
            1229187,"E4A80EED41DAD794695F9C114432DE4667D20BDFA80825AA94D159708CF29217","lib/net35/",
            ("NAudio.dll",513536,"BC4BACC3B8B28D898F1671B79F216CCA439F95EB60CD32D3E3ECAFBECAC42780")),
        new("model.zip","普通话模型","https://alphacephei.com/vosk/models/vosk-model-small-cn-0.22.zip",
            43898754,"3AF8B0E7E0F835AE9D414CE5DF580237A3CFB08D586C9FBBB0F7FF29AD5B14BA","",
            (Model+"am/final.mdl",15901896,"91EDA2C04C4F599361CB92B0E5298CCDF6B3C7A1FA52BFCEFCD2C4E07AA1C131"),
            (Model+"graph/Gr.fst",26082259,"46D41A9B1723ABCCDCB354D731A5B58D87C060100D88ADA1A3E31220F52B0434"),
            (Model+"graph/disambig_tid.int",234,"C9200318C2A265549EBFBEA7E0176FA62E131E953ABD140C9B0B39FE61E24015"),
            (Model+"graph/phones/word_boundary.int",7161,"11CA784B99F03188B451FB54714C2DE3DD694E662A5F88E82DF435C2789B9AEC"),
            (Model+"graph/HCLr.fst",16158762,"798AF0D9BA6F2D727747F58E1E7B2305F8618BC8EA7F6C51BEECD8A2C965B965"),
            (Model+"ivector/online_cmvn.conf",0,"E3B0C44298FC1C149AFBF4C8996FB92427AE41E4649B934CA495991B7852B855"),
            (Model+"ivector/final.ie",9927287,"C39D46FBFF04EFB7BAA9660AE7A728B0E2F35A4A1250B56ED3A599E26956DF86"),
            (Model+"ivector/final.mat",44975,"42706D88818070EA0D0182B4D11367BA52A13B9A2BE45630F60858A422109ADA"),
            (Model+"ivector/final.dubm",168048,"E33276CBD548C0A03AE5812C98115940614997DFF23A6D59968AF6EAF7630FF8"),
            (Model+"ivector/splice.conf",35,"9F0C5F7C82D18EAF25D8BCE470EFA9F7741F88411FE428774BC0A9BB69A24756"),
            (Model+"ivector/global_cmvn.stats",1090,"B267DC89C1556FDD5BC358F0A480929DA1743EECCFA06A67DAF8DB629CA336BB"),
            (Model+"conf/mfcc.conf",153,"6C326FEA5741C2D78BE12F76EB1B36EA2ACE040DA9E355E4CFE6BB80E5F7D5AB"),
            (Model+"conf/model.conf",289,"468A8125C07530F96ADCC219A0A5F993E8E0721CCF18ACBD3169B77FC685FB9B"),
            (Model+"README",82,"7362BE411C609F2A1C9D2DFE22C2D72555C15EB90BFE47C41772F49EF94840CE"))
    };
    private static readonly SemaphoreSlim Installer=new(1,1);
    private static readonly (string Path,int Size,string Hash)[] Files=Packs.SelectMany(p=>p.Files).ToArray();
    private static string Local(string dir,string name)=>Path.Combine(dir,name.Replace('/','\\'));
    internal static bool Ready=>Files.All(f=>File.Exists(Local(Folder,f.Path)));

    private static void CheckAttributes(string path)
    {
        if((File.GetAttributes(path)&FileAttributes.ReparsePoint)!=0)
            throw new InvalidDataException("语音目录内不能使用链接或重定向。");
    }

    private static DriveInfo Disk()
    {
        string root=Path.GetPathRoot(Options.Home);
        if(root?.Length!=3 || root[1]!=':' || new DriveInfo(root).DriveType!=DriveType.Fixed)
            throw new InvalidDataException("语音包需要本机磁盘上的应用目录。");
        return new DriveInfo(root);
    }

    private static void CheckHash(Stream stream,int size,string hash,string name,CancellationToken token)
    {
        using var sha=SHA256.Create();
        var buffer=new byte[81920];
        bool valid=stream.Length==size;
        while(valid)
        {
            token.ThrowIfCancellationRequested();
            int n=stream.Read(buffer,0,buffer.Length);
            if(n==0)break;
            sha.TransformBlock(buffer,0,n,null,0);
        }
        sha.TransformFinalBlock(Array.Empty<byte>(),0,0);
        if(!valid || BitConverter.ToString(sha.Hash).Replace("-","")!=hash)
            throw new InvalidDataException("语音文件校验失败，请重新获取 "+name+"。");
    }

    private static void CheckFolder(string dir,CancellationToken token)
    {
        CheckAttributes(Options.Home);
        CheckAttributes(dir);
        // Do not leave alternate native dependencies or unexpected optional
        // model files for the recognizer to discover at runtime.
        void Visit(string path,string prefix)
        {
            foreach(string item in Directory.EnumerateFileSystemEntries(path))
            {
                token.ThrowIfCancellationRequested();
                CheckAttributes(item);
                string name=prefix+Path.GetFileName(item);
                if(Directory.Exists(item) && Files.Any(f=>f.Path.StartsWith(name+"/",StringComparison.Ordinal)))
                    Visit(item,name+"/");
                else if(!Files.Any(f=>f.Path==name))
                    throw new InvalidDataException("语音目录中有未核验的文件，请重新安装语音包。");
            }
        }
        Visit(dir,"");
        foreach(var f in Files)
        {
            using var stream=File.OpenRead(Local(dir,f.Path));
            CheckHash(stream,f.Size,f.Hash,f.Path,token);
        }
    }

    internal static void Verify()
    {
        try { Disk(); CheckFolder(Folder,CancellationToken.None); }
        catch(InvalidDataException){throw;}
        catch(Exception e) when(e is IOException || e is UnauthorizedAccessException ||
            e is CryptographicException || e is System.Security.SecurityException)
        {throw new InvalidDataException("无法核验语音文件，请检查安装是否完整以及目录权限。",e);}
    }

    // Follow GitHub's release redirects explicitly. Do not send credentials,
    // cookies or any recording. The total body is bounded even for chunked HTTP.
    private static async Task Download(Bundle pack,Stream target,IProgress<string> progress,CancellationToken token)
    {
        using var timeout=CancellationTokenSource.CreateLinkedTokenSource(token);
        timeout.CancelAfter(TimeSpan.FromMinutes(8));
        using var client=new HttpClient(new HttpClientHandler { AllowAutoRedirect=false,UseCookies=false });
        client.DefaultRequestHeaders.UserAgent.ParseAdd("Yuyan-Voice/1.0");
        Uri uri=new(pack.Url);
        for(int i=0;i<6;i++)
        {
            if(uri.Scheme!=Uri.UriSchemeHttps || uri.UserInfo!="")
                throw new InvalidDataException("语音包下载地址不安全。");
            using var response=await client.GetAsync(uri,HttpCompletionOption.ResponseHeadersRead,timeout.Token).ConfigureAwait(false);
            int status=(int)response.StatusCode;
            if((status==301 || status==302 || status==303 || status==307 || status==308) && response.Headers.Location!=null)
            {
                uri=new Uri(uri,response.Headers.Location);
                continue;
            }
            response.EnsureSuccessStatusCode();
            var length=response.Content.Headers.ContentLength;
            if(length.HasValue && length.Value!=pack.Size)
                throw new InvalidDataException(pack.Name+" 大小异常，已停止下载。");
            using var registration=timeout.Token.Register(response.Dispose);
            using var input=await response.Content.ReadAsStreamAsync().ConfigureAwait(false);
            var buffer=new byte[81920];
            int previous=-1;
            while(true)
            {
                int n=await input.ReadAsync(buffer,0,buffer.Length,timeout.Token).ConfigureAwait(false);
                if(n==0)break;
                if(target.Length+n>pack.Size)throw new InvalidDataException(pack.Name+" 超过大小限制。");
                target.Write(buffer,0,n);
                int percent=(int)(target.Length*100/pack.Size);
                if(previous!=percent)progress?.Report("正在下载"+pack.Label+" "+percent+"%");
                previous=percent;
            }
            target.Position=0;
            return;
        }
        throw new HttpRequestException();
    }

    private static async Task Extract(Bundle pack,string stage,List<string> created,
                                      IProgress<string> progress,CancellationToken token)
    {
        string manual=Path.Combine(Options.Home,"voice-pack",pack.Name);
        bool offline=File.Exists(manual);
        using Stream input=offline ? File.OpenRead(manual) : new MemoryStream(pack.Size);
        if(!offline)await Download(pack,input,progress,token).ConfigureAwait(false);
        progress?.Report("正在校验"+pack.Label);
        CheckHash(input,pack.Size,pack.Hash,pack.Name,token);
        input.Position=0;
        using var archive=new ZipArchive(input,ZipArchiveMode.Read);
        var buffer=new byte[81920];
        foreach(var f in pack.Files)
        {
            token.ThrowIfCancellationRequested();
            var entry=archive.GetEntry(pack.Prefix+f.Path);
            if(entry==null || entry.Length!=f.Size)throw new InvalidDataException("语音压缩包内容不完整。");
            // Paths come from the compiled manifest, never from entry names.
            string path=Local(stage,f.Path);
            string dir=stage;
            CheckAttributes(dir);
            string[] parts=f.Path.Split('/');
            for(int i=0;i<parts.Length-1;i++)
            {
                dir=Path.Combine(dir,parts[i]);
                Directory.CreateDirectory(dir);
                CheckAttributes(dir);
            }
            using var from=entry.Open();
            using var to=new FileStream(path,FileMode.CreateNew,FileAccess.Write,FileShare.None);
            created.Add(path);
            int n;
            while((n=from.Read(buffer,0,buffer.Length))>0)
            {
                token.ThrowIfCancellationRequested();
                if(to.Length+n>f.Size)throw new InvalidDataException("语音文件超过大小限制。");
                to.Write(buffer,0,n);
            }
        }
    }

    private static async Task Install(IProgress<string> progress,CancellationToken token)
    {
        token.ThrowIfCancellationRequested();
        var disk=Disk();
        Directory.CreateDirectory(Options.Home);
        CheckAttributes(Options.Home);
        if(Directory.Exists(Folder))
        {
            CheckAttributes(Folder);
            if(Ready)
            {
                try { CheckFolder(Folder,token); progress?.Report("离线语音已就绪"); return; }
                catch(InvalidDataException) { /* Replace a corrupt bundle, retaining the original. */ }
            }
        }
        if(disk.AvailableFreeSpace<Files.Sum(f=>(long)f.Size)+8*1024*1024)
            throw new InvalidDataException("本地磁盘空间不足，语音包安装需要约 130 MB 可用空间。");
        string stage=Path.Combine(Options.Home,"voice-stage-"+Guid.NewGuid().ToString("N"));
        if(Directory.Exists(stage))throw new IOException("语音临时目录已存在。");
        Directory.CreateDirectory(stage);
        var created=new List<string>();
        var dirs=new HashSet<string>();
        try
        {
            CheckAttributes(stage);
            foreach(var pack in Packs)
                await Extract(pack,stage,created,progress,token).ConfigureAwait(false);
            progress?.Report("正在核验本地语音文件");
            CheckFolder(stage,token);
            token.ThrowIfCancellationRequested();
            string backup=null;
            if(Directory.Exists(Folder))
            {
                CheckAttributes(Folder);
                backup=Path.Combine(Options.Home,"voice-backup-"+Guid.NewGuid().ToString("N"));
                Directory.Move(Folder,backup);
            }
            try { Directory.Move(stage,Folder); }
            catch
            {
                if(backup!=null && !Directory.Exists(Folder))Directory.Move(backup,Folder);
                throw;
            }
            progress?.Report(backup==null ? "离线语音已就绪" : "离线语音已就绪，原目录已备份至 "+backup);
        }
        finally
        {
            if(Directory.Exists(stage))
            {
                // Only clean files this invocation created. Never recursively
                // delete a tree supplied by the user or another installation.
                try
                {
                    CheckAttributes(stage);
                    foreach(var path in created)
                    {
                        for(var p=Path.GetDirectoryName(path);p!=stage;p=Path.GetDirectoryName(p))
                        { CheckAttributes(p); dirs.Add(p); }
                        File.Delete(path);
                    }
                    foreach(string d in dirs.OrderByDescending(d=>d.Length))Directory.Delete(d,false);
                    Directory.Delete(stage,false);
                }
                catch(Exception e) when(e is IOException || e is InvalidDataException || e is UnauthorizedAccessException) { }
            }
        }
    }

    internal static async Task InstallAsync(IProgress<string> progress,CancellationToken cancel)
    {
        await Installer.WaitAsync(cancel).ConfigureAwait(false);
        try
        {
            await Task.Run(()=>Install(progress,cancel),cancel).ConfigureAwait(false);
        }
        catch(Exception) when(cancel.IsCancellationRequested){throw new OperationCanceledException(cancel);}
        catch(InvalidDataException){throw;}
        catch(Exception e) when(e is HttpRequestException || e is OperationCanceledException || e is ObjectDisposedException)
        {throw new IOException("语音包下载失败，请检查网络，或将 lib.zip、model.zip、na.zip 放入 "+Path.Combine(Options.Home,"voice-pack")+"。",e);}
        catch(Exception e) when(e is IOException || e is UnauthorizedAccessException ||
            e is CryptographicException || e is System.Security.SecurityException)
        {throw new IOException("语音包安装失败，请检查本地磁盘空间、目录权限及文件占用。",e);}
        finally { Installer.Release(); }
    }
}
