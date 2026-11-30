$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
$checkDir = Join-Path $projectRoot 'build/core-check'
New-Item -ItemType Directory -Force $checkDir | Out-Null
$sources = @('Wire.java','Pairing.java','Endpoint.java','HudGeometry.java','FrameQueue.java','CaptureSize.java','ResolutionChoice.java','PresentationClock.java','VideoInbox.java','StreamTransport.java','ReceiveHealth.java','AdaptiveQuality.java','AckTracker.java') | ForEach-Object { Join-Path $projectRoot "app/src/main/java/com/yeye/lanhud/$_" }
& "$env:JAVA_HOME/bin/javac.exe" -encoding UTF-8 -d $checkDir @sources "$PSScriptRoot/CoreCheck.java" "$PSScriptRoot/StreamChecks.java" "$PSScriptRoot/IdleChecks.java" "$PSScriptRoot/HoldChecks.java" "$PSScriptRoot/AdaptiveChecks.java" "$PSScriptRoot/AdaptiveScenario.java"
if ($LASTEXITCODE -ne 0) { throw 'Compilation failed' }
& "$env:JAVA_HOME/bin/java.exe" -cp $checkDir CoreCheck
if ($LASTEXITCODE -ne 0) { throw 'Core check failed' }
