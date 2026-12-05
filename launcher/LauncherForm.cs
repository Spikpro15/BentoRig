using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.IO.Compression;
using System.Net.Http;
using System.Text.Json;

namespace BentoRigLauncher;

public sealed class LauncherForm : Form
{
    private const string RepoOwner = "Spikpro15";
    private const string RepoName = "BentoRig";
    private const string LatestReleaseApi = $"https://api.github.com/repos/{RepoOwner}/{RepoName}/releases/latest";
    private const string RepoWebUrl = $"https://github.com/{RepoOwner}/{RepoName}";

    private readonly string _rootDir;
    private readonly string _appDir;
    private readonly string _versionFile;
    private readonly HttpClient _http;

    // UI Controls
    private readonly Label _lblTitle;
    private readonly Label _lblVersionBadge;
    private readonly Label _lblStatus;
    private readonly Label _lblReleaseName;
    private readonly RichTextBox _rtbChangelog;
    private readonly Panel _progressTrack;
    private readonly Panel _progressFill;
    private readonly Button _btnPrimary;
    private readonly Button _btnLaunchOnly;
    private readonly Button _btnInstallApk;
    private readonly Button _btnPawnIo;
    private readonly Button _btnOpenFolder;
    private readonly Button _btnCheckAgain;
    private readonly CheckBox _chkAutoLaunch;

    private string _installedVersion = "";
    private string _latestTag = "";
    private string _latestZipUrl = "";
    private string _latestZipName = "";
    private bool _isBusy;
    private Point _dragStart;
    private bool _dragging;

    // Pulse-Deck Color Palette
    private static readonly Color BgMain = Color.FromArgb(14, 14, 16);
    private static readonly Color BgCard = Color.FromArgb(22, 22, 26);
    private static readonly Color BgCardAlt = Color.FromArgb(28, 28, 34);
    private static readonly Color BorderCol = Color.FromArgb(44, 44, 52);
    private static readonly Color AccentAmber = Color.FromArgb(240, 106, 46);
    private static readonly Color AccentGreen = Color.FromArgb(34, 197, 94);
    private static readonly Color TextPrimary = Color.FromArgb(245, 245, 247);
    private static readonly Color TextMuted = Color.FromArgb(148, 154, 166);

    public LauncherForm()
    {
        _rootDir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "BentoRig");
        _appDir = Path.Combine(_rootDir, "app");
        _versionFile = Path.Combine(_rootDir, "version.txt");
        Directory.CreateDirectory(_appDir);

        _http = new HttpClient { Timeout = TimeSpan.FromMinutes(10) };
        _http.DefaultRequestHeaders.UserAgent.ParseAdd("BentoRigLauncher/1.0");
        _http.DefaultRequestHeaders.Accept.ParseAdd("application/vnd.github+json");

        FormBorderStyle = FormBorderStyle.None;
        StartPosition = FormStartPosition.CenterScreen;
        Size = new Size(700, 480);
        BackColor = BgMain;
        ForeColor = TextPrimary;
        DoubleBuffered = true;
        Text = "BentoRig Launcher";

        // ---- Top Draggable Bar ----
        var topBar = new Panel { Dock = DockStyle.Top, Height = 54, BackColor = Color.FromArgb(18, 18, 21) };
        topBar.MouseDown += (_, e) => { if (e.Button == MouseButtons.Left) { _dragging = true; _dragStart = e.Location; } };
        topBar.MouseMove += (_, e) => { if (_dragging) Location = new Point(Left + e.X - _dragStart.X, Top + e.Y - _dragStart.Y); };
        topBar.MouseUp += (_, _) => _dragging = false;

        _lblTitle = new Label
        {
            Text = "⚡ BentoRig Launcher",
            Font = new Font("Segoe UI", 13f, FontStyle.Bold),
            ForeColor = TextPrimary,
            AutoSize = true,
            Location = new Point(20, 14)
        };
        _lblTitle.MouseDown += (_, e) => { if (e.Button == MouseButtons.Left) { _dragging = true; _dragStart = e.Location; } };
        _lblTitle.MouseMove += (_, e) => { if (_dragging) Location = new Point(Left + e.X - _dragStart.X, Top + e.Y - _dragStart.Y); };
        _lblTitle.MouseUp += (_, _) => _dragging = false;

