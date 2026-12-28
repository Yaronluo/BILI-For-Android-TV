param()

$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path

. (Join-Path $PSScriptRoot 'resolve-java.ps1')

Push-Location $projectRoot
try {
    & '.\gradlew.bat' ':app:assembleBeta' '--console=plain' '--no-configuration-cache'
    if ($LASTEXITCODE -ne 0) {
        throw "Gradle build failed with exit code $LASTEXITCODE."
    }

    $apk = Join-Path $projectRoot 'app\build\outputs\apk\beta\app-beta.apk'
    Write-Host "`nBILI Beta build succeeded: $apk" -ForegroundColor Green
} finally {
    Pop-Location
}
