// Remote screen while Windows is locked, as AnyDesk does: the person on the other computer sees the
// password screen and types the password there.
//
// Windows draws the password screen on a desktop of its own ("Winlogon"), where only the system can
// read the picture and send keys. So this is a service, kept apart from the Aizen and as small as
// possible, because it runs with the powers of the system:
//   - it draws nothing and has no network. While the computer is locked it opens a helper on that
//     desktop, which only copies the picture and passes on mouse and keyboard, through a pipe that
//     only the person signed in on that computer can open (never from the network);
//   - the helper only answers while the session is locked: never on the administrator questions
//     (UAC) or on the normal desktop, and it closes as soon as the computer is unlocked;
//   - the helper has its privileges taken away; it lives in Program Files, where only an administrator
//     can write, and the Aizen's own updates do not touch it.
//
// Modes: servico (started by Windows), ajudante (started by the service), instalar / remover (ask for
// the administrator). Installing also takes away the old "Aizen na tela de bloqueio" (AizenBloqueio).
using System;
using System.ComponentModel;
using System.Diagnostics;
using System.IO;
using System.IO.Pipes;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Security.AccessControl;
using System.Security.Principal;
using System.ServiceProcess;
using System.Text;
using System.Threading;
using Microsoft.Win32;

[assembly: AssemblyTitle("Aizen: acesso remoto com a tela travada")]
[assembly: AssemblyProduct("Aizen")]
[assembly: AssemblyVersion("1.0.0.0")]

static class Program
{
    public const string Service = "AizenTelaTravada";
    const int Cancelled = 3;

