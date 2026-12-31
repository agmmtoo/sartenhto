# Sartenhto: spec and feature summary

Handover document for anyone (person or agent) continuing this app. Last updated 2026-12-31.

## Goal

An ad-free Android app for editing subtitles and burning them into a video.

What the owner asked for:

- Edit SRT files, with other formats possible later.
- Fix subtitle timing.
- Style subtitles: background, color and size. Add a watermark at a chosen place, with the same styling.
- Edit the subtitles as raw text, to take them to an AI chat and paste the translation back.
- Translate with AI, using the user's own API key, with a tone and instructions the user sets.
- **Burmese must be correct in the exported video, not only in the preview.** Another app exported squares.
  A choice of fonts is not needed.
- Export with a few basic quality choices.
- Build on existing templates (Material 3, Jetpack Compose), not on a hand-written project.
- Prefer modern and cutting-edge: the app is for recent phones.
- No ads. The app uses the internet only for AI translation, and only when the user starts it.

## Features

| Feature | State |
|---|---|
| Open a video and an SRT file, edit, save, save as | Done |
| Edit text and times; add, delete, split and merge lines; undo and redo | Done |
| Shift all lines; fix drift using two known points | Done |
| Autosave and restore of unfinished work | Done |
| Live preview with subtitles, seek bar and playback | Done |
| Subtitle style: text color, size, height on screen, outline or box, its color, box opacity | Done |
| Watermark: text, nine positions, size, opacity, and the same color, outline and box options as subtitles | Done |
| Edit as text: the whole file as SRT, copy all, paste over all | Done |
| AI translation with OpenAI, Gemini or Claude: language, tone, instructions, choice of model | Done. The owner has used it with a real key; the whole-file version has only been tested with stand-ins |
| Bundled Burmese font | Done |
| Export: original, 1080p, 720p (never enlarged), progress, cancel, continues in the background | Done |
| Naming the video before export; the suggestion is the video's own name with "(subtitled)" | Done |
| About: version, developer and link to the source | Done |
| Quick export: subtitles as a separate track, without re-encoding | Done |
| Saved to the gallery in `Movies/Sartenhto`, with Watch and Share | Done |

The style and watermark carry over from one video to the next. They are not part of the SRT file, which has no
standard place for them.

### Not built

Ideas only. Ask the owner before starting one.

- Image watermark (for example a logo). Today it is text only.
- WebVTT and ASS files, a waveform, Zawgyi to Unicode conversion, font import.

## Quick export

- Copies the video straight into its hidden gallery entry, then `addSubtitleTrack` appends the text and a new index to the
  MP4. Picture, sound, rotation and HDR stay bit for bit the same. It needs no second copy in the cache.
- Written by hand because neither Media3 1.11.2 nor Android's own muxer can write subtitle tracks.
- Videos that aren't plain MP4 or MOV (MKV, WebM, fragmented MP4) are repackaged by Transformer first. It converts only
  what MP4 can't hold.
- **Players don't turn the subtitles on by themselves.** Checked on the owner's phone on 2026-12-31: VLC lists them as
  "Burmese" and shows them once turned on. Google Photos and the Nothing gallery never show them, not even in MP4 and MKV
  files made with ffmpeg. So MKV would not help. The app says this before and after a quick export.
- No style, watermark or bundled font: the player draws the text. `<i>` and `{\an8}` codes are removed, because players
  would show them.

## AI translation

- The user brings an API key. It is stored encrypted with a key from Android Keystore, is left out of backups, and is
  only ever sent in a request header to the chosen provider.
- Only the words and line numbers are sent, never the times or the video. So the AI can't break the timing.
- **All lines go in one request**, because the owner wants the AI to see the whole text. Only a text above 100,000
  characters is split. Longer than nearly any film.
- The reply is streamed and read line by line as it arrives. Without streaming, a whole film would time out.
- Replies have a maximum length (64,000 to 128,000 tokens, depending on the provider). If a reply is cut off, or the
  connection drops, the finished lines are kept and only the rest is asked for, with the previous 20 lines as context.
  Skipped lines are handled the same way. If a request is too long for the model or the account, it is halved.
