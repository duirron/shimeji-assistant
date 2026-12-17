// The Aizen on the Windows lock screen.
//
// Windows draws the password screen on a desktop of its own ("Winlogon"), where only the system can
// put windows. So this is a service, kept apart from the Aizen and as small as possible, because it
// runs with the powers of the system:
//   - it only draws and can be picked up with the mouse. No network and no keyboard (it never takes
//     the focus from the password field), and the only clicks it gets are the ones on himself. No file
//     of the user is read: the pictures are inside this program;
//   - it lives in Program Files, where only an administrator can write. The Aizen's own updates do
//     not touch it: a new version of this is only installed when the person allows it again;
//   - the process that draws has its privileges taken away.
//
// Modes: servico (started by Windows), desenhar (started by the service), instalar / remover (ask
// for the administrator), teste (draws on the normal desktop for some seconds).
using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.IO;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Security.Principal;
using System.ServiceProcess;
using System.Text;
using System.Threading;
using System.Windows.Forms;
using Microsoft.Win32;

[assembly: AssemblyTitle("Aizen na tela de bloqueio")]
[assembly: AssemblyProduct("Aizen")]
[assembly: AssemblyVersion("1.0.0.0")]

static class Program
{
    public const string Service = "AizenBloqueio";
    const int Cancelled = 3;

