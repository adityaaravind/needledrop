# Needledrop

A turntable for a Fire tablet that sits on top of a Bluetooth record player. Search Spotify, pull a sleeve out of the crate, and the record slides onto the platter. Drag the needle to any groove to play from there. Cats dance while it spins and fall asleep when it stops.

![A record playing, with three cats dancing beside it](docs/playing.png)

Without a Spotify client ID the app runs in demo mode: six invented records and no sound.

## Set it up

You need a Spotify Premium account, and the Spotify app installed and logged in on the tablet.

1. Create an app on the [Spotify dashboard](https://developer.spotify.com/dashboard). Tick **Web API** and **Android**, then enter:

   | Field | Value |
   | --- | --- |
   | Redirect URI | `needledrop://signed-in` |
   | Android package | `io.github.adityaaravind.needledrop` |
   | SHA-1 | the output of `./gradlew signingReport` |

2. Put the app's client ID in `gradle.properties` as `spotifyClientId=`. It is public, not a secret.
3. Build with `./gradlew assembleRelease`. This needs JDK 17 and the Android SDK.
4. Turn on developer options and ADB on the tablet, then run `adb -d install -r app/build/outputs/apk/release/app-release.apk`.
5. Pair the tablet with the record player in Bluetooth settings, then open Needledrop and sign in.

Builds are signed with `sideload.keystore`, which is not in git. Keep a backup: with a different key the SHA-1 changes and the installed app has to be removed before updating. Without the file, builds use your computer's debug key.

## Good to know

- Everyone plays through the one signed-in account. Spotify asks for a new sign-in every 180 days.
- Landscape only.
- The cats dance at 100 beats per minute, not to the tempo of the song.

## Where things are

| Folder | What it does |
| --- | --- |
| `ui/` | Turntable, crate, colours taken from the album cover |
| `cats/` | The cats: sculpted in code, drawn with OpenGL |
| `spotify/` | Sign-in, search, and control of the Spotify app |

The typeface is [Anybody](https://github.com/Etcetera-Type-Co/Anybody), under the SIL Open Font License. Not affiliated with Spotify.
