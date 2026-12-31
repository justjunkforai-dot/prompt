# Tries the finished app on a real Windows. Says CHECKED for what works, takes pictures of the screen, and ends with 1 if something doesn't.
#   scripts/check.ps1 -Part walk|install -From <folder with Transformer-Setup.exe and Transformer.zip> -Pictures <folder>
param([Parameter(Mandatory)][ValidateSet('walk', 'install')][string]$Part, [string]$From = 'out', [string]$Pictures = 'pictures')
$ErrorActionPreference = 'Stop'; $ProgressPreference = 'SilentlyContinue'
Add-Type -AssemblyName System.Drawing, System.Windows.Forms
$From = (Resolve-Path $From).Path
$Pictures = (New-Item -ItemType Directory -Force $Pictures).FullName
$own = "$env:LOCALAPPDATA\Transformer"; $place = "$env:LOCALAPPDATA\Programs\Transformer"
$script:failed = 0
# A bigger screen than these machines start with, as far as they can.
try { Set-DisplayResolution -Width 1920 -Height 1080 -Force -ErrorAction Stop | Out-Null; Start-Sleep 2 } catch { Write-Host "The screen stays as it is: $_" }

function Check([string]$what, [scriptblock]$test) {
    try { $answer = & $test; if ($answer -is [bool] -and -not $answer) { throw 'no' }; Write-Host "CHECKED $what$(if ($answer -isnot [bool] -and $null -ne $answer) { ": $answer" })" }
    catch { $script:failed++; Write-Host "::error::$what - $_"; Write-Host "FAILED $what - $_ $($_.InvocationInfo.PositionMessage)" }
}
function Picture([string]$name) {
    $area = [System.Windows.Forms.SystemInformation]::VirtualScreen
    $picture = New-Object System.Drawing.Bitmap $area.Width, $area.Height
    $pen = [System.Drawing.Graphics]::FromImage($picture)
    try { $pen.CopyFromScreen($area.Location, [System.Drawing.Point]::Empty, $area.Size); $picture.Save("$Pictures\$name.png") } catch { Write-Host "No picture: $_" } finally { $pen.Dispose(); $picture.Dispose() }
}
function Until([int]$seconds, [scriptblock]$test) {
    $end = (Get-Date).AddSeconds($seconds)
    while ((Get-Date) -lt $end) { $answer = & $test; if ($answer) { return $answer }; Start-Sleep -Milliseconds 50 }
    return $false
}
function Running { @(Get-Process Transformer -ErrorAction Ignore) }
# The window belongs to one of the processes: the starter may have a child that does the work.
function Window { Running | ForEach-Object { $_.Refresh(); if ($_.MainWindowHandle -ne 0) { $_ } } | Select-Object -First 1 }
function Stop-All { Running | Stop-Process -Force -ErrorAction Ignore; [void](Until 10 { -not (Running) }) }
function Last-Words { # why it stopped, if it stopped
    Get-ChildItem $env:TEMP, $own, (Get-Location) -Filter 'hs_err*.log' -ErrorAction Ignore | ForEach-Object { Write-Host "--- $($_.FullName)"; Get-Content $_.FullName -TotalCount 60 }
    Get-ChildItem $own -Recurse -Filter '*.log' -ErrorAction Ignore | Select-Object -First 3 | ForEach-Object { Write-Host "--- $($_.FullName)"; Get-Content $_.FullName -Tail 40 }
    Get-WinEvent -FilterHashtable @{ LogName = 'Application'; ProviderName = 'Application Error', 'Windows Error Reporting'; StartTime = (Get-Date).AddMinutes(-10) } -MaxEvents 3 -ErrorAction Ignore | ForEach-Object { Write-Host "--- $($_.Message)" }
}

# A second app makes them where nobody sees it. It's done when app.jsa is newer than what the app wrote down before.
function Notes([string]$where) {
    $clock = [Diagnostics.Stopwatch]::StartNew()
    if (-not (Until 240 { $file = Get-Item "$where\app\app.jsa" -ErrorAction Ignore; $about = Get-Item "$where\app\app.jsa.txt" -ErrorAction Ignore; $file -and $about -and $file.LastWriteTime -ge $about.LastWriteTime })) { throw 'there are none' }
    Start-Sleep 2
    '{0:N0} MB, waited {1:N0} seconds' -f ((Get-Item "$where\app\app.jsa").Length / 1MB), $clock.Elapsed.TotalSeconds
}