    static readonly string Folder = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles), "Aizen");
    static readonly string Installed = Path.Combine(Folder, "AizenTelaTravada.exe");
    const string Uninstall = @"SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\AizenTelaTravada";

    /** The old service that drew the Aizen on the lock screen, and what it changed. */
    const string OldService = "AizenBloqueio";
    const string OldUninstall = @"SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\AizenBloqueio";
    const string Policy = @"SOFTWARE\Policies\Microsoft\Windows\Personalization";
    const string NoClock = "NoLockScreen";

    public static string ExecutablePath { get { return Assembly.GetExecutingAssembly().Location; } }

    static int Main(string[] args)
    {
        string mode = args.Length > 0 ? args[0] : "";
        try
        {
            switch (mode)
            {
                case "servico": ServiceBase.Run(new LockedService()); return 0;
                case "ajudante": return Helper.Run();
                case "instalar": return IsAdmin() ? Install() : Elevate(mode);
                case "remover": return IsAdmin() ? Remove() : Elevate(mode);
                default: return 2;
            }
        }
        catch (Exception e)
        {
            Log.Write(mode + ": " + e);
            return 1;
        }
    }

    static bool IsAdmin()
    {
        return new WindowsPrincipal(WindowsIdentity.GetCurrent()).IsInRole(WindowsBuiltInRole.Administrator);
    }

    /** The same program again, with the administrator question of Windows. */
    static int Elevate(string mode)
    {
        try
        {
            using (Process p = Process.Start(new ProcessStartInfo(ExecutablePath, mode) { Verb = "runas", UseShellExecute = true }))
            {
                p.WaitForExit();
                return p.ExitCode;
            }
        }
        catch (Win32Exception e)
        {
            if (e.NativeErrorCode == 1223) return Cancelled; // the person said no
            throw;
        }
    }

    static int Install()
    {
        RemoveOld();
        StopService(Service);
        Directory.CreateDirectory(Folder);
        for (int i = 0; ; i++)
        {
            try { File.Copy(ExecutablePath, Installed, true); break; }
            catch (IOException) { if (i == 20) throw; Thread.Sleep(250); } // the old one is still closing
        }
        string command = "\\\"" + Installed + "\\\" servico";
        if (Sc("query " + Service) != 0)
            Must(Sc("create " + Service + " binPath= \"" + command + "\" start= auto DisplayName= \"Aizen: acesso remoto com a tela travada\""));
        else Must(Sc("config " + Service + " binPath= \"" + command + "\" start= auto"));
        Sc("description " + Service + " \"Deixa o acesso remoto do Aizen ver e usar a tela de senha do Windows. So funciona com o computador travado.\"");
        // Only what is needed to open the helper on the lock screen; the rest is dropped
        Must(Sc("privs " + Service + " SeTcbPrivilege/SeAssignPrimaryTokenPrivilege/SeIncreaseQuotaPrivilege/SeChangeNotifyPrivilege"));
        Sc("failure " + Service + " reset= 3600 actions= restart/5000/restart/30000//");
        using (RegistryKey key = Registry.LocalMachine.CreateSubKey(Uninstall))
        {
            key.SetValue("DisplayName", "Aizen: acesso remoto com a tela travada");
            key.SetValue("DisplayIcon", Installed);
            key.SetValue("Publisher", "Shimeji-ee");
            key.SetValue("UninstallString", "\"" + Installed + "\" remover");
            key.SetValue("NoModify", 1);
            key.SetValue("NoRepair", 1);
        }
        // Right after the copy the antivirus may still be looking at the new file, and Windows is refused
        for (int i = 0; ; i++)
        {
            int code = Sc("start " + Service);
            if (code == 0 || code == 1056) break; // started, or already running
            Log.Write("instalar: o Windows recusou iniciar (" + code + "), tentando de novo");
            if (i == 5) Must(code);
            Thread.Sleep(3000);
        }
        using (ServiceController service = new ServiceController(Service))
            service.WaitForStatus(ServiceControllerStatus.Running, TimeSpan.FromSeconds(15));
        Log.Write("instalado");
        return 0;
    }

    static int Remove()
    {
        RemoveOld();
        StopService(Service);
        if (Sc("query " + Service) == 0) Must(Sc("delete " + Service));
        Registry.LocalMachine.DeleteSubKeyTree(Uninstall, false);
        if (string.Equals(ExecutablePath, Installed, StringComparison.OrdinalIgnoreCase))
            // Started from Windows' list of programs: a program cannot delete itself while it runs
            Process.Start(new ProcessStartInfo(Path.Combine(Environment.SystemDirectory, "cmd.exe"),
                "/c ping -n 3 127.0.0.1 >nul & rmdir /s /q \"" + Folder + "\"") { CreateNoWindow = true, UseShellExecute = false, WorkingDirectory = Environment.SystemDirectory });
        else if (Directory.Exists(Folder)) Directory.Delete(Folder, true);
        return 0;
    }

    /** The old Aizen on the lock screen: its service, its entry in the list of programs, and the clock screen back. */
    static void RemoveOld()
    {
        StopService(OldService);
        if (Sc("query " + OldService) == 0) Must(Sc("delete " + OldService));
        using (RegistryKey key = Registry.LocalMachine.OpenSubKey(OldUninstall))
            if (key != null && key.GetValue(NoClock) != null)
                using (RegistryKey policy = Registry.LocalMachine.OpenSubKey(Policy, true))
                    if (policy != null) policy.DeleteValue(NoClock, false);
        Registry.LocalMachine.DeleteSubKeyTree(OldUninstall, false);
        foreach (string old in new[] { "AizenBloqueio.exe", "bloqueio.log" })
        {
            string file = Path.Combine(Folder, old);
            for (int i = 0; File.Exists(file); i++)
            {
                try { File.Delete(file); }
                catch (Exception) { if (i == 20) break; Thread.Sleep(250); }
            }
        }
    }

    static void StopService(string name)
    {
        if (Sc("query " + name) != 0) return;
        using (ServiceController service = new ServiceController(name))
        {
            if (service.Status == ServiceControllerStatus.Stopped) return;
            service.Stop();
            service.WaitForStatus(ServiceControllerStatus.Stopped, TimeSpan.FromSeconds(20));
        }
        Thread.Sleep(500);
    }

    static int Sc(string arguments)
    {
        using (Process p = Process.Start(new ProcessStartInfo(Path.Combine(Environment.SystemDirectory, "sc.exe"), arguments) { CreateNoWindow = true, UseShellExecute = false }))
        {
            p.WaitForExit();
            return p.ExitCode;
        }
    }

    static void Must(int code)
    {
        if (code != 0) throw new Win32Exception(code);
    }
}

