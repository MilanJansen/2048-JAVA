param([string]$Run = 'runs/experiment-20260905-125350_v12', [string]$Output = 'docs/analysis/v12-update-trace-3000-3100')
$ErrorActionPreference = 'Stop'
$traceRoot = Join-Path (Get-Location) 'target/v12-update-trace'
New-Item -ItemType Directory -Force -Path (Join-Path $traceRoot 'source'),(Join-Path $traceRoot 'classes') | Out-Null
$sourcePath = Join-Path (Get-Location) 'src/main/java/learning/Learner.java'
$original = [IO.File]::ReadAllText($sourcePath)
$needle = 'relative.fit(boards, actions, targets, importance, residuals)'
if (($original.Split(@($needle), [StringSplitOptions]::None)).Length -ne 2) { throw 'Expected one fit call to instrument' }
$instrumented = $original.Replace($needle, 'V12UpdateTrace.fit(relative, boards, actions, targets, importance, residuals, terminals, eventSamples)')
[IO.File]::WriteAllText((Join-Path $traceRoot 'source/Learner.java'), $instrumented)
$traceSources = @(rg --files src/main/java -g '*.java' | Where-Object { $_ -notmatch '[\\/]learning[\\/]Learner.java$' })
$jdkBin = 'C:/Program Files/JetBrains/IntelliJ IDEA Community Edition 2024.2.3/jbr/bin'
& (Join-Path $jdkBin 'javac.exe') --release 17 -encoding UTF-8 -d (Join-Path $traceRoot 'classes') @traceSources (Join-Path $traceRoot 'source/Learner.java') tools/analysis/V12UpdateTrace.java
if ($LASTEXITCODE -ne 0) { throw 'Diagnostic compilation failed' }
& (Join-Path $jdkBin 'java.exe') '-Djava.awt.headless=true' -cp (Join-Path $traceRoot 'classes') learning.V12UpdateTrace $Run $Output
if ($LASTEXITCODE -ne 0) { throw 'Diagnostic failed' }
if ([IO.File]::ReadAllText($sourcePath) -cne $original) { throw 'Production Learner source changed during diagnosis' }