- One translation sends at most 20 requests, so that a misbehaving model can't run up a bill.
- The prompt says that the text comes from an existing video, was written by others, and can contain strong content. That
  is there because it is true and helps the AI judge. It can't guarantee that a provider accepts the text.
- **A refusal is never sent again automatically**, since repeating refused content could count against the user's account.
  Don't add wording or tricks to get around a provider's rules.
- Tone is limited to 200 characters and instructions to 2,000.
- If it stops halfway, the finished lines are kept in memory, and "Try again" continues from there.
- The result is one undo step. The file name changes and the next save asks for a place, so that **the original file is
  never overwritten**. Pasting mostly new text in "Edit as text" does the same.
- It runs only while the app is open. There is no background service for it.
- Requests are plain HTTPS rather than each provider's SDK: three SDKs would be large, for one request each.
- Default models are in `AiProvider`. They were current in December 2026 and will go out of date. The user can type
  another or load the list.
- Regions, checked on the providers' own pages on 2026-12-31: OpenAI lists both Myanmar and Vietnam. **Gemini and
  Claude list Vietnam but not Myanmar.** That is why OpenAI is the default.

## Tech

- Kotlin 2.5.0, Android Gradle Plugin 9.5.3, Gradle 9.6.0, Java 17. Versions are in `gradle/libs.versions.toml`.
- Compose BOM 2026.12.00 (Material 3 Expressive, dynamic color), Media3 1.11.2.
- `minSdk 35`, `targetSdk 37`, `compileSdk 37.1`. Phones older than Android 15 can't install it, by choice.
- One activity, one screen, one `EditorViewModel`. There is no dependency injection, database or navigation library.

## Code map

Under `app/src/main/java/com/agmmtoo/sartenhto/`:

