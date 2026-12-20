param([switch]$NoBuild, [switch]$DemoSearch)
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
$base = 'D:\applicationData\Margin'
$sdk = "$base\Android\Sdk"
$env:ANDROID_HOME = $sdk
$env:ANDROID_USER_HOME = "$base\Android\user"
$env:ANDROID_AVD_HOME = "$env:ANDROID_USER_HOME\avd"
$env:TEMP = "$base\temp"
$env:TMP = $env:TEMP
$env:JAVA_TOOL_OPTIONS = "-Djava.io.tmpdir=$base\temp -Duser.home=$base\home"
$adb = "$sdk\platform-tools\adb.exe"
$emulator = "$sdk\emulator\emulator.exe"
$name = 'Margin_API_34'
$apk = "$base\output\app\outputs\apk\debug\app-debug.apk"
if (!(Test-Path $emulator)) { throw 'Android Emulator missing. See README.' }
if (!(Test-Path "$env:ANDROID_AVD_HOME\$name.ini")) {
    New-Item -ItemType Directory -Force $env:ANDROID_AVD_HOME | Out-Null
    'no' | & "$sdk\cmdline-tools\latest\bin\avdmanager.bat" create avd -n $name -k 'system-images;android-34;default;x86_64' -d pixel_5
    if ($LASTEXITCODE) { throw 'Could not create the test device.' }
    $config = "$env:ANDROID_AVD_HOME\$name.avd\config.ini"
    $settings = Get-Content -LiteralPath $config | Where-Object {
        $_ -notmatch '^(hw\.keyboard|hw\.ramSize|hw\.cpu\.ncore|showDeviceFrame|disk\.dataPartition\.size)\s*='
    }
    $settings + @('hw.keyboard=yes','hw.ramSize=3072','hw.cpu.ncore=4','showDeviceFrame=no','disk.dataPartition.size=4G') |
        Set-Content -LiteralPath $config -Encoding ASCII
}
function Find-MarginDevice {
    foreach ($line in (& $adb devices)) {
        if ($line -match '^(emulator-\d+)\s+device\b') {
            $id = $Matches[1]
            if ((& $adb -s $id emu avd name | Select-Object -First 1) -eq $name) { return $id }
        }
    }
}
& $adb start-server
$serial = Find-MarginDevice
if (!$serial) {
    Write-Host 'Starting Margin Android emulator...'
    $flags = @('-avd',$name,'-no-boot-anim','-no-audio','-gpu','software','-no-metrics')
    Start-Process -FilePath $emulator -ArgumentList $flags -RedirectStandardOutput "$base\temp\margin-emulator.log" -RedirectStandardError "$base\temp\margin-emulator.err"
}
if (!$NoBuild) {
    & "$PSScriptRoot\build-local.cmd" :app:assembleDebug
    if ($LASTEXITCODE) { throw 'Build failed.' }
}
if (!(Test-Path $apk)) { throw 'Run again without -NoBuild.' }
$deadline = (Get-Date).AddMinutes(4)
do {
    if (!$serial) { $serial = Find-MarginDevice }
    if ($serial -and ((& $adb -s $serial shell getprop sys.boot_completed) -eq '1')) { break }
    if ((Get-Date) -gt $deadline) { throw "Boot timed out. See $base\temp\margin-emulator.log" }
    Start-Sleep -Seconds 2
} while ($true)
Write-Host "Installing on $serial ($name)..."
& $adb -s $serial install -r $apk
if ($LASTEXITCODE) { throw 'Installation failed.' }
& $adb -s $serial shell input keyevent KEYCODE_WAKEUP
& $adb -s $serial shell wm dismiss-keyguard
& $adb -s $serial shell am start -W -S -n com.recursivemarmot.margin/.MainActivity
if ($LASTEXITCODE) { throw 'Launch failed.' }

if ($DemoSearch) {
    # Use Android's accessibility tree so the demo also works after resizing the window.
    function Invoke-MarginTap([string]$Selector) {
        $remote = '/data/local/tmp/margin-demo.xml'
        $local = "$base\temp\margin-demo-$PID.xml"
        for ($attempt=0; $attempt -lt 4; $attempt++) {
            Start-Sleep -Milliseconds 700
            & $adb -s $serial shell uiautomator dump $remote | Out-Null
            if ($LASTEXITCODE) { continue }
            & $adb -s $serial pull $remote $local | Out-Null
            if ($LASTEXITCODE) { continue }
            try {
                $xml = [xml][IO.File]::ReadAllText($local)
                $node = $xml.SelectSingleNode("//node[@package='com.recursivemarmot.margin' and $Selector]")
                if ($node -and $node.bounds -match '^\[(\d+),(\d+)\]\[(\d+),(\d+)\]$') {
                    $x = [int](([int]$Matches[1]+[int]$Matches[3])/2)
                    $y = [int](([int]$Matches[2]+[int]$Matches[4])/2)
                    & $adb -s $serial shell input tap $x $y
                    return
                }
            } finally {
                Remove-Item -LiteralPath $local -ErrorAction SilentlyContinue
                & $adb -s $serial shell rm -f $remote
            }
        }
        throw "Margin control was not found: $Selector"
    }
    $searchLabel = [string][char]0x641C + [char]0x7D22
    Invoke-MarginTap "@text='$searchLabel'"
    Invoke-MarginTap "@text='Pride and Prejudice'"
    Write-Host 'Search submitted. Check results in the emulator.'
}
