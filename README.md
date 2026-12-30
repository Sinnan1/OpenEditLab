<p align="center"><img src="docs/assets/openeditlab.svg" width="104" alt=""></p>

<h1 align="center">OpenEdit Lab</h1>
<p align="center"><em>Create freely. Edit privately.</em></p>

<p align="center"><strong>A timeline video editor for Android with on-device bilingual captions.</strong></p>
<p align="center">Android 8.0+ · ARM64 · Kotlin and Compose · Apache 2.0</p>

Trim a sequence, layer a second video, time text to a beat and export an MP4 on your phone. OpenEdit Lab works offline with local media. For automatic captions, import a Whisper model or download one once from Settings.

<p align="center">
  <img src="docs/assets/projects.png" width="29%" alt="Projects and New project on the OpenEdit Lab home screen">
  <img src="docs/assets/editor.png" width="29%" alt="Multitrack editor with picture-in-picture, artwork and a title">
  <img src="docs/assets/transitions.png" width="29%" alt="Transition picker at a cut">
</p>

**[Start editing](docs/guide.md) · [Build and install](docs/build.md) · [How it works](docs/architecture.md) · [Privacy](PRIVACY.md) · [Contribute](CONTRIBUTING.md)**

## What you can do

| Workflow | Tools |
| --- | --- |
| Assemble a cut | Swipe through local videos, pick them in order, split, trim, reorder and preview eight transitions |
| Compose a frame | Portrait, landscape and square canvases, video and photo overlays, masks, blend modes, chroma key and animated transforms |
| Edit by ear | Local audio, waveforms, fades, beat markers and magnetic alignment |
| Add titles and captions | Bundled and imported fonts, animated text, original-language transcription, English translation and stacked bilingual captions |
| Finish | Color adjustments, effects and 720p or 1080p MP4 export from source media |

## Try the alpha

[Download the signed APK and checksum](https://github.com/Sinnan1/OpenEditLab/releases/tag/v0.1.0-alpha.2) for ARM64 Android 8.0+. Start with a short test project. Install over alpha.1 to keep your projects. Developer builds use a separate project library. [Read the editing guide](docs/guide.md).

## Build from source

The source tree targets **0.1.0-alpha.2**. Use an ARM64 device. The native speech engine is a separate source checkout, even if you don't plan to generate captions. See the [toolchain and Windows instructions](docs/build.md) first.

From the repository root with the Android SDK configured, run the following once for a fresh checkout.

```sh
git clone --depth 1 --branch v1.9.6 https://github.com/ggml-org/whisper.cpp.git third_party/whisper.cpp
sh gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Open **OpenEdit Lab → New project**, pick a canvas and add a video. Keep the original files accessible until you finish the project. Autosave stores an editable timeline and may reference media outside the app.

## Project status

See the [changelog](CHANGELOG.md) for completed work and the [roadmap](ROADMAP.md) for proposed milestones.

- Preview quality adapts to device resources. On slower phones start with **Settings → Preview quality → Performance**. A lower preview resolution doesn't reduce the export preset.
- The main video lane sets the duration. Photos go on overlay lanes. Hardware decoder limits can affect simultaneous video layers.
- Review generated captions before sharing. Music, overlapping voices and short clips can affect timing and recognition.
- Release builds use `org.openeditlab.editor`. Debug builds retain `com.yourorg.appname` so existing development projects stay accessible. These installs have separate project libraries. See the [publication checklist](docs/build.md#before-a-public-release).

## Development and licensing

Read the [module map](docs/architecture.md), [testing guide](CONTRIBUTING.md#testing), [device benchmarks](benchmark/README.md) and [release process](docs/releases.md). Report problems with a minimal project made from non-sensitive media. See [security reporting](SECURITY.md) for private issues.

OpenEdit Lab is distributed under the [Apache License 2.0](LICENSE). Fonts, the native speech engine and other dependencies retain their [own licenses](THIRD_PARTY_LICENSES.md).
