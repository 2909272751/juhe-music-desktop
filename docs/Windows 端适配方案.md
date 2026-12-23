# 聚合音乐 · Windows 端适配方案（v0.1.0）

> 目标：把 Android 版「聚合音乐」（`com.wxmusic.app`，v2.2.10/2.2.11 能力，仓库 `2909272751/wxmusic-player`）的搜索 / 播放 / 歌词 / 曲库 / 设置 / 凝光进度条 / 玻璃视觉搬到 Windows 桌面端，**最大程度复用 Android 工程的 Kotlin 逻辑**。
> 工程位置：`C:\实用软件开发\电脑软件\桌面应用\聚合音乐桌面版\`（按《目录规范》放在「电脑软件\桌面应用\」下，独立工程，不改动 Android 仓库）。

## 1. 技术选型

| 方案 | 复用 Android 代码 | 音频 | UI 复刻 | 体积/构建 | 结论 |
| --- | --- | --- | --- | --- | --- |
| **Kotlin/JVM + Compose Multiplatform Desktop（选用）** | ★★★ 直接拷贝 `core/`、`data/`、`ui/` 的 Kotlin 文件，改少量 Android API | VLCJ（libvlc 3.0.21 便携版） | ★★★ 同一套 Compose 代码（Theme / 玻璃 / 凝光进度条 / 播放页 / 设置折叠卡） | 约 130 MB zip（自带精简 JRE + VLC） | **推荐** |
| Tauri + Web 前端 | ✗ 需用 TS/Rust 重写全部逻辑与 UI | WebView `<audio>` 受限（无 FLAC 级 QMC 解密） | 重写 | 小 | 否 |
| Electron + Web | ✗ 同上 | Chromium 音频 | 重写 | 大 | 否 |
| Flutter Desktop | ✗ Dart 重写 | 需插件 | 重写 | 中 | 否 |

选用 Compose Multiplatform 1.7.3（与 Android 的 Compose 1.7 / Kotlin 2.0.21 对齐），JVM 17。工程结构：

```
聚合音乐桌面版/
├─ src/main/kotlin/com/wxmusic/
│  ├─ app/core/       ← 直接复用 Android core/（24 个文件，零改动或仅 Base64）
│  ├─ app/data/       ← 复用 ApiClient/Http/KuwoClient/PointLedger/QqClient/RecommendRepository/SearchRepository/DiscoverRepository
│  │                     桌面专属：AppPaths、SettingsStore(JSON)、QqAccount(AES-GCM)、QqLogin、LibraryStore、PlaybackStore、
│  │                     MediaProxy、DownloadManager
│  ├─ app/player/     ← AudioEngine 接口 + VlcAudioEngine（VLCJ）+ PlaybackController（1:1 移植 Android 状态机）
│  ├─ app/ui/         ← 复用 Theme / AmbientMotion / ColorOSProgress / Components / SongRow / SearchWidgets / SearchPage /
│  │                     SearchController / QueueSheet / PlayerUi / SettingsPage / LibraryPage / Details / DiscoverCards /
│  │                     QqLoginDialog；桌面重写 Glass（静态玻璃+Skia 噪点）、CoverArt（Skia 加载+主色调）
│  ├─ app/WxApp.kt    ← 全局单例容器（对应 Android Application）
│  └─ desktop/        ← Main.kt（窗口/AppRoot/BottomNav）、AppInfo.kt
├─ src/test/kotlin/   ← 离线/联网冒烟测试（SmokeTest、ControllerSmokeTest、ProxyNetTest）
├─ scripts/           ← build.ps1（Gradle → fat jar → jlink → 启动器 → dist）、launcher/JuheMusicLauncher.cs
├─ runtime/vlc-3.0.21 ← VLC 3.0.21 便携运行时（libvlc.dll / libvlccore.dll / plugins）
├─ dist/              ← JuheMusic-0.1.0-win-x64/ 与 .zip
└─ docs/              ← 本文档 + screenshots/
```

## 2. 模块复用清单（Android → 桌面）

| Android 文件 | 桌面处理 | 说明 |
| --- | --- | --- |
| core/Models、ApiModels、ApiCodec、DiscoverModels、Lrc、MediaCachePolicy、PlaybackNav、PlaybackSnapshot、PointStats、QmcCrypto、QqArtistPager、QqCodec、QqDiscoverCodec、QqSearchPool、QqSign、RecommendLogic、RecommendSources、SearchLogic、SheetMotion、StretchOverscroll、Text、UiCadence、UrlCodec、BgPolicy、MediaExtrasCodec | **原样拷贝** | 纯 Kotlin，零改动 |
| core/PlayLatency、Startup | 不拷贝（Android 时钟/日志）；`TrackError` 单独复制到 core/TrackError.kt | 桌面用 `System.nanoTime()` |
| data/ApiClient、Http、KuwoClient、PointLedger、RecommendRepository、SearchRepository、DiscoverRepository | **原样拷贝** | 仅依赖 OkHttp / 协程 / serialization |
| data/QqClient | 拷贝 + 1 处替换：`android.util.Base64` → `java.util.Base64.getMimeDecoder()` | 其余一致（zzc 签名 / 搜索池 / vkey / 母带 AI00） |
| data/SettingsStore | **重写为 JSON**（`%APPDATA%\JuheMusicDesktop\settings.json`） | 字段与 Android AppSettings 完全一致（apiKey、defaultSource、defaultQuality、downloadQuality、preferLocal、lyricFontScale、refinedLyrics、smartContinue、searchHistory、sourceOrder、enabledSources、perfMode、maxCacheMb、gesturesEnabled） |
| data/QqAccount、QqLogin | 重写持久化（本机随机 256-bit 密钥 AES-GCM 存 `qq_account.json`）；扫码/轮询流程与 Android 一致 | 支持 QQ/微信扫码 + 粘贴 Cookie + 导出 Cookie |
| data/LibraryStore | 重写存储（`library.json`，下载目录 `%USERPROFILE%\Music\聚合音乐\`） | 入库记录、本地歌单、封面缓存、本地扫描 |
| data/PlaybackStore、HistoryStore | 重写存储（`playback_state.json`、`recent_plays.json`、`history.json`） | 断点续播 / 最近播放 / 听歌历史 |
| data/MediaHttpFactory（ExoPlayer DataSource / QMC 解密 / 缓存） | **MediaProxy**：本地回环 HTTP 代理（127.0.0.1 随机端口） | 注入 Referer（B站/网易云/QQ）、QMC 按偏移实时解密、明文边播边缓存（LRU ≤ maxCacheMb）、Range 透传 |
| data/DownloadManager | 重写为桌面下载器（无 MediaStore/通知栏） | 明文 Range 断点续传；QMC 母带整文件 `QmcCrypto.decryptAll` 存 FLAC；并发 2；暂停/继续/取消/重试/换音质 |
| player/PlaybackController（Media3） | **1:1 移植状态机**（队列/洗牌/解析缓存 240s/歌词 1h/本地优先/降级/重试/智能续播/断点/历史） | 播放输出改为 `AudioEngine` 接口 |
| player/PlaybackService（MediaSession/通知） | 暂不做 | 后续可接 SMTC / 系统媒体键（见里程碑 M4） |
| ui/Theme、AmbientMotion、ColorOSProgress、Components、SongRow、SearchWidgets、SearchPage、SearchController、QueueSheet、PlayerUi、SettingsPage、LibraryPage、Details、DiscoverCards、QqLoginDialog | **拷贝后机械适配**：去掉 lifecycle/haptic/insets/Coil/LocalConfiguration，`haze` 换静态玻璃，封面换 `CoverLoader`/`RemoteImage` | 交互、文案、视觉与 Android v2.2.10 一致 |
| ui/Glass | 重写为静态玻璃 + Skia 生成的噪点平铺 | 桌面没有 Haze backdrop blur；播放页背景用 Skia 高斯模糊 |
| ui/StretchOverscroll | 拷贝（触觉空实现） | rubber-band 拉扯保留 |

## 3. 音频播放选型

- **VLCJ 4.8.3 + libvlc 3.0.21 便携版**（`runtime/vlc-3.0.21`，MIT/LGPL）：支持 MP3 / FLAC / OGG / M4A / WAV，纯音频 `AudioPlayerComponent`（无窗口）。
- 播放链路：`PlaybackController → MediaProxy(127.0.0.1) → CDN`。
  - 明文直链：代理透传 Range、注入 Referer、边播边缓存；
  - 酷我 臻品母带/全景声（.mflac QMC）：代理按文件偏移 `QmcCrypto.cipherFromEkey + QmcCipher.decrypt` 实时解密成 FLAC 流；
  - QQ 账号音源：vkey 直链（明文 flac/ogg/mp3）同样走代理；
  - 本地已下载文件：直接 file 路径播放（0 积分）。
- 启动器 `JuheMusic.exe`（C# WinForms 子系统，csc 编译）→ `runtime\bin\javaw.exe -jar app\app.jar`，无控制台窗口。
- 媒体键 / SMTC 系统媒体卡：**M4 待做**（需要 JNA 调 `SystemMediaTransportControls` 或 WinRT 互操作）。

## 4. 关键桌面适配点

1. **数据目录**：`%APPDATA%\JuheMusicDesktop\`（可用 `-Dwxmusic.home` 覆盖）；下载目录 `%USERPROFILE%\Music\聚合音乐\`；缓存 `cache\media_cache`、`covers\`、`cache\wx_cache\lyrics`。
2. **临时目录**：Skiko / JNA 会把本地库解压到 `java.io.tmpdir` / `skiko.data.path` / `jna.tmpdir`，默认 `%TEMP%` 在受限环境会失败；`AppPaths.prepareProcessDirs()` 在 `main()` 最开头统一指到数据目录下 `tmp\`（含 skiko 子目录），`runApp` 也以 `-D` 传入。
3. **敏感信息**：API Key 仅保存在本机 `settings.json`（未填写时在线搜索/解析不可用并引导去设置）；QQ 凭据 AES-GCM 加密存 `qq_account.json`；不写入日志、不入库、不硬编码。
4. **窗口**：默认 1180×800，最小 900×600；内容区宽屏居中限宽 920dp；高 DPI 由 Compose/Skiko 处理（本机 125% 缩放验证正常）。
5. **构建工具链**：JDK 17 + Gradle 8.7（`开发工具链\.android_build_tools`），缓存 `_cache\gradle-home`；`scripts\build.ps1` 自动定位、不写死路径（UTF-8 BOM）。
   - 说明：本机 JDK 17 的 `jpackage.exe` 不可用（连最小示例都报 NPE），故改用 `jlink` 精简运行时 + 自写 C# 启动器；`compose.desktop` 的 `createDistributable` 因中文路径 argfile 编码问题失败，同样由脚本替代。

## 5. 里程碑

| 阶段 | 内容 | 状态 |
| --- | --- | --- |
| **M0 调研与选型** | 读 Android 工程 core/data/player/ui/docs；选型；目录与方案 | ✅ 完成 |
| **M1 MVP** | API Key 配置 → 搜索（自动/单源/QQ账号）→ 选源播放 → 队列/上一首/下一首/播放模式 → 凝光进度条拖动 seek → 歌词（逐行/沉浸/全屏）→ 设置（音源管理/默认音源/默认播放与下载音质/智能续播/手势/歌词外观/积分统计/缓存/性能模式/关于）→ 本地持久化 → 入库/本地曲库/歌单/下载/详情页（专辑/歌单/歌手）→ QQ 账号扫码/Cookie 登录 → 断点续播 | ✅ 已完成（v0.1.0） |
| **M2 动效与视觉打磨** | 迷你条上滑跟手展开、下拉收起 0.92/420、弹簧转场、凝光 60fps 活的光、性能模式降级、宽屏双栏布局（可选） | ✅ 随 M1 一并移植（与 Android 同代码） |
| **M3 系统集成** | 系统媒体键、Windows SMTC 媒体卡（封面/标题/歌手/进度/播放暂停/上下首/拖动 seek）、托盘图标与菜单（含关闭窗口最小化到托盘）、应用图标（手机同款自适应图标） | ✅ v0.2.0 已完成（任务栏缩略图按钮/开机自启/单实例仍待做） |
| **M4 打包与发布** | Inno Setup 安装包（简体中文、当前用户安装、开始菜单/桌面快捷方式/卸载）、绿色版 zip、应用图标；自动更新/代码签名待做 | ✅ 安装包已完成（v0.2.0） |

## 6. 风险与对策

| 风险 | 说明 | 对策 |
| --- | --- | --- |
| 无真实 API Key 验证在线搜索 | 本次环境没有可用 Key（Key 属敏感信息，不写入代码/文档），在线「搜索→解析→播放」链路未做真实联调 | 代码复用 Android 已真机验证的 ApiClient/SearchRepository/QqClient；MediaProxy+VLC 已用公网公开 MP3/FLAC 验证；本地曲库全链路已验证。请用户在「设置 → 万象数据 API Key」填入自己的 Key 后实测搜索播放 |
| QQ 登录/母带解密 | 扫码与 vkey 需真实账号；QMC 解密逻辑复用 Android 已验证的 QmcCrypto | 同上，代码路径一致；建议用真实账号冒烟一次 |
| 大文件母带（~200MB）解密内存 | `QmcCrypto.decryptAll` 需整文件 ByteArray | 桌面 JVM 堆 1g 足够；后续可改流式边下边解密 |
| VLC 许可 | libvlc 为 LGPL-2.1+，随包分发需保留许可证与可替换性 | dist 内保留 `vlc-3.0.21/` 目录（可整体替换），说明文件标注 |
| 实时背景模糊（Haze） | 桌面端用静态玻璃 + 高斯模糊封面替代 | 观感接近；后续可评估 Skia backdrop blur |
| Windows 受限环境临时目录 | Skiko/JNA 解压失败 | 已在 `main()` 最早处重定向到数据目录 `tmp\` |
