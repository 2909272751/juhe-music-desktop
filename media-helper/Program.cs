using System;
using System.IO;
using System.Text;
using System.Threading;
using System.Windows.Forms;
using Windows.Media;
using Windows.Media.Playback;
using Windows.Storage.Streams;

// 聚合音乐 · Windows 媒体会话助手：
// - 通过 MediaPlayer 建立一个系统媒体会话（SMTC）：Windows 11 媒体弹层 / 锁屏 / 音量浮层的媒体卡、硬件媒体键均由它驱动
// - 与主程序（Java）用 stdin/stdout 行协议通信（UTF-8）：
//   Java → 助手： META / STATUS / POS / CAPS / SHUFFLE / REPEAT / ENABLE / QUIT
//   助手 → Java： READY / BUTTON <Play|Pause|Next|Previous|Stop> / SEEK <ms> / SHUFFLE_REQ <0|1> / REPEAT_REQ <mode> / ERROR <msg>
// - 父进程退出（stdin 关闭）时自动退出；--smoke 模式用于构建时自检（初始化后 1.5 秒退出）
static class Program
{
    static MediaPlayer mp;
    static SystemMediaTransportControls smtc;
    static Form hidden;
    static readonly object outLock = new object();
    static long durationMs = 0;
    static long positionMs = 0;

    [STAThread]
    static int Main(string[] args)
    {
        bool smoke = Array.IndexOf(args, "--smoke") >= 0;
        Application.EnableVisualStyles();
        hidden = new Form
        {
            ShowInTaskbar = false,
            FormBorderStyle = FormBorderStyle.None,
            StartPosition = FormStartPosition.Manual,
            Location = new System.Drawing.Point(-32000, -32000),
            Size = new System.Drawing.Size(1, 1),
            Opacity = 0
        };
        hidden.Load += (s, e) =>
        {
            try
            {
                mp = new MediaPlayer();
                try { mp.CommandManager.IsEnabled = false; } catch { }
                smtc = mp.SystemMediaTransportControls;
                smtc.IsEnabled = true;
                smtc.IsPlayEnabled = true;
                smtc.IsPauseEnabled = true;
                smtc.IsNextEnabled = false;
                smtc.IsPreviousEnabled = false;
                smtc.IsStopEnabled = false;
                smtc.PlaybackStatus = MediaPlaybackStatus.Closed;
                smtc.DisplayUpdater.Type = MediaPlaybackType.Music;
                smtc.ButtonPressed += (ss, ee) => Emit("BUTTON\t" + ee.Button);
                smtc.PlaybackPositionChangeRequested += (ss, ee) =>
                    Emit("SEEK\t" + (long)ee.RequestedPlaybackPosition.TotalMilliseconds);
                smtc.ShuffleEnabledChangeRequested += (ss, ee) => Emit("SHUFFLE_REQ\t" + (ee.RequestedShuffleEnabled ? 1 : 0));
                smtc.AutoRepeatModeChangeRequested += (ss, ee) => Emit("REPEAT_REQ\t" + ((int)ee.RequestedAutoRepeatMode));
                Emit("READY");
            }
            catch (Exception ex)
            {
                Emit("ERROR\t" + OneLine(ex.Message));
                if (smoke) { Application.Exit(); }
            }
            if (smoke)
            {
                var t = new System.Windows.Forms.Timer { Interval = 1500 };
                t.Tick += (ss, ee) => { t.Stop(); Application.Exit(); };
                t.Start();
                return;
            }
            var reader = new Thread(() =>
            {
                try
                {
                    string line;
                    var stdin = new StreamReader(Console.OpenStandardInput(), new UTF8Encoding(false));
                    while ((line = stdin.ReadLine()) != null)
                    {
                        var cmd = line;
                        try { hidden.BeginInvoke((Action)(() => Handle(cmd))); } catch { }
                    }
                }
                catch { }
                try { hidden.BeginInvoke((Action)(() => Application.Exit())); } catch { }
            });
            reader.IsBackground = true;
            reader.Start();
        };
        Application.Run(hidden);
        try { if (mp != null) mp.Dispose(); } catch { }
        return 0;
    }

    static string OneLine(string s)
    {
        if (s == null) return "";
        return s.Replace('\r', ' ').Replace('\n', ' ').Replace('\t', ' ');
    }

    static void Emit(string line)
    {
        try
        {
            lock (outLock)
            {
                var stdout = Console.OpenStandardOutput();
                var bytes = Encoding.UTF8.GetBytes(line + "\n");
                stdout.Write(bytes, 0, bytes.Length);
                stdout.Flush();
            }
        }
        catch { }
    }

