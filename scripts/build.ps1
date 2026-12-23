# 聚合音乐桌面版 · 构建脚本（Gradle → fat jar → 精简运行时 jlink → jpackage 应用镜像 → dist\）
# 用法：powershell -ExecutionPolicy Bypass -File scripts\build.ps1 [-SkipGradle] [-SkipTests]
param([switch]$SkipGradle, [switch]$SkipTests)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
Set-Location $root

# ---- 定位工具链（向上找工作区：含 开发工具链\.android_build_tools 或 .android_build_tools 的目录；不写死路径）----
$ws = $root
$bt = $null
while ($ws) {
    foreach ($cand in @((Join-Path $ws ".android_build_tools"), (Join-Path $ws "开发工具链\.android_build_tools"))) {
        if (-not $bt -and (Test-Path $cand)) { $t = (Get-Item $cand).Target; $bt = if ($t) { $t } else { $cand } }
    }
    if ($bt) { break }
    $parent = Split-Path -Parent $ws
    if ($parent -eq $ws) { break }
    $ws = $parent
}
if (-not $bt) { throw "找不到 .android_build_tools（工作区 开发工具链\.android_build_tools）" }
$jdkDir = Get-ChildItem -Path (Join-Path $bt "jdk17") -Directory | Sort-Object Name -Descending | Select-Object -First 1
$gradleDir = Get-ChildItem -Path (Join-Path $bt "gradle") -Directory | Sort-Object Name -Descending | Select-Object -First 1
$env:JAVA_HOME = $jdkDir.FullName
$env:PATH = "$($env:JAVA_HOME)\bin;$env:PATH"
if (-not $env:GRADLE_USER_HOME) {
    $cache = Join-Path $ws "_cache\gradle-home"
    if (Test-Path $cache) { $env:GRADLE_USER_HOME = $cache }
}

$version = (Select-String -Path (Join-Path $root "build.gradle") -Pattern '^version\s*=\s*"([^"]+)"').Matches[0].Groups[1].Value
$jar = Join-Path $root "build\libs\WxMusicDesktop-$version.jar"

if (-not $SkipGradle) {
    $gradle = Join-Path $gradleDir.FullName "bin\gradle.bat"
    $tmp = Join-Path $env:GRADLE_USER_HOME "..\gradle-tmp"
    New-Item -ItemType Directory -Force -Path $tmp | Out-Null
    $tasks = @("jar")
    if (-not $SkipTests) { $tasks += "smokeTest", "controllerSmokeTest" }
    Write-Host "== Gradle: $($tasks -join ', ')"
    & $gradle --no-daemon --console=plain "-Dorg.gradle.java.home=$($env:JAVA_HOME)" "-Djava.io.tmpdir=$tmp" @tasks
    if ($LASTEXITCODE -ne 0) { throw "Gradle 构建失败（exit $LASTEXITCODE）" }
}
if (-not (Test-Path $jar)) { throw "未找到 $jar" }

# ---- 1) jlink 精简运行时（不使用 argfile，避免中文路径编码问题）----
$stage = Join-Path $root "build\dist-stage"
if (Test-Path $stage) { Remove-Item -Recurse -Force $stage }
New-Item -ItemType Directory -Force -Path (Join-Path $stage "input") | Out-Null
Copy-Item -LiteralPath $jar -Destination (Join-Path $stage "input\app.jar")
Write-Host "== jlink runtime"
& (Join-Path $env:JAVA_HOME "bin\jlink.exe") --add-modules java.base,java.desktop,java.logging,jdk.crypto.ec,java.naming,java.prefs,jdk.unsupported,jdk.localedata --include-locales=en,zh --strip-debug --no-header-files --no-man-pages --output (Join-Path $stage "runtime")
if ($LASTEXITCODE -ne 0) { throw "jlink 失败" }

# ---- 2) 启动器 JuheMusic.exe（.NET Framework csc.exe 编译；本机 JDK 17 的 jpackage 不可用，改为自建启动器）----
$dist = Join-Path $root "dist"
$final = Join-Path $dist "JuheMusic-$version-win-x64"
if (Test-Path $final) { Remove-Item -Recurse -Force $final }
New-Item -ItemType Directory -Force -Path (Join-Path $final "app") | Out-Null
Copy-Item -LiteralPath $jar -Destination (Join-Path $final "app\app.jar")
Copy-Item -Recurse -Path (Join-Path $stage "runtime") -Destination (Join-Path $final "runtime")
$csc = @("$env:WINDIR\Microsoft.NET\Framework64\v4.0.30319\csc.exe", "$env:WINDIR\Microsoft.NET\Framework\v4.0.30319\csc.exe") | Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $csc) { throw "未找到 .NET Framework csc.exe，无法编译启动器" }
Write-Host "== csc launcher"
$exeOut = Join-Path $final "JuheMusic.exe"
$csSrc = Join-Path $root "scripts\launcher\JuheMusic.exe.manifest"
$ico = Join-Path $root "resources\icon\icon.ico"
$launcherCs = Join-Path $root "scripts\launcher\JuheMusicLauncher.cs"
& $csc /nologo /target:winexe /optimize+ "/win32icon:$ico" "/win32manifest:$csSrc" "/out:$exeOut" /r:System.Windows.Forms.dll "$launcherCs"
if ($LASTEXITCODE -ne 0) { throw "csc 失败" }

