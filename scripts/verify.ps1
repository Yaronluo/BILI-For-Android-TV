param()
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'resolve-java.ps1')
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
Push-Location $projectRoot
try {
    & '.\gradlew.bat' ':app:testDebugUnitTest' ':app:lintBeta' ':app:assembleBeta' '--console=plain' '--no-configuration-cache'
    if ($LASTEXITCODE -ne 0) { throw "Verification failed with exit code $LASTEXITCODE." }
} finally {
    Pop-Location
}
