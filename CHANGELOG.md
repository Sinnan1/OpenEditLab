# OpenEdit Lab changelog

[Version plans](ROADMAP.md) · [Release process](docs/releases.md)

## Unreleased

## [0.1.0-alpha.2](https://github.com/Sinnan1/OpenEditLab/releases/tag/v0.1.0-alpha.2) — 2026-12-30

- Fixed a paused preview that could show a picture-in-picture clip one move behind its selection outline, including after Undo.
- Reuse scrub frames outside the old and new time ranges of changed pictures, video overlays and titles. Playback also reuses the list of preview sources between edits.
- Playback can still hesitate when restarting from the end or rapidly toggling Play and Pause.

## [0.1.0-alpha.1](https://github.com/Sinnan1/OpenEditLab/releases/tag/v0.1.0-alpha.1) — 2026-12-30

### Added

- Build a portrait, landscape or square edit. Swipe through media, select clips in order and drag them into position.
- Layer videos, photos and titles. Align them with guides, animate keyframes and apply masks, blend modes and chroma key.
- Cut to beat markers and preview eight transitions. Adjust audio fades and trim tracks from either end.
- Generate original, English or bilingual captions on the device after importing or downloading a Whisper model.
- Export 720p or 1080p MP4 video from the original media.

### Fixed

- Importing a local speech model from Settings preserves its file name instead of assigning it to the Small tier.

- Play now interrupts a coasting timeline without the last seek pausing playback again. A loading indicator and retry message help with stalled previews.
- Paused image overlays refresh after consecutive drags. Reordering opens a gap at the proposed destination.

### Known limitations

- After moving a picture-in-picture video, the paused frame may stay stale. Play and pause to refresh it.
- Editing with several simultaneous videos can stutter on constrained devices. Speech recognition quality varies with the recording.
- Full native functionality requires ARM64. Development projects do not automatically move into the release app.
