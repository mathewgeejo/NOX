param(
    [string]$Sdk = $env:ANDROID_HOME,
    [string]$BuildTools = '35.0.0'
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$apk = Join-Path $root 'app/build/outputs/apk/release/app-release.apk'
$toolsDir = Join-Path $Sdk "build-tools/$BuildTools"
$signer = Join-Path $toolsDir 'apksigner.bat'
$aapt = Join-Path $toolsDir 'aapt.exe'
if (!(Test-Path -LiteralPath $apk -PathType Leaf)) { throw 'Signed release APK missing.' }
& $signer verify --verbose --print-certs $apk
if ($LASTEXITCODE -ne 0) { throw 'APK signature verification failed.' }
$metadata = & $aapt dump badging $apk
if ($LASTEXITCODE -ne 0) { throw 'Could not inspect APK metadata.' }
$line = $metadata | Select-String "^package: name='music\.nox\.android' versionCode='[0-9]+' versionName='([0-9.]+-preview)'"
if (!$line) { throw 'Unexpected package name or preview version.' }
if (!($metadata -match "^sdkVersion:'26'")) { throw 'Unexpected minimum Android version.' }
$version = $line.Matches[0].Groups[1].Value
$out = Join-Path $root 'dist'
New-Item -ItemType Directory -Force -Path $out | Out-Null
$name = "NOX-$version-universal.apk"
$output = Join-Path $out $name
Copy-Item -LiteralPath $apk -Destination $output
$hash = (Get-FileHash -LiteralPath $output -Algorithm SHA256).Hash.ToLowerInvariant()
"$hash  $name" | Set-Content -LiteralPath "$output.sha256" -Encoding Ascii
Get-Item -LiteralPath $output | Select-Object FullName, Length
