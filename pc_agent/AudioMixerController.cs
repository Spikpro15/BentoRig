using System.Diagnostics;
using System.Runtime.InteropServices;

namespace PCMonitorAgent;

/// <summary>
/// Native Windows Core Audio (WASAPI) controller (zero external NuGet packages):
/// - Per-app volume & mute mixer
/// - Real hardware/Windows default microphone mute & live status
/// - Active audio output device list & 1-click default playback device switcher
/// </summary>
public static class AudioMixerController
{
    private static readonly Guid CLSID_MMDeviceEnumerator = new("BCDE0395-E52F-467C-8E3D-C4579291692E");
    private static readonly Guid CLSID_PolicyConfigClient = new("870AF99C-171D-4F9E-AF0D-E63DF40C2BC9");
    private static readonly Guid IID_IAudioSessionManager2 = new("77AA99A0-1BD6-484F-8BC7-2C654C9A9B6F");
    private static readonly Guid IID_IAudioEndpointVolume = new("5CDF2C82-841E-4546-9722-0CF74078229A");
    private static readonly PropertyKey PKEY_Device_FriendlyName = new(new Guid("A45C254E-DF1C-4EFD-8020-67D146A850E0"), 14);

    public static List<AudioAppSession> GetActiveSessions()
    {
        var result = new Dictionary<int, AudioAppSession>();
        try
        {
            var enumerator = (IMMDeviceEnumerator)Activator.CreateInstance(Type.GetTypeFromCLSID(CLSID_MMDeviceEnumerator)!)!;
            enumerator.GetDefaultAudioEndpoint(0, 1, out var device);
            var iid = IID_IAudioSessionManager2;
            device.Activate(ref iid, 23, IntPtr.Zero, out var mgrObj);
            var mgr = (IAudioSessionManager2)mgrObj;
            mgr.GetSessionEnumerator(out var sessionEnum);
            sessionEnum.GetCount(out int count);

            for (int i = 0; i < count; i++)
            {
                try
                {
                    sessionEnum.GetSession(i, out var ctrl);
                    ctrl.GetProcessId(out uint pidU);
                    int pid = (int)pidU;
                    if (pid <= 0 || result.ContainsKey(pid)) continue;

                    string name;
                    try
                    {
                        using var p = Process.GetProcessById(pid);
                        name = p.ProcessName;
                    }
                    catch { continue; }

                    if (string.IsNullOrWhiteSpace(name) || name.Equals("Idle", StringComparison.OrdinalIgnoreCase))
                        continue;

                    var vol = ctrl as ISimpleAudioVolume;
                    if (vol is null) continue;
                    vol.GetMasterVolume(out float level);
                    vol.GetMute(out bool muted);

                    result[pid] = new AudioAppSession
                    {
                        Pid = pid,
                        Name = name,
                        Volume = Math.Clamp((int)Math.Round(level * 100f), 0, 100),
                        Muted = muted
                    };
                }
                catch { }
            }
        }
        catch { }

        return result.Values.OrderBy(a => a.Name, StringComparer.OrdinalIgnoreCase).Take(10).ToList();
    }

    public static bool SetAppAudio(int targetPid, int? volumePct, bool? muted)
    {
        try
        {
            var enumerator = (IMMDeviceEnumerator)Activator.CreateInstance(Type.GetTypeFromCLSID(CLSID_MMDeviceEnumerator)!)!;
            enumerator.GetDefaultAudioEndpoint(0, 1, out var device);
            var iid = IID_IAudioSessionManager2;
            device.Activate(ref iid, 23, IntPtr.Zero, out var mgrObj);
            var mgr = (IAudioSessionManager2)mgrObj;
            mgr.GetSessionEnumerator(out var sessionEnum);
            sessionEnum.GetCount(out int count);

            bool changed = false;
            var ctx = Guid.Empty;
            for (int i = 0; i < count; i++)
            {
                try
                {
                    sessionEnum.GetSession(i, out var ctrl);
                    ctrl.GetProcessId(out uint pidU);
                    if ((int)pidU != targetPid) continue;

                    var vol = ctrl as ISimpleAudioVolume;
                    if (vol is null) continue;

                    if (volumePct is not null)
                        vol.SetMasterVolume(Math.Clamp(volumePct.Value, 0, 100) / 100f, ref ctx);
                    if (muted is not null)
                        vol.SetMute(muted.Value, ref ctx);
                    changed = true;
                }
                catch { }
            }
            return changed;
        }
        catch { return false; }
    }