# ---- 2b) Windows 媒体会话助手（SMTC：系统媒体卡/硬件媒体键，.NET Framework 4.8）----
Write-Host "== media helper (SMTC)"
$dotnet = Get-Command dotnet -ErrorAction SilentlyContinue
if ($dotnet) {
    if (-not $env:NUGET_PACKAGES) { $env:NUGET_PACKAGES = Join-Path $ws "_cache\nuget-packages" }
    if (-not $env:DOTNET_CLI_HOME) { $env:DOTNET_CLI_HOME = Join-Path $ws "_cache\dotnet-home" }
    Push-Location (Join-Path $root "media-helper")
    try {
        & dotnet build -c Release -v q --nologo 2>&1 | Out-Host
        if ($LASTEXITCODE -ne 0) { throw "媒体助手构建失败（dotnet exit $LASTEXITCODE）" }
    } finally { Pop-Location }
    Copy-Item -LiteralPath (Join-Path $root "media-helper\bin\Release\net48\JuheMusic.Media.exe") -Destination (Join-Path $final "JuheMusic.Media.exe")
} else {
    Write-Warning "未找到 dotnet SDK，跳过媒体会话助手（系统媒体卡/硬件媒体键不可用）"
}

# ---- 3) 补齐 VLC 便携运行时与说明文件 ----
# VLC 便携运行时（只保留播放所需：libvlc.dll / libvlccore.dll / plugins / lua / locale）
$vlcSrc = Get-ChildItem -Path (Join-Path $root "runtime") -Directory -Filter "vlc-*" | Sort-Object Name -Descending | Select-Object -First 1
if ($vlcSrc) {
    $vlcDst = Join-Path $final $vlcSrc.Name
    New-Item -ItemType Directory -Force -Path $vlcDst | Out-Null
    Copy-Item (Join-Path $vlcSrc.FullName "libvlc.dll") $vlcDst
    Copy-Item (Join-Path $vlcSrc.FullName "libvlccore.dll") $vlcDst
    # 只复制纯音频播放所需插件目录（去掉 gui / video_output / video_filter / visualization / stream_out / access_output / text_renderer 等，显著瘦身）
    $keepPlugins = @("codec", "demux", "access", "audio_output", "audio_filter", "audio_mixer", "misc", "meta_engine", "packetizer", "stream_filter", "stream_extractor", "services_discovery", "control", "logger", "lua")
    New-Item -ItemType Directory -Force -Path (Join-Path $vlcDst "plugins") | Out-Null
    # 顶层文件：misc 目录下的 libmisc_* 之外，VLC 3 的 libvlc.dll 还需要根级 libaccess_http/demux_* 等 —— 顶层文件全部保留
    Get-ChildItem -Path (Join-Path $vlcSrc.FullName "plugins") -File -Filter "*.dll" | Copy-Item -Destination (Join-Path $vlcDst "plugins")
    foreach ($pd in $keepPlugins) {
        $src = Join-Path $vlcSrc.FullName "plugins\$pd"
        if (Test-Path $src) {
            Copy-Item -Recurse $src (Join-Path $vlcDst "plugins\$pd")
            # 去掉视频输出 / 可视化 / 字幕渲染插件
            # access 目录只保留本地文件/HTTP(S)/FTP 相关（去掉 smb/upnp/nfs/sftp/dvd 等网络发现与光盘访问）
            if ($pd -eq "access") {
                # 注意：必须保留 filesystem / http / https（本地文件与代理 HTTP 播放）
                Get-ChildItem -Path (Join-Path $vlcDst "plugins\access") -File -ErrorAction SilentlyContinue | Where-Object { $_.Name -match '^lib(smb|smb2|upnp|nfs|sftp|dvd|vcd|cdda|satip|live555|rtp|rtsp|udp|tcp|srt|rist|imem|screen|v4l2|dshow|avcapture|jack|oss|alsa|pulse|rar|zip|libarchive|bluray|dvb|sdp|mms|dcp|dtv|vdr|vnc|realrtsp|access_realrtsp|access_mms|attachment|timecode|idummy|shm|concat|access_concat|wasapi)' } | Remove-Item -Force -ErrorAction SilentlyContinue
            }
            # codec：只保留音频解码相关（去掉 H.264/H.265/VP8/VP9/AV1/字幕/图像/硬件加速等视频编解码，省约 25 MB）
            if ($pd -eq "codec") {
                Get-ChildItem -Path (Join-Path $vlcDst "plugins\codec") -File -ErrorAction SilentlyContinue | Where-Object { $_.Name -match '^lib(x265|x264|x26410b|vpx|aom|dav1d|theora|schroedinger|libass|zvbi|jpeg|png|sdl_image|crystalhd|d3d11va|dxva2|qsv|mft|dmo|rawvideo|rtpvideo|cdg|subsdec|substx3g|subsusf|spudec|cvdsub|dvbsub|svcdsub|aribsub|scte18|scte27|textst|ttml|webvtt|stl|t140|araw|aes3|g711|lpcm|spdif|cc|ddummy|edummy|fluidsynth|kate|oggspots|twolame|uleaddvaudio|arib)' } | Remove-Item -Force -ErrorAction SilentlyContinue
            }
            # demux：去掉纯视频容器（mp4/avi/mkv 等音频在内部仍可解；音乐直链为 flac/mp3/ogg/m4a）
            if ($pd -eq "demux") {
                Get-ChildItem -Path (Join-Path $vlcDst "plugins\demux") -File -ErrorAction SilentlyContinue | Where-Object { $_.Name -match '^lib(mp4|avi|mkv|asf|ts|ps|ogg|rawdv|rawvid|nsv|smf|nuv|yuv|image|mjpeg|subtitle|vobsub|ps)' } | Remove-Item -Force -ErrorAction SilentlyContinue
            }
        }
    }
    $pluginsCache = Join-Path $vlcDst "plugins\plugins.dat"
    if (Test-Path $pluginsCache) { Remove-Item -Force $pluginsCache }
} else { Write-Warning "未找到 runtime\vlc-*，发行包将依赖系统安装的 VLC" }
# 绿色版安装/卸载脚本（不依赖 Inno 安装程序）
foreach ($s in @("install.ps1", "uninstall.ps1")) {
    $p = Join-Path $root "installer\$s"
    if (Test-Path $p) { Copy-Item -LiteralPath $p -Destination (Join-Path $final $s) -Force }
}
# 说明文件
@"
聚合音乐（Juhe Music）Windows 桌面版 v$version
运行：双击 JuheMusic.exe（数据目录 %APPDATA%\JuheMusicDesktop；下载目录 %USERPROFILE%\Music\聚合音乐）
安装（可选）：右键 install.ps1 → 使用 PowerShell 运行（复制到 %LOCALAPPDATA%\Programs\JuheMusic 并创建开始菜单/桌面快捷方式；卸载运行 uninstall.ps1）
首次使用：设置 → 万象数据 API Key 填写你自己的 Key；或设置 → QQ 音乐账号 扫码/粘贴 Cookie 登录（0 积分音源）
系统集成：托盘图标（关闭窗口可按设置最小化到托盘）· Windows 媒体卡（锁屏/音量浮层：封面/标题/歌手/进度/播放暂停/上下首）
硬件媒体键（播放/暂停、上一首、下一首）· 应用内快捷键（空格播放暂停、左右方向键 ±5 秒）
内置 VLC 3.0.21 便携运行时（LGPL-2.1+），仅用于音频解码播放；媒体会话助手 JuheMusic.Media.exe 使用系统自带 .NET Framework 4.8。
"@ | Set-Content -Path (Join-Path $final "使用说明.txt") -Encoding UTF8

