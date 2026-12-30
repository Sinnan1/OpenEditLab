# OpenEdit Lab roadmap

These are proposals. See [the changelog](CHANGELOG.md) for implemented work and [the release guide](docs/releases.md) for how to ship it.

| Candidate | User outcome | Acceptance check |
| --- | --- | --- |
| 0.1.0-alpha.1 | Test the complete workflow without building from source | Install a signed release APK on ARM64, make a layered edit, generate captions offline, reopen and export. Confirm a second tester can reproduce it. |
| 0.1.0-alpha.2 (code 2) | See the correct paused overlay position without wasting scrub work | Add a second video overlay and move it repeatedly without Play. Verify the outline, picture and export agree. Compare frame timings in Performance mode on the Sony. Repeat on a lower-end phone when available. |
| 0.2.0 | Reuse title styling between projects | Save a style, apply it in a new project and verify preview, undo, reload and export. Include a mixed-script title. |

## Later ideas

- Additional transitions and beat-based edit tools
- Speed curves and freeze frames
- Color presets and voiceover recording

Choose the next milestone from tester feedback and measured problems. Keep unverified ideas out of release notes.
