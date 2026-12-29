# MuzPleer

[Русский](README.md) · **English**

[![Latest release](https://img.shields.io/github/v/release/OlegChe77/muzpleer?color=d9a21b)](../../releases/latest)
[![Android 8+](https://img.shields.io/badge/Android-8.0%2B-3ddc84)](#install)
[![MIT license](https://img.shields.io/badge/license-MIT-lightgrey)](LICENSE)

<p align="center">
  <img src="docs/muzpleer-info.png" width="420" alt="MuzPleer poster in Russian: an Android music player styled as a cassette tape">
</p>

An Android music player styled as a cassette tape. It plays music from your phone or a USB drive, streams Russian internet radio, and has a 10-band equalizer, synced lyrics and a vocal remover for karaoke. No accounts, no ads. The interface is in Russian.

**[⬇ Download the latest version (zip)](https://github.com/OlegChe77/muzpleer/releases/latest/download/MuzPleer.zip)** (`MuzPleer.zip`, about 2.5 MB, contains the APK)

## Features

- **Local library:** songs, artists, albums and folders, sorting, an alphabet strip and favourites. Titles are built from tags, file and folder names. Tags in legacy Cyrillic encodings (cp1251, KOI8-R, cp866) are fixed.
- **USB drives:** the player scans USB drives and memory cards itself, even when Android has not indexed them (common on car head units). You can also pick a folder by hand.
- **Radio:** a tab with popular Russian stations. The player reconnects by itself after a dropped connection.
- **Self-update:** on start the player checks GitHub for a newer build and offers to install it.
- **Cassette screen:** spinning reels and a label with the artist and title. Swipe the cassette or the mini player to change songs.
- **Equalizer:** 10 bands from 31 Hz to 16 kHz (±12 dB), a bass knob, 10 presets and a custom one. The audio processing is built into the app rather than using the system equalizer. Volume is adjusted automatically, so boosting bands does not clip.
- **Lyrics:** a lyrics card replaces the cassette and highlights the current line. Tap a line to seek to it. Lyrics come from a `.lrc` file next to the song, from the song's tags or from the web (lrclib, NetEase, Genius). Found lyrics are saved on the phone.
- **Vocal remover:** removes the centre of a stereo mix and keeps the bass. The strength is adjustable.
- Fade-in and fade-out, sleep timer, notification and lock-screen controls, a 4×1 home-screen widget, a quick-settings tile, and resuming where you left off.

## Install

1. Download **[MuzPleer.zip](https://github.com/OlegChe77/muzpleer/releases/latest/download/MuzPleer.zip)** to your phone and unzip it.
2. Open `MuzPleer-1.0.apk` and allow installs from that source if Android asks.
3. Launch the app and grant access to your music.

## Build

JDK 17+ and Android SDK (compileSdk 37). Kotlin, Jetpack Compose, Media3.

```
gradlew :app:testDebugUnitTest :app:assembleDebug
```

A signed `assembleRelease` needs your own key in `keystore/` (see `app/build.gradle.kts`).

## License

[MIT](LICENSE)