    static string UnB64(string s)
    {
        if (string.IsNullOrEmpty(s)) return "";
        try { return Encoding.UTF8.GetString(Convert.FromBase64String(s)); } catch { return ""; }
    }

    static void Handle(string line)
    {
        try
        {
            var parts = line.Split('\t');
            switch (parts[0])
            {
                case "META":
                {
                    var title = UnB64(parts.Length > 1 ? parts[1] : "");
                    var artist = UnB64(parts.Length > 2 ? parts[2] : "");
                    var album = UnB64(parts.Length > 3 ? parts[3] : "");
                    var cover = parts.Length > 4 ? parts[4] : "";
                    var music = smtc.DisplayUpdater.MusicProperties;
                    music.Title = title;
                    music.Artist = artist;
                    music.AlbumTitle = album;
                    smtc.DisplayUpdater.Type = MediaPlaybackType.Music;
                    SetThumbnail(cover);
                    smtc.DisplayUpdater.Update();
                    break;
                }
                case "STATUS":
                {
                    var st = parts.Length > 1 ? parts[1] : "closed";
                    switch (st)
                    {
                        case "playing": smtc.PlaybackStatus = MediaPlaybackStatus.Playing; break;
                        case "paused": smtc.PlaybackStatus = MediaPlaybackStatus.Paused; break;
                        case "stopped": smtc.PlaybackStatus = MediaPlaybackStatus.Stopped; break;
                        default: smtc.PlaybackStatus = MediaPlaybackStatus.Closed; break;
                    }
                    break;
                }
                case "POS":
                {
                    long pos = parts.Length > 1 ? ParseLong(parts[1]) : 0;
                    long dur = parts.Length > 2 ? ParseLong(parts[2]) : 0;
                    positionMs = pos; durationMs = dur;
                    try
                    {
                        smtc.UpdateTimelineProperties(new SystemMediaTransportControlsTimelineProperties
                        {
                            StartTime = TimeSpan.Zero,
                            MinSeekTime = TimeSpan.Zero,
                            Position = TimeSpan.FromMilliseconds(Math.Max(0, pos)),
                            MaxSeekTime = TimeSpan.FromMilliseconds(Math.Max(0, dur)),
                            EndTime = TimeSpan.FromMilliseconds(Math.Max(0, dur))
                        });
                    }
                    catch { }
                    break;
                }
                case "CAPS":
                {
                    smtc.IsPlayEnabled = parts.Length > 1 && parts[1] == "1";
                    smtc.IsPauseEnabled = parts.Length > 2 && parts[2] == "1";
                    smtc.IsNextEnabled = parts.Length > 3 && parts[3] == "1";
                    smtc.IsPreviousEnabled = parts.Length > 4 && parts[4] == "1";
                    break;
                }
                case "SHUFFLE":
                {
                    smtc.ShuffleEnabled = parts.Length > 1 && parts[1] == "1";
                    break;
                }
                case "REPEAT":
                {
                    var mode = parts.Length > 1 ? parts[1] : "none";
                    smtc.AutoRepeatMode = mode == "track" ? MediaPlaybackAutoRepeatMode.Track
                        : mode == "list" ? MediaPlaybackAutoRepeatMode.List
                        : MediaPlaybackAutoRepeatMode.None;
                    break;
                }
                case "ENABLE":
                {
                    smtc.IsEnabled = parts.Length > 1 && parts[1] == "1";
                    break;
                }
                case "QUIT":
                    Application.Exit();
                    break;
            }
        }
        catch (Exception ex)
        {
            Emit("ERROR\t" + OneLine(ex.Message));
        }
    }

    static long ParseLong(string s)
    {
        long v;
        return long.TryParse(s, out v) ? v : 0;
    }

    static void SetThumbnail(string path)
    {
        try
        {
            if (string.IsNullOrEmpty(path) || !File.Exists(path))
            {
                smtc.DisplayUpdater.Thumbnail = null;
                return;
            }
            // 本地文件封面：直接按 file:// URI 创建缩略图引用（避免 WinRT 异步 API 需要 Windows 联合元数据）
            var full = Path.GetFullPath(path);
            var uri = new Uri(full);
            smtc.DisplayUpdater.Thumbnail = RandomAccessStreamReference.CreateFromUri(uri);
        }
        catch
        {
            smtc.DisplayUpdater.Thumbnail = null;
        }
    }
}
