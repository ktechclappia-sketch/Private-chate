[Setup]
AppId=PrivacyChat.Admin.Desktop
AppName=Privacy Chat Admin
AppVersion=2026.12.14.2
AppPublisher=Privacy Chat
DefaultDirName={localappdata}\Programs\Privacy Chat Admin
DefaultGroupName=Privacy Chat Admin
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
ArchitecturesAllowed=x86compatible or arm64
ArchitecturesInstallIn64BitMode=x64compatible or arm64
MinVersion=10.0
OutputDir=..\..\installer-release
OutputBaseFilename=Privacy-Chat-Admin-Setup-2026.12.14.2-Universal
Compression=lzma2
SolidCompression=yes
WizardStyle=modern
UninstallDisplayIcon={app}\Privacy-Chat-Admin-Clean-Full-Screen-x64.exe
CloseApplications=yes

[Tasks]
Name: "desktopicon"; Description: "Create a desktop shortcut"; GroupDescription: "Additional shortcuts:"; Flags: checkedonce

[Files]
Source: "..\..\desktop-release\win-x86\Privacy-Chat-Admin-Clean-Full-Screen-x64.exe"; DestDir: "{app}"; Flags: ignoreversion; Check: IsX86OS
Source: "..\..\desktop-release\win-x64\Privacy-Chat-Admin-Clean-Full-Screen-x64.exe"; DestDir: "{app}"; Flags: ignoreversion; Check: IsX64OS
Source: "..\..\desktop-release\win-arm64\Privacy-Chat-Admin-Clean-Full-Screen-x64.exe"; DestDir: "{app}"; Flags: ignoreversion; Check: IsArm64

[Icons]
Name: "{group}\Privacy Chat Admin"; Filename: "{app}\Privacy-Chat-Admin-Clean-Full-Screen-x64.exe"
Name: "{autodesktop}\Privacy Chat Admin"; Filename: "{app}\Privacy-Chat-Admin-Clean-Full-Screen-x64.exe"; Tasks: desktopicon

[Run]
Filename: "{app}\Privacy-Chat-Admin-Clean-Full-Screen-x64.exe"; Description: "Open Privacy Chat Admin"; Flags: nowait postinstall skipifsilent