        _lblVersionBadge = new Label
        {
            Text = "Проверка...",
            Font = new Font("Segoe UI", 9f, FontStyle.Bold),
            ForeColor = AccentAmber,
            BackColor = Color.FromArgb(34, 24, 20),
            AutoSize = true,
            Padding = new Padding(8, 3, 8, 3),
            Location = new Point(225, 16)
        };

        var btnMin = MakeChromeButton("—", new Point(Width - 88, 10), (_, _) => WindowState = FormWindowState.Minimized);
        var btnClose = MakeChromeButton("✕", new Point(Width - 46, 10), (_, _) => Close());
        btnClose.FlatAppearance.MouseOverBackColor = Color.FromArgb(180, 45, 40);

        topBar.Controls.AddRange(new Control[] { _lblTitle, _lblVersionBadge, btnMin, btnClose });
        Controls.Add(topBar);

        // ---- Changelog Card ----
        var card = new Panel
        {
            Location = new Point(22, 70),
            Size = new Size(Width - 44, 245),
            BackColor = BgCard
        };
        card.Paint += (_, e) =>
        {
            using var pen = new Pen(BorderCol, 1f);
            e.Graphics.DrawRectangle(pen, 0, 0, card.Width - 1, card.Height - 1);
        };

        _lblReleaseName = new Label
        {
            Text = "Подключение к GitHub Releases...",
            Font = new Font("Segoe UI", 11f, FontStyle.Bold),
            ForeColor = TextPrimary,
            Location = new Point(16, 12),
            Size = new Size(card.Width - 140, 26),
            UseMnemonic = false
        };

        var lnkGit = new LinkLabel
        {
            Text = "GitHub ↗",
            Font = new Font("Segoe UI", 9.5f),
            LinkColor = AccentAmber,
            ActiveLinkColor = Color.White,
            AutoSize = true,
            Location = new Point(card.Width - 82, 14)
        };
        lnkGit.Click += (_, _) => OpenShell(RepoWebUrl);

        _rtbChangelog = new RichTextBox
        {
            Location = new Point(16, 44),
            Size = new Size(card.Width - 32, 188),
            BackColor = BgCard,
            ForeColor = Color.FromArgb(208, 212, 220),
            BorderStyle = BorderStyle.None,
            ReadOnly = true,
            Font = new Font("Segoe UI", 9.5f),
            Text = "Ищем свежую версию BentoRig..."
        };

        card.Controls.AddRange(new Control[] { _lblReleaseName, lnkGit, _rtbChangelog });
        Controls.Add(card);

        // ---- Status & Progress Bar ----
        _lblStatus = new Label
        {
            Text = "Готов к проверке обновлений",
            Font = new Font("Segoe UI", 9.5f),
            ForeColor = TextMuted,
            Location = new Point(22, 326),
            Size = new Size(Width - 44, 20)
        };
        Controls.Add(_lblStatus);

        _progressTrack = new Panel
        {
            Location = new Point(22, 350),
            Size = new Size(Width - 44, 8),
            BackColor = Color.FromArgb(30, 30, 36)
        };
        _progressFill = new Panel
        {
            Location = new Point(0, 0),
            Size = new Size(0, 8),
            BackColor = AccentAmber
        };
        _progressTrack.Controls.Add(_progressFill);
        Controls.Add(_progressTrack);

        // ---- Primary Action Row ----
        _btnPrimary = new Button
        {
            Text = "Проверка обновлений...",
            Location = new Point(22, 372),
            Size = new Size(275, 44),
            FlatStyle = FlatStyle.Flat,
            BackColor = AccentAmber,
            ForeColor = Color.White,
            Font = new Font("Segoe UI", 10.5f, FontStyle.Bold),
            Cursor = Cursors.Hand,
            Enabled = false
        };
        _btnPrimary.FlatAppearance.BorderSize = 0;
        _btnPrimary.Click += async (_, _) => await OnPrimaryActionAsync();

        _btnLaunchOnly = MakeSecondaryButton("▶ Запустить", new Point(308, 372), new Size(125, 44));
        _btnLaunchOnly.Click += (_, _) => LaunchAgent();

        _btnCheckAgain = MakeSecondaryButton("↻ Проверить", new Point(443, 372), new Size(115, 44));
        _btnCheckAgain.Click += async (_, _) => await CheckForUpdatesAsync();

        _btnOpenFolder = MakeSecondaryButton("📁 Папка", new Point(568, 372), new Size(110, 44));
        _btnOpenFolder.Click += (_, _) => OpenShell(_appDir);

