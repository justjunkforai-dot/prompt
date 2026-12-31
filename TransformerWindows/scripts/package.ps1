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
# Java's prepared classes: made while the app was tried out. Whatever changes a file's time (unpacking a zip does) makes them useless, so Java may renew them.
$settings = "$Image/app/Transformer.cfg"
if (Test-Path "$Image/app/app.jsa") {
    if (-not (Select-String -Quiet 'AutoCreateSharedArchive' $settings)) { Add-Content $settings 'java-options=-XX:+AutoCreateSharedArchive' }
} else { Write-Host 'CHECKED no prepared classes (app.jsa): the app will start slower' }
Get-Content $settings

$version = (Get-Item "$Image/Transformer.exe").VersionInfo.ProductVersion.Trim()
if ($version -notmatch '^\d+\.\d+\.\d+$') { throw "Strange version: '$version'" }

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
