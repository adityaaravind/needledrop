# Needledrop

A turntable for a Fire tablet that sits on top of a Bluetooth record player. Search Spotify, pull a sleeve out of the crate, and the record slides onto the platter. Drag the needle to any groove to play from there. Cats dance while it spins and fall asleep when it stops.

![A record playing, with three cats dancing beside it](docs/playing.png)

The 1.0 release only signs in Spotify accounts its owner has added. To use it with your own account, build it with your own client ID as below. To just look around, install the demo release: six invented records and no sound.

## Set it up

You need a Spotify Premium account, and the Spotify app installed and logged in on the tablet.

1. Create an app on the [Spotify dashboard](https://developer.spotify.com/dashboard). Tick **Web API** and **Android**, then enter:

   | Field | Value |
   | --- | --- |
   | Redirect URI | `needledrop://signed-in` |
   | Android package | `io.github.adityaaravind.needledrop` |
   | SHA-1 | the output of `./gradlew signingReport` |

2. Put the app's client ID in `gradle.properties` as `spotifyClientId=`, replacing the one there. It is public, not a secret. Left blank, the app builds in demo mode.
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

Third-party parts, with their licences in `licenses/`: the [Anybody](https://github.com/Etcetera-Type-Co/Anybody) typeface (SIL Open Font License) and the [Spotify App Remote SDK](https://github.com/spotify/android-sdk) (Apache 2.0). Not affiliated with Spotify.
