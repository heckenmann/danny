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
            $spring = Join-Path $profile 'spring.log'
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
                    $dll = $app.Modules | Where-Object { $_.ModuleName -eq 'jvm.dll' -and $_.FileName.StartsWith((Join-Path $bundleRoot 'runtime'), 'OrdinalIgnoreCase') }
                    if (-not $dll) { throw 'Launcher did not load jvm.dll from its bundled runtime' }
                } else {
                    $dylib = & /usr/sbin/lsof -p $app.Id -Fn | Where-Object { $_.StartsWith("n$bundleRoot/Contents/runtime/") -and $_.EndsWith('/libjvm.dylib') }
                    if (-not $dylib) { throw 'Launcher did not load libjvm.dylib from its bundled runtime' }
                }
                Write-Output "runtime-audit $Target $name $state ms $ms"
            } finally {
                if (-not $app.HasExited) {
                    if ($IsWindows) {
                        $null = $app.CloseMainWindow()
                    } else {
                        & /bin/kill -TERM $app.Id
                    }
                    if (-not $app.WaitForExit(15000)) { $app.Kill($true); $app.WaitForExit() }
                }
            }
        }
    }
}
