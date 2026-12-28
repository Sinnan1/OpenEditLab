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
- `:feature:projects` — Projects feature module (Compose)
- `:feature:editor` — Editor feature module (Compose)

## Build

```bash
./gradlew :app:assembleDebug
```
