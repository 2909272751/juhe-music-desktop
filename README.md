# 聚合音乐（Juhe Music）· Windows 桌面版

Android 版「聚合音乐」（`com.wxmusic.app` / `2909272751/wxmusic-player`，v2.2.10 能力）的 Windows 桌面移植：**Kotlin + Compose Multiplatform Desktop**，直接复用 Android 工程的 `core/` 与 `data/` Kotlin 逻辑与 Compose 界面，音频播放用 **VLCJ（libvlc 3.0.21 便携版）**，媒体请求走本机回环 **MediaProxy**（注入 Referer / QMC 母带实时解密 / 边播边缓存）。

当前版本：**v0.3.0（同步 Android v2.2.25）**

> 仅供学习与技术交流。API Key 与 QQ 登录 Cookie 仅保存在本机（`%APPDATA%\JuheMusicDesktop\`），不写入日志、不上传；请自行配置你自己的 API Key，支持正版音乐。

## 功能（与 Android v2.2.10 对齐）

- **多音源搜索**：自动 / 酷我 / 网易云 / 咪咕 / JOOX / 酷狗 / 汽水 / B站 / QQ音乐（维护）/ 官方「QQ账号」直连（0 积分，需登录）；单曲 / 专辑 / 歌单 / 歌手四分段（QQ 账号走官方 desktop search_type 1/2/3）；先匹配我的歌单（0 积分）；QQ 结果翻页「加载更多」。
- **在线播放**：7 档音质（臻品母带 / 全景声 / Hi-Res / FLAC / OGG640 / 320K / 128K）按可用性自动降级；酷我母带/全景声 QMC 加密流实时解密；解析缓存 240s、歌词缓存 1h；边播边缓存（上限可设 128MB–2GB）。
- **播放控制**：队列（顺序 / 单曲循环 / 随机）、上一首（>3s 先回开头）、下一首、播放模式循环、倍速（1.0/1.25/1.5/2/0.75/0.5）、音量；失败自动重试/降级/候选同名源切换。
- **播放页**：迷你条（上滑跟手展开、点击展开、凝光进度条可拖动 seek）→ 全屏播放页（下拉收起阈值 0.92 / 420px/s、上滑切歌词、封面/歌词切换、音质胶囊 + 7 档音质弹层、队列抽屉、音量、倍速、沉浸/逐行歌词、全屏歌词）。
- **歌词**：逐行锚点居中 + 手动滚动暂离 3s 自动回归；沉浸式（上一句 / 当前句大字 / 下一句 + 句内进度）；迷你条歌词行。
- **本地曲库**：置顶系统歌单「我的歌单」（收藏 = 加入我的歌单；旧入库记录自动迁入）、本地文件（`%USERPROFILE%\Music\聚合音乐\` + 下载目录扫描）、本地歌单（新建/重命名/合并/删除、长按或右键歌单卡片弹出菜单、歌单内长按或右键歌曲行进入多选删除）、下载任务（排队/解析/下载/暂停/继续/取消/重试/换音质/清除）。
- **QQ 音乐账号**：设置内扫码（QQ / 微信）或粘贴 Cookie 登录（v0.2.1 修复设置页按钮无响应）；本机 AES-GCM 加密保存；过期自动刷新；导出/复制 Cookie。
- **设置**：13 个 ColorOS 风格折叠分组（万象数据 API Key、QQ 音乐账号、音源管理（启用/排序/默认）、默认播放音质、默认下载音质、播放手势、歌词与外观、智能续播、积分与统计、后台播放、缓存与存储、性能模式、关于）。
- **视觉**：墨黑 + 暖琥珀配色、静态液态玻璃（渐变/高光/噪点/描边）、ColorOS 17「凝光」进度条（60fps 连续进度 + 呼吸/速度拖尾/双流光/点击涟漪，性能模式降级）、ColorOS 弹性按压/弹簧转场、列表 rubber-band 拉扯。
- **持久化**：设置、QQ 凭据、曲库/歌单、播放快照（断点续播）、最近播放、听歌历史、积分统计、逐曲首选音质、缓存。
- **Windows 系统集成**（v0.2.0）：托盘图标（悬停显示歌曲、菜单控制播放/上一首/下一首/退出、双击恢复窗口、可设关闭窗口最小化到托盘）· Windows 媒体卡（SMTC：封面/标题/歌手/进度/播放暂停/上下首/拖动进度）· 硬件媒体键 · 应用内快捷键（空格播放暂停、←/→ ±5 秒）。
- **应用图标**：与手机端同一套自适应图标（深蓝渐变 + 声波 + 音符），用于窗口/任务栏/托盘/exe/安装包。

## 下载

最新发布：**[v0.3.0](https://github.com/2909272751/juhe-music-desktop/releases/tag/v0.3.0)**

- `JuheMusic-0.3.0-win-x64.zip`（绿色版，86 MB）
- `JuheMusic-Setup-0.3.0.exe`（安装包，71 MB）

仓库：https://github.com/2909272751/juhe-music-desktop

## 运行

**绿色版（推荐，已验证）**：解压 `dist\JuheMusic-0.3.0-win-x64.zip`（86 MB）：
- 直接双击 `JuheMusic.exe` 即可使用（自带精简 JRE 与 VLC 运行时，无需安装 Java/VLC）；
- 想要快捷方式/卸载项：在该目录右键 `install.ps1` → 使用 PowerShell 运行（复制到 `%LOCALAPPDATA%\Programs\JuheMusic`、创建开始菜单与桌面快捷方式、注册「应用和功能」卸载项）；卸载运行 `uninstall.ps1`。

**安装版**：`dist\JuheMusic-Setup-0.3.0.exe`（Inno Setup，简体中文，默认当前用户目录）。本开发环境禁止写入 `%LOCALAPPDATA%\Programs` 与卸载注册表项，静默安装在开发机被系统拒绝（最小空白 Inno 包同样复现），请在正常桌面双击安装。

> 体积说明：Windows 端需要自带 Java 运行时（68 MB）、Compose/Skia 库（app.jar 44 MB）与 VLC 解码运行时（50 MB），因此比 Android 3 MB 的 APK 大得多；已剔除未使用图标与视频编解码插件（详见 docs/验证记录.md）。

**开发运行**：

```powershell
powershell -ExecutionPolicy Bypass -File scripts\build.ps1          # 构建 + 测试 + 打包到 dist\
# 或直接用 Gradle
gradle runApp                                                        # 数据目录 build/dev-home；可加 -Ptab=2 -Pdemo=1 调试
gradle smokeTest controllerSmokeTest proxyNetTest                   # 离线 / 离线端到端 / 联网代理冒烟
```

首次启动：设置 → 万象数据 API Key 填写你自己的 `sk-` 开头的 Key 并「验证 Key」；或设置 → QQ 音乐账号 扫码/Cookie 登录（0 积分官方源）。

## 数据位置

- 数据目录：`%APPDATA%\JuheMusicDesktop\`（`settings.json`、`qq_account.json`、`library.json`、`playback_state.json`、`recent_plays.json`、`history.json`、`point_stats.json`、`song_quality_prefs.json`、`covers\`、`cache\`、`tmp\`）
- 下载目录：`%USERPROFILE%\Music\聚合音乐\`

## 目录结构

```
src/main/kotlin/com/wxmusic/
├─ app/core/     复用 Android core/（纯 Kotlin：模型、ApiCodec、Lrc、QmcCrypto、QqCodec/QqSign/QqSearchPool、RecommendLogic、SheetMotion、Text、UiCadence…）
├─ app/data/     复用 Android data/（ApiClient、Http、KuwoClient、PointLedger、QqClient、Recommend/Search/DiscoverRepository）+ 桌面专属（AppPaths、SettingsStore、QqAccount、QqLogin、LibraryStore、PlaybackStore、MediaProxy、DownloadManager）
├─ app/player/   AudioEngine + VlcAudioEngine（VLCJ）+ PlaybackController（Android 状态机 1:1 移植）
├─ app/ui/       复用 Android ui/（Theme、ColorOSProgress、Components、SongRow、Search*、PlayerUi、QueueSheet、SettingsPage、LibraryPage、Details、DiscoverCards、QqLoginDialog…）+ 桌面重写 Glass、CoverArt
├─ app/WxApp.kt  全局单例容器
└─ desktop/      Main.kt（窗口 / AppRoot / BottomNav）、AppInfo.kt
src/test/kotlin/ 冒烟测试（SmokeTest / ControllerSmokeTest / ProxyNetTest）
scripts/         build.ps1（Gradle → fat jar → jlink → 启动器 → dist）、launcher/JuheMusicLauncher.cs
runtime/         VLC 3.0.21 便携运行时（不进 git）
dist/            JuheMusic-0.2.0-win-x64\、.zip 与 JuheMusic-Setup-0.2.0.exe
media-helper/    Windows 媒体会话助手（.NET Framework 4.8；SMTC 媒体卡与媒体键）
installer/       Inno Setup 安装包脚本（JuheMusic.iss）
resources/icon/  手机同款应用图标（渲染自 Android 自适应图标矢量）
docs/            Windows 端适配方案.md、screenshots/
```

## 文档

- [Windows 端适配方案](docs/Windows%20端适配方案.md)：选型对比、模块复用清单、音频/网络/存储方案、里程碑、风险与未验证项
- [验证记录](docs/验证记录.md)：冒烟测试、首次使用提示框实底可读性修复与实机截图验证
- 截图：`docs/screenshots/`（首页、设置、全屏播放页、曲库 + 迷你条、首次启动提示框）

## 致谢与许可

- 基于 Kotlin、Compose Multiplatform（Apache-2.0）、OkHttp（Apache-2.0）、kotlinx.serialization（Apache-2.0）、Skiko（Apache-2.0）、VLCJ（GPL-3.0，仅作绑定）与 VLC media player（LGPL-2.1+，随包分发便携运行时，可整体替换 `vlc-3.0.21\`）构建。
- 应用内所有音乐内容版权归各唱片公司与版权方所有，本项目不提供任何音频存储或分发。
