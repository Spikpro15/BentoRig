using System.Diagnostics;
using System.Runtime.InteropServices;

namespace PCMonitorAgent;

/// <summary>
/// Handles phone-as-remote features:
/// - Smooth touchpad mouse movement, clicks & scroll
/// - Bidirectional Windows <-> Android clipboard text sync
/// - PC shutdown / sleep countdown timer
/// - 1-tap "Перед игрой" Game Boost (RAM clean + High Performance power plan + optional GPU OC)
/// </summary>
public sealed class SuperRemoteController : IDisposable
{
    private const uint MOUSEEVENTF_MOVE = 0x0001;
    private const uint MOUSEEVENTF_LEFTDOWN = 0x0002;
    private const uint MOUSEEVENTF_LEFTUP = 0x0004;
    private const uint MOUSEEVENTF_RIGHTDOWN = 0x0008;
    private const uint MOUSEEVENTF_RIGHTUP = 0x0010;
    private const uint MOUSEEVENTF_MIDDLEDOWN = 0x0020;
    private const uint MOUSEEVENTF_MIDDLEUP = 0x0040;
    private const uint MOUSEEVENTF_WHEEL = 0x0800;

    private readonly object _timerLock = new();
    private DateTimeOffset? _timerTargetUtc;
    private string _timerAction = ""; // "shutdown" | "sleep"
    private readonly System.Threading.Timer _pollTimer;

    public SuperRemoteController()
    {
        _pollTimer = new System.Threading.Timer(_ => CheckTimer(), null, 1000, 1000);
    }

    // ---- Touchpad Mouse Control ----
    public static void MoveMouse(int dx, int dy)
    {
        if (dx == 0 && dy == 0) return;
        mouse_event(MOUSEEVENTF_MOVE, dx, dy, 0, UIntPtr.Zero);
    }

    public static void Click(string button)
    {
        switch (button.ToLowerInvariant())
        {
            case "left":
                mouse_event(MOUSEEVENTF_LEFTDOWN, 0, 0, 0, UIntPtr.Zero);
                mouse_event(MOUSEEVENTF_LEFTUP, 0, 0, 0, UIntPtr.Zero);
                break;
            case "double":
                Click("left");
                Thread.Sleep(45);
                Click("left");
                break;
            case "right":
                mouse_event(MOUSEEVENTF_RIGHTDOWN, 0, 0, 0, UIntPtr.Zero);
                mouse_event(MOUSEEVENTF_RIGHTUP, 0, 0, 0, UIntPtr.Zero);
                break;
            case "middle":
                mouse_event(MOUSEEVENTF_MIDDLEDOWN, 0, 0, 0, UIntPtr.Zero);
                mouse_event(MOUSEEVENTF_MIDDLEUP, 0, 0, 0, UIntPtr.Zero);
                break;
        }
    }

    public static void Scroll(int delta)
    {
        mouse_event(MOUSEEVENTF_WHEEL, 0, 0, unchecked((uint)delta), UIntPtr.Zero);
    }

    // ---- Shared Clipboard (STA-safe) ----
    public static string GetClipboardText()
    {
        string result = "";
        RunOnSta(() =>
        {
            if (System.Windows.Forms.Clipboard.ContainsText())
                result = System.Windows.Forms.Clipboard.GetText() ?? "";
        });
        return result.Length > 4000 ? result[..4000] : result;
    }

    public static bool SetClipboardText(string text)
    {
        if (text is null) return false;
        bool ok = false;
        RunOnSta(() =>
        {
            System.Windows.Forms.Clipboard.SetText(text);
            ok = true;
        });
        return ok;
    }

    private static void RunOnSta(Action action)
    {
        var done = new ManualResetEventSlim(false);
        var t = new Thread(() =>
        {
            try { action(); } catch { }
            finally { done.Set(); }
        });
        t.SetApartmentState(ApartmentState.STA);
        t.IsBackground = true;
        t.Start();
        done.Wait(350);
    }

    // ---- Shutdown / Sleep Timer ----
    public void SetPowerTimer(int minutes, string action)
    {
        lock (_timerLock)
        {
            if (minutes <= 0)
            {
                _timerTargetUtc = null;
                _timerAction = "";
            }
            else
            {
                _timerTargetUtc = DateTimeOffset.UtcNow.AddMinutes(Math.Clamp(minutes, 1, 720));
                _timerAction = action == "sleep" ? "sleep" : "shutdown";
            }
        }
    }

    public (int RemainingSec, string Action) GetTimerState()
    {
        lock (_timerLock)
        {
            if (_timerTargetUtc is null) return (0, "");
            int rem = (int)Math.Ceiling((_timerTargetUtc.Value - DateTimeOffset.UtcNow).TotalSeconds);
            if (rem <= 0) return (0, _timerAction);
            return (rem, _timerAction);
        }
    }

    private void CheckTimer()
    {
        string fireAction = "";
        lock (_timerLock)
        {
            if (_timerTargetUtc is not null && DateTimeOffset.UtcNow >= _timerTargetUtc.Value)
            {
                fireAction = _timerAction;
                _timerTargetUtc = null;
                _timerAction = "";
            }
        }
        if (fireAction == "shutdown")
        {
            try { Process.Start(new ProcessStartInfo("shutdown", "/s /t 5") { CreateNoWindow = true, UseShellExecute = false }); } catch { }
        }
        else if (fireAction == "sleep")
        {
            MacroController.Trigger("sys:sleep");
        }
    }

    // ---- 1-Tap "Перед игрой" Game Boost ----
    public static string RunGameBoost(GpuOverclockController? gpuOc, KeyBlocker? keyBlocker)
    {
        var steps = new List<string>();
        try { MacroController.Trigger("sys:clean_ram"); steps.Add("RAM очищена"); } catch { }
        try
        {
            // Activate High Performance power plan (standard Windows GUID)
            Process.Start(new ProcessStartInfo("powercfg", "/setactive 8c5e7fda-e8bf-4a96-9a85-a6e23a8c635c")
            { CreateNoWindow = true, UseShellExecute = false });
            steps.Add("Высокая произв.");
        }
        catch { }
        try
        {
            if (gpuOc is not null && gpuOc.IsSupported && gpuOc.ActiveProfile == "stock")
            {
                gpuOc.ApplyProfile("mild");
                steps.Add("GPU +5%");
            }
        }
        catch { }
        try
        {
            if (keyBlocker is not null && keyBlocker.Mode == "off")
            {
                keyBlocker.Mode = "auto_game";
                steps.Add("Блок клавиш: Авто");
            }
        }
        catch { }
        return string.Join(" · ", steps);
    }

    public void Dispose() => _pollTimer.Dispose();

    [DllImport("user32.dll")]
    private static extern void mouse_event(uint dwFlags, int dx, int dy, uint dwData, UIntPtr dwExtraInfo);
}