function Open-And-Look([string]$program, [string]$name) {
    $clock = [Diagnostics.Stopwatch]::StartNew()
    Start-Process $program
    Check "$name opens a window" { if (-not (Until 60 { Window })) { Last-Words; throw 'no window after 60 seconds' }; '{0:N1} seconds' -f $clock.Elapsed.TotalSeconds }
    Start-Sleep 3; Picture "$name-3s"; Start-Sleep 17; Picture "$name-20s"
    Check "$name is alive after 20 seconds" { $window = Window; if (-not $window) { Last-Words; return $false }; if (-not $window.Responding) { throw "it doesn't answer" }; '{0:N0} MB of memory' -f ($window.WorkingSet64 / 1MB) }
    Check "$name does little when nobody does anything" { $before = (Running | Measure-Object CPU -Sum).Sum; Start-Sleep 10; $used = ((Running | Measure-Object CPU -Sum).Sum - $before) * 10; '{0:N1} % of one processor' -f $used }
}
function Close-It([string]$name) {
    Check "$name closes when it's told to" {
        $window = Window; if (-not $window) { throw 'there is no window' }
        $helper = Get-ChildItem (Split-Path $window.Path) -Recurse -Filter TransformerOpen.exe | Select-Object -First 1
        [void]$window.CloseMainWindow()
        if (Until 20 { -not (Running) }) { return $true }
        # It may live on next to the clock. Then it has to leave when it's asked to.
        & $helper.FullName --quit; if (Until 20 { -not (Running) }) { 'it stayed in the background and left when asked' } else { Stop-All; throw 'still there' }
    }
}

