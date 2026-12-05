using System.Runtime.InteropServices;
using System.Text;

namespace PCMonitorAgent;

/// <summary>
/// Reads battery percentages of connected Bluetooth peripherals (mice, headsets, earbuds, gamepads)
/// via native Windows SetupAPI (DEVPKEY_Bluetooth_Battery) with zero external dependencies.
/// </summary>
public sealed class BluetoothBatteryReader : IDisposable
{
    private const uint DIGCF_PRESENT = 0x00000002;
    private const uint DIGCF_ALLCLASSES = 0x00000004;

    private static readonly DEVPROPKEY DEVPKEY_Bluetooth_Battery = new(new Guid("104EA319-6EE2-4701-BD47-8DDBF425BBE5"), 2);
    private static readonly DEVPROPKEY DEVPKEY_Device_FriendlyName = new(new Guid("A45C254E-DF1C-4EFD-8020-67D146A850E0"), 14);
    private static readonly DEVPROPKEY DEVPKEY_Device_DeviceDesc = new(new Guid("A45C254E-DF1C-4EFD-8020-67D146A850E0"), 2);

    private readonly CancellationTokenSource _cts = new();
    private volatile List<PeripheralBatteryItem> _latest = new();

    public List<PeripheralBatteryItem> Current => _latest;

    public void Start()
    {
        Task.Run(async () =>
        {
            while (!_cts.IsCancellationRequested)
            {
                try { _latest = ScanOnce(); } catch { }
                try { await Task.Delay(15000, _cts.Token); } catch { break; }
            }
        });
    }

    private static List<PeripheralBatteryItem> ScanOnce()
    {
        var found = new Dictionary<string, PeripheralBatteryItem>(StringComparer.OrdinalIgnoreCase);
        IntPtr hDevInfo = SetupDiGetClassDevs(IntPtr.Zero, "BTHENUM", IntPtr.Zero, DIGCF_PRESENT | DIGCF_ALLCLASSES);
        if (hDevInfo == IntPtr.Zero || hDevInfo == new IntPtr(-1))
            return new List<PeripheralBatteryItem>();

        try
        {
            var devData = new SP_DEVINFO_DATA { cbSize = (uint)Marshal.SizeOf<SP_DEVINFO_DATA>() };
            for (uint i = 0; SetupDiEnumDeviceInfo(hDevInfo, i, ref devData); i++)
            {
                try
                {
                    if (!TryGetBatteryByte(hDevInfo, ref devData, out byte pct)) continue;
                    if (pct > 100) continue;

                    string name = GetStringProp(hDevInfo, ref devData, DEVPKEY_Device_FriendlyName)
                        ?? GetStringProp(hDevInfo, ref devData, DEVPKEY_Device_DeviceDesc)
                        ?? "Bluetooth устройство";

                    // Clean common Windows suffixes like "Hands-Free AG"
                    name = name.Replace("Hands-Free AG Audio", "", StringComparison.OrdinalIgnoreCase)
                               .Replace("Hands-Free", "", StringComparison.OrdinalIgnoreCase)
                               .Replace("Stereo", "", StringComparison.OrdinalIgnoreCase)
                               .Trim(' ', '-', '(', ')');
                    if (string.IsNullOrWhiteSpace(name)) name = "Bluetooth";

                    string lower = name.ToLowerInvariant();
                    string icon = (lower.Contains("mouse") || lower.Contains("мыш") || lower.Contains("superlight") || lower.Contains("g pro") || lower.Contains("viper") || lower.Contains("deathadder"))
                        ? "🖱"
                        : (lower.Contains("xbox") || lower.Contains("dualsense") || lower.Contains("dualshock") || lower.Contains("controller") || lower.Contains("gamepad"))
                            ? "🎮"
                            : (lower.Contains("key") || lower.Contains("клав"))
                                ? "⌨"
                                : "🎧";

                    found[name] = new PeripheralBatteryItem { Name = name, Percent = pct, Icon = icon };
                }
                catch { }
            }
        }
        finally
        {
            SetupDiDestroyDeviceInfoList(hDevInfo);
        }

        return found.Values.OrderBy(x => x.Percent).Take(6).ToList();
    }

    private static bool TryGetBatteryByte(IntPtr hDevInfo, ref SP_DEVINFO_DATA devData, out byte pct)
    {
        pct = 0;
        var key = DEVPKEY_Bluetooth_Battery;
        var buf = new byte[8];
        if (SetupDiGetDeviceProperty(hDevInfo, ref devData, ref key, out uint propType, buf, (uint)buf.Length, out uint reqSize, 0) && reqSize >= 1)
        {
            pct = buf[0];
            return true;
        }
        return false;
    }

    private static string? GetStringProp(IntPtr hDevInfo, ref SP_DEVINFO_DATA devData, DEVPROPKEY key)
    {
        var buf = new byte[512];
        if (SetupDiGetDeviceProperty(hDevInfo, ref devData, ref key, out _, buf, (uint)buf.Length, out uint reqSize, 0) && reqSize >= 2)
        {
            return Encoding.Unicode.GetString(buf, 0, (int)Math.Min(reqSize, (uint)buf.Length)).TrimEnd('\0');
        }
        return null;
    }

    public void Dispose() => _cts.Cancel();

    [StructLayout(LayoutKind.Sequential)]
    private struct DEVPROPKEY
    {
        public Guid fmtid;
        public uint pid;
        public DEVPROPKEY(Guid g, uint p) { fmtid = g; pid = p; }
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct SP_DEVINFO_DATA
    {
        public uint cbSize;
        public Guid ClassGuid;
        public uint DevInst;
        public IntPtr Reserved;
    }

    [DllImport("setupapi.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    private static extern IntPtr SetupDiGetClassDevs(IntPtr classGuid, string? enumerator, IntPtr hwndParent, uint flags);

    [DllImport("setupapi.dll", SetLastError = true)]
    private static extern bool SetupDiEnumDeviceInfo(IntPtr deviceInfoSet, uint memberIndex, ref SP_DEVINFO_DATA deviceInfoData);

    [DllImport("setupapi.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    private static extern bool SetupDiGetDeviceProperty(
        IntPtr deviceInfoSet, ref SP_DEVINFO_DATA deviceInfoData, ref DEVPROPKEY propertyKey,
        out uint propertyType, byte[] propertyBuffer, uint propertyBufferSize, out uint requiredSize, uint flags);

    [DllImport("setupapi.dll", SetLastError = true)]
    private static extern bool SetupDiDestroyDeviceInfoList(IntPtr deviceInfoSet);
}
