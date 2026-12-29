# Sirium for Android

A native controller for the Hama SIRIUM1000ABT that also turns the phone into an AirPlay bridge for it. Needs Android 12 or later on a 64-bit phone. No root, no account, no cloud.

- **Player:** title, cover, play/pause/skip where the source allows it, and volume, also in Android's media controls, on the lock screen and with the volume keys
- **AirPlay:** the phone announces the speaker to iPhones, iPads and Macs and forwards the sound
- **Cast this phone:** sends what the phone plays to the speaker
- **Settings:** name, stereo/left/right, Alexa tone, signal, firmware, and putting the speaker on Wi-Fi

## Build

Android Studio is enough. From the command line:

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
```
```bash
./gradlew testDebugUnitTest assembleRelease
```

Release builds are signed when `keystore.properties` (`storeFile`, `password`) exists. That file and the key are not in git; back them up, because Android only accepts updates signed with the same key. The debug build is a separate app (`app.sirium.debug`).

AirPlay needs one more step first. The app runs AirConnect's `airupnp` 1.12.8 as a child process, and that program is not in this repository. Build it with the NDK, git, perl and make:

```bash
./bridge/build.sh
```

This writes `app/src/main/jniLibs/arm64-v8a/libairupnp.so`, which git ignores. Without it the app still builds and everything except AirPlay works. `bridge/android.patch` and `bridge/libraop.patch` add direct connection to one known speaker, status lines on stdout, cover files and remote-control commands.

## Test without the speaker

```bash
python3 tools/fake_speaker.py
```

This stands in for the speaker on the network and never plays sound; the app finds it by searching. `tools/airplay_sender.py HOST PORT` plays the part of an iPhone.

## Limits

- AirPlay needs the phone to be at home with the switch on. Music and video from a Mac or iPhone were in sync when tested, including a YouTube sync test.
- Some apps forbid capture and are silent when casting. The app says so.
- While casting, Android keeps the volume keys for the phone once you leave the app. Use Quieter and Louder in the media controls.
- MID 65 and 69 (firmware) are blocked in `LuciCodec`: MID 65 once left the speaker in its bootloader.

## Third-party code

The AirPlay bridge that `bridge/build.sh` builds contains code by other authors. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for the components and their licences.
