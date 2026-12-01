using System.Diagnostics;
using System.Runtime.InteropServices;

namespace PCMonitorAgent;

/// <summary>
/// Global low-level keyboard hook that blocks distracting keys (Win, Alt+Tab, Alt+F4, CapsLock, Shift+Tab)
/// either always or automatically when an allowed game is running.
/// Runs on its own lightweight Win32 message-pump thread.
/// </summary>
public sealed class KeyBlocker : IDisposable
{
    private const int WH_KEYBOARD_LL = 13;
    private const int WM_KEYDOWN = 0x0100;
    private const int WM_SYSKEYDOWN = 0x0104;
    private const uint WM_QUIT = 0x0012;

    private const int VK_LWIN = 0x5B;
    private const int VK_RWIN = 0x5C;
    private const int VK_TAB = 0x09;
    private const int VK_F4 = 0x73;
    private const int VK_CAPITAL = 0x14;
    private const int VK_SHIFT = 0x10;

    private delegate IntPtr LowLevelKeyboardProc(int nCode, IntPtr wParam, IntPtr lParam);
    private LowLevelKeyboardProc? _proc;
    private IntPtr _hookId = IntPtr.Zero;
    private Thread? _thread;
    private uint _threadId;
    private volatile bool _disposed;

    public volatile string Mode = "off"; // "off" | "auto_game" | "always"
    public volatile bool IsGameRunning = false;

    private readonly object _keysLock = new();
    private HashSet<string> _blockedKeys = new(StringComparer.OrdinalIgnoreCase) { "win", "alt_tab", "alt_f4" };

    public bool IsCurrentlyBlocking =>
        Mode == "always" || (Mode == "auto_game" && IsGameRunning);

    public List<string> GetBlockedKeys()
    {
        lock (_keysLock) return _blockedKeys.ToList();
    }

    public void SetConfig(string? mode, List<string>? keys)
    {
        if (mode is "off" or "auto_game" or "always")
            Mode = mode;
        if (keys is not null)
        {
            lock (_keysLock)
                _blockedKeys = new HashSet<string>(keys.Select(k => k.Trim().ToLowerInvariant()), StringComparer.OrdinalIgnoreCase);
        }
    }

    public string CycleMode()
    {
        Mode = Mode switch
        {
            "off" => "auto_game",
            "auto_game" => "always",
            _ => "off"
        };
        return Mode;
    }

    public void Start()
    {
        _thread = new Thread(() =>
        {
            _threadId = GetCurrentThreadId();
            _proc = HookCallback;
            using var curProcess = Process.GetCurrentProcess();
            using var curModule = curProcess.MainModule;
            var modHandle = curModule is not null ? GetModuleHandle(curModule.ModuleName) : IntPtr.Zero;
            _hookId = SetWindowsHookEx(WH_KEYBOARD_LL, _proc, modHandle, 0);

            while (!_disposed && GetMessage(out var msg, IntPtr.Zero, 0, 0) > 0)
            {
                TranslateMessage(ref msg);
                DispatchMessage(ref msg);
            }

            if (_hookId != IntPtr.Zero)
            {
                UnhookWindowsHookEx(_hookId);
                _hookId = IntPtr.Zero;
            }
        })
        { IsBackground = true, Name = "BentoRigKeyBlocker" };
        _thread.Start();
    }

    private IntPtr HookCallback(int nCode, IntPtr wParam, IntPtr lParam)
    {
        if (nCode >= 0 && IsCurrentlyBlocking && (wParam == (IntPtr)WM_KEYDOWN || wParam == (IntPtr)WM_SYSKEYDOWN))
        {
            var info = Marshal.PtrToStructure<KBDLLHOOKSTRUCT>(lParam);
            int vk = (int)info.vkCode;
            bool altDown = (info.flags & 0x20) != 0;
            bool shiftDown = (GetAsyncKeyState(VK_SHIFT) & 0x8000) != 0;

            bool block = false;
            lock (_keysLock)
            {
                if ((vk == VK_LWIN || vk == VK_RWIN) && _blockedKeys.Contains("win")) block = true;
                else if (vk == VK_TAB && altDown && _blockedKeys.Contains("alt_tab")) block = true;
                else if (vk == VK_F4 && altDown && _blockedKeys.Contains("alt_f4")) block = true;
                else if (vk == VK_CAPITAL && _blockedKeys.Contains("caps")) block = true;
                else if (vk == VK_TAB && shiftDown && _blockedKeys.Contains("shift_tab")) block = true;
            }
            if (block) return (IntPtr)1;
        }
        return CallNextHookEx(_hookId, nCode, wParam, lParam);
    }

    public void Dispose()
    {
        _disposed = true;
        if (_threadId != 0) PostThreadMessage(_threadId, WM_QUIT, IntPtr.Zero, IntPtr.Zero);
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct KBDLLHOOKSTRUCT
    {
        public uint vkCode;
        public uint scanCode;
        public uint flags;
        public uint time;
        public IntPtr dwExtraInfo;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct MSG
    {
        public IntPtr hwnd; public uint message; public IntPtr wParam; public IntPtr lParam;
        public uint time; public int ptX; public int ptY;
    }

    [DllImport("user32.dll", SetLastError = true)]
    private static extern IntPtr SetWindowsHookEx(int idHook, LowLevelKeyboardProc lpfn, IntPtr hMod, uint dwThreadId);
    [DllImport("user32.dll", SetLastError = true)]
    private static extern bool UnhookWindowsHookEx(IntPtr hhk);
    [DllImport("user32.dll")]
    private static extern IntPtr CallNextHookEx(IntPtr hhk, int nCode, IntPtr wParam, IntPtr lParam);
    [DllImport("kernel32.dll", CharSet = CharSet.Auto)]
    private static extern IntPtr GetModuleHandle(string? lpModuleName);
    [DllImport("user32.dll")]
    private static extern short GetAsyncKeyState(int vKey);
    [DllImport("user32.dll")]
    private static extern int GetMessage(out MSG lpMsg, IntPtr hWnd, uint wMsgFilterMin, uint wMsgFilterMax);
    [DllImport("user32.dll")]
    private static extern bool TranslateMessage(ref MSG lpMsg);
    [DllImport("user32.dll")]
    private static extern IntPtr DispatchMessage(ref MSG lpMsg);
    [DllImport("user32.dll")]
    private static extern bool PostThreadMessage(uint idThread, uint msg, IntPtr wParam, IntPtr lParam);
    [DllImport("kernel32.dll")]
    private static extern uint GetCurrentThreadId();
}