    // ---- Real Windows Microphone Mute (WASAPI eCapture) ----
    public static bool GetMicMuted()
    {
        try
        {
            var enumerator = (IMMDeviceEnumerator)Activator.CreateInstance(Type.GetTypeFromCLSID(CLSID_MMDeviceEnumerator)!)!;
            // dataFlow = 1 (eCapture), role = 2 (eCommunications) fallback to 0 (eConsole)
            if (enumerator.GetDefaultAudioEndpoint(1, 2, out var device) != 0 || device is null)
            {
                if (enumerator.GetDefaultAudioEndpoint(1, 0, out device) != 0 || device is null)
                    return false;
            }
            var iid = IID_IAudioEndpointVolume;
            device.Activate(ref iid, 23, IntPtr.Zero, out var volObj);
            var epVol = (IAudioEndpointVolume)volObj;
            epVol.GetMute(out bool muted);
            return muted;
        }
        catch { return false; }
    }

    public static bool SetMicMute(bool muted)
    {
        bool ok = false;
        try
        {
            var enumerator = (IMMDeviceEnumerator)Activator.CreateInstance(Type.GetTypeFromCLSID(CLSID_MMDeviceEnumerator)!)!;
            var ctx = Guid.Empty;
            foreach (int role in new[] { 0, 2 })
            {
                try
                {
                    if (enumerator.GetDefaultAudioEndpoint(1, role, out var device) == 0 && device is not null)
                    {
                        var iid = IID_IAudioEndpointVolume;
                        device.Activate(ref iid, 23, IntPtr.Zero, out var volObj);
                        var epVol = (IAudioEndpointVolume)volObj;
                        epVol.SetMute(muted, ref ctx);
                        ok = true;
                    }
                }
                catch { }
            }
        }
        catch { }
        return ok;
    }

    public static bool ToggleMicMute()
    {
        bool cur = GetMicMuted();
        SetMicMute(!cur);
        return !cur;
    }

    // ---- Audio Output Devices List & Switcher ----
    public static (string ActiveName, List<AudioOutputDevice> Devices) GetOutputDevices()
    {
        var list = new List<AudioOutputDevice>();
        string activeId = "";
        string activeName = "Нет устройства";
        try
        {
            var enumerator = (IMMDeviceEnumerator)Activator.CreateInstance(Type.GetTypeFromCLSID(CLSID_MMDeviceEnumerator)!)!;
            if (enumerator.GetDefaultAudioEndpoint(0, 0, out var defDev) == 0 && defDev is not null)
            {
                defDev.GetId(out activeId);
            }

            // dataFlow = 0 (eRender), stateMask = 1 (DEVICE_STATE_ACTIVE)
            if (enumerator.EnumAudioEndpoints(0, 1, out var collection) == 0 && collection is not null)
            {
                collection.GetCount(out uint count);
                for (uint i = 0; i < count; i++)
                {
                    try
                    {
                        collection.Item(i, out var dev);
                        dev.GetId(out string id);
                        string name = ReadDeviceFriendlyName(dev) ?? $"Аудио #{i + 1}";
                        bool isDef = !string.IsNullOrEmpty(activeId) && id.Equals(activeId, StringComparison.OrdinalIgnoreCase);
                        if (isDef) activeName = name;
                        list.Add(new AudioOutputDevice { Id = id, Name = name, IsDefault = isDef });
                    }
                    catch { }
                }
            }
        }
        catch { }
        return (activeName, list);
    }

    public static bool SetDefaultOutputDevice(string deviceId)
    {
        if (string.IsNullOrWhiteSpace(deviceId)) return false;
        try
        {
            var policy = (IPolicyConfig)Activator.CreateInstance(Type.GetTypeFromCLSID(CLSID_PolicyConfigClient)!)!;
            policy.SetDefaultEndpoint(deviceId, 0); // eConsole
            policy.SetDefaultEndpoint(deviceId, 1); // eMultimedia
            policy.SetDefaultEndpoint(deviceId, 2); // eCommunications
            return true;
        }
        catch { return false; }
    }

    public static string CycleOutputDevice()
    {
        var (_, devices) = GetOutputDevices();
        if (devices.Count == 0) return "";
        int cur = devices.FindIndex(d => d.IsDefault);
        var next = devices[(cur + 1) % devices.Count];
        SetDefaultOutputDevice(next.Id);
        return next.Name;
    }

    private static string? ReadDeviceFriendlyName(IMMDevice dev)
    {
        try
        {
            if (dev.OpenPropertyStore(0, out var store) != 0 || store is null) return null;
            var key = PKEY_Device_FriendlyName;
            if (store.GetValue(ref key, out var pv) != 0) return null;
            try
            {
                // VT_LPWSTR = 31
                if (pv.vt == 31 && pv.p != IntPtr.Zero)
                    return Marshal.PtrToStringUni(pv.p);
            }
            finally { PropVariantClear(ref pv); }
        }
        catch { }
        return null;
    }

    [DllImport("ole32.dll")]
    private static extern int PropVariantClear(ref PropVariant pvar);

