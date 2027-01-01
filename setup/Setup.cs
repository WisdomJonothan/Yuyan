using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Security.Principal;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Forms;
using Microsoft.Win32;

[assembly:AssemblyTitle("语燕拼音安装程序")]
[assembly:AssemblyProduct("语燕拼音")]
[assembly:AssemblyVersion("0.1.10.0")]

namespace Yuyan;

internal static class Setup
{
    internal const string Version="0.1.10";
    private const string Uninstall=@"SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\Yuyan";
    private const string RunPath=@"Software\Microsoft\Windows\CurrentVersion\Run";
    private static readonly string Home=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles),"Yuyan");
    private static readonly string Current=Path.Combine(Home,Build.Folder);
    private static readonly string Link=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.Programs),"语燕拼音.lnk");
    private static readonly string Me=Application.ExecutablePath;
    private static bool Admin=>new WindowsPrincipal(WindowsIdentity.GetCurrent()).IsInRole(WindowsBuiltInRole.Administrator);
    [DllImport("kernel32.dll",CharSet=CharSet.Unicode,SetLastError=true)]
    private static extern bool MoveFileEx(string from,string to,int flags);
    [STAThread]
    internal static int Main(string[] args)
    {
        Application.EnableVisualStyles();Application.SetCompatibleTextRenderingDefault(false);
        string mode=args.Length>0 ? args[0] : "";
        bool quiet=args.Contains("--quiet");
        try
        {
            if(!Environment.Is64BitOperatingSystem || !Environment.Is64BitProcess)
                throw new InvalidOperationException("语燕需要 64 位 Windows。");
            if(mode=="--machine-install" || mode=="--machine-remove")
            {
                if(!Admin) return 5;
                if(mode=="--machine-install") MachineInstall(); else MachineRemove();
                return 0;
            }
            if (mode=="--remove")
            {
                if(!quiet && MessageBox.Show("将移除语燕及其输入法注册，保留本地设置、快捷短语和 Ollama 模型。继续吗？",
                    "卸载语燕",MessageBoxButtons.YesNo,MessageBoxIcon.Question)!=DialogResult.Yes)return 0;
                Remove();
                if(!quiet)MessageBox.Show("语燕已卸载。如果有文件正在使用，重启后会完成清理。","语燕拼音");
                return 0;
            }
            if(mode=="--install" && quiet)
            {
                Install(!args.Contains("--no-startup"),!args.Contains("--no-launch"));return 0;
            }
            using var wizard=new Wizard();
            Application.Run(wizard);
            return wizard.Status;
        }
        catch(Exception ex)
        {
            if(!quiet)MessageBox.Show(ex.Message,"语燕安装程序",MessageBoxButtons.OK,MessageBoxIcon.Error);
            else Console.Error.WriteLine(ex.Message);
            return 1;
        }
    }

    private static string Installed()
    {
        using var k=Registry.LocalMachine.OpenSubKey(Uninstall);
        string value=k?.GetValue("InstallLocation") as string;
        if(string.IsNullOrWhiteSpace(value))return null;
        string full=Path.GetFullPath(value);
        if(!string.Equals(Path.GetDirectoryName(full),Home,StringComparison.OrdinalIgnoreCase)
            || !Path.GetFileName(full).StartsWith("app-",StringComparison.OrdinalIgnoreCase))
            throw new InvalidDataException("现有安装路径异常，已取消操作。");
        return full;
    }
    private static int Run(string exe,string arg,bool elevated=false)
    {
        var psi=new ProcessStartInfo(exe,arg) { UseShellExecute=elevated, CreateNoWindow=!elevated,
            WorkingDirectory=Path.GetDirectoryName(exe),WindowStyle=ProcessWindowStyle.Hidden };
        if(elevated)psi.Verb="runas";
        using var p=Process.Start(psi);
        if(!p.WaitForExit(90000))throw new TimeoutException("安装步骤超时，请稍后重试。");
        return p.ExitCode;
    }
    private static void Machine(bool install)
    {
        if(Admin) { if(install)MachineInstall();else MachineRemove();return; }
        int code=Run(Me,(install?"--machine-install":"--machine-remove")+" --quiet",true);
        if(code!=0)throw new InvalidOperationException($"系统注册未完成（{code}）。请检查管理员权限。");
    }
    private static void RequireProfile(string dir,string arg)
    {
        if(Run(Path.Combine(dir,"Profile.exe"),arg)!=0)
            throw new InvalidOperationException("系统输入法注册失败 "+arg+"。请确认 Windows 已添加简体中文语言。");
    }

    private static string Safe(string dir,string relative)
    {
        if(string.IsNullOrWhiteSpace(relative) || Path.IsPathRooted(relative) || relative.Contains(":"))
            throw new InvalidDataException();
        string path=Path.GetFullPath(Path.Combine(dir,relative));
        if(!path.StartsWith(dir+Path.DirectorySeparatorChar,StringComparison.OrdinalIgnoreCase))
            throw new InvalidDataException();
        for(string parent=path;parent!=null;parent=Path.GetDirectoryName(parent))
        {
            if((Directory.Exists(parent) || File.Exists(parent)) &&
                (File.GetAttributes(parent)&FileAttributes.ReparsePoint)!=0)
                throw new InvalidDataException("安装目录中存在重解析点。");
            if(string.Equals(parent,Home,StringComparison.OrdinalIgnoreCase))break;
        }
        return path;
    }
    private static ZipArchive Payload()=>new(Assembly.GetExecutingAssembly().GetManifestResourceStream("app.zip"),ZipArchiveMode.Read);

    private static void MachineInstall()
    {
        var previous=Installed();
        bool fresh=!Directory.Exists(Current);
        try
        {
            using var package=Payload();
            foreach(var entry in package.Entries)
            {
                string file=Safe(Current,entry.FullName);
                Directory.CreateDirectory(Path.GetDirectoryName(file));
                if(File.Exists(file))
                {
                    if(File.ReadAllBytes(file).SequenceEqual(ReadEntry(entry)))continue;
                    if(!string.Equals(previous,Current,StringComparison.OrdinalIgnoreCase))
                        throw new InvalidDataException("安装目录中已有不同文件，请先卸载旧版本。");
                }
                using var output=new FileStream(file,FileMode.Create,FileAccess.Write,FileShare.None);
                using var input=entry.Open();input.CopyTo(output);
            }
            string setup=Safe(Current,"Setup.exe");
            if(!string.Equals(Me,setup,StringComparison.OrdinalIgnoreCase))File.Copy(Me,setup,true);
            RequireProfile(Current,"--register");
            using var k=Registry.LocalMachine.CreateSubKey(Uninstall);
            k.SetValue("DisplayName","语燕拼音");
            k.SetValue("DisplayVersion",Version);
            k.SetValue("Publisher","Yuyan contributors");
            k.SetValue("DisplayIcon",Path.Combine(Current,"Yuyan.exe"));
            k.SetValue("InstallLocation",Current);
            k.SetValue("UninstallString","\""+setup+"\" --remove");
            k.SetValue("QuietUninstallString","\""+setup+"\" --remove --quiet");
            k.SetValue("URLInfoAbout","https://github.com/WisdomJonothan/Yuyan");
            k.SetValue("NoModify",1,RegistryValueKind.DWord);
            k.SetValue("NoRepair",1,RegistryValueKind.DWord);
            k.SetValue("EstimatedSize",(int)((package.Entries.Sum(e=>e.Length)+new FileInfo(setup).Length)/1024),RegistryValueKind.DWord);
        }
        catch
        {
            if(fresh)
            {
                if(previous!=null && File.Exists(Path.Combine(previous,"Profile.exe")))
                    Run(Path.Combine(previous,"Profile.exe"),"--register");
                else if(File.Exists(Path.Combine(Current,"Profile.exe")))
                    Run(Path.Combine(Current,"Profile.exe"),"--unregister");
                Clean(Current);
            }
            throw;
        }
        if(previous!=null && !string.Equals(previous,Current,StringComparison.OrdinalIgnoreCase))Clean(previous);
    }
    private static byte[] ReadEntry(ZipArchiveEntry entry)
    {
        using var buffer=new MemoryStream();using var source=entry.Open();source.CopyTo(buffer);return buffer.ToArray();
    }

    private static void MachineRemove()
    {
        var folder=Installed();
        if(folder==null)return;
        if(!string.Equals(Current,folder,StringComparison.OrdinalIgnoreCase))
            throw new InvalidOperationException("请使用 Windows 已安装的应用中的当前版本卸载。");
        RequireProfile(folder,"--unregister");
        Registry.LocalMachine.DeleteSubKey(Uninstall,false);
        Clean(folder);
    }
    private static void Clean(string directory)
    {
        if(!Directory.Exists(directory))return;
        using var zip=Payload();
        var files=zip.Entries.Select(e=>Safe(directory,e.FullName)).Concat(new[]{Safe(directory,"Setup.exe")});
        foreach(string f in files)
        {
            if(!File.Exists(f))continue;
            try { File.Delete(f); }
            catch(IOException){MoveFileEx(f,null,4);}
            catch(UnauthorizedAccessException){MoveFileEx(f,null,4);}
        }
        // Only known directories, never recursive. User-created files stay.
        foreach(string dir in new[]{Path.Combine(directory,"data","build"),Path.Combine(directory,"data"),directory,Home})
        {
            if(!Directory.Exists(dir))continue;
            try { Directory.Delete(dir,false); }
            catch(IOException){if(dir!=Home)MoveFileEx(dir,null,4);}
            catch(UnauthorizedAccessException){ }
        }
    }

    private static void Stop()
    {
        try
        {
            using var signal=EventWaitHandle.OpenExisting(@"Local\Yuyan.1.Quit");
            signal.Set();
            using var app=Mutex.OpenExisting(@"Local\Yuyan.1.Lock");
            if(app.WaitOne(4500))app.ReleaseMutex();
            else throw new InvalidOperationException("请先从托盘退出语燕，然后重试。");
        }
        catch(WaitHandleCannotBeOpenedException) { }
        catch(AbandonedMutexException) { }
    }

    private static void Shortcut(string app)
    {
        var shellType=Type.GetTypeFromProgID("WScript.Shell");
        if(shellType==null)return;
        object shell=Activator.CreateInstance(shellType);
        object link=shellType.InvokeMember("CreateShortcut",BindingFlags.InvokeMethod,null,shell,new object[]{Link});
        Type cls=link.GetType();
        cls.InvokeMember("TargetPath",BindingFlags.SetProperty,null,link,new object[]{app});
        cls.InvokeMember("WorkingDirectory",BindingFlags.SetProperty,null,link,new object[]{Current});
        cls.InvokeMember("Save",BindingFlags.InvokeMethod,null,link,null);
        Marshal.FinalReleaseComObject(link);Marshal.FinalReleaseComObject(shell);
    }
    // Registration can finish before the new profile is visible to TSF.
    // A status check alone cannot recover a missed enable request.
    internal static bool EnableProfile(Func<string,int> run, Action<int> pause)
    {
        for(int attempt=0;attempt<24;attempt++)
        {
            if(attempt==0 || attempt==4 || attempt==12)
                run("--enable");
            pause(250);
            if(run("--status")==0)return true;
        }
        return false;
    }

    internal static bool Install(bool startup,bool launch)
    {
        Stop();
        var old=Installed();
        Machine(true);
        try
        {
            string helper=Path.Combine(Current,"Profile.exe");
            if(!EnableProfile(arg=>Run(helper,arg),Thread.Sleep))
                throw new InvalidOperationException("语燕已注册，但 Windows 尚未启用。请确认简体中文已添加到语言列表。");
            string app=Path.Combine(Current,"Yuyan.exe");
            using(var key=Registry.CurrentUser.CreateSubKey(RunPath))
            {
                if(startup)key.SetValue("Yuyan","\""+app+"\" --tray");
                else key.DeleteValue("Yuyan",false);
            }
            try { Shortcut(app); } catch(COMException) { } catch(TargetInvocationException) { }
            if(launch)Process.Start(new ProcessStartInfo(app,"--tray"){UseShellExecute=false,CreateNoWindow=true,WorkingDirectory=Current});
            return old!=null && !string.Equals(old,Current,StringComparison.OrdinalIgnoreCase);
        }
        catch
        {
            if(old==null) { Run(Path.Combine(Current,"Profile.exe"),"--disable");Machine(false); }
            throw;
        }
    }
    internal static void Launch() => Process.Start(new ProcessStartInfo(Path.Combine(Current,"Yuyan.exe")) {UseShellExecute=true,WorkingDirectory=Current});
    private static void Remove()
    {
        string dir=Installed();
        if(dir==null)return;
        if(!string.Equals(Current,dir,StringComparison.OrdinalIgnoreCase))
            throw new InvalidOperationException("请从已安装的应用中卸载当前版本。");
        Stop();
        string helper=Path.Combine(dir,"Profile.exe");
        Run(helper,"--disable");
        try { Machine(false); }
        catch { if(File.Exists(helper))Run(helper,"--enable");throw; }
        using var run=Registry.CurrentUser.OpenSubKey(RunPath,true);
        run?.DeleteValue("Yuyan",false);
        if(File.Exists(Link))File.Delete(Link);
    }
}

