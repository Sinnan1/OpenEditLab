# Editing with OpenEdit Lab

[Overview](../README.md) · [Install from source](build.md) · [Privacy and storage](../PRIVACY.md)

## Make your first cut

1. On **Projects**, tap **New project**. Name the edit and choose portrait (9∶16), wide (16∶9) or square (1∶1). Tap **Create**.
2. Add two short videos. In the gallery, tap a thumbnail to preview it, then swipe sideways to compare clips. Tap the numbered selection circles in the order you want the clips to appear. Use the file picker if you prefer to grant access to individual files.
3. Drag the timeline beneath the fixed white playhead. Tap a clip and drag its end handle inward. To remove a middle section, split at both ends, select the middle piece and tap **Delete**.
4. Deselect the clip to reveal the cut button between neighbors. Pick **Zoom in**, adjust its duration, tap **Replay** and confirm with the checkmark.
5. Move to the opening frame. Choose **Text → Add Text**, type a title and confirm. Drag it on the paused preview to position it. Play across the cut.
6. Tap the resolution next to **Export** to choose **720P** or **1080P**, then **Export → Start Export**. Keep the app open until saving finishes.

## Timeline controls

| Action | Gesture or control |
| --- | --- |
| Move through footage | Drag horizontally. Pinch the timeline to change its time scale. Scroll stacked lanes vertically. |
| Stop a fast swipe and play | Tap Play while the timeline is coasting. A spinner means playback is pending. Tap again to cancel. |
| Append | Use **+** at the end of the video lane. |
| Reorder | Hold a video clip, drag past the middle of a neighbor and release into the gap. Hold near an edge to scroll. |
| Trim a layer | Select its lane item and drag a white end handle. Drag the body to move it. |
| Line up an edit | Enable **Snap** to catch cuts, layer edges, beat markers and, for layer edits, the playhead. Disable it for small offsets. |
| Keep layers together | Enable **Link** before trimming, deleting or reordering video. Check the timing of affected layers, especially long music beds. |
| Change tools | Select the item to reveal its tools. Use the lower **Back** control to return to the previous tool row. |
| Recover a change | Use Undo or Redo beside Play. Check the saved indicator before leaving an edit. |

The main video lane determines the end of the movie. A song or title extending beyond that point won't make the export longer.

## Picture-in-picture and motion

Use **Overlay** to add a photo or video at the playhead. The main gallery lists videos. The overlay gallery also accepts images. Swipe to inspect the next item and tap a playing preview to pause it.

Pause where the layer is visible. Tap it in the preview, or select its timeline item if layers overlap. Drag the body to position it. Use the corner controls to resize, rotate, duplicate or delete. With Snap enabled, guides help align centers, safe margins and neighboring layers.

- **Studio → Mask** shapes a layer. Try Circle, Rectangle, Linear, Mirror, Heart or Star. Adjust feathering to soften the edge.
- **Blend** controls how colors combine. Try Screen on light effects over dark footage or Multiply on dark artwork over white.
- **Chroma** removes a keyed color. Inspect edges against both light and dark backgrounds.
- For motion, select the clip or layer and add a diamond keyframe. Move the playhead, set another keyframe and change the transform. Review the interval and adjust easing. Keep both keys within the layer's visible range.

## Audio and beats

Choose **Audio → Sounds** for a local track. Select its waveform to adjust **Volume**, **Beats** or **Song Part**. Drag the ends to shorten the audio, the body to shift it, and the fade controls to ramp volume. Use the speaker on the left rail to control source video audio. Check the mix before generating captions.

## Text and captions

Double-tap a title to edit its wording. **Fonts** includes bundled faces and local font import. **Style** includes fill, stroke, shadow, glow, background and spacing. **Animate** offers Fade, Pop and Slide Up. Check glyph coverage for every script in the final frame.

### Install a speech model

From the Projects gear, open **Settings → Speech models**. Download a multilingual model or use **Import local .bin model** with a compatible whisper.cpp GGML file. A model is separate from the app and only needed for recognition or translation.

| Tier | Approximate download | Start here when |
| --- | --- | --- |
| Tiny | 32 MB | Memory or battery is limited |
| Base | 60 MB | You want a first pass on a typical phone |
| Small | 190 MB | Multilingual accuracy matters and memory is available |

### Generate and review

1. Open **Text → Auto Lyrics**. Select the source language or Auto. For songs, try **Singing / Music**.
2. Choose **Original**, **To English** or **Bilingual**. The bilingual view puts English below the original. Translation targets English.
3. Generate the cues. Review words and timing against the audio. Use **Text → Translate** for existing cues and **Lyric Style** for appearance.
4. Use precise timing (DTW) if word alignment needs improvement. It consumes more memory and time. Review spelling and names manually. Captions drawn into the MP4 are visible to every viewer.

## Export and storage

Export requests H.264 video and AAC audio in MP4. Android 10 and newer save to **Movies/OpenEdit Lab** through MediaStore. Android 8 and 9 use the app-specific external Movies folder. Copy important exports from app-specific storage before uninstalling. Older exports in other folders are left in place.

The project menu on the home screen lets you rename or delete an edit. Deleting a project removes its private files. An exported movie is a flattened result and cannot restore editable layers.

## Troubleshooting

| Problem | What to try |
| --- | --- |
| Play spins or stops | Cancel loading or wait for the stall message and tap Play to retry. Try the same cut after closing other video apps. |
| Preview stutters | In Settings try Performance (360p) or Balanced (540p). Allow time for preview copies to build. High quality uses 720p. Clear the preview cache if needed. Exports read source media. |
| Gallery looks empty | Check Android media access. With limited access, add the missing items to the selection or use the file picker. |
| A project loses footage | Restore the original file and its access grant. Avoid moving or deleting sources while editing. |
| No lyrics | Play the audible part first. Check volume, track offset and language. Try a shorter section, disable Skip silence or switch to a smaller model. |
| Export fails | Check free space and source access, try 720P and isolate the failing cut or overlay. Record the time and device model when [reporting it](../CONTRIBUTING.md). |
