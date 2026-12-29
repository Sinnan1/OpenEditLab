# Privacy and local storage

This describes the Android app in this source tree. It covers app behavior, not GitHub, Android system services or a third-party document provider.

## What stays on the device

Editing, preview rendering, speech recognition, translation and export run on the device. The app does not require a OpenEdit Lab account. The project includes no configured analytics or crash upload service. Diagnostic logs may contain file paths, media identifiers or errors. Review them before sharing.

| Data | Storage and removal |
| --- | --- |
| Project names, cuts, text and captions | Private project JSON. Delete the project from its menu to remove its private directory. |
| Source media | The app may retain access to a selected URI or make a private copy. Deleting the original can break a reference. Project deletion does not remove the external original. |
| Preview copies | Generated locally. Use **Settings → Preview cache → Clear cache** to clear preview copies. They may be rebuilt. |
| Speech models | Stored in app files. Delete them from **Settings → Speech models**. |
| Finished videos | Android 10+ uses shared Movies storage. Delete those exports with your gallery or file manager. Android 8–9 uses app-specific external storage. |

Android app backup is disabled in the [manifest](app/src/main/AndroidManifest.xml). Clearing app data or uninstalling can permanently remove projects, private imports, models and settings. Save any needed exports elsewhere first.

## Network access

The app declares INTERNET for optional user-initiated model downloads. The [model catalog](core/lyrics/src/main/kotlin/com/yourorg/appname/core/lyrics/WhisperModelTier.kt) requests files from Hugging Face. The host and its download infrastructure can receive your IP address, requested model and ordinary connection metadata. The downloader does not need your footage, audio or transcript. To avoid this request, import a trusted compatible local .bin file.

A cloud-backed picker may fetch files through its own provider. Sharing a video sends it to the destination you choose. That destination controls its copy.

## Gallery access

The [editor manifest](feature/editor/src/main/AndroidManifest.xml) declares legacy external read access through Android 12, image and video access on Android 13+, and selected visual media support on Android 14+. The video gallery requests video access. Overlay browsing can also request photos. Use the file picker for individual selections. Change permissions from Android app settings. Revoking access may stop linked footage from loading.

Please keep sensitive media out of public bug reports. See [security reporting](SECURITY.md).
