# OpenEdit Lab changelog

[Version plans](ROADMAP.md) · [Release process](docs/releases.md)

## Unreleased

### Added

- Build a portrait, landscape or square edit. Swipe through media, select clips in order and drag them into position.
- Layer videos, photos and titles. Align them with guides, animate keyframes and apply masks, blend modes and chroma key.
- Cut to beat markers and preview eight transitions. Adjust audio fades and trim tracks from either end.
- Generate original, English or bilingual captions on the device after importing or downloading a Whisper model.
- Export 720p or 1080p MP4 video from the original media.

### Fixed

- Play now interrupts a coasting timeline without the last seek pausing playback again. A loading indicator and retry message help with stalled previews.
- Paused image overlays refresh after consecutive drags. Reordering opens a gap at the proposed destination.

### Known limitations

- Editing with several simultaneous videos can stutter on constrained devices. Speech recognition quality varies with the recording.
- Full native functionality requires ARM64. Development projects do not automatically move into the release app.

No public release has been published from this checkout. Move these entries into the first dated release section when it ships.
