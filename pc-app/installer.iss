; Manzil Studio installer (Inno Setup 7). Build with build.ps1.
#define AppName "Manzil Studio"
#define AppVersion "2.0.1"

[Setup]
AppId={{6F2B7C1E-4E8A-4C1B-9D57-6A1E5C0B3F21}
AppName={#AppName}
AppVersion={#AppVersion}
AppPublisher=Manzil (private study project)
AppPublisherURL=https://github.com/irtaza1849/manzil
DefaultDirName={autopf}\Manzil Studio
DefaultGroupName=Manzil Studio
PrivilegesRequired=lowest
PrivilegesRequiredOverridesAllowed=dialog
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
OutputDir=installer-output
OutputBaseFilename=ManzilStudio-Setup-{#AppVersion}
SetupIconFile=manzil.ico
UninstallDisplayIcon={app}\ManzilStudio.exe
Compression=lzma2
SolidCompression=yes
WizardStyle=modern
DisableProgramGroupPage=yes

[Tasks]
Name: "desktopicon"; Description: "Create a desktop shortcut"; GroupDescription: "Shortcuts:"
Name: "startup"; Description: "Start with Windows and work in the background (recommended)"; GroupDescription: "Background work:"

[Files]
Source: "dist\ManzilStudio\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{group}\Manzil Studio"; Filename: "{app}\ManzilStudio.exe"
Name: "{group}\Uninstall Manzil Studio"; Filename: "{uninstallexe}"
Name: "{autodesktop}\Manzil Studio"; Filename: "{app}\ManzilStudio.exe"; Tasks: desktopicon

[Registry]
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueType: string; ValueName: "ManzilStudio"; ValueData: """{app}\ManzilStudio.exe"" --background"; Flags: uninsdeletevalue; Tasks: startup

[UninstallRun]
Filename: "{cmd}"; Parameters: "/C taskkill /IM ManzilStudio.exe /F"; Flags: runhidden; RunOnceId: "StopStudio"

[Run]
Filename: "{app}\ManzilStudio.exe"; Description: "Open Manzil Studio now"; Flags: nowait postinstall skipifsilent
