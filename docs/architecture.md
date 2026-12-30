# Architecture

[Overview](../README.md) · [Build](build.md) · [Testing](../CONTRIBUTING.md)

OpenEdit Lab is a single-activity Android app. The editor holds an editable project, builds a Media3 composition and renders a preview. Export builds from the original sources. A project file describes edit decisions and references media.

## Code map

| Module | Responsibility | Entry points |
| --- | --- | --- |
| [app](../app/src/main/kotlin/com/yourorg/appname) | Process startup, dependency wiring, navigation and theme | MainActivity, AppContainer, AppNameApplication |
| [feature/projects](../feature/projects/src/main/kotlin/com/yourorg/appname/feature/projects) | Project list, creation, management, preview and speech settings | ProjectsScreen, ProjectsViewModel, SettingsScreen |
| [feature/editor](../feature/editor/src/main/kotlin/com/yourorg/appname/feature/editor) | Compose surfaces, editor state, gesture coordination and tool panels | EditorShellScreen, EditorViewModel, FilmstripTimeline, CanvasControls, VideoGallery |
| [core/model](../core/model/src/main/kotlin/com/yourorg/appname/core/model) | JVM domain types, timeline operations, history, curves and cue parsing | ProjectSchema, TimelineOperations, UndoRedoStack, Motion, SrtParser |
| [core/engine](../core/engine/src/main/kotlin/com/yourorg/appname/core/engine) | Project files, imports, composition, preview, caches and export | FileProjectRepository, MediaUriHelper, CompositionCompiler, PreviewController, ExportManager |
| [core/overlays](../core/overlays/src/main/kotlin/com/yourorg/appname/core/overlays) | Timed graphics, text, fonts, masks and video layer frames | TimelineBitmapOverlay, LayerCompositeEffect, VideoLayerFrames, FontRegistry |
| [core/shaders](../core/shaders/src/main/kotlin/com/yourorg/appname/core/shaders) | Color transforms, effects and clip boundary rendering | BuiltInEffectRegistry, CutEffect, VideoTransformEffect |
| [core/lyrics](../core/lyrics/src/main/kotlin/com/yourorg/appname/core/lyrics) | Model lifecycle, PCM preparation, beat detection, recognition and translation | BeatDetector, WhisperModelManager, TimelineAudioExtractor, OfflineLyricsGenerator, LyricTranslationAligner |
| [benchmark](../benchmark/README.md) | Isolated performance fixtures and profile capture | EditorBenchmark, verify.ps1 |

## From gesture to movie

```mermaid
flowchart TD
    UI[Timeline and canvas] --> VM[EditorViewModel]
    VM --> P[Project snapshot]
    P --> Save[FileProjectRepository]
    P --> Preview[Preview copy with available proxies]
    Preview --> Compiler[CompositionCompiler]
    P --> Originals[Original media]
    Originals --> Compiler
    Compiler --> Player[CompositionPlayer for preview]
    Compiler --> Export[Transformer for MP4 export]
    P --> Mix[Timeline audio extraction]
    Mix --> Whisper[Local Whisper inference]
    Whisper --> Cues[Timed lyric cues]
    Cues --> VM
```

### Time and persistence

- [ProjectSchema.kt](../core/model/src/main/kotlin/com/yourorg/appname/core/model/ProjectSchema.kt) defines schema version 1. Project JSON includes defaults and tolerates unknown keys when decoding. Unknown fields may be lost when an older version saves again.
- Times ending in `Us` are microseconds. The trim range refers to source media. The main video's trimmed durations sum to project duration. Audio also has a timeline start. Text, pictures and cues have timeline intervals.
- Video motion keys use source time. Overlay keys use layer-local time. Keys are sorted. The starting key of each interval chooses linear, ease-in, ease-out, ease-in-out, bounce or Bézier interpolation.
- EditorViewModel debounces autosave by 400 ms. FileProjectRepository writes `files/projects/<id>/project.json.tmp` before replacing `project.json`. Treat history as session state. Add old-project fixtures before changing serialization defaults.
- MediaUriHelper attempts a persisted URI grant and can copy a source into project storage. Always test both paths. A JSON file by itself is not portable.

### Interactive preview

CompositionBuildKey identifies structural changes. Live holders and providers allow style or transform changes without rebuilding every frame. The preview controller manages playback, scrubbing, end state and paused redraws. Keep the last settled seek ordered before Play when interrupting a fling.

PreviewQuality uses a device budget. PreviewProxies creates lightweight copies where appropriate. RenderedScrubFrames can bridge seek latency. Avoid doing media reads, frame extraction or repeated anchor collection in pointer callbacks. Treat preview cache entries as disposable.

When a paused image or picture-in-picture edit commits, LayerCompositeEffect reports the layer snapshot it drew. A later presentation request lets the surface catch up. Only a missed snapshot needs a fallback seek. A new gesture, playback or a moved playhead must take precedence over deferred work.

ScrubCache copies references to completed frames outside a changed layer's old and new intervals. The new cache has its own bounded map so a cancelled producer cannot publish old frames into it. Canvas, main clip, caption, preview file or budget changes invalidate the whole cache. If a new edit affects rendered pixels, include it in the invalidation rules and cover it in ProxyPreviewTest.

TimelineGeometry converts time and pixels. TimelineDrag tracks finger travel and edge scrolling. TimelineSnapEngine considers both ends of a moving layer. Equal-distance targets prefer the playhead, video cut, beat and layer edge in that order. Drag targets are reusable until the project, excluded item or playhead changes.

### Speech and export

The overlay module also builds [pipframes.c](../core/overlays/src/main/cpp/pipframes.c) for ARM64. Other ABI folders in the APK can come from AndroidX and do not imply full editor support.

The [native build](../core/lyrics/src/main/cpp/CMakeLists.txt) uses a baseline ARM64 library and a separate ARMv8.2 variant. [JNI](../core/lyrics/src/main/cpp/whisper_jni.cpp) connects the local models to Kotlin. Audio extraction, resampling, silence splitting, word grouping and translation alignment are separate stages. When debugging missing cues, confirm the timeline contains audible samples before changing recognition settings.

ExportManager requests H.264/AAC, writes the result and publishes it through MediaStore on API 29+, with an app-specific fallback on API 26–28. For rendering changes compare the same timestamp in a paused preview and a decoded export, including the frames immediately before and after each cut.

## Extending the editor

1. Add a serializable model with defaults and a pure operation in core/model. Test bounds, undo and round trips.
2. Implement rendering in the shared compiler, shader or overlay path. Decide whether the change needs a rebuild or a live update.
3. Connect a selection-specific control through EditorViewModel. Keep draft gestures reversible and commit once on release.
4. Test pause, scrub, play, save, reopen and export with a small fixture. Update the [editing guide](guide.md) if user behavior changes.