    static readonly string Folder = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles), "Aizen");
    static readonly string Installed = Path.Combine(Folder, "AizenBloqueio.exe");
    /** Windows' own setting to go straight to the password: no window can be put over the clock that comes before. */
    const string Policy = @"SOFTWARE\Policies\Microsoft\Windows\Personalization";
    const string NoClock = "NoLockScreen";
    const string Uninstall = @"SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\AizenBloqueio";

    [STAThread]
    static int Main(string[] args)
    {
        string mode = args.Length > 0 ? args[0] : "";
        try
        {
            switch (mode)
            {
                case "servico": ServiceBase.Run(new LockService()); return 0;
                case "desenhar": return Drawing.Run(0);
                case "teste": return Drawing.Run(args.Length > 1 ? int.Parse(args[1]) : 15);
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
            using (Process p = Process.Start(new ProcessStartInfo(Application.ExecutablePath, mode) { Verb = "runas", UseShellExecute = true }))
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
        StopService();
        Directory.CreateDirectory(Folder);
        for (int i = 0; ; i++)
        {
            try { File.Copy(Application.ExecutablePath, Installed, true); break; }
            catch (IOException) { if (i == 20) throw; Thread.Sleep(250); } // the old one is still closing
        }
        string command = "\\\"" + Installed + "\\\" servico";
        if (Sc("query " + Service) != 0)
            Must(Sc("create " + Service + " binPath= \"" + command + "\" start= auto DisplayName= \"Aizen na tela de bloqueio\""));
        else Must(Sc("config " + Service + " binPath= \"" + command + "\" start= auto"));
        Sc("description " + Service + " \"Mostra o Aizen na tela de bloqueio. So desenha: nao usa internet nem teclado.\"");
        // Only what is needed to open the drawing process on the lock screen; the rest is dropped
        Must(Sc("privs " + Service + " SeTcbPrivilege/SeAssignPrimaryTokenPrivilege/SeIncreaseQuotaPrivilege/SeChangeNotifyPrivilege"));
        Sc("failure " + Service + " reset= 3600 actions= restart/5000/restart/30000//");
        using (RegistryKey key = Registry.LocalMachine.CreateSubKey(Uninstall))
        {
            key.SetValue("DisplayName", "Aizen na tela de bloqueio");
            key.SetValue("DisplayIcon", Installed);
            key.SetValue("Publisher", "Shimeji-ee");
            key.SetValue("UninstallString", "\"" + Installed + "\" remover");
            key.SetValue("NoModify", 1);
            key.SetValue("NoRepair", 1);
            using (RegistryKey policy = Registry.LocalMachine.CreateSubKey(Policy))
                if (policy.GetValue(NoClock) == null)
                {
                    policy.SetValue(NoClock, 1);
                    key.SetValue(NoClock, 1); // it was set here, so it is taken away when this is removed
                }
        }
        Must(Sc("start " + Service));
        using (ServiceController service = new ServiceController(Service))
            service.WaitForStatus(ServiceControllerStatus.Running, TimeSpan.FromSeconds(15));
        return 0;
    }

    static int Remove()
    {
        StopService();
        if (Sc("query " + Service) == 0) Must(Sc("delete " + Service));
        using (RegistryKey key = Registry.LocalMachine.OpenSubKey(Uninstall))
            if (key != null && key.GetValue(NoClock) != null)
                using (RegistryKey policy = Registry.LocalMachine.OpenSubKey(Policy, true))
                    if (policy != null) policy.DeleteValue(NoClock, false);
        Registry.LocalMachine.DeleteSubKeyTree(Uninstall, false);
        if (string.Equals(Application.ExecutablePath, Installed, StringComparison.OrdinalIgnoreCase))
            // Started from Windows' list of programs: a program cannot delete itself while it runs
            Process.Start(new ProcessStartInfo(Path.Combine(Environment.SystemDirectory, "cmd.exe"),
                "/c ping -n 3 127.0.0.1 >nul & rmdir /s /q \"" + Folder + "\"") { CreateNoWindow = true, UseShellExecute = false, WorkingDirectory = Environment.SystemDirectory });
        else if (Directory.Exists(Folder)) Directory.Delete(Folder, true);
        return 0;
    }

    static void StopService()
    {
        if (Sc("query " + Service) != 0) return;
        using (ServiceController service = new ServiceController(Service))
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
    static readonly string File_ = Path.Combine(Path.GetDirectoryName(Application.ExecutablePath), "bloqueio.log");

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

/** Opens the drawing process while the screen is locked (or nobody has signed in) and closes it after. */
class LockService : ServiceBase
{
    readonly object gate = new object();
    System.Threading.Timer timer;
    IntPtr child = IntPtr.Zero;
    uint childSession;
    int failures;
    int quick; // checks left at a short interval, after something changed

    public LockService()
    {
        ServiceName = Program.Service;
        CanHandleSessionChangeEvent = true;
        CanShutdown = true;
    }

    protected override void OnStart(string[] args)
    {
        Log.Write("servico iniciado");
        timer = new System.Threading.Timer(delegate { Check(); }, null, 0, Timeout.Infinite);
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
                wanted = session != 0xFFFFFFFF && session != 0 && Session.IsLocked(session);
                if (child != IntPtr.Zero && Native.WaitForSingleObject(child, 0) == 0)
                {
                    failures++;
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
            uint yes = 1; // above the normal windows, as the on-screen keyboard
            if (!Native.SetTokenInformation(token, Native.TokenUIAccess, ref yes, 4)) Log.Write("uiaccess: " + Marshal.GetLastWin32Error());

            Native.STARTUPINFO start = new Native.STARTUPINFO();
            start.cb = Marshal.SizeOf(start);
            start.lpDesktop = @"winsta0\Winlogon";
            Native.PROCESS_INFORMATION made;
            string program = Application.ExecutablePath;
            Native.Check(Native.CreateProcessAsUser(token, program, new StringBuilder("\"" + program + "\" desenhar"), IntPtr.Zero, IntPtr.Zero,
                false, Native.CREATE_NO_WINDOW, IntPtr.Zero, Path.GetDirectoryName(program), ref start, out made));
            Native.CloseHandle(made.hThread);
            child = made.hProcess;
            childSession = session;
            Log.Write("bloqueado: abri o desenho na sessao " + session);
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
        Log.Write("desbloqueado");
    }

    void Forget()
    {
        Native.CloseHandle(child);
        child = IntPtr.Zero;
    }
}

static class Session
{
    /** Locked, or at the sign-in screen with nobody in. */
    public static bool IsLocked(uint session)
    {
        IntPtr buffer;
        int size;
        if (!Native.WTSQuerySessionInformation(IntPtr.Zero, session, 5, out buffer, out size)) return false;
        string user = Marshal.PtrToStringUni(buffer);
        Native.WTSFreeMemory(buffer);
        if (string.IsNullOrEmpty(user)) return true;
        if (!Native.WTSQuerySessionInformation(IntPtr.Zero, session, 25, out buffer, out size)) return false;
        // WTSINFOEXW: the level, then (8 bytes on) the session's number, its state and its flags
        int flags = size >= 20 ? Marshal.ReadInt32(buffer, 16) : 1;
        Native.WTSFreeMemory(buffer);
        return flags == 0;
    }
}

// -------------------------------------------------------------------- the drawing

/** One picture at a time, at the bottom of the main screen: he falls in, walks, sits, has coffee, sleeps, can be thrown. */
class Drawing : Form
{
    const int Step = 40;
    const int Size_ = 128;

    readonly Dictionary<string, Bitmap> pictures = new Dictionary<string, Bitmap>();
    readonly Random random = new Random();
    readonly System.Windows.Forms.Timer clock = new System.Windows.Forms.Timer();
    readonly int seconds; // 0: until Windows is unlocked
    readonly float scale;
    readonly int side;

    double x, y, speed, push; // push: sideways, when thrown
    Point grabbed; // where on the picture the mouse holds him
    Point hand; // where the mouse is
    Point handBefore;
    double feet; // they come a little after the hand
    bool moved;
    bool right;
    string doing = "cair";
    int left; // steps until he does something else
    int step;
    int target;
    string shown = "";
    string lastReport = "";

    public static int Run(int seconds)
    {
        Application.Run(new Drawing(seconds));
        return 0;
    }

    Drawing(int seconds)
    {
        this.seconds = seconds;
        using (Graphics g = Graphics.FromHwnd(IntPtr.Zero)) scale = Math.Max(1f, g.DpiX / 96f);
        side = (int)Math.Round(Size_ * scale);
        FormBorderStyle = FormBorderStyle.None;
        ShowInTaskbar = false;
        StartPosition = FormStartPosition.Manual;
        Text = "Aizen";
        Rectangle floor = Screen.PrimaryScreen.Bounds;
        x = floor.Left + floor.Width * (0.15 + random.NextDouble() * 0.7) - side / 2;
        y = floor.Top - side;
        Bounds = new Rectangle((int)x, (int)y, side, side);
        clock.Interval = Step;
        clock.Tick += delegate { Tick(); };
    }

    protected override bool ShowWithoutActivation { get { return true; } }

    protected override CreateParams CreateParams
    {
        get
        {
            CreateParams p = base.CreateParams;
            // layered (the clear part lets clicks through), topmost, never active, not in Alt+Tab:
            // the password field is never disturbed
            p.ExStyle |= 0x80000 | 0x8 | 0x8000000 | 0x80;
            return p;
        }
    }

    protected override void OnShown(EventArgs e)
    {
        base.OnShown(e);
        clock.Start();
    }

    protected override void WndProc(ref Message m)
    {
        if (m.Msg == 0x21) { m.Result = (IntPtr)3; return; } // a click does not make this window active
        base.WndProc(ref m);
    }

    protected override void OnMouseDown(MouseEventArgs e)
    {
        if (e.Button != MouseButtons.Left) return;
        grabbed = e.Location;
        hand = handBefore = new Point((int)x + e.X, (int)y + e.Y);
        feet = hand.X;
        push = speed = 0;
        moved = false;
        Begin("preso", int.MaxValue);
    }

    protected override void OnMouseMove(MouseEventArgs e)
    {
        if (doing != "preso") return;
        hand = new Point((int)x + e.X, (int)y + e.Y);
        if (Math.Abs(e.X - grabbed.X) + Math.Abs(e.Y - grabbed.Y) > 4) moved = true;
    }

    protected override void OnMouseUp(MouseEventArgs e)
    {
        if (doing == "preso" && e.Button == MouseButtons.Left) Drop();
    }

    protected override void OnMouseCaptureChanged(EventArgs e)
    {
        base.OnMouseCaptureChanged(e);
        if (doing == "preso" && !Capture) Drop(); // Windows took the mouse away
    }

    /** Thrown with the speed of the hand; a click without moving makes him jump. */
    void Drop()
    {
        double most = 60 * scale;
        if (!moved) speed = -13 * scale;
        else
        {
            push = Math.Max(-most, Math.Min(most, push));
            speed = Math.Max(-most, Math.Min(most, speed));
        }
        Begin(moved ? "cair" : "pular", 1);
    }

    void Tick()
    {
        step++;
        if (seconds > 0 && step * Step > seconds * 1000) { Application.Exit(); return; }
        if (step % 25 == 0)
        {
            // The service closes this; but if it is gone, he must not stay there
            if (seconds == 0 && step > 125 && !Session.IsLocked((uint)Process.GetCurrentProcess().SessionId)) { Application.Exit(); return; }
            Native.SetWindowPos(Handle, (IntPtr)(-1), 0, 0, 0, 0, 0x1 | 0x2 | 0x10);
            Report();
        }

        Rectangle floor = Screen.PrimaryScreen.Bounds;
        int ground = floor.Bottom - side;
        string picture = "shime1";
        switch (doing)
        {
            case "preso":
                // half of the old speed, so that the last still moment before letting go does not stop him
                push = (push + hand.X - handBefore.X) / 2;
                speed = (speed + hand.Y - handBefore.Y) / 2;
                handBefore = hand;
                feet += (hand.X - feet) * 0.25;
                x = hand.X - grabbed.X;
                y = hand.Y - grabbed.Y;
                double late = (hand.X - feet) / scale;
                picture = late > 50 ? "shime9" : late > 20 ? "shime7" : late < -50 ? "shime10" : late < -20 ? "shime8" : "shime5a";
                right = false;
                break;
            case "cair":
            case "pular":
                speed = Math.Min(speed + (doing == "pular" ? 1.6 : 1.2) * scale, 22 * scale);
                y += speed;
                x += push;
                push *= 0.97;
                if (x < floor.Left || x > floor.Right - side) push = -push * 0.4;
                picture = doing == "pular" ? "shime22" : "shime4";
                if (y >= ground) { y = ground; push = 0; Begin(doing == "pular" ? "parado" : "cansado", 25); }
                break;
            case "cansado": picture = step % 50 < 40 ? "shime18" : "shime19"; break;
            case "andar":
                y = ground;
                x += (right ? 2 : -2) * scale;
                picture = new[] { "shime1", "shime2", "shime1", "shime3" }[step / 6 % 4];
                if (right ? x >= target : x <= target) left = 0;
                break;
            case "sentar": picture = "shime11"; break;
            case "cafe": picture = left > 60 ? "shime11b" : "shime11c"; break;
            case "dormir": picture = step / 40 % 2 == 0 ? "shime20" : "shime21"; break;
        }
        if (doing != "preso") x = Math.Max(floor.Left, Math.Min(floor.Right - side, x));
        if (doing != "preso" && doing != "cair" && doing != "pular")
        {
            y = ground; // the resolution may change while it is locked
            if (--left <= 0) Next(floor);
        }
        Show(picture);
    }

    void Begin(string what, int steps)
    {
        doing = what;
        left = steps;
    }

    void Next(Rectangle floor)
    {
        bool late = step > 3 * 60 * 25; // after some minutes he mostly sleeps, and spends nothing
        double luck = random.NextDouble();
        if (doing != "andar" && (doing == "cansado" || luck < (late ? 0.25 : 0.6)))
        {
            target = floor.Left + random.Next(Math.Max(1, floor.Width - side));
            right = target > x;
            Begin("andar", 5000);
        }
        else if (late && luck < 0.8) Begin("dormir", 1500 + random.Next(3000));
        else if (luck < 0.35) Begin("cafe", 200);
        else if (luck < 0.75) Begin("sentar", 150 + random.Next(250));
        else Begin("parado", 60 + random.Next(120));
    }

    void Show(string name)
    {
        string now = name + right + (int)x + "," + (int)y;
        if (now == shown) return;
        shown = now;
        Bitmap picture = Picture(name + (right ? ">" : ""));
        IntPtr screen = Native.GetDC(IntPtr.Zero);
        IntPtr memory = Native.CreateCompatibleDC(screen);
        IntPtr bitmap = picture.GetHbitmap(Color.FromArgb(0));
        IntPtr old = Native.SelectObject(memory, bitmap);
        try
        {
            Native.POINT at = new Native.POINT { x = (int)x, y = (int)y };
            Native.POINT zero = new Native.POINT();
            Native.SIZE size = new Native.SIZE { cx = side, cy = side };
            Native.BLENDFUNCTION blend = new Native.BLENDFUNCTION { SourceConstantAlpha = 255, AlphaFormat = 1 };
            Native.UpdateLayeredWindow(Handle, screen, ref at, ref size, memory, ref zero, 0, ref blend, 2);
        }
        finally
        {
            Native.SelectObject(memory, old);
            Native.DeleteObject(bitmap);
            Native.DeleteDC(memory);
            Native.ReleaseDC(IntPtr.Zero, screen);
        }
    }

    Bitmap Picture(string key)
    {
        Bitmap made;
        if (pictures.TryGetValue(key, out made)) return made;
        made = new Bitmap(side, side, PixelFormat.Format32bppPArgb);
        using (Stream data = Assembly.GetExecutingAssembly().GetManifestResourceStream(key.TrimEnd('>') + ".png"))
        using (Bitmap file = new Bitmap(data))
        using (Graphics g = Graphics.FromImage(made))
        {
            if (key.EndsWith(">")) file.RotateFlip(RotateFlipType.RotateNoneFlipX);
            g.InterpolationMode = scale == 1f ? InterpolationMode.NearestNeighbor : InterpolationMode.HighQualityBicubic;
            g.PixelOffsetMode = PixelOffsetMode.Half;
            g.DrawImage(file, new Rectangle(0, 0, side, side));
        }
        return pictures[key] = made;
    }

    /** Which desktop is on the screen and whether some window covers him, when that changes. */
    void Report()
    {
        if (seconds > 0) return;
        StringBuilder text = new StringBuilder("na tela: ");
        IntPtr input = Native.OpenInputDesktop(0, false, 1);
        text.Append(input == IntPtr.Zero ? "?" : Native.DesktopName(input));
        if (input != IntPtr.Zero) Native.CloseDesktop(input);
        text.Append(", visivel: ").Append(Native.IsWindowVisible(Handle));
        uint band;
        if (Native.GetWindowBand(Handle, out band)) text.Append(", faixa ").Append(band);
        Rectangle screen = Screen.PrimaryScreen.Bounds;
        text.Append(", por cima:");
        for (IntPtr w = Native.GetWindow(Handle, 3); w != IntPtr.Zero; w = Native.GetWindow(w, 3))
        {
            Native.RECT r;
            int cloaked = 0;
            Native.DwmGetWindowAttribute(w, 14, out cloaked, 4);
            if (!Native.IsWindowVisible(w) || cloaked != 0 || !Native.GetWindowRect(w, out r) || r.right - r.left < screen.Width / 2) continue;
            StringBuilder name = new StringBuilder(80);
            Native.GetClassName(w, name, 80);
            Native.GetWindowBand(w, out band);
            text.Append(' ').Append(name).Append('(').Append(band).Append(')');
        }
        if (text.ToString() == lastReport) return;
        lastReport = text.ToString();
        Log.Write(lastReport);
    }
}

// -------------------------------------------------------------------- Windows

static class Native
{
    public const uint MAXIMUM_ALLOWED = 0x2000000, DISABLE_MAX_PRIVILEGE = 1, CREATE_NO_WINDOW = 0x8000000;
    public const int TokenSessionId = 12, TokenUIAccess = 26;

    public static void Check(bool ok)
    {
        if (!ok) throw new Win32Exception(Marshal.GetLastWin32Error());
    }

    public static string DesktopName(IntPtr desktop)
    {
        StringBuilder name = new StringBuilder(64);
        int needed;
        return GetUserObjectInformation(desktop, 2, name, 128, out needed) ? name.ToString() : "?";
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
    [StructLayout(LayoutKind.Sequential)] public struct POINT { public int x, y; }
    [StructLayout(LayoutKind.Sequential)] public struct SIZE { public int cx, cy; }
    [StructLayout(LayoutKind.Sequential)] public struct RECT { public int left, top, right, bottom; }
    [StructLayout(LayoutKind.Sequential)] public struct BLENDFUNCTION { public byte BlendOp, BlendFlags, SourceConstantAlpha, AlphaFormat; }

    [DllImport("kernel32")] public static extern uint WTSGetActiveConsoleSessionId();
    [DllImport("kernel32", SetLastError = true)] public static extern bool CloseHandle(IntPtr h);
    [DllImport("kernel32")] public static extern uint WaitForSingleObject(IntPtr h, uint ms);
    [DllImport("kernel32")] public static extern bool TerminateProcess(IntPtr h, uint code);
    [DllImport("wtsapi32", CharSet = CharSet.Unicode, SetLastError = true)] public static extern bool WTSQuerySessionInformation(IntPtr server, uint session, int what, out IntPtr buffer, out int size);
    [DllImport("wtsapi32")] public static extern void WTSFreeMemory(IntPtr memory);
    [DllImport("advapi32", SetLastError = true)] public static extern bool OpenProcessToken(IntPtr process, uint access, out IntPtr token);
    [DllImport("advapi32", SetLastError = true)] public static extern bool CreateRestrictedToken(IntPtr token, uint flags, uint n1, IntPtr p1, uint n2, IntPtr p2, uint n3, IntPtr p3, out IntPtr made);
    [DllImport("advapi32", SetLastError = true)] public static extern bool DuplicateTokenEx(IntPtr token, uint access, IntPtr attributes, int level, int type, out IntPtr made);
    [DllImport("advapi32", SetLastError = true)] public static extern bool SetTokenInformation(IntPtr token, int what, ref uint value, int size);
    [DllImport("advapi32", CharSet = CharSet.Unicode, SetLastError = true)] public static extern bool CreateProcessAsUser(IntPtr token, string program, StringBuilder command, IntPtr a, IntPtr b, bool inherit, uint flags, IntPtr environment, string folder, ref STARTUPINFO start, out PROCESS_INFORMATION made);
    [DllImport("user32")] public static extern bool SetWindowPos(IntPtr w, IntPtr after, int x, int y, int cx, int cy, uint flags);
    [DllImport("user32")] public static extern IntPtr GetDC(IntPtr w);
    [DllImport("user32")] public static extern int ReleaseDC(IntPtr w, IntPtr dc);
    [DllImport("user32")] public static extern bool UpdateLayeredWindow(IntPtr w, IntPtr screen, ref POINT at, ref SIZE size, IntPtr source, ref POINT from, int key, ref BLENDFUNCTION blend, int flags);
    [DllImport("user32", SetLastError = true)] public static extern IntPtr OpenInputDesktop(uint flags, bool inherit, uint access);
    [DllImport("user32")] public static extern bool CloseDesktop(IntPtr desktop);
    [DllImport("user32", CharSet = CharSet.Unicode)] public static extern bool GetUserObjectInformation(IntPtr h, int what, StringBuilder text, int size, out int needed);
    [DllImport("user32")] public static extern bool IsWindowVisible(IntPtr w);
    [DllImport("user32")] public static extern bool GetWindowBand(IntPtr w, out uint band);
    [DllImport("user32")] public static extern IntPtr GetWindow(IntPtr w, uint what);
    [DllImport("user32")] public static extern bool GetWindowRect(IntPtr w, out RECT r);
    [DllImport("user32", CharSet = CharSet.Unicode)] public static extern int GetClassName(IntPtr w, StringBuilder text, int size);
    [DllImport("dwmapi")] public static extern int DwmGetWindowAttribute(IntPtr w, int what, out int value, int size);
    [DllImport("gdi32")] public static extern IntPtr CreateCompatibleDC(IntPtr dc);
    [DllImport("gdi32")] public static extern IntPtr SelectObject(IntPtr dc, IntPtr o);
    [DllImport("gdi32")] public static extern bool DeleteObject(IntPtr o);
    [DllImport("gdi32")] public static extern bool DeleteDC(IntPtr dc);
}
