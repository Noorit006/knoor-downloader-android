# K.Noor Downloader for Android

Free Android video downloader by **K.Noor Tools**. Public videos from YouTube, Facebook, Instagram and the other sites yt-dlp supports. Windows version: [knoor-downloader](https://github.com/Noorit006/knoor-downloader).

- Paste a link, or *Share → K.Noor Downloader* from any app
- Best / 1080p / 720p / 480p MP4, or MP3 audio
- Keeps downloading in the background (notification with progress and Cancel)
- Saves to `Download/K.Noor Downloader`
- Updates yt-dlp by itself once a day, or with **Update engine**

Download the APK from [Releases](../../releases). Android 7.0 or newer.

## Build

APKs are built by GitHub Actions (`.github/workflows/build.yml`) on every push; a `v*` tag publishes a release. Local build: Android Studio, or `gradle assembleRelease` with JDK 17 and the Android SDK.

Signing uses repository secrets `KS_B64` (base64 keystore), `KS_PASS`, `KS_ALIAS`. Without them the APK gets a debug key.

## Credits and license

- [yt-dlp](https://github.com/yt-dlp/yt-dlp) (Unlicense)
- [youtubedl-android](https://github.com/JunkFood02/youtubedl-android) (GPL-3.0), which bundles Python and FFmpeg

Because youtubedl-android is GPL-3.0, this app is released under the **GNU GPL v3** (see `LICENSE`).

Only download content you have the right to download.
