# Record native package sizes and repeat launcher readiness on a disposable hosted runner.
param(
    [Parameter(Mandatory)][string]$Target,
    [Parameter(Mandatory)][string]$Work,
    [string]$Variant,
    [string]$Bundle,
    [string]$Runtime,
    [string]$Package,
    [switch]$Measure
)
$ErrorActionPreference = 'Stop'
if (-not $Measure) {
    foreach ($entry in @(@{Name='app-image'; Path=$Bundle}, @{Name='runtime'; Path=$Runtime})) {
        $sizes = Get-ChildItem -LiteralPath $entry.Path -Recurse -File -Force |
            Where-Object { -not $_.LinkType } | Measure-Object -Property Length -Sum
        if ($sizes.Count -eq 0) { throw "No files in $($entry.Name)" }
        Write-Output "runtime-audit $Target $Variant $($entry.Name)-regular-file-bytes $($sizes.Sum)"
    }
    Write-Output "runtime-audit $Target $Variant package-bytes $((Get-Item -LiteralPath $Package).Length)"
    return
}

if ($IsWindows) {
    . (Join-Path $PSScriptRoot 'windows-smoke-processes.ps1')
    $env:PATH = "$env:SystemRoot\System32;$env:SystemRoot"
    Remove-Item Env:JAVA_HOME -ErrorAction SilentlyContinue
    if (Get-Command java.exe -ErrorAction SilentlyContinue) { throw 'System Java is still visible to the native launcher' }
}
function Get-AuditWindowsProcesses([int]$RootProcessId) {
    $snapshot = @(Get-CimInstance Win32_Process -Property ProcessId, ParentProcessId)
    foreach ($ownedId in @(Get-SmokeProcessIds -RootProcessId $RootProcessId -Snapshot $snapshot)) {
        try { [Diagnostics.Process]::GetProcessById($ownedId) }
        catch [ArgumentException] { } # A descendant can exit after the snapshot.
    }
}

foreach ($order in @('selected full', 'full selected', 'selected full')) {
    foreach ($name in $order.Split(' ')) {
        $bundleRoot = Join-Path (Join-Path $Work $name) $(if ($IsWindows) { 'Danny' } else { 'Danny.app' })
        $exe = if ($IsWindows) { Join-Path $bundleRoot 'Danny.exe' } else { Join-Path $bundleRoot 'Contents/MacOS/Danny' }
        $profile = Join-Path $Work ([guid]::NewGuid().ToString())
        $homeDir = Join-Path $profile 'home'
        $data = Join-Path $profile 'server-data'
        $roaming = Join-Path $homeDir 'AppData/Roaming'
        $local = Join-Path $homeDir 'AppData/Local'
        $clientConfig = Join-Path $homeDir 'client-config'
        New-Item -ItemType Directory -Force $homeDir, $roaming, $local | Out-Null
        foreach ($state in @('fresh-profile', 'reused-profile')) {
            $out = Join-Path $profile "$state.out"
            $err = Join-Path $profile "$state.err"
            $env:HOME = $homeDir
            $env:USERPROFILE = $homeDir
            $env:APPDATA = $roaming
            $env:LOCALAPPDATA = $local
            $env:XDG_CONFIG_HOME = Join-Path $homeDir 'config'
            $env:XDG_DATA_HOME = Join-Path $homeDir 'data'
            Remove-Item Env:JAVA_HOME -ErrorAction SilentlyContinue
            # Reuse only the profile, never a previous launch's readiness log.
            $spring = Join-Path $profile "$state.spring.log"
            $env:JAVA_TOOL_OPTIONS = "-Ddanny.startup.auto-start-local=true -Duser.home=""$homeDir"" -Ddanny.client.config-root=""$clientConfig"" -Ddanny.server.data-root=""$data"" -Dlogging.file.name=""$spring"""
            $timer = [Diagnostics.Stopwatch]::StartNew()
            $app = Start-Process -FilePath $exe -WorkingDirectory $profile -PassThru -RedirectStandardOutput $out -RedirectStandardError $err
            try {
                while ($true) {
                    $logs = @($out, $err, $spring) | Where-Object { Test-Path -LiteralPath $_ }
                    if ($logs -and (Select-String -LiteralPath $logs -SimpleMatch 'DANNY_DESKTOP_READY' -Quiet)) { break }
                    if ($app.HasExited -or $timer.Elapsed.TotalSeconds -ge 180) {
                        foreach ($log in $logs) {
                            Write-Host "Startup diagnostics: $(Split-Path -Leaf $log)"
                            Get-Content -LiteralPath $log -TotalCount 100
                            Get-Content -LiteralPath $log -Tail 150
                        }
                        throw "$name $state failed to reach readiness"
                    }
                    Start-Sleep -Milliseconds 100
                }
                $ms = $timer.ElapsedMilliseconds
                if (-not (Test-Path -LiteralPath (Join-Path $data 'workspace'))) { throw 'No isolated workspace after readiness' }
                if ($IsWindows) {
                    $runtimePrefix = [IO.Path]::GetFullPath((Join-Path $bundleRoot 'runtime')) + [IO.Path]::DirectorySeparatorChar
                    $owned = @(Get-AuditWindowsProcesses $app.Id)
                    $jvms = @($owned | ForEach-Object {
                        $_.Refresh()
                        if (-not $_.HasExited) { $_.Modules | Where-Object { $_.ModuleName -eq 'jvm.dll' } }
                    })
                    $dll = @($jvms | Where-Object { [IO.Path]::GetFullPath($_.FileName).StartsWith($runtimePrefix, 'OrdinalIgnoreCase') })
                    if (-not $dll.Count -or $dll.Count -ne $jvms.Count) {
                        Write-Host "JVM modules found in $($owned.Count) owned processes: $($jvms.FileName -join ', ')"
                        throw 'Could not verify every loaded JVM is inside the bundled runtime'
                    }
                } else {
                    $dylib = & /usr/sbin/lsof -p $app.Id -Fn | Where-Object { $_.StartsWith("n$bundleRoot/Contents/runtime/") -and $_.EndsWith('/libjvm.dylib') }
                    if (-not $dylib) { throw 'Launcher did not load libjvm.dylib from its bundled runtime' }
                }
                Write-Output "runtime-audit $Target $name $state ms $ms"
            } finally {
                if (-not $app.HasExited) {
                    if ($IsWindows) {
                        Close-SmokeWindows -Processes @(Get-AuditWindowsProcesses $app.Id)
                    } else {
                        & /bin/kill -TERM $app.Id
                    }
                    if (-not $app.WaitForExit(15000)) { $app.Kill($true); $app.WaitForExit() }
                }
            }
        }
    }
}
