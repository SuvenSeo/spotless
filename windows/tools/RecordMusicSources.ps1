$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName UIAutomationClient,UIAutomationTypes
Add-Type @'
using System;
using System.Runtime.InteropServices;
public static class CaptureBounds {
 [StructLayout(LayoutKind.Sequential)] public struct Rect { public int left,top,right,bottom; }
 [DllImport("user32.dll")] public static extern bool SetProcessDpiAwarenessContext(IntPtr c);
 [DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr hwnd,int show);
 [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr hwnd);
 [DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
 [DllImport("user32.dll")] public static extern bool SetCursorPos(int x,int y);
 [DllImport("dwmapi.dll")] public static extern int DwmGetWindowAttribute(IntPtr hwnd, int attr, out Rect rect, int size);
}
'@
$null=[CaptureBounds]::SetProcessDpiAwarenessContext([IntPtr](-4))
Get-Service Audiosrv,AudioEndpointBuilder -ErrorAction SilentlyContinue | Select-Object Name,Status | Out-Host
try {
  $ep = [Windows.Media.Devices.MediaDevice, Windows.Media.Devices, ContentType=WindowsRuntime]::GetDefaultAudioRenderId(0)
  Write-Host "Default audio endpoint present: $([bool]$ep)"
} catch { Write-Host "Audio render endpoint query unavailable" }
$installed=Join-Path $env:RUNNER_TEMP SpotlessCapture
$ff=(Get-ChildItem "$env:RUNNER_TEMP/recorder" -Filter 'ffmpeg*.exe' -Recurse | Select-Object -First 1).FullName
if(!$ff){throw 'Recorder not found'}
$out=Join-Path $env:RUNNER_TEMP Spotless-Windows-capture.mp4
$raw=Join-Path $env:RUNNER_TEMP capture.mkv
$app=Start-Process "$installed/Spotless.Windows.exe" -WorkingDirectory $installed -PassThru
$recorder=$null
try {
  $until=(Get-Date).AddSeconds(35)
  do {
    Start-Sleep -Milliseconds 300
    $app.Refresh()
    if ($app.HasExited) { throw "Exited $($app.ExitCode)" }
  } until ($app.MainWindowHandle -ne [IntPtr]::Zero -or (Get-Date) -gt $until)
  $hw=$app.MainWindowHandle
  if ($hw -eq [IntPtr]::Zero) { throw 'No window' }
  $window=[Windows.Automation.AutomationElement]::FromHandle($hw)
  function UiFind($name,[switch]$id,[switch]$slider) {
    $property=if($id){[Windows.Automation.AutomationElement]::AutomationIdProperty}else{[Windows.Automation.AutomationElement]::NameProperty}
    $filter=[Windows.Automation.PropertyCondition]::new($property,$name)
    $matchesFound=$window.FindAll([Windows.Automation.TreeScope]::Descendants,$filter)
    foreach($el in $matchesFound) {
      if ($slider -and $el.Current.ControlType -eq [Windows.Automation.ControlType]::Slider){return $el}
      if (!$slider -and $el.Current.ControlType -eq [Windows.Automation.ControlType]::Button -and $el.Current.IsEnabled -and !$el.Current.IsOffscreen){return $el}
    }
  }
  function Press([string]$name,[int]$ms=1600,[switch]$id) {
    $btn=UiFind $name -id:$id
    if(!$btn) {Write-Host "Missing or hidden: $name"; return $false}
    $btn.GetCurrentPattern([Windows.Automation.InvokePattern]::Pattern).Invoke()
    Write-Host ("{0:N2}s: Invoked {1}" -f $clock.Elapsed.TotalSeconds,$name)
    Start-Sleep -Milliseconds $ms
    return $true
  }
  function ReadScrub() {
    $s=UiFind 'Playback position' -slider
    if(!$s -or !$s.Current.IsEnabled){return -1.0}
    return [double]$s.GetCurrentPattern([Windows.Automation.RangeValuePattern]::Pattern).Current.Value
  }
  function ObserveIssue() {
    $all=$window.FindAll([Windows.Automation.TreeScope]::Descendants,[Windows.Automation.Condition]::TrueCondition)
    foreach($el in $all) {
      $n=$el.Current.Name
      if($n -match 'Playback issue|output|0xC00D|Next track|^Play |Jump to|^Pause$|^Open player$'){Write-Host "Native control: $n"}
    }
  }
  $until=(Get-Date).AddSeconds(25)
  do {
    Start-Sleep -Milliseconds 300
    $demo=UiFind 'SpotlessWelcomeDemo' -id
  } until($demo -or (Get-Date) -gt $until)
  if(!$demo){throw 'Missing demo button'}
  $null=[CaptureBounds]::ShowWindow($hw,3)
  $null=[CaptureBounds]::SetForegroundWindow($hw)
  Start-Sleep -Milliseconds 750
  $r=New-Object 'CaptureBounds+Rect'
  if([CaptureBounds]::DwmGetWindowAttribute($hw,9,[ref]$r,16) -ne 0){throw 'No window bounds'}
  $x=[Math]::Max(0,$r.left)+2
  $y=[Math]::Max(0,$r.top)+2
  $w=($r.right-$x-2) -band (-2)
  $h=($r.bottom-$y-2) -band (-2)
  if($w -lt 650 -or $h -lt 400 -or [CaptureBounds]::GetForegroundWindow() -ne $hw){throw "Window not foreground or unavailable $x,$y $w x $h"}
  Write-Host "Foreground window: $x,$y $w x $h"
  $null=[CaptureBounds]::SetCursorPos($x+10,$y+10)
  $p=New-Object System.Diagnostics.ProcessStartInfo
  $p.FileName=$ff
  $p.UseShellExecute=$false
  $p.CreateNoWindow=$true
  $p.RedirectStandardInput=$true
  $p.Arguments="-hide_banner -loglevel warning -y -f gdigrab -draw_mouse 0 -framerate 30 -offset_x $x -offset_y $y -video_size $($w)x$($h) -i desktop -an -t 60 -c:v libx264 -preset ultrafast -crf 16 -pix_fmt yuv420p ""$raw"""
  $recorder=[Diagnostics.Process]::Start($p)
  $clock=[Diagnostics.Stopwatch]::StartNew()
  Start-Sleep -Milliseconds 2400
  if($recorder.HasExited){throw "Capture failed $($recorder.ExitCode)"}
  if(!(Press 'SpotlessWelcomeDemo' 2500 -id)){throw 'No demo'}
  $artist=$window.FindFirst([Windows.Automation.TreeScope]::Descendants,[Windows.Automation.PropertyCondition]::new([Windows.Automation.AutomationElement]::AutomationIdProperty,'SpotlessHomeArtist0'))
  if(!$artist){throw 'Demo did not load Home'}
  $null=Press 'Library' 1700
  $null=Press 'Artists' 1500
  $null=Press 'Home' 1400
  if(!(Press 'Open player' 1800)){$null=Press 'Now Playing' 1800}
  ObserveIssue
  if(!(Press 'Play First Light' 1100)){$null=Press 'Play' 1100}
  $a=ReadScrub
  Start-Sleep -Milliseconds 1300
  $b=ReadScrub
  Write-Host "Playhead first and second samples: $a $b"
  ObserveIssue
  if($a -ge 0 -and $b -gt $a) {
    $s=UiFind 'Playback position' -slider
    $s.GetCurrentPattern([Windows.Automation.RangeValuePattern]::Pattern).SetValue(52.0)
    Start-Sleep -Milliseconds 700
    Write-Host "Post-seek: $(ReadScrub)"
    $null=Press 'Pause' 500
    $a=ReadScrub
    Start-Sleep -Milliseconds 1100
    Write-Host "Paused samples $a $(ReadScrub)"
    $null=Press 'Play' 1000
  }
  $null=Press 'Next track' 2000
  ObserveIssue
  $null=Press 'Queue' 1900
  $null=Press 'Lyrics' 1800
  $null=Press 'Music sources' 2450
  $null=Press 'Home' 1600
  if([CaptureBounds]::GetForegroundWindow() -ne $hw){throw 'Capture lost foreground window'}
  if(!$recorder.HasExited){$recorder.StandardInput.WriteLine('q');$recorder.StandardInput.Flush()}
  if(!$recorder.WaitForExit(12000) -or $recorder.ExitCode -ne 0){throw 'Capture did not finish normally'}
  & $ff -hide_banner -loglevel error -y -i $raw -an -c:v libx264 -preset veryfast -crf 18 -pix_fmt yuv420p -movflags +faststart $out
  if($LASTEXITCODE -ne 0 -or (Get-Item $out).Length -lt 45000){throw 'Video capture incomplete'}
  Write-Host "Video SHA256: $((Get-FileHash $out).Hash)"
} finally {
  if($recorder -and !$recorder.HasExited){$recorder.Kill()}
  if(!$app.HasExited){$null=$app.CloseMainWindow();if(!$app.WaitForExit(7000)){$app.Kill()}}
}
