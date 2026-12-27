# Exercise only the uniquely titled native folder dialogs created by the disposable CI test worker.
param([Parameter(Mandatory = $true)][string] $GradleExecutable)
$ErrorActionPreference = 'Stop'
if (-not $IsWindows -or $env:GITHUB_ACTIONS -ne 'true') { throw 'Requires an isolated Windows GitHub runner.' }
if ($GradleExecutable -match '[%"\r\n]') { throw 'Unexpected Gradle executable path.' }
Add-Type -AssemblyName UIAutomationClient
Add-Type -AssemblyName UIAutomationTypes

$session = (Get-Process -Id $PID).SessionId
if ($session -eq 0) { throw 'Native folder verification requires an interactive session.' }
$nonce = [guid]::NewGuid().ToString('N')
$root = Join-Path ([System.IO.Path]::GetTempPath()) "danny-folder-smoke-$nonce"
$fixture = Join-Path $root 'Selected fixture'
New-Item -ItemType Directory -Path $fixture -Force | Out-Null
$env:DANNY_NATIVE_FOLDER_SMOKE = 'true'
$env:DANNY_NATIVE_FOLDER_FIXTURE = $fixture
$env:DANNY_NATIVE_FOLDER_TITLE = "Danny folder smoke $nonce"
$stdout = Join-Path $root 'stdout'
$stderr = Join-Path $root 'stderr'
$worker = $null

function Invoke-NativeFolderControl {
    param([string] $Title, [string] $ButtonId)
    $name = [System.Windows.Automation.PropertyCondition]::new(
        [System.Windows.Automation.AutomationElement]::NameProperty, $Title)
    $class = [System.Windows.Automation.PropertyCondition]::new(
        [System.Windows.Automation.AutomationElement]::ClassNameProperty, '#32770')
    $windowMatch = [System.Windows.Automation.AndCondition]::new($name, $class)
    $buttonIdMatch = [System.Windows.Automation.PropertyCondition]::new(
        [System.Windows.Automation.AutomationElement]::AutomationIdProperty, $ButtonId)
    $buttonTypeMatch = [System.Windows.Automation.PropertyCondition]::new(
        [System.Windows.Automation.AutomationElement]::ControlTypeProperty,
        [System.Windows.Automation.ControlType]::Button)
    $buttonMatch = [System.Windows.Automation.AndCondition]::new($buttonIdMatch, $buttonTypeMatch)
    $timer = [Diagnostics.Stopwatch]::StartNew()
    while ($timer.Elapsed.TotalSeconds -lt 600) {
        if ($worker.HasExited) { throw 'Test worker exited before interaction with the native folder picker.' }
        try {
            $window = [System.Windows.Automation.AutomationElement]::RootElement.FindFirst(
                [System.Windows.Automation.TreeScope]::Children, $windowMatch)
            if ($null -ne $window -and -not $window.Current.IsOffscreen) {
                $process = Get-Process -Id $window.Current.ProcessId -ErrorAction SilentlyContinue
                if ($null -ne $process -and $process.SessionId -eq $session) {
                    $button = $window.FindFirst([System.Windows.Automation.TreeScope]::Descendants, $buttonMatch)
                    if ($null -ne $button -and $button.Current.IsEnabled) {
                        $button.GetCurrentPattern([System.Windows.Automation.InvokePattern]::Pattern).Invoke()
                        return
                    }
                }
            }
        } catch [System.Windows.Automation.ElementNotAvailableException] { }
        Start-Sleep -Milliseconds 250
    }
    throw 'The uniquely titled Windows common folder dialog or its control was not found.'
}

try {
    $arguments = '/d /s /c ""{0}" :ui:test --tests *WindowsNativeDirectoryPickerSmokeTest --rerun --no-daemon --max-workers=2 -PtestMaxParallelForks=1"' -f $GradleExecutable
    $worker = Start-Process -FilePath $env:ComSpec -WorkingDirectory (Get-Location).Path -PassThru `
        -ArgumentList $arguments -RedirectStandardOutput $stdout -RedirectStandardError $stderr
    Invoke-NativeFolderControl "$env:DANNY_NATIVE_FOLDER_TITLE cancel" '2'
    Invoke-NativeFolderControl "$env:DANNY_NATIVE_FOLDER_TITLE select" '1'
    if (-not $worker.WaitForExit(60000) -or $worker.ExitCode -ne 0) { throw 'Native folder picker assertions failed.' }
    $report = 'modules/ui/build/test-results/test/TEST-de.heckenmann.danny.ui.directories.WindowsNativeDirectoryPickerSmokeTest.xml'
    [xml] $result = Get-Content -LiteralPath $report -Raw
    foreach ($field in @('skipped', 'failures', 'errors')) {
        if ($result.testsuite.GetAttribute($field) -ne '0') { throw "Nonzero $field in native picker test." }
    }
    if ($result.testsuite.GetAttribute('tests') -ne '1') { throw 'Expected exactly one native picker test.' }
    Write-Host 'Native Windows folder cancellation and exact selection verified.'
} finally {
    if ($null -ne $worker -and -not $worker.HasExited) { taskkill.exe /PID $worker.Id /T /F | Out-Null }
    if (Test-Path -LiteralPath $stdout) { Get-Content -LiteralPath $stdout }
    if (Test-Path -LiteralPath $stderr) { Get-Content -LiteralPath $stderr }
    Remove-Item -LiteralPath $root -Recurse -Force
}
