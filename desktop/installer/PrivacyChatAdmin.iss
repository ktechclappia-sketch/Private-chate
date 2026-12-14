[Setup]
AppId=PrivacyChat.Admin.Desktop
AppName=Privacy Chat Admin
AppVersion=2026.12.14.1
AppPublisher=Privacy Chat
DefaultDirName={localappdata}\Programs\Privacy Chat Admin
DefaultGroupName=Privacy Chat Admin
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0
OutputDir=..\..\installer-release
OutputBaseFilename=Privacy-Chat-Admin-Setup-2026.12.14.1-x64
Compression=lzma2
SolidCompression=yes
WizardStyle=modern
UninstallDisplayIcon={app}\Privacy-Chat-Admin-Clean-Full-Screen-x64.exe
CloseApplications=yes

[Tasks]
Name: "desktopicon"; Description: "Create a desktop shortcut"; GroupDescription: "Additional shortcuts:"; Flags: checkedonce

[Files]
Source: "..\..\desktop-release\Privacy-Chat-Admin-Clean-Full-Screen-x64.exe"; DestDir: "{app}"; Flags: ignoreversion

[Icons]
Name: "{group}\Privacy Chat Admin"; Filename: "{app}\Privacy-Chat-Admin-Clean-Full-Screen-x64.exe"
Name: "{autodesktop}\Privacy Chat Admin"; Filename: "{app}\Privacy-Chat-Admin-Clean-Full-Screen-x64.exe"; Tasks: desktopicon

[Run]
Filename: "{app}\Privacy-Chat-Admin-Clean-Full-Screen-x64.exe"; Description: "Open Privacy Chat Admin"; Flags: nowait postinstall skipifsilent
