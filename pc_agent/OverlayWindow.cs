using System.Drawing;
using System.Drawing.Drawing2D;
using System.Runtime.InteropServices;

namespace PCMonitorAgent;

/// <summary>
/// Lightweight, borderless, click-through top-center gaming overlay capsule on the PC monitor.
/// Shows FPS, 1% Low, GPU/CPU temp & load, Ping, Bluetooth battery, and Mic Mute status.
/// </summary>
public sealed class OverlayWindow : Form
{
    private const int WS_EX_LAYERED = 0x80000;
    private const int WS_EX_TRANSPARENT = 0x20;
    private const int WS_EX_TOPMOST = 0x8;
    private const int WS_EX_TOOLWINDOW = 0x80;
    private const int WS_EX_NOACTIVATE = 0x08000000;

    private string _fpsText = "-- FPS";
    private string _lowText = "";
    private string _gpuText = "GPU --";
    private string _cpuText = "CPU --";
    private string _pingText = "";
    private string _btText = "";
    private bool _micMuted;
    private bool _kbBlocking;

    public bool IsEnabled { get; private set; }

    public OverlayWindow()
    {
        FormBorderStyle = FormBorderStyle.None;
        ShowInTaskbar = false;
        TopMost = true;
        StartPosition = FormStartPosition.Manual;
        BackColor = Color.FromArgb(14, 14, 17);
        Opacity = 0.90;
        DoubleBuffered = true;
        Size = new Size(640, 34);
        PositionTopCenter();
    }

    protected override bool ShowWithoutActivation => true;

    protected override CreateParams CreateParams
    {
        get
        {
            var cp = base.CreateParams;
            cp.ExStyle |= WS_EX_LAYERED | WS_EX_TRANSPARENT | WS_EX_TOPMOST | WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE;
            return cp;
        }
    }

    private void PositionTopCenter()
    {
        var area = Screen.PrimaryScreen?.Bounds ?? new Rectangle(0, 0, 1920, 1080);
        Location = new Point(area.Left + (area.Width - Width) / 2, area.Top + 10);
    }

    public void SetEnabled(bool enabled)
    {
        if (InvokeRequired) { try { BeginInvoke(() => SetEnabled(enabled)); } catch { } return; }
        IsEnabled = enabled;
        if (enabled)
        {
            PositionTopCenter();
            if (!Visible) Show();
            Invalidate();
        }
        else
        {
            if (Visible) Hide();
        }
    }

    public void UpdateTelemetry(TelemetryPayload p)
    {
        if (!IsEnabled || IsDisposed) return;
        if (InvokeRequired) { try { BeginInvoke(() => UpdateTelemetry(p)); } catch { } return; }

        _fpsText = p.Fps is not null ? $"{p.Fps} FPS" : "DESKTOP";
        _lowText = p.Fps1Low is not null ? $"1%: {p.Fps1Low}" : "";
        _gpuText = $"GPU {(p.GpuLoad is not null ? $"{Math.Round(p.GpuLoad.Value)}%" : "--")} {(p.GpuTemp is not null ? $"{Math.Round(p.GpuTemp.Value)}°C" : "")}".Trim();
        _cpuText = $"CPU {(p.CpuLoad is not null ? $"{Math.Round(p.CpuLoad.Value)}%" : "--")} {(p.CpuTemp is not null ? $"{Math.Round(p.CpuTemp.Value)}°C" : "")}".Trim();
        _pingText = p.PingMs is not null ? $"{p.PingMs} мс" : "";
        _micMuted = p.MicMuted;
        _kbBlocking = p.KeyBlockerActive;

        if (p.PeripheralBatteries is { Count: > 0 })
        {
            var first = p.PeripheralBatteries[0];
            _btText = $"{first.Icon} {first.Percent}%";
        }
        else _btText = "";

        Invalidate();
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.Clear(Color.FromArgb(14, 14, 17));

        using var borderPen = new Pen(Color.FromArgb(52, 52, 60), 1.5f);
        g.DrawRectangle(borderPen, 1, 1, Width - 3, Height - 3);

        using var fontBold = new Font("Segoe UI", 9.5f, FontStyle.Bold);
        using var fontReg = new Font("Segoe UI", 9f, FontStyle.Regular);
        using var brAmber = new SolidBrush(Color.FromArgb(240, 106, 46));
        using var brWhite = new SolidBrush(Color.FromArgb(242, 242, 245));
        using var brSub = new SolidBrush(Color.FromArgb(156, 163, 175));
        using var brGreen = new SolidBrush(Color.FromArgb(107, 180, 128));
        using var brRed = new SolidBrush(Color.FromArgb(232, 76, 61));

        float x = 14f;
        float y = 8f;

        void DrawItem(string txt, Font f, Brush b)
        {
            if (string.IsNullOrEmpty(txt)) return;
            g.DrawString(txt, f, b, x, y);
            x += g.MeasureString(txt, f).Width + 10f;
        }

        DrawItem(_fpsText, fontBold, brAmber);
        DrawItem(_lowText, fontReg, brSub);
        DrawItem(_gpuText, fontReg, brWhite);
        DrawItem(_cpuText, fontReg, brWhite);
        DrawItem(_pingText, fontReg, brGreen);
        DrawItem(_btText, fontReg, brSub);
        if (_kbBlocking) DrawItem("⌨ LOCK", fontBold, brAmber);
        if (_micMuted) DrawItem("🔇 MIC OFF", fontBold, brRed);

        int desiredW = Math.Clamp((int)Math.Ceiling(x + 10), 320, 920);
        if (Math.Abs(desiredW - Width) > 24)
        {
            Width = desiredW;
            PositionTopCenter();
        }
    }
}
