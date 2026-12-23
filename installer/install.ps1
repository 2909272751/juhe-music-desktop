# 聚合音乐 · 绿色版「安装/卸载」脚本（无需安装程序，不写系统目录）
# 用法（在解压后的 JuheMusic 目录里运行）：
#   powershell -ExecutionPolicy Bypass -File install.ps1          # 安装到当前用户目录并创建快捷方式
#   powershell -ExecutionPolicy Bypass -File install.ps1 -NoShortcuts
#   powershell -ExecutionPolicy Bypass -File uninstall.ps1        # 卸载（保留用户数据）
param(
  [string]$InstallDir = (Join-Path $env:LOCALAPPDATA "Programs\JuheMusic"),
  [switch]$NoShortcuts,
  [switch]$NoLaunch
)
$ErrorActionPreference = "Stop"
$src = Split-Path -Parent $MyInvocation.MyCommand.Path
if (-not (Test-Path (Join-Path $src "JuheMusic.exe"))) { throw "请把本脚本放在解压后的 JuheMusic 目录（与 JuheMusic.exe 同级）再运行" }
if ((Resolve-Path $src).Path -eq (Resolve-Path $InstallDir -ErrorAction SilentlyContinue).Path) { throw "当前目录就是安装目录，无需安装" }

Write-Host "== 安装到: $InstallDir"
New-Item -ItemType Directory -Force -Path $InstallDir | Out-Null
# 复制程序文件（不覆盖用户数据：用户数据在 %APPDATA%\JuheMusicDesktop）
robocopy $src $InstallDir /E /NFL /NDL /NJH /NJS /NP /XF "uninstall.ps1" "install.ps1" | Out-Null
Copy-Item -LiteralPath (Join-Path $src "install.ps1") -Destination $InstallDir -Force
Copy-Item -LiteralPath (Join-Path $src "uninstall.ps1") -Destination $InstallDir -Force -ErrorAction SilentlyContinue

$exe = Join-Path $InstallDir "JuheMusic.exe"
if (-not (Test-Path $exe)) { throw "安装失败：未找到 $exe" }

if (-not $NoShortcuts) {
  $ws = New-Object -ComObject WScript.Shell
  $startMenu = Join-Path $env:APPDATA "Microsoft\Windows\Start Menu\Programs\聚合音乐"
  New-Item -ItemType Directory -Force -Path $startMenu | Out-Null
  foreach ($lnk in @(@{path=(Join-Path $startMenu "聚合音乐.lnk"); target=$exe; desc="聚合音乐"},
                     @{path=(Join-Path ([Environment]::GetFolderPath('Desktop')) "聚合音乐.lnk"); target=$exe; desc="聚合音乐"})) {
    $s = $ws.CreateShortcut($lnk.path)
    $s.TargetPath = $lnk.target
    $s.WorkingDirectory = $InstallDir
    $s.IconLocation = $exe
    $s.Description = $lnk.desc
    $s.Save()
  }
  Write-Host "已创建开始菜单与桌面快捷方式"
}

# 注册「应用和功能」卸载项（仅当前用户，HKCU）
$unins = Join-Path $InstallDir "uninstall.ps1"
$key = "HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\JuheMusic"
New-Item -Path $key -Force | Out-Null
$sizeKb = [int](((Get-ChildItem $InstallDir -Recurse -File | Measure-Object Length -Sum).Sum) / 1KB)
Set-ItemProperty -Path $key -Name DisplayName -Value "聚合音乐"
Set-ItemProperty -Path $key -Name DisplayVersion -Value "0.2.0"
Set-ItemProperty -Path $key -Name Publisher -Value "Juhe Music"
Set-ItemProperty -Path $key -Name DisplayIcon -Value $exe
Set-ItemProperty -Path $key -Name InstallLocation -Value $InstallDir
Set-ItemProperty -Path $key -Name EstimatedSize -Value $sizeKb -Type DWord
Set-ItemProperty -Path $key -Name UninstallString -Value "powershell.exe -NoProfile -ExecutionPolicy Bypass -File `"$unins`""
Set-ItemProperty -Path $key -Name QuietUninstallString -Value "powershell.exe -NoProfile -ExecutionPolicy Bypass -File `"$unins`" -Quiet"
Set-ItemProperty -Path $key -Name NoModify -Value 1 -Type DWord
Set-ItemProperty -Path $key -Name NoRepair -Value 1 -Type DWord
Write-Host "已注册卸载项（设置 → 应用 → 已安装的应用）"

if (-not $NoLaunch) {
  Start-Process -FilePath $exe -WorkingDirectory $InstallDir
  Write-Host "已启动聚合音乐"
}
Write-Host "安装完成。用户数据：%APPDATA%\JuheMusicDesktop；下载：%USERPROFILE%\Music\聚合音乐"