| Package | Contents |
|---|---|
| `subtitle/` | Subtitle logic: `SrtFormat` (read and write), `SubtitleText` (text encodings), `SubtitleTiming` (shift, drift), `PastedSubtitles` (repairs text from AI chats), `VideoLook` (style and watermark settings), `LookRenderer` (draws them, and holds the font) |
| `editor/` | The screen: `EditorViewModel`, `EditorScreen`, `VideoPane` (preview, seek bar), `CueList`, `SyncSheet`, `StyleSheet`, `RawEditor`, `TranslateSheet`, `ExportSheet`, `DraftStore` (autosave), `UndoHistory` |
| `ai/` | `AiProvider` (each service's web API and error replies), `SubtitleTranslator` (groups, retries, the prompt), `LineReader` (reads a reply while it is being written), `Transport` (HTTP, replaced in tests), `AiSettings` (settings and encrypted keys) |
| `export/` | `VideoExporter` (Media3 Transformer), `SubtitleOverlay`, `ExportQuality`, `QuickExport` and `SubtitleTrack` (subtitles as a track), `VideoName` (safe file names), `ExportService` (foreground service), `Exports` (shared export state), `Gallery` |

The font is `res/font/noto_sans_myanmar_bold.otf` (Noto Sans Myanmar Bold 2.001). Its SIL Open Font License must ship
with the app, and is in `assets/licenses/`.

## Rules that must keep holding

1. **The preview and the export draw with the same class, `LookRenderer`.** Never draw subtitles any other way, or
   the export can differ from what was shown.
2. **Burmese comes from the bundled font, and everything else falls back to the phone's fonts.** The Burmese font has
   no Latin letters. Using it alone would draw squares for English, so keep the fallback in `subtitleTypeface`.
3. **Sizes are fractions of the frame's shorter side**, so that they look the same at every quality.
4. **`SubtitleOverlay` hands Media3 colors that are not premultiplied.** Media3's `CanvasOverlay` applies opacity twice,
   which darkens anything see-through. Don't switch back to it.
5. **The preview must release its decoder before an export starts** (`releaseDecoder`) **and while the app is hidden**
   (`setVisible`). Otherwise 4K exports fail with `NO_MEMORY` on the phone. One video paused in a hidden app is enough
   to cause it, whatever speed or priority the encoder asks for.
6. **Use `[0-9]` in regular expressions, not `\d`.** On Android `\d` also matches Burmese digits.
7. **Clock text beside the seek bar has a fixed width** (`ClockText`), or the seek bar moves during playback.
8. **API keys never go in an address, a log, a saved screen state or the project.** Provider error text can quote the
   user's subtitles, so show it but don't log it.
9. **Export goes through a temporary file** and appears in the gallery only when complete. Quick export writes directly to
   the gallery entry, which stays hidden until it is complete.
10. **Open videos with the file picker, not the photo picker.** The photo picker gives a number in place of the file's name.

## Build and test

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
```

The phone tests need a phone, connected by USB, unlocked and with its screen on. Run them like this:

```bash
adb install --user 0 -r app/build/outputs/apk/debug/app-debug.apk
```

```bash
adb install --user 0 -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
```

```bash
adb shell am instrument -w com.agmmtoo.sartenhto.debug.test/androidx.test.runner.AndroidJUnitRunner
```

- **Development builds are a separate app**, `com.agmmtoo.sartenhto.debug`, so the released app and its data stay
  untouched. `--user 0` matters: without it the app is installed for every user of the phone, and a copy signed with
  another key under any user blocks installing a release.
- "No compose hierarchies found" means that the app wasn't on screen, usually because the phone's screen went off.
- The tests allow notifications for the app, and leave files in `/sdcard/Android/data/com.agmmtoo.sartenhto.debug/files/`.
  Afterwards, delete those, uninstall `com.agmmtoo.sartenhto.debug.test` and put the notification permission back.
- Screen tests fail with "No compose hierarchies found" when the phone is locked. It locks after a minute without use, so
  unlock it right before a run.
- The emulator's hardware video decoder failed during export. `VideoExporterTest` uses a software one there.

Phone tests:

| Test | Checks |
|---|---|
| `BurmeseTextTest` | Every letter in the three Burmese Unicode blocks comes from the bundled font, stacked letters combine, and other languages have no squares |
| `AiConnectionTest` | Reaches each real provider with a made-up key and gets the expected refusal. Costs nothing |
| `VideoExporterTest` | Subtitles appear on the exact frame, sound is kept, silent videos work, and exported styles and watermark match the preview |
| `QuickExportTest` | MP4, turned, silent and MKV videos: same picture and sound data, and a player shows the right texts |
| `EditorFlowTest` | The real screen: editing, timing, styling, a still seek bar, 4K export, export after leaving the app, cancel, pasting a translation, a 2,000-line file as text, AI translation with a stand-in provider |

## Releases

- `check.yml` builds, lints and runs the unit tests on every push to `main` and every pull request. The phone tests need a
  real phone, so run them before a release.
- `release.yml` runs when a tag such as `v0.1.0` is pushed. It builds and signs the APK, records where it was built, and
  puts it on GitHub Releases. The tag sets the version name and number.
- The signing key is **not in the project**. It is in the secrets `KEYSTORE_BASE64` and `KEYSTORE_PASSWORD` of the
  repository's `release` environment. The owner keeps the original. If it is lost, nobody can update an installed app any
  more: they would have to uninstall it, and lose their unfinished work.
- A locally built debug app has a different signature. It has to be uninstalled before a release can be installed.
- Release builds are shrunk as a whole. The template's `packageScope`, which shrinks only some packages, built an app that
  crashed at launch. **Always start a release build on a phone before tagging**: neither the unit tests nor the phone tests
  (which use the debug build) notice such a problem.
- The app icon is the first letter of စာတန်းထိုး, from the bundled font, in front of a subtitle line whose two ends show.
- The actions are pinned to exact commits. Dependabot suggests updates once a month.

## Known limits

- In "Edit as text", typing in a 2,000-line file lags: about 0.8 seconds per key in a debug build. Pasting the whole file
  took about 3.5 seconds.
- Text after the last line of a chat reply that is not in a code block becomes part of the last subtitle.
- A stopped translation's finished lines are lost if the app is closed.

## Not tested yet

- Translating a whole film in one request with a real key: the quality, speed and cost of the results.
- Long films (test videos are 4 to 8 seconds) and running out of storage. An export needs about twice the finished
  video's size for a moment.
- HDR videos. They are converted to standard color.
- Landscape layout, and how the export notification looks.
- Any phone other than a Nothing A069 with Android 17.

## Conventions

- Never add Claude or other AI attribution to commits or pull requests.
- Comments explain why, not what. All visible text is in `strings.xml`.
