; 聚合音乐 Windows 安装包（Inno Setup 6/7）
; 由 scripts\build.ps1 以 /DMyVersion=<版本> 调用：ISCC.exe /DMyVersion=0.1.0 installer\JuheMusic.iss
#ifndef MyVersion
  #define MyVersion "0.1.0"
#endif

[Setup]
AppId={{7B6C2F9A-3E44-4C1B-9E0D-7C1C5A2D6F31}
AppName=聚合音乐
AppVersion={#MyVersion}
AppVerName=聚合音乐 {#MyVersion}
AppPublisher=Juhe Music
AppPublisherURL=https://github.com/2909272751/wxmusic-player
DefaultDirName={localappdata}\Programs\JuheMusic
DefaultGroupName=聚合音乐
DisableProgramGroupPage=yes
UninstallDisplayIcon={app}\JuheMusic.exe
UninstallDisplayName=聚合音乐
Compression=lzma2/max
SolidCompression=yes
WizardStyle=modern
SetupIconFile=..\resources\icon\icon.ico
OutputDir=..\dist
OutputBaseFilename=JuheMusic-Setup-{#MyVersion}
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
CloseApplications=yes
RestartApplications=no
VersionInfoVersion={#MyVersion}.0
VersionInfoProductName=聚合音乐
VersionInfoDescription=聚合音乐 Windows 桌面版安装程序
VersionInfoCompany=Juhe Music

[Languages]
Name: "chinesesimplified"; MessagesFile: "compiler:Languages\ChineseSimplified.isl"

[Tasks]
Name: "desktopicon"; Description: "创建桌面快捷方式"; GroupDescription: "附加任务："; Flags: unchecked

[Files]
Source: "..\dist\JuheMusic-{#MyVersion}-win-x64\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{group}\聚合音乐"; Filename: "{app}\JuheMusic.exe"; WorkingDir: "{app}"
Name: "{group}\卸载聚合音乐"; Filename: "{uninstallexe}"
Name: "{autodesktop}\聚合音乐"; Filename: "{app}\JuheMusic.exe"; WorkingDir: "{app}"; Tasks: desktopicon

[Run]
Filename: "{app}\JuheMusic.exe"; Description: "立即启动聚合音乐"; Flags: nowait postinstall skipifsilent

[UninstallDelete]
; 只清理安装目录内的临时文件；用户数据（%APPDATA%\JuheMusicDesktop）保留，卸载后可选择性手动删除
Type: filesandordirs; Name: "{app}\app"
Type: filesandordirs; Name: "{app}\runtime"
Type: filesandordirs; Name: "{app}\vlc-3.0.21"
Type: files; Name: "{app}\JuheMusic.exe"
Type: files; Name: "{app}\JuheMusic.Media.exe"
Type: files; Name: "{app}\使用说明.txt"
