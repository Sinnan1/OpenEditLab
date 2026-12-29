# Build and install OpenEdit Lab

[Overview](../README.md) · [Editing guide](guide.md) · [Contributing](../CONTRIBUTING.md)

## Requirements

| Component | Project setting |
| --- | --- |
| Java | Use JDK 17 with the Gradle wrapper. Set both Android Studio's Gradle JDK and terminal JAVA_HOME consistently. |
| Android | SDK platform 37, Platform Tools, SDK Build Tools and accepted SDK licenses |
| Native tools | NDK 27.1.12297006 and CMake 3.22.1 through SDK Manager. Include the SDK's Ninja executable. |
| Native source | whisper.cpp v1.9.6 under `third_party/whisper.cpp` |
| Device | Android 8.0 or newer, API 26+, with `arm64-v8a` support. The speech and picture-in-picture native libraries are built only for ARM64. |

Install Git. Open the checkout root in Android Studio or work in a terminal. Set `ANDROID_HOME` to the SDK directory or let Android Studio create an untracked `local.properties` with `sdk.dir`. On Windows use forward slashes in that file. Keep the checkout path short for native builds.

## First build

Download the native code **before Gradle sync**. It is ignored by Git. Skip the clone if the correct checkout is already present. The first build also downloads the Gradle distribution, plugins and libraries. No Whisper model is required to compile.

### Windows PowerShell

```powershell
git clone --depth 1 --branch v1.9.6 https://github.com/ggml-org/whisper.cpp.git third_party/whisper.cpp
.\gradlew.bat :app:assembleDebug
adb devices -l
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### macOS and Linux

```sh
git clone --depth 1 --branch v1.9.6 https://github.com/ggml-org/whisper.cpp.git third_party/whisper.cpp
sh gradlew :app:assembleDebug
adb devices -l
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Enable USB debugging on your own test device and accept the device prompt. If several devices are connected, use `adb -s SERIAL install -r ...`. A successful launch shows **OpenEdit Lab** above **New project**. Confirm a short local video plays, survives reopening and exports before trying multiple layers.

## Troubleshooting

| Symptom | Check |
| --- | --- |
| Missing native directory | Confirm `third_party/whisper.cpp/CMakeLists.txt` exists directly at that path. |
| CMake or Ninja missing | Install the exact SDK Manager versions above. Check which SDK Gradle resolves. |
| Build runs out of memory | Close other builds and append `--max-workers=1 --no-parallel`. Gradle's configured JVM heap limit is 4 GiB. |
| No matching ABI | Check `adb shell getprop ro.product.cpu.abilist` for arm64-v8a. |
| Update incompatible | The installed app may use a different signing key. Use the original key or a separate test device. Uninstalling can erase projects and private media. |
| Gradle fails offline | Run the first build online. `--offline` only works when dependencies are cached. |

## Before a public release

1. Confirm the release application ID `org.openeditlab.editor` before publishing. Debug installs keep `com.yourorg.appname` and benchmarks use `com.yourorg.appname.benchmark`. Each has separate storage. Keep the debug app installed to access development projects. There is no automatic migration to release.
2. Set the version code and name in [app/build.gradle.kts](../app/build.gradle.kts). Confirm the source tag, licenses, optional download URLs and font notices. Audit Git history and screenshots for sensitive material.
3. Run [tests and device checks](../CONTRIBUTING.md#testing). Build with `sh gradlew :app:assembleRelease` or the Windows wrapper. Release enables shrinking and has no signing key configured.
4. Sign the release using a private key kept outside the repository. Verify the signature, test installation and upgrade, and archive the matching R8 mapping privately. Never publish a benchmark, capture or debug build as a production release.
5. Publish versioned release notes with supported devices, known limitations and verified artifact checksums. A GitHub source archive still needs the separate native checkout.
