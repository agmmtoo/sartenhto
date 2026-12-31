<img src="docs/icon.svg" width="96" alt="">

# Sartenhto · စာတန်းထိုး

An Android app for editing subtitles and putting them into videos. No ads, no account, and Burmese that comes out right
in the finished video.

## What it does

- Edit SRT subtitles line by line with a live preview, or the whole file as text
- Shift all subtitles, or fix ones that drift
- Style the subtitles, and add a text watermark
- Export with the subtitles drawn into the picture, at the original size, 1080p or 720p
- Quick export: adds the subtitles as a track in seconds, for players such as VLC
- Translate with AI, using your own OpenAI, Gemini or Claude key

## Install

You need **Android 15 or newer**.

1. Open the [latest release](https://github.com/agmmtoo/sartenhto/releases/latest) on your phone and download the
   `.apk` file.
2. Open the file. Android asks you to allow installs from your browser the first time.

To check that an APK was built from this source:

```bash
gh attestation verify sartenhto-v0.1.0.apk --repo agmmtoo/sartenhto
```

## Privacy

Videos stay on your phone. The app goes online only when you use AI translation. It then sends the subtitle text, your tone and
your instructions to the provider you chose, with your key. The key is stored encrypted on the phone and is left out of backups.

## Build it yourself

```bash
./gradlew :app:assembleDebug
```

[SPEC.md](SPEC.md) explains how the app works, its rules, and how to run the tests.

## License

[MIT](LICENSE)

## Credits

The Burmese font is [Noto Sans Myanmar](https://github.com/notofonts/myanmar), under the
[SIL Open Font License](app/src/main/assets/licenses).
