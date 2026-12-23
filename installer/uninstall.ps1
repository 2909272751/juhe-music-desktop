# 聚合音乐 · 卸载脚本（绿色版安装目录）
# 用法：powershell -ExecutionPolicy Bypass -File uninstall.ps1 [-Quiet] [-KeepData]
param([switch]$Quiet, [switch]$KeepData)
$ErrorActionPreference = "Continue"
$dir = Split-Path -Parent $MyInvocation.MyCommand.Path
Write-Host "== 卸载聚合音乐：$dir"
# 结束正在运行的实例
Get-CimInstance Win32_Process |
  Where-Object { $_.ExecutablePath -and $_.ExecutablePath.StartsWith($dir, [System.StringComparison]::OrdinalIgnoreCase) } |
  ForEach-Object { try { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue } catch {} }
Start-Sleep -Milliseconds 500

if (-not $KeepData) {
  $data = Join-Path $env:APPDATA "JuheMusicDesktop"
  if (Test-Path $data) {
    if ($Quiet) { Remove-Item -Recurse -Force $data -ErrorAction SilentlyContinue }
    else { Write-Host "用户数据保留在: $data（如需删除请加 -KeepData:$false 参数或手动删除）" }
  }
}
# 快捷方式
foreach ($lnk in @((Join-Path $env:APPDATA "Microsoft\Windows\Start Menu\Programs\聚合音乐\聚合音乐.lnk"),
                   (Join-Path ([Environment]::GetFolderPath('Desktop')) "聚合音乐.lnk"))) {
  if (Test-Path $lnk) { Remove-Item -LiteralPath $lnk -Force -ErrorAction SilentlyContinue }
}
$sm = Join-Path $env:APPDATA "Microsoft\Windows\Start Menu\Programs\聚合音乐"
if (Test-Path $sm) { Remove-Item -LiteralPath $sm -Recurse -Force -ErrorAction SilentlyContinue }
# 注册表项
Remove-Item -Path "HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\JuheMusic" -Recurse -Force -ErrorAction SilentlyContinue

# 删除程序目录（脚本自身最后删除）
$self = $MyInvocation.MyCommand.Path
Get-ChildItem -LiteralPath $dir -Force | Where-Object { $_.FullName -ne $self } | Remove-Item -Recurse -Force -ErrorAction SilentlyContinue
Write-Host "卸载完成"
if (-not $Quiet) { Start-Sleep -Seconds 2 }
Remove-Item -LiteralPath $self -Force -ErrorAction SilentlyContinue
