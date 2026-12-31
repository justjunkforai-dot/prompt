; The installer: for one person, without administrator rights, over an older version, and out again without leaving anything behind.
; scripts/package.ps1 runs it: ISCC /DVersion=1.0.7 /DImage=<folder of the packaged app> packaging\setup.iss
#define Name "Transformer"
; Windows recognises the app by this: in the taskbar, next to the media buttons, on notifications. The same as Shell.ID in the app.
#define Id "Transformer.AnyFormat"
#define Classes "Software\Classes"

[Setup]
AppId={{6E0D5A3C-8F64-4B0E-9C51-2B7A6D1F43E8}
AppName={#Name}
AppVersion={#Version}
AppVerName={#Name}
VersionInfoVersion={#Version}
DefaultDirName={localappdata}\Programs\{#Name}
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0.17763
OutputDir=..\build\out
OutputBaseFilename=Transformer-Setup
Compression=lzma2/ultra64
LZMAUseSeparateProcess=yes
SolidCompression=yes
; Java's notes about the app are only good for files with exactly these times.
TimeStampsInUTC=yes
TimeStampRounding=0
SetupIconFile=icon.ico
UninstallDisplayIcon={app}\{#Name}.exe
UninstallDisplayName={#Name}
; Black glass.
WizardStyle=modern dark hidebevels
WizardBackImageFile=setup-back.png
WizardImageFile=setup-side.png
WizardSmallImageFile=
WizardImageAlphaFormat=defined
WizardSizePercent=120,120
DisableWelcomePage=no
DisableDirPage=yes
DisableProgramGroupPage=yes
DisableReadyPage=yes
ShowLanguageDialog=no
; An app that is running is asked to close by the code below. This is for what doesn't listen.
CloseApplications=force
RestartApplications=no
ChangesAssociations=yes

[Messages]
WelcomeLabel1=Transformer for Windows
WelcomeLabel2=Opens, previews and converts anything. Plays all your music.%n%nIt's installed just for you, and no administrator rights are needed.
FinishedHeadingLabel=Transformer is ready
FinishedLabelNoIcons=Everything is in place. Have fun.
FinishedLabel=Everything is in place. You find it in the Start menu.
ClickFinish=
ClickNext=
ButtonNext=&Continue
WizardSelectTasks=Two questions
SelectTasksDesc=Both can be changed later, in the settings of the app.
SelectTasksLabel2=

[Tasks]
Name: desktop; Description: "Put Transformer on the desktop"; Flags: unchecked
Name: explorer; Description: "Add ""Convert with Transformer"" to the right-click menu of files"; Flags: unchecked

[InstallDelete]
; Files of an older version have other names. Nothing of the user is in here.
Type: filesandordirs; Name: "{app}\app"
Type: filesandordirs; Name: "{app}\runtime"

[Files]
Source: "{#Image}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{userprograms}\{#Name}"; Filename: "{app}\{#Name}.exe"; AppUserModelID: "{#Id}"; Comment: "Open, convert and play anything"
Name: "{userdesktop}\{#Name}"; Filename: "{app}\{#Name}.exe"; AppUserModelID: "{#Id}"; Tasks: desktop

[Registry]
; Links like transformer:search
Root: HKCU; Subkey: "{#Classes}\transformer"; ValueType: string; ValueData: "URL:Transformer"; Flags: uninsdeletekey
Root: HKCU; Subkey: "{#Classes}\transformer"; ValueType: string; ValueName: "URL Protocol"; ValueData: ""
Root: HKCU; Subkey: "{#Classes}\transformer\DefaultIcon"; ValueType: string; ValueData: "{app}\{#Name}.exe,0"
Root: HKCU; Subkey: "{#Classes}\transformer\shell\open\command"; ValueType: string; ValueData: """{app}\app\resources\TransformerOpen.exe"" ""%1"""
; Name and picture on notifications
Root: HKCU; Subkey: "{#Classes}\AppUserModelId\{#Id}"; ValueType: string; ValueName: "DisplayName"; ValueData: "{#Name}"; Flags: uninsdeletekey
Root: HKCU; Subkey: "{#Classes}\AppUserModelId\{#Id}"; ValueType: string; ValueName: "IconUri"; ValueData: "{app}\app\resources\icon.png"
; What the app itself writes when somebody turns it on in the settings. An uninstalled app must not leave it behind.
Root: HKCU; Subkey: "{#Classes}\*\shell\Transformer"; Flags: dontcreatekey uninsdeletekey
Root: HKCU; Subkey: "{#Classes}\Directory\shell\Transformer"; Flags: dontcreatekey uninsdeletekey
Root: HKCU; Subkey: "{#Classes}\Transformer.File"; Flags: dontcreatekey uninsdeletekey
Root: HKCU; Subkey: "{#Classes}\Applications\Transformer.exe"; Flags: dontcreatekey uninsdeletekey
Root: HKCU; Subkey: "Software\Transformer"; Flags: dontcreatekey uninsdeletekey
Root: HKCU; Subkey: "Software\RegisteredApplications"; ValueType: none; ValueName: "Transformer"; Flags: dontcreatekey uninsdeletevalue
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueType: none; ValueName: "Transformer"; Flags: dontcreatekey uninsdeletevalue

[Run]
; Java notes down what the app loads, and from then on it starts faster. After 20 seconds the rest happens in the background.
Filename: "{app}\{#Name}.exe"; Parameters: "--prepare"; StatusMsg: "Getting ready for a quick start..."
Filename: "{app}\app\resources\TransformerOpen.exe"; Parameters: "--explorer on"; Tasks: explorer; Flags: runhidden
Filename: "{app}\{#Name}.exe"; Description: "Open Transformer"; Flags: postinstall nowait skipifsilent

[UninstallRun]
Filename: "{app}\app\resources\TransformerOpen.exe"; Parameters: "--forget"; Flags: runhidden; RunOnceId: "forget"

[UninstallDelete]
; Java writes its notes in here.
Type: filesandordirs; Name: "{app}\app"
Type: filesandordirs; Name: "{app}\runtime"
Type: dirifempty; Name: "{app}"

[Code]
{ Bigger letters, in the middle next to the glass instead of up in the corner. }
procedure Place(Title, Text: TNewStaticText);
begin
  Title.Font.Name := 'Segoe UI Semibold'; Title.Font.Style := []; Title.Font.Size := 20;
  Title.AutoSize := False; Title.Height := ScaleY(40); Title.Top := ScaleY(112);
  Text.Font.Size := 10; Text.Top := Title.Top + ScaleY(48);
end;

procedure InitializeWizard;
begin
  Place(WizardForm.WelcomeLabel1, WizardForm.WelcomeLabel2);
  Place(WizardForm.FinishedHeadingLabel, WizardForm.FinishedLabel);
end;

procedure CurPageChanged(Page: Integer);
begin
  if Page = wpFinished then begin WizardForm.RunList.Top := ScaleY(230); WizardForm.RunList.Height := ScaleY(30); end;
end;

{ Asks the app that is running to close, and waits for it. A film, a download or a conversion is saved by the app itself. }
procedure Quit;
var Code: Integer; Helper: String;
begin
  Helper := ExpandConstant('{app}\app\resources\TransformerOpen.exe');
  if FileExists(Helper) then Exec(Helper, '--quit', '', SW_HIDE, ewWaitUntilTerminated, Code);
end;

function PrepareToInstall(var NeedsRestart: Boolean): String;
begin
  Quit;
  Result := '';
end;

function InitializeUninstall: Boolean;
begin
  Quit;
  Result := True;
end;

procedure CurUninstallStepChanged(Step: TUninstallStep);
var Data: String;
begin
  if Step <> usPostUninstall then Exit;
  Data := ExpandConstant('{localappdata}\Transformer');
  if DirExists(Data) and not UninstallSilent then
    if SuppressibleMsgBox('Delete your files, playlists and settings in Transformer too?' + #13#10#13#10 + 'Choose No to keep them for the next time.', mbConfirmation, MB_YESNO or MB_DEFBUTTON2, IDNO) = IDYES then
      DelTree(Data, True, True, True);
end;
