# Contributing to OpenEdit Lab

Start with the [build guide](docs/build.md) and [module map](docs/architecture.md). Make a small branch for one change. Explain the user-visible behavior, include a regression test where possible and update the relevant guide. Keep generated files, signing material, model binaries and private media out of Git.

## Testing

For user-facing work, add an entry under [Unreleased](CHANGELOG.md). For a new version, start with the [version plan](.github/ISSUE_TEMPLATE/version_plan.md) and follow the [release process](docs/releases.md).

Run these from the repository root after setting up the native checkout.

```sh
sh gradlew :core:model:test testDebugUnitTest :app:assembleDebug
git diff --check
```

In PowerShell replace `sh gradlew` with `.\gradlew.bat`. The model module uses JVM tests. Android libraries use debug unit tests. Reports are under each module's `build/reports/tests`. For gestures, codecs, graphics or JNI, also use a physical ARM64 device. Record checks you actually ran and any gaps.

### Device checklist

Use disposable media with recognizable timestamps, a spoken phrase and a silent intro. Preserve real projects. Test at least one constrained phone when measuring performance.

- Create a project, select two videos in order and swipe between previews. Check the file picker with gallery access denied.
- Trim, reorder unequal clips, split and undo. Try Snap and Link both ways. Reopen and compare the saved order, durations and layer times.
- Tap Play during a fast fling in both directions. Pause on a cut, scrub slowly and wait for the correct still frame. Replay a transition and leave the editor during loading.
- Stack a video, photo and title. Test alignment, a mask and two keyframes. Check portrait and landscape layouts.
- At the start of a paused project add a second picture-in-picture video from the gallery. Move it immediately, drag it twice more, then undo and redo. Check that its pixels match its outline before pressing Play. Repeat in Performance mode. Compare with a decoded export frame at the same timestamp.
- Try a local audio track, fades and beat alignment. Generate captions with a local model offline. Check original and English lines.
- Export a short project and compare the saved video with preview for sync, transforms, captions and the last frame. Cancel another export and check for incomplete output.

For repeatable startup and frame measurements use the [isolated benchmark app](benchmark/README.md). Compare the same project, preview setting, phone, build type and cache state. Include sample size alongside frame percentiles.

## Issues and pull requests

Include the revision, device model, Android version, preview mode, project duration, media format, expected result and shortest reproduction. Attach only synthetic examples or media you have permission to publish. Remove identifying metadata from logs. Use [private reporting](SECURITY.md) for sensitive issues.

Keep established controls in place unless a change specifically calls for moving them. Avoid decoding on the UI thread. Check that live edits, undo, project reload and export agree. Document dependencies and licenses for new assets.
