param([Parameter(Mandatory)][string]$SdkRoot)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$signer = Join-Path $SdkRoot 'build-tools/37.0.0/apksigner.bat'
Add-Type -AssemblyName System.IO.Compression.FileSystem
foreach ($variant in 'release','benchmark','capture') {
    $target = @(Get-ChildItem "$root/app/build/outputs/apk/$variant/*.apk")
    if ($target.Count -ne 1) { throw "Expected one $variant app APK" }
    $zip = [IO.Compression.ZipFile]::OpenRead($target[0].FullName)
    try {
        $fixture = $null -ne $zip.GetEntry('assets/grid.mp4')
        if ($fixture -ne ($variant -ne 'release')) { throw "Wrong fixture packaging in $variant" }
        if ($variant -ne 'capture') {
            $profile = $zip.GetEntry('assets/dexopt/baseline.prof')
            if (!$profile -or $profile.Length -le 8 -or $profile.Length -ne $profile.CompressedLength) {
                throw "Missing, empty or compressed profile in $variant"
            }
            $mapping = "$root/app/build/outputs/mapping/$variant/mapping.txt"
            if (!(Test-Path $mapping)) { throw "Missing mapping for $variant" }
            Write-Output "$variant profile bytes $($profile.Length)"
        }
    } finally { $zip.Dispose() }
    if ($variant -eq 'release') { continue }
    $tests = @(Get-ChildItem "$root/benchmark/build/outputs/apk/$variant/*.apk")
    if ($tests.Count -ne 1) { throw "Expected one $variant test APK" }
    foreach ($file in $target + $tests) {
        & $signer verify $file.FullName
        if ($LASTEXITCODE -ne 0) { throw "Signature verification failed for $file" }
        Write-Output "Verified $($file.Name)"
    }
}
