# APP_NAME

Open-source, offline-first Android video editor built with Kotlin, Jetpack Compose, and AndroidX Media3.

- **Application ID:** `com.yourorg.appname`
- **License:** Apache License 2.0
- **Privacy & F-Droid:** Fully offline with zero Google Play Services, Firebase, or analytics SDKs.

## Modules

- `:app` — Android application shell (Jetpack Compose + Material 3)
- `:core:model` — Pure Kotlin JVM domain models (`kotlinx-serialization-json`)
- `:core:engine` — Media engine library (AndroidX Media3)
- `:core:shaders` — Video effects/shaders library (`media3-effect`)
- `:core:lyrics` — Offline native `whisper.cpp` (`v1.9.6`) auto-lyrics engine (NDK + CMake + JNI)
- `:feature:projects` — Projects feature module (Compose)
- `:feature:editor` — Editor feature module (Compose)

## Setup Native Dependency (`whisper.cpp`)

Before building, clone `whisper.cpp` `v1.9.6` into `third_party/whisper.cpp`:

```bash
git clone --depth 1 --branch v1.9.6 https://github.com/ggml-org/whisper.cpp.git third_party/whisper.cpp
```

## Build

```bash
./gradlew :app:assembleDebug
```
