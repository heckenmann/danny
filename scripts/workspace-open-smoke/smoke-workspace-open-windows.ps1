param([Parameter(Mandatory)][string]$GradleExecutable)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
public static class DannySmokeShell {
    [DllImport("shell32.dll")]
    public static extern void SHChangeNotify(uint eventId, uint flags, IntPtr first, IntPtr second);
}
'@

$extension = '.danny-opensmoke'
$apps = @('DannySmokeFirst', 'DannySmokeSecond')
$classes = 'HKCU:\Software\Classes'
$extensionKey = "$classes\$extension"
$userChoice = "HKCU:\Software\Microsoft\Windows\CurrentVersion\Explorer\FileExts\$extension\UserChoice"
$keys = @($extensionKey)
foreach ($app in $apps) {
    $keys += @("$classes\Danny.OpenWith.$app", "$classes\Applications\$app.exe")
}
foreach ($key in $keys + @($userChoice)) {
    if (Test-Path -LiteralPath $key) { throw 'Smoke association already exists; refusing to overwrite it.' }
}

$root = Join-Path ([System.IO.Path]::GetTempPath()) "danny-open-smoke-$([guid]::NewGuid())"
$owned = [System.Collections.Generic.List[string]]::new()
New-Item -ItemType Directory -Path $root | Out-Null
try {
    $file = Join-Path $root "Synthetic opening fixture$extension"
    Set-Content -LiteralPath $file -Value 'Synthetic workspace fixture'
    $source = Join-Path $root 'source'
    dotnet new console --name $apps[0] --output $source --no-restore
    if ($LASTEXITCODE -ne 0) { throw 'Could not create fixture application.' }
    Set-Content -LiteralPath (Join-Path $source 'Program.cs') -Value @'
if (args.Length != 1) return 2;
var app = Path.GetFileNameWithoutExtension(Environment.ProcessPath);
var marker = Path.Combine(AppContext.BaseDirectory, "..", app + ".opened");
File.WriteAllText(marker + ".tmp", Path.GetFullPath(args[0]));
File.Move(marker + ".tmp", marker);
return 0;
'@
    $bin = Join-Path $root 'bin'
    dotnet publish (Join-Path $source "$($apps[0]).csproj") --output $bin
    if ($LASTEXITCODE -ne 0) { throw 'Could not build fixture application.' }
    Copy-Item -LiteralPath (Join-Path $bin "$($apps[0]).exe") -Destination (Join-Path $bin "$($apps[1]).exe")

    foreach ($key in $keys) {
        New-Item -Path $key -Force | Out-Null
        $owned.Add($key)
    }
    $openWith = New-Item -Path "$extensionKey\OpenWithProgids"
    foreach ($app in $apps) {
        $exe = Join-Path $bin "$app.exe"
        $prog = "Danny.OpenWith.$app"
        $appKey = "$classes\Applications\$app.exe"
        New-ItemProperty -LiteralPath $openWith.PSPath -Name $prog -Value '' -PropertyType String | Out-Null
        foreach ($association in @("$classes\$prog", $appKey)) {
            New-Item -Path "$association\shell\open\command" -Force | Out-Null
            Set-Item -LiteralPath "$association\shell\open\command" -Value "`"$exe`" `"%1`""
        }
        New-ItemProperty -LiteralPath $appKey -Name FriendlyAppName -Value $app | Out-Null
        $supported = New-Item -Path "$appKey\SupportedTypes"
        New-ItemProperty -LiteralPath $supported.PSPath -Name $extension -Value '' | Out-Null
    }
    [DannySmokeShell]::SHChangeNotify(0x08000000, 0, [IntPtr]::Zero, [IntPtr]::Zero)

    $env:DANNY_WINDOWS_OPEN_SMOKE_FILE = $file
    & $GradleExecutable :desktop:test --rerun --tests '*WindowsWorkspaceNativeOpenSmokeTest' --no-daemon --max-workers=2 -PtestMaxParallelForks=1
    if ($LASTEXITCODE -ne 0) { throw 'Windows native association smoke failed.' }
    $report = [xml](Get-Content -LiteralPath 'modules/desktop/build/test-results/test/TEST-de.heckenmann.danny.desktop.WindowsWorkspaceNativeOpenSmokeTest.xml' -Raw)
    if ($report.testsuite.tests -ne 1 -or $report.testsuite.skipped -ne 0 -or
        $report.testsuite.failures -ne 0 -or $report.testsuite.errors -ne 0) {
        throw 'The Windows native association smoke did not run successfully.'
    }
    if (Test-Path -LiteralPath $userChoice) { throw 'Opening the fixture changed the default application.' }
} finally {
    Remove-Item Env:DANNY_WINDOWS_OPEN_SMOKE_FILE -ErrorAction SilentlyContinue
    foreach ($key in $owned) { Remove-Item -LiteralPath $key -Recurse -Force -ErrorAction SilentlyContinue }
    [DannySmokeShell]::SHChangeNotify(0x08000000, 0, [IntPtr]::Zero, [IntPtr]::Zero)
    Remove-Item -LiteralPath $root -Recurse -Force
}