# ---- 4) 打包 zip ----
$zip = Join-Path $dist "JuheMusic-$version-win-x64.zip"
if (Test-Path $zip) { Remove-Item -Force $zip }
Compress-Archive -Path (Join-Path $final "*") -DestinationPath $zip -CompressionLevel Optimal
$size = [math]::Round((Get-Item $zip).Length / 1MB, 1)
Write-Host "OK: $zip ($size MB)"

# ---- 5) Inno Setup 安装包 ----
$isccCandidates = @(
    (Join-Path $env:LOCALAPPDATA "Programs\Inno Setup 6\ISCC.exe"),
    (Join-Path ${env:ProgramFiles(x86)} "Inno Setup 6\ISCC.exe"),
    (Join-Path $env:ProgramFiles "Inno Setup 6\ISCC.exe")
)
$iscc = $isccCandidates | Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
if (-not $iscc) { $cmd = Get-Command ISCC.exe -ErrorAction SilentlyContinue; if ($cmd) { $iscc = $cmd.Source } }
if ($iscc) {
    Write-Host "== installer: $iscc"
    & $iscc "/DMyVersion=$version" (Join-Path $root "installer\JuheMusic.iss") 2>&1 | Out-Host
    if ($LASTEXITCODE -ne 0) { throw "安装包构建失败（ISCC exit $LASTEXITCODE）" }
    $setup = Join-Path $dist "JuheMusic-Setup-$version.exe"
    if (Test-Path $setup) { Write-Host ("OK: " + $setup + " (" + [math]::Round((Get-Item $setup).Length / 1MB, 1) + " MB)") }
} else {
    Write-Warning "未找到 Inno Setup（ISCC.exe），跳过安装包构建（绿色版 zip 仍可用）"
}