/** A short log next to the installed program, that everybody can read and only the system can write. */
static class Log
{
    static readonly string File_ = Path.Combine(Path.GetDirectoryName(Program.ExecutablePath), "telatravada.log");

    public static void Write(string text)
    {
        try
        {
            FileInfo info = new FileInfo(File_);
            if (info.Exists && info.Length > 200000) info.Delete();
            File.AppendAllText(File_, DateTime.Now.ToString("yyyy-MM-dd HH:mm:ss ") + text + Environment.NewLine);
        }
        catch (Exception) { }
    }
}

// -------------------------------------------------------------------- the service

/** Opens the helper while the screen is locked and closes it after. */
class LockedService : ServiceBase
{
    readonly object gate = new object();
    Timer timer;
    IntPtr child = IntPtr.Zero;
    uint childSession;
    int failures;
    int quick; // checks left at a short interval, after something changed

    public LockedService()
    {
        ServiceName = Program.Service;
        CanHandleSessionChangeEvent = true;
        CanShutdown = true;
    }

    protected override void OnStart(string[] args)
    {
        Log.Write("servico iniciado");
        timer = new Timer(delegate { Check(); }, null, 0, Timeout.Infinite);
    }

    protected override void OnStop()
    {
        lock (gate)
        {
            timer.Dispose();
            timer = null;
            Close();
        }
    }

    protected override void OnShutdown() { OnStop(); }

    protected override void OnSessionChange(SessionChangeDescription change)
    {
        lock (gate)
        {
            failures = 0;
            quick = 12; // Windows may say it before the state really changes
            if (timer != null) timer.Change(0, Timeout.Infinite);
        }
    }

    void Check()
    {
        lock (gate)
        {
            if (timer == null) return;
            bool wanted = false;
            try
            {
                uint session = Native.WTSGetActiveConsoleSessionId();
                // Somebody signed in and the computer locked: at the sign-in screen after starting there is no Aizen
                wanted = session != 0xFFFFFFFF && session != 0 && Session.User(session) != null && Session.IsLocked(session);
                if (child != IntPtr.Zero && Native.WaitForSingleObject(child, 0) == 0)
                {
                    uint code;
                    Native.GetExitCodeProcess(child, out code);
                    if (code != 0) failures++;
                    Forget();
                }
                if (child != IntPtr.Zero && (!wanted || childSession != session)) Close();
                if (wanted && child == IntPtr.Zero && failures < 5) Open(session);
            }
            catch (Exception e)
            {
                failures++;
                Log.Write("servico: " + e.Message);
            }
            // Nothing to watch while the computer is in use: Windows calls when it is locked
            if (quick > 0) quick--;
            timer.Change(quick > 0 ? 400 : wanted ? 2000 : Timeout.Infinite, Timeout.Infinite);
        }
    }

    void Open(uint session)
    {
        IntPtr own = IntPtr.Zero, weak = IntPtr.Zero, token = IntPtr.Zero;
        try
        {
            Native.Check(Native.OpenProcessToken(Process.GetCurrentProcess().Handle, Native.MAXIMUM_ALLOWED, out own));
            Native.Check(Native.CreateRestrictedToken(own, Native.DISABLE_MAX_PRIVILEGE, 0, IntPtr.Zero, 0, IntPtr.Zero, 0, IntPtr.Zero, out weak));
            Native.Check(Native.DuplicateTokenEx(weak, Native.MAXIMUM_ALLOWED, IntPtr.Zero, 2, 1, out token));
            Native.Check(Native.SetTokenInformation(token, Native.TokenSessionId, ref session, 4));

            Native.STARTUPINFO start = new Native.STARTUPINFO();
            start.cb = Marshal.SizeOf(start);
            start.lpDesktop = @"winsta0\Winlogon";
            Native.PROCESS_INFORMATION made;
            string program = Program.ExecutablePath;
            Native.Check(Native.CreateProcessAsUser(token, program, new StringBuilder("\"" + program + "\" ajudante"), IntPtr.Zero, IntPtr.Zero,
                false, Native.CREATE_NO_WINDOW, IntPtr.Zero, Path.GetDirectoryName(program), ref start, out made));
            Native.CloseHandle(made.hThread);
            child = made.hProcess;
            childSession = session;
            Log.Write("travado: ajudante aberto na sessao " + session);
        }
        finally
        {
            foreach (IntPtr h in new[] { own, weak, token }) if (h != IntPtr.Zero) Native.CloseHandle(h);
        }
    }

