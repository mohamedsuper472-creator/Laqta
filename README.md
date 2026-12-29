# Laqta (لقطة)

Records the screen, saves clips of what just happened, takes screenshots and edits videos. It comes in two forms that share
the same recorder and the same editor:

- **Mod**: a Fabric client mod for Minecraft 1.21.11. Needs Fabric Loader and Fabric API; Mod Menu is optional.
- **Computer app**: a program for 64-bit Windows 10 and 11 that records any program or game. Nothing else has to be installed.

| Action | Mod | App |
| --- | --- | --- |
| Start / stop recording | F9 | F9 |
| Save the last seconds (first press turns Clip Mode on) | F8 | F8 |
| Open Laqta | F10 | F10 |
| Screenshot | the game's F2 | F7 |

The keys can be changed: in the game's Controls for the mod, in Settings > Recording for the app.

## Recording

- 360p to 4K at up to 120 FPS, on the graphics card's video chip when there is one.
- The microphone is cleaned of noise and kept apart from the other sound, so voice changers leave the game alone.
- Encoding runs in a separate program. In the app the pictures never even pass through Laqta itself.
- The app's small clock and messages are left out of the video (Windows 10 version 2004 or newer).

## Editing

- Timeline with several tracks: split, trim, layers, freeze, reverse, detached sound, undo, snapping, movement points.
- 10 templates that cut the videos on the beat, 28 effects, 21 filters, 33 transitions, speed curves, masks, removing a
  background color, blending, 45 stickers, animated text styles, captions, voice-over and voice changers.
- 8 songs and over 100 sound effects made for Laqta, silence cutting and beat finding.
- Shares to Discord: straight to a channel through its webhook link, or copied for pasting into any chat (Windows and
  macOS). Videos are shrunk to fit the size limit. The webhook link stays in the settings file; do not share that file.
- English and Arabic.

## Build

    ./gradlew build                                        # the mod, in build/libs
    desktop/build.sh <Windows JDK 21 folder> <output>      # the Windows installers and update.json, on Linux
    desktop/encoder/build.sh                               # laqta-screen.exe, only when the FFmpeg version changes

## Updates of the app

The app reads `update.json` at `app_updates` (`gradle.properties`) every few hours and offers a newer version; the user decides.
The installers and `update.json` are kept in this repository; the `updates` branch, which the app reads, points at the same commit as `main`.
To publish one: raise `mod_version`, write the news in `desktop/news.txt`, build, and put the three files from the output
folder at that address. Raise `app_base` when Java or FFmpeg changed, so that everyone gets the full installer. Downloads
are checked against the SHA-256 in `update.json`.

Shared code is in `src/main/java/dev/laqta/{core,audio,capture,edit,share,studio}`, the Minecraft part in `game`, `gui` and
`mixin`, and the computer app in `desktop`. `tools` holds the programs that made the sounds, songs, stickers and previews.

Licensed under GPL-3.0-or-later. See `THIRD-PARTY.md` for what comes from others.