    [StructLayout(LayoutKind.Sequential)]
    private struct PropertyKey
    {
        public Guid fmtid;
        public uint pid;
        public PropertyKey(Guid g, uint p) { fmtid = g; pid = p; }
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct PropVariant
    {
        public ushort vt;
        public ushort wReserved1;
        public ushort wReserved2;
        public ushort wReserved3;
        public IntPtr p;
        public IntPtr p2;
    }

    [ComImport, Guid("A95664D2-9614-4F35-A746-DE8DB63617E6"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IMMDeviceEnumerator
    {
        [PreserveSig] int EnumAudioEndpoints(int dataFlow, int dwStateMask, out IMMDeviceCollection ppDevices);
        [PreserveSig] int GetDefaultAudioEndpoint(int dataFlow, int role, out IMMDevice ppDevice);
    }

    [ComImport, Guid("0BD7A1BE-7A1A-44DB-8397-CC5392387B5E"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IMMDeviceCollection
    {
        [PreserveSig] int GetCount(out uint pcDevices);
        [PreserveSig] int Item(uint nDevice, out IMMDevice ppDevice);
    }

    [ComImport, Guid("D666063F-1587-4E43-81F1-B948E807363F"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IMMDevice
    {
        [PreserveSig] int Activate(ref Guid iid, int dwClsCtx, IntPtr pActivationParams, [MarshalAs(UnmanagedType.IUnknown)] out object ppInterface);
        [PreserveSig] int OpenPropertyStore(int stgmAccess, out IPropertyStore ppProperties);
        [PreserveSig] int GetId([MarshalAs(UnmanagedType.LPWStr)] out string ppstrId);
    }

    [ComImport, Guid("886D8EEB-8CF2-4446-8D02-CDBA1DBDCF99"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IPropertyStore
    {
        [PreserveSig] int GetCount(out uint cProps);
        [PreserveSig] int GetAt(uint iProp, out PropertyKey pkey);
        [PreserveSig] int GetValue(ref PropertyKey key, out PropVariant pv);
    }

    [ComImport, Guid("F8679F50-850A-41CF-9C72-430F290290C8"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IPolicyConfig
    {
        int NotImpl0(); int NotImpl1(); int NotImpl2(); int NotImpl3(); int NotImpl4();
        int NotImpl5(); int NotImpl6(); int NotImpl7(); int NotImpl8(); int NotImpl9();
        [PreserveSig] int SetDefaultEndpoint([MarshalAs(UnmanagedType.LPWStr)] string wszDeviceId, int role);
    }

    [ComImport, Guid("5CDF2C82-841E-4546-9722-0CF74078229A"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IAudioEndpointVolume
    {
        int NotImpl0(); int NotImpl1(); int NotImpl2(); int NotImpl3(); int NotImpl4();
        int NotImpl5(); int NotImpl6(); int NotImpl7(); int NotImpl8(); int NotImpl9(); int NotImpl10();
        [PreserveSig] int SetMute([MarshalAs(UnmanagedType.Bool)] bool bMute, ref Guid pguidEventContext);
        [PreserveSig] int GetMute([MarshalAs(UnmanagedType.Bool)] out bool pbMute);
    }

    [ComImport, Guid("77AA99A0-1BD6-484F-8BC7-2C654C9A9B6F"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IAudioSessionManager2
    {
        int NotImpl1();
        int NotImpl2();
        [PreserveSig] int GetSessionEnumerator(out IAudioSessionEnumerator SessionEnum);
    }

    [ComImport, Guid("E2F5BB11-0570-40CA-ACDD-3AA01277DDE8"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IAudioSessionEnumerator
    {
        [PreserveSig] int GetCount(out int SessionCount);
        [PreserveSig] int GetSession(int SessionCount, out IAudioSessionControl2 Session);
    }

    [ComImport, Guid("bfb7ff88-7239-4fc9-8fa2-07c950be9c6d"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IAudioSessionControl2
    {
        int NotImpl0(); int NotImpl1(); int NotImpl2(); int NotImpl3(); int NotImpl4();
        int NotImpl5(); int NotImpl6(); int NotImpl7(); int NotImpl8();
        int NotImpl9(); int NotImpl10();
        [PreserveSig] int GetProcessId(out uint pRetVal);
    }

    [ComImport, Guid("87CE5498-68D6-44E5-9215-6DA47EF883D8"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface ISimpleAudioVolume
    {
        [PreserveSig] int SetMasterVolume(float fLevel, ref Guid EventContext);
        [PreserveSig] int GetMasterVolume(out float pfLevel);
        [PreserveSig] int SetMute([MarshalAs(UnmanagedType.Bool)] bool bMute, ref Guid EventContext);
        [PreserveSig] int GetMute([MarshalAs(UnmanagedType.Bool)] out bool pbMute);
    }
}