    void Close()
    {
        if (child == IntPtr.Zero) return;
        Native.TerminateProcess(child, 0);
        Native.WaitForSingleObject(child, 3000);
        Forget();
        Log.Write("destravado: ajudante fechado");
    }

    void Forget()
    {
        Native.CloseHandle(child);
        child = IntPtr.Zero;
    }
}

static class Session
{
    /** Locked (WTSINFOEXW says so). */
    public static bool IsLocked(uint session)
    {
        IntPtr buffer;
        int size;
        if (!Native.WTSQuerySessionInformation(IntPtr.Zero, session, 25, out buffer, out size)) return false;
        // WTSINFOEXW: the level, then (8 bytes on) the session's number, its state and its flags
        int flags = size >= 20 ? Marshal.ReadInt32(buffer, 16) : 1;
        Native.WTSFreeMemory(buffer);
        return flags == 0;
    }

    /** Who is signed in to the session, or null. */
    public static SecurityIdentifier User(uint session)
    {
        string name = Text(session, 5), domain = Text(session, 7);
        if (string.IsNullOrEmpty(name)) return null;
        try { return (SecurityIdentifier)new NTAccount(domain, name).Translate(typeof(SecurityIdentifier)); }
        catch (Exception) { return null; }
    }

    static string Text(uint session, int what)
    {
        IntPtr buffer;
        int size;
        if (!Native.WTSQuerySessionInformation(IntPtr.Zero, session, what, out buffer, out size)) return null;
        string text = Marshal.PtrToStringUni(buffer);
        Native.WTSFreeMemory(buffer);
        return text;
    }
}

// -------------------------------------------------------------------- the helper

/**
 * Runs on the lock screen's desktop while the computer is locked. Answers the Aizen of the person
 * signed in, through \\.\pipe\AizenTelaTravada-<session>:
 *   1 picture: left, top, width, height, wanted width, wanted height, fast -> 1 and the pixels (BGRA, top down), or 0
 *   2 input: kind (0 mouse, 1 keyboard), dx or key, dy or scan, wheel, flags -> 1 sent, 0 not
 * All numbers are 32 bits, little endian. Anything else, or the computer unlocked, ends the conversation.
 */
static class Helper
{
    const int Version = 1;
    static uint session;
    static IntPtr memory = IntPtr.Zero, bitmap = IntPtr.Zero, bits = IntPtr.Zero, previous = IntPtr.Zero;
    static int bitmapWidth, bitmapHeight;
    static byte[] buffer = new byte[0];
    static IntPtr desktop = IntPtr.Zero;

