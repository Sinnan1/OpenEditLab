# Verify a signed distribution APK against this checkout and the expected public certificate.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Apk,
    [Parameter(Mandatory)][string]$CertificateSha256,
    [string]$SdkRoot = $env:ANDROID_HOME,
    [string]$BuildTools = "37.0.0"
)
$ErrorActionPreference = "Stop"
if (!$SdkRoot) { throw "Supply -SdkRoot or set ANDROID_HOME." }
$expected = $CertificateSha256.Replace(':', '').Trim()
if ($expected -notmatch '^[0-9a-fA-F]{64}$') { throw "Expected the public signing certificate SHA-256." }
$path = (Resolve-Path -LiteralPath $Apk).Path
$tools = Join-Path $SdkRoot "build-tools/$BuildTools"
$gradle = Get-Content (Join-Path $PSScriptRoot '../app/build.gradle.kts') -Raw
$version = [regex]::Match($gradle, 'versionName\s*=\s*"([^"]+)"').Groups[1].Value
$code = [regex]::Match($gradle, 'versionCode\s*=\s*(\d+)').Groups[1].Value
if (!$version -or !$code) { throw "Could not read Android version." }
$badging = & (Join-Path $tools 'aapt.exe') dump badging $path
if ($LASTEXITCODE -ne 0) { throw "Could not inspect APK." }
$package = $badging | Select-String '^package:' | Select-Object -First 1
if (!$package -or !$package.Line.Contains("name='org.openeditlab.editor'") -or
    !$package.Line.Contains("versionCode='$code'") -or !$package.Line.Contains("versionName='$version'")) {
    throw "Expected release package org.openeditlab.editor $version ($code)."
}
if ($badging -match '^application-debuggable') { throw "Debuggable APK rejected." }
$signing = & (Join-Path $tools 'apksigner.bat') verify --verbose --print-certs $path
if ($LASTEXITCODE -ne 0) { throw "Signature verification failed." }
$digests = @($signing | Select-String '^(?:Signer #\d+|V\d+(?:\.\d+)? Signer:) certificate SHA-256 digest: ([0-9a-fA-F]{64})$')
if ($signing -notcontains 'Number of signers: 1' -or $digests.Count -ne 1 -or $digests[0].Matches[0].Groups[1].Value -ne $expected) {
    throw "Unexpected signing certificate."
}
$sha = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant()
"$sha  $(Split-Path -Leaf $path)" | Set-Content -LiteralPath "$path.sha256" -Encoding ascii
Write-Output "Verified OpenEdit Lab $version ($code). Checksum written to $path.sha256"
