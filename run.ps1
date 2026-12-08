$ErrorActionPreference = 'Stop'
$appArgs = @($args)
$projectRoot = $PSScriptRoot
$javaRoot = $null
if ($env:JAVA_HOME -and (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME 'bin/javac.exe'))) {
    $javaRoot = $env:JAVA_HOME
}
if (-not $javaRoot) {
    $compiler = Get-Command javac -ErrorAction SilentlyContinue
    if ($compiler) { $javaRoot = Split-Path (Split-Path $compiler.Source -Parent) -Parent }
}
if (-not $javaRoot) {
    $jetbrainsRoot = Join-Path $env:ProgramFiles 'JetBrains'
    if (Test-Path -LiteralPath $jetbrainsRoot) {
        foreach ($installation in (Get-ChildItem -LiteralPath $jetbrainsRoot -Directory | Sort-Object Name -Descending)) {
            $candidate = Join-Path $installation.FullName 'jbr'
            if (Test-Path -LiteralPath (Join-Path $candidate 'bin/javac.exe')) { $javaRoot = $candidate; break }
        }
    }
}
if (-not $javaRoot) { throw 'A JDK 17 or newer is required. Set JAVA_HOME or put javac on PATH.' }
$java = Join-Path $javaRoot 'bin/java.exe'
$javac = Join-Path $javaRoot 'bin/javac.exe'
$jar = Join-Path $javaRoot 'bin/jar.exe'
Push-Location -LiteralPath $projectRoot
try {
    New-Item -ItemType Directory -Force -Path 'target/classes' | Out-Null
    $sources = @(Get-ChildItem -LiteralPath 'src/main/java' -Filter '*.java' -Recurse | ForEach-Object FullName)
    & $javac --release 17 -encoding UTF-8 -d 'target/classes' @sources
    if ($LASTEXITCODE -ne 0) { throw 'Java compilation failed.' }
    if (Test-Path -LiteralPath $jar) {
        & $jar --create --file 'target/2048-lab.jar' --main-class game.Main -C 'target/classes' .
    } else {
        & $java --source 17 'tools/PackageJar.java' 'target/classes' 'target/2048-lab.jar'
    }
    if ($LASTEXITCODE -ne 0) { throw 'Jar creation failed.' }
    if ($appArgs.Count -gt 0 -and $appArgs[0] -eq 'test') {
        New-Item -ItemType Directory -Force -Path 'target/test-classes' | Out-Null
        $tests = @(Get-ChildItem -LiteralPath 'src/test/java' -Filter '*.java' -Recurse | ForEach-Object FullName)
        # Compile tests with their sources as one unit. This also works with JBR builds whose javac
        # cannot reopen freshly generated class directories under Windows file-system protection.
        & $javac --release 17 -encoding UTF-8 -d 'target/test-classes' @sources @tests
        if ($LASTEXITCODE -ne 0) { throw 'Test compilation failed.' }
        $testArgs = @()
        if ($appArgs.Count -gt 1) { $testArgs = @($appArgs[1..($appArgs.Count - 1)]) }
        & $java '-Djava.awt.headless=true' -cp 'target/classes;target/test-classes' checks.RegressionSuite @testArgs
    } else {
        & $java -jar 'target/2048-lab.jar' @appArgs
    }
    if ($LASTEXITCODE -ne 0) { throw "Java exited with code $LASTEXITCODE." }
} finally { Pop-Location }
