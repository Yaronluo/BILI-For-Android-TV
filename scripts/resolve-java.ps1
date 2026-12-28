# Shared Windows JDK selection. Explicit JAVA_HOME always takes precedence.
$ErrorActionPreference = 'Stop'
$candidates = if ($env:JAVA_HOME) {
    @($env:JAVA_HOME)
} else {
    $javaCommand = Get-Command java.exe -ErrorAction SilentlyContinue
    if ($javaCommand) {
        @(Split-Path (Split-Path $javaCommand.Source -Parent) -Parent)
    } else {
        @()
    }
}
$selectedJava = $null
foreach ($candidate in $candidates) {
    $javaExe = Join-Path $candidate 'bin\java.exe'
    if (-not (Test-Path -LiteralPath $javaExe)) { continue }
    $prevPreference = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $javaInfo = (& $javaExe '-version' 2>&1 | Out-String)
    } finally {
        $ErrorActionPreference = $prevPreference
    }
    if ($LASTEXITCODE -eq 0 -and $javaInfo -match 'version "17(?:\.|\")') {
        $selectedJava = $candidate
        break
    }
}
if (-not $selectedJava) {
    throw 'JDK 17 is required. Set JAVA_HOME to a JDK 17 installation.'
}
$env:JAVA_HOME = $selectedJava
$env:Path = "$selectedJava\bin;$env:Path"
