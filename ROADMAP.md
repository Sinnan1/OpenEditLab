# OpenEdit Lab roadmap

These are proposals. See [the changelog](CHANGELOG.md) for implemented work and [the release guide](docs/releases.md) for how to ship it.

| Candidate | User outcome | Acceptance check |
| --- | --- | --- |
| 0.1.0-alpha.1 | Test the complete workflow without building from source | Install a signed release APK on ARM64, make a layered edit, generate captions offline, reopen and export. Confirm a second tester can reproduce it. |
| 0.1.x | Make editing more reliable on slower phones | Repeat the same swipe, playback, reorder and trim sequence on the Sony and a lower-end phone. Compare frame timing, memory and missed Play taps against the alpha. |
| 0.2.0 | Reuse title styling between projects | Save a style, apply it in a new project and verify preview, undo, reload and export. Include a mixed-script title. |

## Later ideas

- Additional transitions and beat-based edit tools
- Speed curves and freeze frames
- Color presets and voiceover recording

Choose the next milestone from tester feedback and measured problems. Keep unverified ideas out of release notes.