    public static int Run()
    {
        try { Native.SetProcessDpiAwarenessContext((IntPtr)(-4)); } catch (Exception) { } // real pixels, as the Aizen
        session = (uint)Process.GetCurrentProcess().SessionId;
        SecurityIdentifier user = Session.User(session);
        if (user == null) return 1;

        PipeSecurity rules = new PipeSecurity();
        rules.AddAccessRule(new PipeAccessRule(user, PipeAccessRights.ReadWrite, AccessControlType.Allow));
        rules.AddAccessRule(new PipeAccessRule(new SecurityIdentifier(WellKnownSidType.LocalSystemSid, null), PipeAccessRights.FullControl, AccessControlType.Allow));
        rules.AddAccessRule(new PipeAccessRule(new SecurityIdentifier(WellKnownSidType.NetworkSid, null), PipeAccessRights.FullControl, AccessControlType.Deny));
        string name = Program.Service + "-" + session;

        while (Session.IsLocked(session))
        {
            using (NamedPipeServerStream pipe = new NamedPipeServerStream(name, PipeDirection.InOut, 1, PipeTransmissionMode.Byte,
                       PipeOptions.Asynchronous, 1 << 16, 1 << 16, rules))
            {
                IAsyncResult waiting = pipe.BeginWaitForConnection(null, null);
                while (!waiting.AsyncWaitHandle.WaitOne(1000))
                    if (!Session.IsLocked(session)) return 0;
                pipe.EndWaitForConnection(waiting);
                uint pid, other;
                if (!Native.GetNamedPipeClientProcessId(pipe.SafePipeHandle.DangerousGetHandle(), out pid)
                    || !Native.ProcessIdToSessionId(pid, out other) || other != session)
                {
                    Log.Write("ajudante: recusado um programa de fora desta sessao");
                    continue;
                }
                try { Serve(pipe); }
                catch (IOException) { } // the Aizen closed it
                catch (Exception e) { Log.Write("ajudante: " + e.Message); }
            }
        }
        return 0;
    }

    static void Serve(Stream pipe)
    {
        BinaryReader read = new BinaryReader(pipe);
        BinaryWriter write = new BinaryWriter(pipe);
        write.Write(Version);
        write.Flush();
        while (true)
        {
            int what = read.ReadInt32();
            if (!Session.IsLocked(session)) return;
            OnTheScreenDesktop();
            if (what == 1)
            {
                int left = read.ReadInt32(), top = read.ReadInt32(), width = read.ReadInt32(), height = read.ReadInt32();
                int wantedWidth = read.ReadInt32(), wantedHeight = read.ReadInt32(), fast = read.ReadInt32();
                if (width <= 0 || height <= 0 || width > 16384 || height > 16384 || wantedWidth <= 0 || wantedHeight <= 0
                    || wantedWidth > width || wantedHeight > height) return;
                int size = wantedWidth * wantedHeight * 4;
                if (!Grab(left, top, width, height, wantedWidth, wantedHeight, fast != 0))
                {
                    write.Write(0);
                }
                else
                {
                    if (buffer.Length != size) buffer = new byte[size];
                    Marshal.Copy(bits, buffer, 0, size);
                    write.Write(1);
                    write.Write(buffer, 0, size);
                }
            }
            else if (what == 2)
            {
                int kind = read.ReadInt32(), a = read.ReadInt32(), b = read.ReadInt32(), data = read.ReadInt32(), flags = read.ReadInt32();
                write.Write(Send(kind, a, b, data, flags) ? 1 : 0);
            }
            else return;
            write.Flush();
        }
    }

    /** The desktop on the screen now (the password one; it may change while locked). */
    static void OnTheScreenDesktop()
    {
        IntPtr input = Native.OpenInputDesktop(0, false, Native.GENERIC_ALL);
        if (input == IntPtr.Zero) return;
        if (Native.SetThreadDesktop(input))
        {
            if (desktop != IntPtr.Zero) Native.CloseDesktop(desktop);
            desktop = input;
        }
        else Native.CloseDesktop(input);
    }

    static bool Grab(int left, int top, int width, int height, int wantedWidth, int wantedHeight, bool fast)
    {
        IntPtr screen = Native.GetDC(IntPtr.Zero);
        if (screen == IntPtr.Zero) return false;
        try
        {
            if (bitmap == IntPtr.Zero || bitmapWidth != wantedWidth || bitmapHeight != wantedHeight)
            {
                Free();
                memory = Native.CreateCompatibleDC(screen);
                Native.BITMAPINFOHEADER info = new Native.BITMAPINFOHEADER();
                info.biSize = Marshal.SizeOf(info);
                info.biWidth = wantedWidth;
                info.biHeight = -wantedHeight; // top down
                info.biPlanes = 1;
                info.biBitCount = 32;
                bitmap = Native.CreateDIBSection(memory, ref info, 0, out bits, IntPtr.Zero, 0);
                if (bitmap == IntPtr.Zero) { Free(); return false; }
                previous = Native.SelectObject(memory, bitmap);
                bitmapWidth = wantedWidth;
                bitmapHeight = wantedHeight;
            }
            Native.SetStretchBltMode(memory, fast ? 3 : 4);
            bool copied = wantedWidth == width && wantedHeight == height
                ? Native.BitBlt(memory, 0, 0, width, height, screen, left, top, 0x00CC0020)
                : Native.StretchBlt(memory, 0, 0, wantedWidth, wantedHeight, screen, left, top, width, height, 0x00CC0020);
            Native.GdiFlush();
            return copied;
        }
        finally
        {
            Native.ReleaseDC(IntPtr.Zero, screen);
        }
    }

