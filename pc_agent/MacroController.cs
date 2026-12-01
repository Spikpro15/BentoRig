using System.Diagnostics;
using System.Runtime.InteropServices;

namespace PCMonitorAgent;

public static class MacroController
{
    private const uint KEYEVENTF_KEYUP = 0x0002;
    private static readonly IntPtr HWND_BROADCAST = new(0xFFFF);
    private const uint WM_SYSCOMMAND = 0x0112;
    private const int SC_MONITORPOWER = 0xF170;

    private static readonly Dictionary<string, byte> KeyMap = new(StringComparer.OrdinalIgnoreCase)
    {
        ["ctrl"] = 0x11, ["control"] = 0x11, ["shift"] = 0x10, ["alt"] = 0x12,
        ["win"] = 0x5B, ["lwin"] = 0x5B, ["printscreen"] = 0x2C, ["prtsc"] = 0x2C,
        ["space"] = 0x20, ["enter"] = 0x0D, ["esc"] = 0x1B, ["tab"] = 0x09,
        ["vol_mute"] = 0xAD, ["vol_down"] = 0xAE, ["vol_up"] = 0xAF,
        ["f1"] = 0x70, ["f2"] = 0x71, ["f3"] = 0x72, ["f4"] = 0x73,
        ["f5"] = 0x74, ["f6"] = 0x75, ["f7"] = 0x76, ["f8"] = 0x77,
        ["f9"] = 0x78, ["f10"] = 0x79, ["f11"] = 0x7A, ["f12"] = 0x7B,
        ["f13"] = 0x7C, ["f14"] = 0x7D, ["f15"] = 0x7E, ["f16"] = 0x7F
    };

    public static bool Trigger(string command)
    {
        if (string.IsNullOrWhiteSpace(command)) return false;
        var cmd = command.Trim();

        switch (cmd.ToLowerInvariant())
        {
            case "sys:terminal": return TryLaunch("wt.exe") || TryLaunch("cmd.exe");
            case "sys:files":    return TryLaunch("explorer.exe");
            case "sys:browser":  return TryLaunch("https://google.com");
            case "sys:calc":     return TryLaunch("calc.exe");
            case "sys:settings": return TryLaunch("ms-settings:");
            case "sys:taskmgr":  return TryLaunch("taskmgr.exe");
            case "sys:snip":     return TryLaunch("ms-screenclip:");
            case "sys:lock":     try { LockWorkStation(); return true; } catch { return false; }
            case "sys:screen_off":
                try { PostMessage(HWND_BROADCAST, WM_SYSCOMMAND, (IntPtr)SC_MONITORPOWER, (IntPtr)2); return true; }
                catch { return false; }
            case "sys:sleep":
                return TryLaunch("rundll32.exe", "powrprof.dll,SetSuspendState 0,1,0");
            case "sys:replay":
                return Trigger("Alt+F10");
            case "sys:mute":
                return Trigger("vol_mute");
            case "sys:clean_ram":
                Task.Run(CleanRamWorkingSets);
                return true;
        }

        if (cmd.StartsWith("url:", StringComparison.OrdinalIgnoreCase))
            return TryLaunch(cmd[4..].Trim());

        if (cmd.StartsWith("run:", StringComparison.OrdinalIgnoreCase))
            return TryLaunch(cmd[4..].Trim());

        var tokens = cmd.Split('+', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries);
        var vks = new List<byte>();
        foreach (var tok in tokens)
        {
            if (KeyMap.TryGetValue(tok, out var mapped)) vks.Add(mapped);
            else if (tok.Length == 1)
            {
                char c = char.ToUpperInvariant(tok[0]);
                if ((c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')) vks.Add((byte)c);
            }
        }
        if (vks.Count == 0) return false;

        try
        {
            foreach (var vk in vks) keybd_event(vk, 0, 0, UIntPtr.Zero);
            Thread.Sleep(35);
            for (int i = vks.Count - 1; i >= 0; i--) keybd_event(vks[i], 0, KEYEVENTF_KEYUP, UIntPtr.Zero);
            return true;
        }
        catch { return false; }
    }

    private static bool TryLaunch(string target, string args = "")
    {
        if (string.IsNullOrWhiteSpace(target)) return false;
        try { Process.Start(new ProcessStartInfo(target, args) { UseShellExecute = true }); return true; }
        catch { return false; }
    }

    private static void CleanRamWorkingSets()
    {
        foreach (var p in Process.GetProcesses())
        {
            try { EmptyWorkingSet(p.Handle); } catch { }
            finally { p.Dispose(); }
        }
    }

    [DllImport("user32.dll")] private static extern void keybd_event(byte bVk, byte bScan, uint dwFlags, UIntPtr dwExtraInfo);
    [DllImport("user32.dll")] private static extern bool LockWorkStation();
    [DllImport("user32.dll")] private static extern bool PostMessage(IntPtr hWnd, uint msg, IntPtr wParam, IntPtr lParam);
    [DllImport("psapi.dll")] private static extern bool EmptyWorkingSet(IntPtr hProcess);
}
