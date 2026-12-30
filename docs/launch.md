# Introducing OpenEdit Lab

## GitHub setup

Suggested repository name **OpenEditLab**. Description for the About field

> Open-source Android video editor with multitrack editing, picture-in-picture and offline bilingual captions. Built with Kotlin, Compose and Media3.

Suggested topics include `android`, `video-editor`, `kotlin`, `jetpack-compose`, `media3`, `whisper-cpp`, `subtitles` and `offline-first`.

After reviewing the committed history and verifying the intended owner with `gh auth status`, this command creates a **public** repository and pushes the current branch. Run it once, only when ready to publish the source.

```sh
gh repo create OpenEditLab --public --source=. --remote=origin --push --description "Open-source Android video editor with on-device bilingual captions"
```

Check the public README, image links, license and issue forms while signed out. Build from a fresh clone using [the build guide](build.md). Review private vulnerability reporting settings and the contact in [SECURITY.md](../SECURITY.md).

## Source launch post

Replace bracketed links before posting. Use the source announcement until a signed APK is available.

> I built OpenEdit Lab, an open-source Android video editor. You can cut clips, layer video and add subtitles in the original language with English underneath. Captioning runs on your phone after a one-time model import or download.
>
> The source is up on GitHub. If you build Android apps, I'd love a fresh-clone build report. If you edit on a slower phone, which part of the workflow should I optimize first?
>
> Code and build instructions — [repository URL]

## First APK post

> OpenEdit Lab [version] is ready for Android testers. Try this with a short local clip: trim it, add a title and export it. Did the saved video match the preview? Please share your phone model, Android version and any timestamp where playback stalled. No private footage needed.
>
> ARM64 Android 8.0+ · [release URL] · [known issues URL]

## Show it in 25 seconds

| Time | Screen recording |
| --- | --- |
| 0–4 s | Open with the exported result, a talking head with a second video and bilingual subtitles. Use footage and speech you have permission to share. |
| 4–10 s | Select two clips, trim one and replay a transition. |
| 10–16 s | Drag a layer onto an alignment guide and show it in motion. |
| 16–22 s | Show the model already installed, switch to bilingual captions and play the result. Label any time skips. |
| 22–25 s | End on the name, repository link and one specific testing request. |

## Where to share

Start with a few Android editors who can test different hardware. Post a short, captioned demo on your own channels. Share a technical write-up on DEV Community about the fling/playback fix. Consider r/opensource or r/fossdroid after checking each community's current self-promotion rules. Disclose that you maintain the app, tailor each post and answer feedback in one GitHub issue per reproducible problem.

For later versions show one before-and-after workflow, link the exact release and mention outstanding limitations. Review feedback after 48 hours and again after a week. Track reproducible issues, successful exports and device coverage without adding in-app tracking.

## Alpha.2 announcement draft


OpenEdit Lab alpha.2 fixes a paused preview that could lag one move behind your overlay. Try placing two clips side by side and let us know how scrubbing feels on your phone.