    static void Free()
    {
        if (memory != IntPtr.Zero && previous != IntPtr.Zero) Native.SelectObject(memory, previous);
        if (bitmap != IntPtr.Zero) Native.DeleteObject(bitmap);
        if (memory != IntPtr.Zero) Native.DeleteDC(memory);
        memory = bitmap = bits = previous = IntPtr.Zero;
        bitmapWidth = bitmapHeight = 0;
    }

    /** Only what the Aizen's remote screen sends: moving, buttons and wheel; keys by scan code or by letter. */
    static bool Send(int kind, int a, int b, int data, int flags)
    {
        Native.INPUT input = new Native.INPUT();
        if (kind == 0)
        {
            const int mouse = 0x1 | 0x2 | 0x4 | 0x8 | 0x10 | 0x20 | 0x40 | 0x800 | 0x1000 | 0x4000 | 0x8000;
            if ((flags & ~mouse) != 0) return false;
            input.type = 0;
            input.dx = a;
            input.dy = b;
            input.mouseData = data;
            input.mouseFlags = flags;
        }
        else if (kind == 1)
        {
            if ((flags & ~(0x1 | 0x2 | 0x4 | 0x8)) != 0 || a < 0 || a > 0xFF || b < 0 || b > 0xFFFF) return false;
            input.type = 1;
            input.vk = (ushort)a;
            input.scan = (ushort)b;
            input.keyFlags = flags;
        }
        else return false;
        return Native.SendInput(1, new[] { input }, Marshal.SizeOf(typeof(Native.INPUT))) == 1;
    }
}

// -------------------------------------------------------------------- Windows

static class Native
{
    public const uint MAXIMUM_ALLOWED = 0x2000000, DISABLE_MAX_PRIVILEGE = 1, CREATE_NO_WINDOW = 0x8000000, GENERIC_ALL = 0x10000000;
    public const int TokenSessionId = 12;

    public static void Check(bool ok)
    {
        if (!ok) throw new Win32Exception(Marshal.GetLastWin32Error());
    }

    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
    public struct STARTUPINFO
    {
        public int cb;
        public string lpReserved, lpDesktop, lpTitle;
        public int dwX, dwY, dwXSize, dwYSize, dwXCountChars, dwYCountChars, dwFillAttribute, dwFlags;
        public short wShowWindow, cbReserved2;
        public IntPtr lpReserved2, hStdInput, hStdOutput, hStdError;
    }
    [StructLayout(LayoutKind.Sequential)] public struct PROCESS_INFORMATION { public IntPtr hProcess, hThread; public int pid, tid; }
    [StructLayout(LayoutKind.Sequential)]
    public struct BITMAPINFOHEADER
    {
        public int biSize, biWidth, biHeight;
        public short biPlanes, biBitCount;
        public int biCompression, biSizeImage, biXPelsPerMeter, biYPelsPerMeter, biClrUsed, biClrImportant;
    }
    /** INPUT of 64-bit Windows: the mouse and keyboard parts share the place after the type. */
    [StructLayout(LayoutKind.Explicit, Size = 40)]
    public struct INPUT
    {
        [FieldOffset(0)] public int type;
        [FieldOffset(8)] public int dx;
        [FieldOffset(12)] public int dy;
        [FieldOffset(16)] public int mouseData;
        [FieldOffset(20)] public int mouseFlags;
        [FieldOffset(8)] public ushort vk;
        [FieldOffset(10)] public ushort scan;
        [FieldOffset(12)] public int keyFlags;
    }