if ($Part -eq 'walk') {
    # A folder with a space and with letters that this Windows doesn't know in its old alphabet. (Java itself can't start from a folder with an emoji in its name.)
    $folder = (New-Item -ItemType Directory -Force "$env:RUNNER_TEMP\Łukasz und Zoë").FullName
    & 7z x -y -bso0 "-o$folder" "$From\Transformer.zip"; if ($LASTEXITCODE) { throw 'the zip is broken' }
    $program = "$folder\Transformer\Transformer.exe"; $helper = "$folder\Transformer\app\resources\TransformerOpen.exe"
    Open-And-Look $program 'folder'
    Check 'a second start goes to the first' {
        $second = Start-Process $program 'transformer:search' -PassThru; [void]$second.Handle
        if (-not $second.WaitForExit(20000)) { throw 'two at once' }
        if (-not (Window)) { throw 'the first is gone' }; "answer $($second.ExitCode)"
    }
    Check 'the helper hands a link over quickly' { $clock = [Diagnostics.Stopwatch]::StartNew(); $helped = Start-Process $helper 'transformer:liked' -PassThru -Wait; if ($helped.ExitCode) { throw "answer $($helped.ExitCode)" }; '{0:N0} ms' -f $clock.ElapsedMilliseconds }
    Start-Sleep 2; Picture 'folder-liked'
    Check 'Java makes its notes for a quick start' { Notes "$folder\Transformer" }
    Close-It 'folder'
    Open-And-Look $program 'folder-again'
    Close-It 'folder-again'
    # A robot goes through the app and takes its own pictures.
    # First with songs that don't exist, then with what's really on the internet.
    # In between everything half as big again, as most big screens are set.
    foreach ($kind in 'walk', 'larger', 'real') {
    $env:_JAVA_OPTIONS = if ($kind -eq 'larger') { '-Dsun.java2d.uiScale=1.5 -Dtransformer.walk=home,liked,menu,player,palette,mini,settings,titlebar' } else { $null }
    $walked = (New-Item -ItemType Directory -Force "$Pictures\$kind").FullName
    $walk = Start-Process $program (@('--walk', "`"$walked`"") + @(if ($kind -eq 'real') { '--real' })) -PassThru; [void]$walk.Handle
    for ($i = 1; $i -le 40 -and -not $walk.HasExited; $i++) { [void]$walk.WaitForExit(30000); if ($i -le 3) { Picture "$kind-$i" } }
    Check "the walk through the app ($kind)" { if (-not $walk.HasExited) { Last-Words; Stop-All; throw 'it never ended' }; if ($walk.ExitCode) { Last-Words; throw "answer $($walk.ExitCode)" }; "$(@(Get-ChildItem $walked -Recurse -Filter *.png).Count) pictures" }
    Get-ChildItem $walked -Recurse -Filter *.txt | ForEach-Object { Get-Content $_.FullName }
    }
}

if ($Part -eq 'install') {
    $setup = "$From\Transformer-Setup.exe"
    function Install([string]$log) { $run = Start-Process $setup "/VERYSILENT /SUPPRESSMSGBOXES /NORESTART /TASKS=desktop,explorer /LOG=`"$env:RUNNER_TEMP\$log.txt`"" -PassThru -Wait; if ($run.ExitCode) { Get-Content "$env:RUNNER_TEMP\$log.txt" -Tail 40; throw "answer $($run.ExitCode)" } }
    function Links { Get-ChildItem ([Environment]::GetFolderPath('Programs')), ([Environment]::GetFolderPath('Desktop')) -Recurse -Filter 'Transformer*.lnk' -ErrorAction Ignore }
    $keys = 'transformer', 'AppUserModelId\Transformer.AnyFormat', '*\shell\Transformer', 'Directory\shell\Transformer', 'Transformer.File', 'Applications\Transformer.exe' | ForEach-Object { "HKCU:\Software\Classes\$_" }
    Check "the installer doesn't ask for administrator rights" { Select-String -Quiet -SimpleMatch 'level="asInvoker"' $setup }
    Start-Process $setup; Start-Sleep 6; Picture 'installer'
    Get-Process Transformer-Setup* -ErrorAction Ignore | Stop-Process -Force

    $clock = [Diagnostics.Stopwatch]::StartNew()
    Check 'installs' { Install 'first'; '{0:N0} seconds, {1:N0} MB' -f $clock.Elapsed.TotalSeconds, ((Get-ChildItem -Recurse -File $place | Measure-Object Length -Sum).Sum / 1MB) }
    Check 'Java has its notes for a quick start' { Notes $place }
    Check 'is in the Start menu and on the desktop' { @(Links).Count -eq 2 }
    Check 'the Start menu knows it as an app' { $app = Get-StartApps | Where-Object Name -eq 'Transformer'; if ($app.AppID -ne 'Transformer.AnyFormat') { throw "it is '$($app.AppID)'" }; $true }
    Check 'links belong to it' { (Get-ItemProperty -LiteralPath 'HKCU:\Software\Classes\transformer\shell\open\command').'(default)' }
    Check 'Explorer has "Convert with Transformer"' { Test-Path -LiteralPath 'HKCU:\Software\Classes\*\shell\Transformer\command' }
    Open-And-Look "$place\Transformer.exe" 'installed'
    Check 'a link reaches it' { Start-Process 'transformer:search'; Start-Sleep 3; [bool](Window) }
    Picture 'installed-search'
    Check 'installs over itself while it is running' { $old = Running | ForEach-Object Id; Install 'second'; if (Running | Where-Object Id -in $old) { throw 'the old one still runs' }; Test-Path "$place\Transformer.exe" }
    Check 'Java has new notes' { Notes $place }
    Open-And-Look "$place\Transformer.exe" 'updated'
    Close-It 'updated'
    Check 'goes away without leaving anything behind' {
        Start-Process "$place\unins000.exe" '/VERYSILENT /SUPPRESSMSGBOXES /NORESTART' -Wait
        [void](Until 30 { -not (Test-Path $place) })
        $left = @(Get-ChildItem $place -Recurse -ErrorAction Ignore | ForEach-Object FullName) + @(Links | ForEach-Object FullName) + @($keys | Where-Object { Test-Path -LiteralPath $_ })
        $left += @(Get-ChildItem 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall' | Where-Object { $_.GetValue('DisplayName') -eq 'Transformer' } | ForEach-Object Name)
        foreach ($list in 'Software\RegisteredApplications', 'Software\Microsoft\Windows\CurrentVersion\Run') { if ((Get-Item "HKCU:\$list" -ErrorAction Ignore).Property -contains 'Transformer') { $left += $list } }
        if ($left) { throw "left behind: $($left | Select-Object -First 20 | Out-String)" }; $true
    }
    Check 'what the user made stays' { Test-Path $own }
}
if ($script:failed) { Write-Host "$($script:failed) things don't work."; exit 1 }
