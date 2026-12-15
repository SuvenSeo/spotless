; CI-only, unsigned evaluation build. No global registration, update service or network bootstrap.
#ifndef ProductDir
  #error Define ProductDir as the absolute path of the self-contained publish output.
#endif
#ifndef InstallerDir
  #error Define InstallerDir as the absolute installer output directory.
#endif
#define Program "Spotless.Windows.exe"
#define Version "0.1.0-preview.2"

[Setup]
AppId=Spotless.Windows.Preview
AppName=Spotless Preview
AppVersion={#Version}
AppVerName=Spotless for Windows {#Version}
AppPublisher=Spotless
VersionInfoVersion=0.1.0.2
VersionInfoProductName=Spotless Preview
VersionInfoProductVersion=0.1.0.2
VersionInfoDescription=Spotless for Windows - unsigned preview installer
DefaultDirName={localappdata}\Programs\Spotless Preview
DefaultGroupName=Spotless Preview
PrivilegesRequired=lowest
ArchitecturesAllowed=x64os
ArchitecturesInstallIn64BitMode=x64os
MinVersion=10.0.19041
DisableProgramGroupPage=yes
DisableDirPage=yes
DisableWelcomePage=no
AllowNoIcons=yes
WizardStyle=modern
Compression=lzma2/fast
SolidCompression=yes
CloseApplications=no
RestartApplications=no
UninstallDisplayIcon={app}\{#Program}
SetupIconFile={#ProductDir}\Assets\Spotless.ico
InfoBeforeFile=Preview.txt
OutputDir={#InstallerDir}
OutputBaseFilename=Spotless-{#Version}-win-x64-Setup

[Files]
Source: "{#ProductDir}\*"; DestDir: "{app}"; Excludes: "*.pdb,*.xml.bak,*.log"; Flags: ignoreversion recursesubdirs createallsubdirs

; Personal-trial source files are externally supplied in the owner's ZIP.
; They are not built into the public artifact and do not enable anything
; until the application validates the signed ticket and exact image hash.
#ifdef PersonalTrial
Source: "{src}\Spotify-Setup\registration.signed"; DestDir: "{localappdata}\Spotless\PersonalSpotify"; Flags: external skipifsourcedoesntexist ignoreversion uninsneveruninstall; Check: HasSpotifyEnrollment
Source: "{src}\Spotify-Setup\ApprovedAttribution.png"; DestDir: "{localappdata}\Spotless\PersonalSpotify"; Flags: external skipifsourcedoesntexist ignoreversion uninsneveruninstall; Check: HasSpotifyEnrollment
#endif

[Icons]
Name: "{userprograms}\Spotless Preview"; Filename: "{app}\{#Program}"; WorkingDir: "{app}"

#ifdef PersonalTrial
[Run]
Filename: "{app}\{#Program}"; Description: "Open Spotless"; WorkingDir: "{app}"; Flags: nowait postinstall skipifsilent
#endif

[Code]
#ifdef PersonalTrial
function HasSpotifyEnrollment(): Boolean;
begin
  Result := FileExists(ExpandConstant('{src}\Spotify-Setup\registration.signed')) and
    FileExists(ExpandConstant('{src}\Spotify-Setup\ApprovedAttribution.png'));
end;
#endif

function InitializeSetup(): Boolean;
begin
  Result := FileExists(ExpandConstant('{sys}\msvcp140.dll')) and
    FileExists(ExpandConstant('{sys}\vcruntime140.dll')) and
    FileExists(ExpandConstant('{sys}\vcruntime140_1.dll'));
  if not Result then
    SuppressibleMsgBox('This build needs the Microsoft Visual C++ x64 Redistributable. ' +
      'You can get it directly from Microsoft and then restart setup:' + #13#10 +
      'https://aka.ms/vc14/vc_redist.x64.exe', mbError, MB_OK, IDOK);
end;
