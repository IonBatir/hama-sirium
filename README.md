# Sirium for Android

A native controller for the Hama SIRIUM1000ABT. Needs Android 12 or later. No root, no account, no cloud.

- **Player:** title, cover, play/pause/skip where the source allows it, and volume, also in Android's media controls, on the lock screen and with the volume keys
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

## Test without the speaker

```bash
python3 tools/fake_speaker.py
```

This stands in for the speaker on the network and never plays sound; the app finds it by searching.

## Limits

- No AirPlay: run [AirConnect](https://github.com/philippe44/AirConnect) (`airupnp`) on a router or another always-on device instead. Sirium then shows "AirPlay" in the player, but no song details. Earlier versions ran it on the phone; see the git history.
- Some apps forbid capture and are silent when casting. The app says so.
- While casting, Android keeps the volume keys for the phone once you leave the app. Use Quieter and Louder in the media controls.
- MID 65 and 69 (firmware) are blocked in `LuciCodec`: MID 65 once left the speaker in its bootloader.
