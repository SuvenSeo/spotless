# Hosted Windows VM only. Open the unmodified app via its standard shortcut.
param([Parameter(Mandatory=$true)][ValidateSet("first", "again")] [string] $Mode)
$ErrorActionPreference = 'Stop'
if ($env:RUNNER_ENVIRONMENT -ne 'github-hosted' -or $env:GITHUB_REPOSITORY -ne 'SuvenSeo/spotless' -or
    $env:GITHUB_REF -ne 'refs/heads/work/spotless-windows-preview2-installer-e2e' -or
    $env:GITHUB_ACTIONS -ne 'true' -or $env:GH_TOKEN -or $env:GITHUB_TOKEN -or $env:SPOTLESS_CI_SMOKE) {
    throw "Only a sterile Windows CI fixture is supported."
}
Add-Type -AssemblyName UIAutomationClient
Add-Type -AssemblyName UIAutomationTypes
$expected = Join-Path $env:LOCALAPPDATA 'Programs\Spotless Personal Trial\Spotless.Windows.exe'
$library = Join-Path $env:LOCALAPPDATA 'Spotless\Windows-PersonalTrial\library.json'
$shortcut = Join-Path ([Environment]::GetFolderPath('Programs')) 'Spotless Personal Trial.lnk'
$lnk = (New-Object -ComObject WScript.Shell).CreateShortcut($shortcut)
if ($lnk.TargetPath -ne $expected -or $lnk.Arguments -or
    $lnk.WorkingDirectory.TrimEnd('\') -ne (Split-Path $expected)) { throw "Shortcut target or arguments mismatch." }
if (Get-Process -Name 'Spotless.Windows' -ErrorAction SilentlyContinue) { throw "Dirty session." }
Start-Process -FilePath $shortcut
$limit = [DateTime]::UtcNow.AddSeconds(25)
do {
    Start-Sleep -Milliseconds 250
    $app = Get-Process -Name 'Spotless.Windows' -ErrorAction SilentlyContinue |
        Where-Object { $_.Path -eq $expected -and $_.MainWindowHandle -ne 0 } | Select-Object -First 1
} until ($app -or [DateTime]::UtcNow -gt $limit)
if (!$app) { throw "Start menu link did not create the expected window." }
# Get-Process objects may drop ExitCode if we first open the process after it exits.
$app = [Diagnostics.Process]::GetProcessById($app.Id)
$handleBeforeClose = $app.Handle
if ($handleBeforeClose -eq [IntPtr]::Zero) { throw "No process reference." }
try {
    Write-Output "Genuine shortcut resolved and native process opened without test flags."
    $root = [System.Windows.Automation.AutomationElement]::FromHandle($app.MainWindowHandle)
    $buttonType = [System.Windows.Automation.PropertyCondition]::new(
        [System.Windows.Automation.AutomationElement]::ControlTypeProperty, [System.Windows.Automation.ControlType]::Button)
    $demoName = [System.Windows.Automation.PropertyCondition]::new(
        [System.Windows.Automation.AutomationElement]::NameProperty, 'Try the demo')
    $demoCondition = [System.Windows.Automation.AndCondition]::new($buttonType, $demoName)
    $connectCondition = [System.Windows.Automation.PropertyCondition]::new(
        [System.Windows.Automation.AutomationElement]::AutomationIdProperty, 'SpotlessWelcomeConnect')
    $scope = [System.Windows.Automation.TreeScope]::Descendants
    if ($Mode -eq 'first') {
        $limit = [DateTime]::UtcNow.AddSeconds(20)
        do {
            Start-Sleep -Milliseconds 300
            $demo = $root.FindFirst($scope, $demoCondition)
            $connect = $root.FindFirst($scope, $connectCondition)
        } until (($demo -and $connect) -or [DateTime]::UtcNow -gt $limit)
        if (!$demo -or !$connect) { throw "Windows accessibility API could not reach Welcome controls." }
        if (!$demo.Current.IsEnabled -or $connect.Current.IsEnabled) { throw "Unexpected no-enrollment action state." }
        $demo.GetCurrentPattern([System.Windows.Automation.InvokePattern]::Pattern).Invoke()
        $limit = [DateTime]::UtcNow.AddSeconds(25)
        do {
            Start-Sleep -Milliseconds 300
            $offline = Test-Path -LiteralPath $library
            if ($offline) {
                $saved = Get-Content -Raw -LiteralPath $library | ConvertFrom-Json
                $offline = ($saved.Settings.demo -eq 'on') -and ($saved.Playlists.Count -eq 1)
            }
        } until ($offline -or [DateTime]::UtcNow -gt $limit)
        if (!$offline) { throw "Demo selection did not create a local library." }
    }
    Start-Sleep -Milliseconds 1600
    if ($root.FindFirst($scope, $connectCondition) -or $root.FindFirst($scope, $demoCondition)) {
        throw "The app did not leave Welcome."
    }
    $controls = $root.FindAll($scope, $buttonType)
    if ($controls.Count -lt 5) { throw "No usable library controls accessible." }
    Write-Output "Home has $($controls.Count) accessible buttons after $Mode launch."
} finally {
    $app.Refresh()
    if ($app.HasExited) { throw "Unexpected process exit." }
    $dispatched = $app.CloseMainWindow()
    Write-Output "CloseMainWindow dispatch=$dispatched"
    if (!$dispatched -and !$app.HasExited) {
        $root.GetCurrentPattern([System.Windows.Automation.WindowPattern]::Pattern).Close()
        Write-Output "Closed via UI Automation WindowPattern."
    }
    $waited = $app.WaitForExit(25000)
    $notRunning = !(Get-Process -Id $app.Id -ErrorAction SilentlyContinue)
    Write-Output "WaitForExit=$waited, HasExited=$($app.HasExited), absent=$notRunning, code=$($app.ExitCode)"
    if (!$waited -or !$app.HasExited -or !$notRunning) { throw "Process remained after close." }
    if ($null -eq $app.ExitCode) { throw "Exit code unavailable to harness." }
    if ($app.ExitCode -ne 0) { throw "Unexpected Spotless exit: $($app.ExitCode)." }
}
