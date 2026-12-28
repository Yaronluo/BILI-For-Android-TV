param(
    [string]$KeystorePath = $env:BILI_RELEASE_KEYSTORE,
    [string]$KeyAlias = $(if ($env:BILI_RELEASE_KEY_ALIAS) { $env:BILI_RELEASE_KEY_ALIAS } else { 'bili-release' }),
    [string]$OutputDirectory = 'release',
    [switch]$Offline
)

$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$buildFile = Get-Content -Raw (Join-Path $projectRoot 'app\build.gradle.kts')
$versionMatch = [regex]::Match($buildFile, 'versionName\s*=\s*"([^"]+)"')
if (-not $versionMatch.Success) {
    throw 'Could not read versionName from app/build.gradle.kts.'
}
$versionName = $versionMatch.Groups[1].Value

. (Join-Path $PSScriptRoot 'resolve-java.ps1')

$sdk = if ($env:ANDROID_SDK_ROOT) {
    $env:ANDROID_SDK_ROOT
} elseif ($env:ANDROID_HOME) {
    $env:ANDROID_HOME
} else {
    Join-Path $env:LOCALAPPDATA 'Android\Sdk'
}
$buildTools = Get-ChildItem (Join-Path $sdk 'build-tools') -Directory |
    Where-Object { $_.Name -match '^\d+(\.\d+){1,2}$' } |
    Sort-Object { [version]$_.Name } -Descending |
    Select-Object -First 1
if (-not $buildTools) {
    throw "Android SDK Build Tools were not found under $sdk."
}
$zipalign = Join-Path $buildTools.FullName 'zipalign.exe'
$apksigner = Join-Path $buildTools.FullName 'apksigner.bat'

if (-not $KeystorePath) {
    throw 'Set BILI_RELEASE_KEYSTORE or pass -KeystorePath.'
}
$resolvedKeystore = (Resolve-Path $KeystorePath).Path
if (-not $env:BILI_RELEASE_STORE_PASSWORD) {
    throw 'Set BILI_RELEASE_STORE_PASSWORD before building a signed release.'
}
if (-not $env:BILI_RELEASE_KEY_PASSWORD) {
    $env:BILI_RELEASE_KEY_PASSWORD = $env:BILI_RELEASE_STORE_PASSWORD
}

$outputRoot = if ([System.IO.Path]::IsPathRooted($OutputDirectory)) {
    $OutputDirectory
} else {
    Join-Path $projectRoot $OutputDirectory
}
New-Item -ItemType Directory -Path $outputRoot -Force | Out-Null

Push-Location $projectRoot
try {
    $gradleArgs = @(':app:clean', ':app:testDebugUnitTest', ':app:lintRelease', ':app:assembleRelease', '--console=plain', '--no-configuration-cache')
    if ($Offline) { $gradleArgs += '--offline' }
    & '.\gradlew.bat' @gradleArgs
    if ($LASTEXITCODE -ne 0) {
        throw "Gradle release build failed with exit code $LASTEXITCODE."
    }

    $unsignedApk = Join-Path $projectRoot 'app\build\outputs\apk\release\app-release-unsigned.apk'
    if (-not (Test-Path $unsignedApk)) {
        throw "Unsigned release APK not found: $unsignedApk"
    }

    $alignedApk = Join-Path $outputRoot "BILI-$versionName-aligned.apk"
    $signedApk = Join-Path $outputRoot "BILI-$versionName.apk"
    & $zipalign '-f' '-p' '4' $unsignedApk $alignedApk
    if ($LASTEXITCODE -ne 0) {
        throw "zipalign failed with exit code $LASTEXITCODE."
    }

    & $apksigner 'sign' '--ks' $resolvedKeystore '--ks-key-alias' $KeyAlias `
        '--ks-pass' 'env:BILI_RELEASE_STORE_PASSWORD' `
        '--key-pass' 'env:BILI_RELEASE_KEY_PASSWORD' `
        '--out' $signedApk $alignedApk
    if ($LASTEXITCODE -ne 0) {
        throw "APK signing failed with exit code $LASTEXITCODE."
    }

    & $apksigner 'verify' '--min-sdk-version' '23' $signedApk
    if ($LASTEXITCODE -ne 0) {
        throw "APK signature verification failed with exit code $LASTEXITCODE."
    }

    Remove-Item -LiteralPath $alignedApk -Force
    $checksum = Get-FileHash -Algorithm SHA256 $signedApk
    "$($checksum.Hash.ToLowerInvariant())  $([System.IO.Path]::GetFileName($signedApk))" |
        Set-Content -Path (Join-Path $outputRoot "BILI-$versionName.sha256") -Encoding ASCII
    Write-Host "`nBILI $versionName release build succeeded: $signedApk" -ForegroundColor Green
} finally {
    Pop-Location
}
