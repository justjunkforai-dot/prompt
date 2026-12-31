# Makes the installer and the folder that runs from anywhere, out of what "gradlew createReleaseDistributable" has built.
#   scripts/package.ps1      →  build/out/Transformer-Setup.exe and build/out/Transformer.zip
param([string]$Image = "$PSScriptRoot/../build/compose/binaries/main-release/app/Transformer")
$ErrorActionPreference = 'Stop'; $ProgressPreference = 'SilentlyContinue'
$here = Split-Path $PSScriptRoot
$Image = (Resolve-Path $Image).Path
$out = New-Item -ItemType Directory -Force "$here/build/out"

# Everything has to be in it. An app without its engines starts just as nicely.
$wanted = 'Transformer.exe', 'runtime/bin/server/jvm.dll', 'app/resources/transformer.dll', 'app/resources/shell.dll', 'app/resources/TransformerOpen.exe', 'app/resources/TransformerWeb.exe', 'app/resources/python/pythonw.exe'
$missing = $wanted | Where-Object { -not (Test-Path "$Image/$_") }
if ($missing) { throw "The app isn't complete, this is missing: $($missing -join ', ')" }
# Java notes down which classes the app loads (app.jsa) and starts twice as fast with that. The notes only work in the folder where they were made,
# and Java never replaces ones that don't fit. So none come along: the installer lets the app make its own (--prepare), and the folder that runs from anywhere does it the first time.
$settings = "$Image/app/Transformer.cfg"
Remove-Item -Force -ErrorAction Ignore "$Image/app/app.jsa"
$lines = @(Get-Content $settings | Where-Object { $_ -notmatch 'AutoCreateSharedArchive|SharedArchiveFile' })
Set-Content $settings ($lines + 'java-options=-XX:SharedArchiveFile=$APPDIR/app.jsa' + 'java-options=-XX:+AutoCreateSharedArchive')
Get-Content $settings

$version = (Get-Item "$Image/Transformer.exe").VersionInfo.ProductVersion.Trim()
if ($version -notmatch '^\d+\.\d+\.\d+$') { throw "Strange version: '$version'" }

# The starter hands paths to Java in the old letters of the PC. For somebody called Łukasz on an English PC the app would never start. With UTF-8 every alphabet fits.
$tool = Get-ChildItem "${env:ProgramFiles(x86)}\Windows Kits\10\bin\*\x64\mt.exe" -ErrorAction Ignore | Sort-Object FullName | Select-Object -Last 1
if (-not $tool) { throw "There's no mt.exe on this machine. It comes with the Windows SDK." }
$letters = "$([IO.Path]::GetTempPath())letters.manifest"
Set-Content $letters '<?xml version="1.0" encoding="UTF-8" standalone="yes"?><assembly xmlns="urn:schemas-microsoft-com:asm.v1" manifestVersion="1.0"><asmv3:application xmlns:asmv3="urn:schemas-microsoft-com:asm.v3"><asmv3:windowsSettings><activeCodePage xmlns="http://schemas.microsoft.com/SMI/2019/WindowsSettings">UTF-8</activeCodePage><longPathAware xmlns="http://schemas.microsoft.com/SMI/2016/WindowsSettings">true</longPathAware></asmv3:windowsSettings></asmv3:application></assembly>'
Set-ItemProperty "$Image/Transformer.exe" IsReadOnly $false
& $tool.FullName -nologo "-inputresource:$Image\Transformer.exe;#1" -manifest $letters "-outputresource:$Image\Transformer.exe;#1"
if ($LASTEXITCODE) { throw 'The starter could not get its new letters.' }

# Dark installers need Inno Setup 6.7. An older one may be on this machine already.
$inno = "${env:ProgramFiles(x86)}\Inno Setup 6\ISCC.exe"
if (-not (Test-Path $inno) -or [version](Get-Item $inno).VersionInfo.FileVersion.Trim() -lt [version]'6.7') {
    $setup = "$([IO.Path]::GetTempPath())innosetup.exe"; $inno = "$([IO.Path]::GetTempPath())inno\ISCC.exe"
    Invoke-WebRequest https://github.com/jrsoftware/issrc/releases/download/is-6_7_4/innosetup-6.7.4.exe -OutFile $setup
    if ((Get-FileHash $setup).Hash -ne 'a549929319f9120716677c685535ca4671e4b937b5fdc87e2585f32d8eb30e8c') { throw "This isn't the Inno Setup it should be." }
    Start-Process -Wait $setup "/VERYSILENT /SUPPRESSMSGBOXES /CURRENTUSER /NOICONS /DIR=`"$(Split-Path $inno)`""
}
& $inno /Q "/DVersion=$version" "/DImage=$Image" "$here\packaging\setup.iss"
if ($LASTEXITCODE) { throw 'The installer could not be made.' }

Remove-Item -Force -ErrorAction Ignore "$out/Transformer.zip"
& 7z a -tzip -mx=7 -bso0 "$out/Transformer.zip" $Image
if ($LASTEXITCODE) { throw 'The zip could not be made.' }
Get-ChildItem $out | ForEach-Object { 'CHECKED {0}: {1:N0} MB, version {2}' -f $_.Name, ($_.Length / 1MB), $version }
'CHECKED the app takes {0:N0} MB when it is installed' -f ((Get-ChildItem -Recurse -File $Image | Measure-Object Length -Sum).Sum / 1MB)
