# Transformer for Android

The same app as [the one for the iPhone](../Transformer/README.md): music first, and a Files tab that downloads, opens, unpacks and converts files. It's an app of its own, made of Android's own parts, for Android 9 and newer. Everything happens on the phone.

## Install it

1. **Get the file.** On GitHub open **Actions**, choose the latest *Transformer Android app* run and download **Transformer-android** at the bottom. Unzip it to get the `.apk`.
2. **Open it on the phone** and allow your browser or file manager to install apps when Android asks.

There's no computer in between, and it doesn't stop working after a week. A newer version installs over the old one and keeps everything, as long as both were signed with the same key (see below).

## What's different from the iPhone

- **Widgets and buttons:** six widgets for the home screen, and three buttons for the quick settings (play and pause, Feel the music, Play my mix). *Music settings → Widgets* adds them.
- **Other apps' music:** Transfer reads the songs and playlists on the phone. Apple Music comes over by link, or with a library file from a computer.
- **Text in pictures** isn't read, so pictures don't turn into text.
- **Cars, watches, headphones and assistants** use Android's own way to talk to music apps.

## Build it

| What | How |
|---|---|
| Engines (FFmpeg, 7-Zip, libarchive, QuickJS and others) | `../Transformer/scripts/build-deps.sh android-arm64`, then `scripts/build-native.sh android-arm64`; also for `android-x86_64`, and `linux` for the tests |
| Downloader | `scripts/prepare-python.sh` |
| App | `./gradlew :app:assembleRelease` |
| Tests without a phone, with pictures in `build/shots` | `./gradlew :app:testDebugUnitTest` |
| Tests on an emulator | `scripts/walk.sh 36 app.apk walk.apk out` |

GitHub does all of this for every push (`.github/workflows/android.yml`), the last one on Android 9, 13 and 16. `[walk: FilesWalk#moving,MusicWalk]` in a commit message walks only there.

**The key.** Android only installs an update that's signed like the app before it. The key isn't in this repository because everybody can read it. For the app from GitHub, put it into the repository's secrets: `ANDROID_KEY` (the keystore in base64) and `ANDROID_KEY_PASSWORD`. On a computer it's `own.keystore` and `signing.properties` in this folder. Without a key the app is signed with a throwaway one, and updates need the old app to be removed first.

## Where things are

- `app/src/main/kotlin/…/core`: files, archives, documents, pictures, video, the downloader
- `app/src/main/kotlin/…/music`: player, queue, recommendations, offline, transfer, haptics, widgets
- `app/src/main/kotlin/…/ui`: every screen
- `native`: the bridge to the engines, which are shared with the iPhone app
- `walk`: a robot that uses the app like a person