        Controls.AddRange(new Control[] { _btnPrimary, _btnLaunchOnly, _btnCheckAgain, _btnOpenFolder });

        // ---- Utility Footer Row ----
        _btnInstallApk = MakeSecondaryButton("📲 Обновить APK по USB", new Point(22, 428), new Size(200, 34));
        _btnInstallApk.Click += async (_, _) => await InstallApkViaAdbAsync();

        _btnPawnIo = MakeSecondaryButton("⚙ Драйвер PawnIO (Ryzen)", new Point(232, 428), new Size(200, 34));
        _btnPawnIo.Click += (_, _) => LaunchPawnIoInstaller();

        _chkAutoLaunch = new CheckBox
        {
            Text = "Запускать после обновления",
            Checked = true,
            AutoSize = true,
            ForeColor = TextMuted,
            Font = new Font("Segoe UI", 9f),
            Location = new Point(450, 435)
        };

        Controls.AddRange(new Control[] { _btnInstallApk, _btnPawnIo, _chkAutoLaunch });

        Paint += (_, e) =>
        {
            using var pen = new Pen(BorderCol, 1.5f);
            e.Graphics.DrawRectangle(pen, 0, 0, Width - 1, Height - 1);
        };

        Shown += async (_, _) => await CheckForUpdatesAsync();
    }

    private Button MakeChromeButton(string text, Point loc, EventHandler onClick)
    {
        var b = new Button
        {
            Text = text,
            Location = loc,
            Size = new Size(34, 34),
            FlatStyle = FlatStyle.Flat,
            BackColor = Color.Transparent,
            ForeColor = TextMuted,
            Font = new Font("Segoe UI", 10f, FontStyle.Bold),
            Cursor = Cursors.Hand
        };
        b.FlatAppearance.BorderSize = 0;
        b.FlatAppearance.MouseOverBackColor = Color.FromArgb(42, 42, 50);
        b.Click += onClick;
        return b;
    }

    private Button MakeSecondaryButton(string text, Point loc, Size size)
    {
        var b = new Button
        {
            Text = text,
            Location = loc,
            Size = size,
            FlatStyle = FlatStyle.Flat,
            BackColor = BgCardAlt,
            ForeColor = TextPrimary,
            Font = new Font("Segoe UI", 9.5f, FontStyle.Bold),
            Cursor = Cursors.Hand
        };
        b.FlatAppearance.BorderColor = BorderCol;
        b.FlatAppearance.BorderSize = 1;
        b.FlatAppearance.MouseOverBackColor = Color.FromArgb(40, 40, 48);
        return b;
    }

    private string FindAgentExe()
    {
        var direct = Path.Combine(_appDir, "PCMonitorAgent.exe");
        if (File.Exists(direct)) return direct;
        try
        {
            return Directory.GetFiles(_appDir, "PCMonitorAgent.exe", SearchOption.AllDirectories).FirstOrDefault() ?? "";
        }
        catch { return ""; }
    }

    private void RefreshInstalledState()
    {
        _installedVersion = File.Exists(_versionFile) ? File.ReadAllText(_versionFile).Trim() : "";
        bool hasExe = !string.IsNullOrEmpty(FindAgentExe());
        _btnLaunchOnly.Enabled = hasExe;
        if (!hasExe) _installedVersion = "";
    }

    private async Task CheckForUpdatesAsync()
    {
        if (_isBusy) return;
        _isBusy = true;
        _btnPrimary.Enabled = false;
        _btnCheckAgain.Enabled = false;
        SetProgress(0);
        RefreshInstalledState();
        _lblStatus.Text = "Проверяем GitHub Releases...";

        try
        {
            using var resp = await _http.GetAsync(LatestReleaseApi);
            resp.EnsureSuccessStatusCode();
            var json = await resp.Content.ReadAsStringAsync();
            using var doc = JsonDocument.Parse(json);
            var root = doc.RootElement;

            _latestTag = root.TryGetProperty("tag_name", out var t) ? t.GetString() ?? "" : "";
            string relName = root.TryGetProperty("name", out var n) ? n.GetString() ?? _latestTag : _latestTag;
            string body = root.TryGetProperty("body", out var b) ? b.GetString() ?? "" : "";

            _latestZipUrl = "";
            _latestZipName = "";
            if (root.TryGetProperty("assets", out var assets) && assets.ValueKind == JsonValueKind.Array)
            {
                foreach (var a in assets.EnumerateArray())
                {
                    var name = a.TryGetProperty("name", out var an) ? an.GetString() ?? "" : "";
                    var url = a.TryGetProperty("browser_download_url", out var au) ? au.GetString() ?? "" : "";
                    if (name.EndsWith(".zip", StringComparison.OrdinalIgnoreCase) && !string.IsNullOrEmpty(url))
                    {
                        _latestZipName = name;
                        _latestZipUrl = url;
                        break;
                    }
                }
            }

            _lblReleaseName.Text = string.IsNullOrWhiteSpace(relName) ? $"Релиз {_latestTag}" : relName;
            _rtbChangelog.Text = string.IsNullOrWhiteSpace(body) ? "Описание релиза не заполнено." : FormatChangelog(body);

            bool installed = !string.IsNullOrEmpty(FindAgentExe());
            bool hasUpdate = !installed || (!string.IsNullOrEmpty(_latestTag) && !_latestTag.Equals(_installedVersion, StringComparison.OrdinalIgnoreCase));

            if (!installed)
            {
                _lblVersionBadge.Text = $"Доступна {_latestTag}";
                _btnPrimary.Text = $"⬇ Установить BentoRig ({_latestTag})";
                _btnPrimary.BackColor = AccentAmber;
                _lblStatus.Text = string.IsNullOrEmpty(_latestZipUrl)
                    ? "В релизе пока нет ZIP-архива — прикрепи PCMonitorUSB-ReadyToUse.zip на GitHub."
                    : $"Готово к установке: {_latestZipName}";
                _btnPrimary.Enabled = !string.IsNullOrEmpty(_latestZipUrl);
            }
            else if (hasUpdate)
            {
                _lblVersionBadge.Text = $"{_installedVersion} → {_latestTag}";
                _btnPrimary.Text = $"🔄 Обновить до {_latestTag}";
                _btnPrimary.BackColor = AccentAmber;
                _lblStatus.Text = "Найдено обновление! Ваши настройки и обои сохранятся.";
                _btnPrimary.Enabled = !string.IsNullOrEmpty(_latestZipUrl);
            }
            else
            {
                _lblVersionBadge.Text = $"✓ {_installedVersion} (актуально)";
                _btnPrimary.Text = "▶ Запустить BentoRig";
                _btnPrimary.BackColor = AccentGreen;
                _lblStatus.Text = "Установлена последняя версия BentoRig.";
                _btnPrimary.Enabled = true;
            }
        }
        catch (Exception ex)
        {
            bool installed = !string.IsNullOrEmpty(FindAgentExe());
            _lblReleaseName.Text = "Нет связи с GitHub (офлайн-режим)";
            _rtbChangelog.Text = $"Не удалось проверить обновления: {ex.Message}\n\nЕсли BentoRig уже установлен, его можно запустить кнопкой ниже.";
            _lblVersionBadge.Text = installed ? _installedVersion : "Офлайн";
            _btnPrimary.Text = installed ? "▶ Запустить BentoRig" : "↻ Повторить проверку";
            _btnPrimary.BackColor = installed ? AccentGreen : AccentAmber;
            _btnPrimary.Enabled = true;
            _lblStatus.Text = "Проверьте интернет-соединение.";
        }
        finally
        {
            _isBusy = false;
            _btnCheckAgain.Enabled = true;
        }
    }

    private async Task OnPrimaryActionAsync()
    {
        if (_isBusy) return;
        bool installed = !string.IsNullOrEmpty(FindAgentExe());
        bool hasUpdate = !installed || (!string.IsNullOrEmpty(_latestTag) && !_latestTag.Equals(_installedVersion, StringComparison.OrdinalIgnoreCase));

        if (!hasUpdate && installed)
        {
            LaunchAgent();
            return;
        }
        if (string.IsNullOrEmpty(_latestZipUrl))
        {
            await CheckForUpdatesAsync();
            return;
        }
        await DownloadAndInstallAsync();
    }

    private async Task DownloadAndInstallAsync()
    {
        _isBusy = true;
        _btnPrimary.Enabled = false;
        _btnLaunchOnly.Enabled = false;
        _btnCheckAgain.Enabled = false;

        string tempZip = Path.Combine(_rootDir, "update_download.zip");
        string tempExtract = Path.Combine(_rootDir, "update_extract");

        try
        {
            _lblStatus.Text = $"Скачиваем {_latestZipName}...";
            using (var resp = await _http.GetAsync(_latestZipUrl, HttpCompletionOption.ResponseHeadersRead))
            {
                resp.EnsureSuccessStatusCode();
                long total = resp.Content.Headers.ContentLength ?? -1;
                await using var netStream = await resp.Content.ReadAsStreamAsync();
                await using var fs = new FileStream(tempZip, FileMode.Create, FileAccess.Write, FileShare.None, 81920, true);

                var buf = new byte[81920];
                long readTotal = 0;
                var sw = Stopwatch.StartNew();
                int read;
                while ((read = await netStream.ReadAsync(buf)) > 0)
                {
                    await fs.WriteAsync(buf.AsMemory(0, read));
                    readTotal += read;
                    if (total > 0)
                    {
                        double pct = (double)readTotal / total;
                        double mb = readTotal / 1048576.0;
                        double totMb = total / 1048576.0;
                        double speed = sw.Elapsed.TotalSeconds > 0.2 ? mb / sw.Elapsed.TotalSeconds : 0;
                        SetProgress(pct * 0.78);
                        _lblStatus.Text = $"Скачивание: {mb:F1} / {totMb:F1} МБ ({pct * 100:F0}%) · {speed:F1} МБ/с";
                    }
                }
            }

            _lblStatus.Text = "Останавливаем старый агент...";
            SetProgress(0.82);
            foreach (var p in Process.GetProcessesByName("PCMonitorAgent"))
            {
                try { p.Kill(); p.WaitForExit(3000); } catch { }
                finally { p.Dispose(); }
            }
            await Task.Delay(350);

            _lblStatus.Text = "Распаковываем обновление (настройки сохраняются)...";
            SetProgress(0.88);
            if (Directory.Exists(tempExtract)) Directory.Delete(tempExtract, true);
            ZipFile.ExtractToDirectory(tempZip, tempExtract, true);

            // Detect PCMonitorAgent.exe (and auto-unwrap nested ZIP if uploaded straight from GitHub Actions Artifacts)
            var exeInside = Directory.GetFiles(tempExtract, "PCMonitorAgent.exe", SearchOption.AllDirectories).FirstOrDefault();
            if (string.IsNullOrEmpty(exeInside))
            {
                var nestedZip = Directory.GetFiles(tempExtract, "*.zip", SearchOption.AllDirectories).FirstOrDefault();
                if (!string.IsNullOrEmpty(nestedZip))
                {
                    string nestedDir = Path.Combine(tempExtract, "_nested");
                    ZipFile.ExtractToDirectory(nestedZip, nestedDir, true);
                    exeInside = Directory.GetFiles(nestedDir, "PCMonitorAgent.exe", SearchOption.AllDirectories).FirstOrDefault();
                }
            }

            if (string.IsNullOrEmpty(exeInside))
            {
                throw new InvalidOperationException("Внутри архива не найден PCMonitorAgent.exe — проверь файл в GitHub Release.");
            }

            string sourceDir = Path.GetDirectoryName(exeInside)!;
            CopyPreservingUserFiles(sourceDir, _appDir);
            File.WriteAllText(_versionFile, _latestTag);

            try { File.Delete(tempZip); } catch { }
            try { Directory.Delete(tempExtract, true); } catch { }

            SetProgress(1.0);
            RefreshInstalledState();
            _lblVersionBadge.Text = $"✓ {_installedVersion} (актуально)";
            _btnPrimary.Text = "▶ Запустить BentoRig";
            _btnPrimary.BackColor = AccentGreen;
            _lblStatus.Text = $"Успешно установлено ({_latestTag})!";

            if (_chkAutoLaunch.Checked) LaunchAgent();
        }
        catch (Exception ex)
        {
            _lblStatus.Text = $"Ошибка обновления: {ex.Message}";
            SetProgress(0);
        }
        finally
        {
            _isBusy = false;
            _btnPrimary.Enabled = true;
            _btnCheckAgain.Enabled = true;
            RefreshInstalledState();
        }
    }

    private static void CopyPreservingUserFiles(string srcDir, string dstDir)
    {
        Directory.CreateDirectory(dstDir);
        var preserve = new HashSet<string>(StringComparer.OrdinalIgnoreCase) { "config.json", "wallpaper.img" };

        foreach (var file in Directory.GetFiles(srcDir, "*", SearchOption.AllDirectories))
        {
            string rel = Path.GetRelativePath(srcDir, file);
            string target = Path.Combine(dstDir, rel);
            if (preserve.Contains(Path.GetFileName(target)) && File.Exists(target)) continue;
            Directory.CreateDirectory(Path.GetDirectoryName(target)!);
            File.Copy(file, target, true);
        }
    }

    private void LaunchAgent()
    {
        string exe = FindAgentExe();
        if (string.IsNullOrEmpty(exe))
        {
            _lblStatus.Text = "Агент ещё не установлен — нажми «Установить BentoRig».";
            return;
        }
        try
        {
            Process.Start(new ProcessStartInfo(exe)
            {
                WorkingDirectory = Path.GetDirectoryName(exe)!,
                UseShellExecute = true
            });
            _lblStatus.Text = "BentoRig запущен! Иконка в трее, студия: http://127.0.0.1:8765";
        }
        catch (Exception ex)
        {
            _lblStatus.Text = $"Не удалось запустить: {ex.Message}";
        }
    }

    private async Task InstallApkViaAdbAsync()
    {
        string adb = Directory.GetFiles(_appDir, "adb.exe", SearchOption.AllDirectories).FirstOrDefault() ?? "";
        string apk = Directory.GetFiles(_appDir, "*.apk", SearchOption.AllDirectories).FirstOrDefault() ?? "";
        if (string.IsNullOrEmpty(adb) || string.IsNullOrEmpty(apk))
        {
            _lblStatus.Text = "Сначала установи BentoRig — внутри есть adb.exe и APK.";
            return;
        }
        _lblStatus.Text = "Устанавливаем APK на Android по USB...";
        try
        {
            var psi = new ProcessStartInfo(adb, $"install -r \"{apk}\"")
            {
                RedirectStandardOutput = true,
                RedirectStandardError = true,
                UseShellExecute = false,
                CreateNoWindow = true
            };
            using var p = Process.Start(psi)!;
            string stdout = await p.StandardOutput.ReadToEndAsync();
            string stderr = await p.StandardError.ReadToEndAsync();
            await p.WaitForExitAsync();
            string combined = (stdout + "\n" + stderr).Trim();
            if (combined.Contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE", StringComparison.OrdinalIgnoreCase))
            {
                Process.Start(new ProcessStartInfo(adb, "uninstall com.pcmonitor.usb") { CreateNoWindow = true, UseShellExecute = false })?.WaitForExit(5000);
                using var p2 = Process.Start(psi)!;
                await p2.WaitForExitAsync();
                _lblStatus.Text = p2.ExitCode == 0 ? "✓ APK переустановлен по USB!" : "Ошибка установки APK — проверь отладку по USB.";
            }
            else
            {
                _lblStatus.Text = p.ExitCode == 0 ? "✓ APK обновлён на телефоне по USB!" : $"ADB: {combined.Split('\n').FirstOrDefault()}";
            }
        }
        catch (Exception ex) { _lblStatus.Text = $"Ошибка ADB: {ex.Message}"; }
    }

    private void LaunchPawnIoInstaller()
    {
        string pawn = Directory.GetFiles(_appDir, "*PawnIO*.exe", SearchOption.AllDirectories).FirstOrDefault() ?? "";
        if (string.IsNullOrEmpty(pawn))
        {
            OpenShell("https://github.com/namazso/PawnIO.Setup/releases");
            return;
        }
        OpenShell(pawn);
    }

    private void SetProgress(double ratio)
    {
        ratio = Math.Clamp(ratio, 0.0, 1.0);
        _progressFill.Width = (int)Math.Round(_progressTrack.Width * ratio);
    }

    private static string FormatChangelog(string md)
    {
        var lines = md.Replace("\r\n", "\n").Split('\n');
        var clean = new List<string>(lines.Length);
        foreach (var raw in lines)
        {
            var l = raw.TrimEnd();
            if (l == "---") { clean.Add("────────────────────────────────────"); continue; }
            l = l.Replace("**", "").Replace("`", "");
            if (l.StartsWith("### ")) l = l[4..];
            else if (l.StartsWith("## ")) l = l[3..];
            else if (l.StartsWith("# ")) l = l[2..];
            else if (l.StartsWith("- ")) l = "• " + l[2..];
            else if (l.StartsWith("  - ")) l = "    ◦ " + l[4..];
            clean.Add(l);
        }
        return string.Join(Environment.NewLine, clean);
    }

    private static void OpenShell(string target)
    {
        try { Process.Start(new ProcessStartInfo(target) { UseShellExecute = true }); } catch { }
    }
}
