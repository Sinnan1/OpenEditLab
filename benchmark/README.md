# Editor performance checks

The benchmark target uses the isolated package `com.yourorg.appname.benchmark`. It seeds five copies of a synthetic six-second clip. Both test variants use the debug certificate. Neither is a distributable release.

## Local checks

From the repository root in PowerShell, run

```powershell
.\gradlew.bat :core:model:test testDebugUnitTest :app:assembleRelease :app:assembleBenchmark :app:assembleCapture :benchmark:assembleBenchmark :benchmark:assembleCapture
.\benchmark\verify.ps1 -SdkRoot $env:ANDROID_HOME
```

The production release is unsigned. Retain its matching R8 mapping in `app/build/outputs/mapping/release` for crash reports.

## Record a profile

Use one unlocked Android 13+ phone or a rooted emulator. Run

```powershell
.\gradlew.bat :benchmark:connectedCaptureAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.yourorg.editorbenchmark.CaptureProfile"
```

The capture build is unminified. Find the generated baseline profile under `benchmark/build/outputs/connected_android_test_additional_output`. Inspect the app rules and replace the hand-authored starter in `app/src/main/baseline-prof.txt` with the reviewed recording. Rebuild the release and benchmark targets before measuring.

## Measure

Use one unlocked physical device at a time with battery saver off. Run

```powershell
.\gradlew.bat :benchmark:connectedBenchmarkAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.yourorg.editorbenchmark.EditorBenchmark"
```

The test requires the installed profile. It measures five cold starts and five paused timeline scrub runs. Record the phone, OS, battery and thermal conditions alongside the JSON and Perfetto traces in the additional output directory. Compare median startup and p95 frame duration on the same hardware. UI frame timing does not measure video seek latency.