    [DllImport("kernel32")] public static extern uint WTSGetActiveConsoleSessionId();
    [DllImport("kernel32", SetLastError = true)] public static extern bool CloseHandle(IntPtr h);
    [DllImport("kernel32")] public static extern uint WaitForSingleObject(IntPtr h, uint ms);
    [DllImport("kernel32")] public static extern bool TerminateProcess(IntPtr h, uint code);
    [DllImport("kernel32")] public static extern bool GetExitCodeProcess(IntPtr h, out uint code);
    [DllImport("kernel32")] public static extern bool ProcessIdToSessionId(uint pid, out uint session);
    [DllImport("kernel32")] public static extern bool GetNamedPipeClientProcessId(IntPtr pipe, out uint pid);
    [DllImport("wtsapi32", CharSet = CharSet.Unicode, SetLastError = true)] public static extern bool WTSQuerySessionInformation(IntPtr server, uint session, int what, out IntPtr buffer, out int size);
    [DllImport("wtsapi32")] public static extern void WTSFreeMemory(IntPtr memory);
    [DllImport("advapi32", SetLastError = true)] public static extern bool OpenProcessToken(IntPtr process, uint access, out IntPtr token);
    [DllImport("advapi32", SetLastError = true)] public static extern bool CreateRestrictedToken(IntPtr token, uint flags, uint n1, IntPtr p1, uint n2, IntPtr p2, uint n3, IntPtr p3, out IntPtr made);
    [DllImport("advapi32", SetLastError = true)] public static extern bool DuplicateTokenEx(IntPtr token, uint access, IntPtr attributes, int level, int type, out IntPtr made);
    [DllImport("advapi32", SetLastError = true)] public static extern bool SetTokenInformation(IntPtr token, int what, ref uint value, int size);
    [DllImport("advapi32", CharSet = CharSet.Unicode, SetLastError = true)] public static extern bool CreateProcessAsUser(IntPtr token, string program, StringBuilder command, IntPtr a, IntPtr b, bool inherit, uint flags, IntPtr environment, string folder, ref STARTUPINFO start, out PROCESS_INFORMATION made);
    [DllImport("user32")] public static extern bool SetProcessDpiAwarenessContext(IntPtr context);
    [DllImport("user32", SetLastError = true)] public static extern IntPtr OpenInputDesktop(uint flags, bool inherit, uint access);
    [DllImport("user32")] public static extern bool SetThreadDesktop(IntPtr desktop);
    [DllImport("user32")] public static extern bool CloseDesktop(IntPtr desktop);
    [DllImport("user32")] public static extern IntPtr GetDC(IntPtr w);
    [DllImport("user32")] public static extern int ReleaseDC(IntPtr w, IntPtr dc);
    [DllImport("user32", SetLastError = true)] public static extern uint SendInput(uint count, INPUT[] inputs, int size);
    [DllImport("gdi32")] public static extern IntPtr CreateCompatibleDC(IntPtr dc);
    [DllImport("gdi32")] public static extern IntPtr CreateDIBSection(IntPtr dc, ref BITMAPINFOHEADER info, uint usage, out IntPtr bits, IntPtr section, uint offset);
    [DllImport("gdi32")] public static extern IntPtr SelectObject(IntPtr dc, IntPtr o);
    [DllImport("gdi32")] public static extern bool DeleteObject(IntPtr o);
    [DllImport("gdi32")] public static extern bool DeleteDC(IntPtr dc);
    [DllImport("gdi32")] public static extern int SetStretchBltMode(IntPtr dc, int mode);
    [DllImport("gdi32")] public static extern bool BitBlt(IntPtr to, int x, int y, int w, int h, IntPtr from, int fx, int fy, int op);
    [DllImport("gdi32")] public static extern bool StretchBlt(IntPtr to, int x, int y, int w, int h, IntPtr from, int fx, int fy, int fw, int fh, int op);
    [DllImport("gdi32")] public static extern bool GdiFlush();
}