internal sealed class Wizard : Form
{
    private readonly CheckBox startup;
    private readonly Label message;
    private readonly ActionButton button;
    private bool installed, busy;
    internal int Status {get;private set;}
    internal Wizard()
    {
        Text="语燕拼音  "+Setup.Version;
        Icon=Icon.ExtractAssociatedIcon(Application.ExecutablePath);
        AutoScaleDimensions=new SizeF(96,96);AutoScaleMode=AutoScaleMode.Dpi;
        ClientSize=new Size(515,355);
        FormBorderStyle=FormBorderStyle.FixedDialog;MaximizeBox=MinimizeBox=false;
        StartPosition=FormStartPosition.CenterScreen;BackColor=Color.White;
        Controls.Add(new PictureBox{Image=Style.IconBitmap(128),SizeMode=PictureBoxSizeMode.Zoom,
            Location=new Point(28,28),Size=new Size(60,60)});
        Controls.Add(new Label{Text="语燕拼音",ForeColor=Style.Ink,Font=Style.Font(25,true),
            Location=new Point(103,18),Size=new Size(350,47),TextAlign=ContentAlignment.MiddleLeft});
        Controls.Add(new Label{Text="本地拼音输入  /  可选 Qwen3 0.6B",ForeColor=Style.Teal,Font=Style.Font(14),
            Location=new Point(105,64),Size=new Size(371,28)});
        message=new Label {Text="将安装到 Program Files 并注册为简体中文输入法，保留你的原有输入法和默认设置。\n\n基础拼音离线可用。安装包不含模型，可稍后在设置中下载。",
            Font=Style.Font(15),ForeColor=Style.Ink,Location=new Point(26,113),Size=new Size(462,114)};
        Controls.Add(message);
        startup=new CheckBox{Text="登录 Windows 时启动语燕服务",Font=Style.Font(14),Checked=true,
            Location=new Point(30,231),Size=new Size(400,34)};Controls.Add(startup);
        button=new ActionButton("安装语燕",true){Bounds=new Rectangle(279,284,202,43)};
        button.Click+=async (_,_)=>await Execute();Controls.Add(button);
        var cancel=new ActionButton("关闭"){Bounds=new Rectangle(30,284,103,43)};
        cancel.Click+=(_,_)=>Close();Controls.Add(cancel);
        AcceptButton=button;CancelButton=cancel;
        FormClosing+=(_,e)=>{if(busy)e.Cancel=true;};
    }
    private async Task Execute()
    {
        if(installed){Setup.Launch();Close();return;}
        busy=true;button.Enabled=false;
        bool check=startup.Checked;startup.Hide();
        message.Text="正在安装。若系统显示权限提示，请确认后继续。";
        try
        {
            bool upgraded=await Task.Run(()=>Setup.Install(check,true));
            Status=0;installed=true;button.Text="打开试打";
            message.Text=upgraded
                ? "已更新。用 Win + 空格切换到「语燕拼音」。\n\n若原先打开的应用没有候选窗，请先保存内容，完全退出该应用后重新打开。无需重启电脑。"
                : "安装完成。用 Win + 空格切换到「语燕拼音」，轻按 Shift 切换中英文。\n\n托盘中可打开设置。需要卸载时，在 Windows 已安装的应用中找到语燕。";
        }
        catch(Exception ex)
        {
            Status=1;
            message.Text="安装未完成。\n"+ex.Message;
            button.Text="重试";startup.Show();
        }
        finally{busy=false;button.Enabled=true;}
    }
}
