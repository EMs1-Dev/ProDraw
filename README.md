<div align="center">

<img src="docs/icon.png" alt="ProDraw icon" width="128">

# ProDraw

**A full drawing studio for Android, made for pen and fingers.**

[<img src="https://raw.githubusercontent.com/machiav3lli/oandbackupx/034b226cea5c1b30eb4f6a6f313e4dadcbb0ece4/badge_github.png" alt="Get it on GitHub" height="80">](https://github.com/EMs1-Dev/ProDraw/releases/latest)
[<img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" alt="Get it on Obtainium" height="80">](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/EMs1-Dev/ProDraw)

[![Version](https://img.shields.io/github/v/release/EMs1-Dev/ProDraw?label=version&color=7a5cd6)](https://github.com/EMs1-Dev/ProDraw/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/EMs1-Dev/ProDraw/total?label=downloads&color=7a5cd6)](https://github.com/EMs1-Dev/ProDraw/releases)
[![Android 10+](https://img.shields.io/badge/Android-10%2B-7a5cd6)](#install)
[![GPL 3.0 license](https://img.shields.io/github/license/EMs1-Dev/ProDraw?label=license&color=7a5cd6)](LICENSE)

</div>

ProDraw is a drawing app for tablets and phones: editable brushes that respond to pen pressure and tilt, layers, animation, 3D painting and color management. It is free, has no ads and no tracking, and is open source. It speaks English and Italian.

Version 0.22 is a trial version: keep a copy of important drawings, by exporting them or with the cloud backup.

## Features
- **Brushes** that can be edited in every detail and tried while you edit them, with pressure curves and tilt for each effect, dual tips, wet paint that mixes and drags on the canvas, and textures from your photos. They are kept in libraries and sets you can reorder and share, with a trash to recover them from. Hold a stroke to pick up the brush it was made with
- **Pen**: preview of the tip under the hovering pen, palm rejection, stabilization, automatic shapes
- **Pills** you arrange yourself: choose which tools and favorite brushes they hold and where they sit, with layouts for sketching, inking and painting
- **Color**: main and secondary, disc, harmonies, palettes with color names, sRGB, Display P3 and CMYK, 8 or 16 bits per channel
- **Layers** with groups, masks, clipping and blend modes; selections, text you can tune letter by letter, crop, adjustments, liquify
- **Versions** of a drawing, to compare with a slider, go back to, or open separately
- **Transform** with two fingers, by typing measures, or by snapping to the other layers, with steps you can undo even later
- **Animation** (from a video too), pages for comics and notebooks, time-lapse, guides and symmetry
- **3D models** to paint part by part (color, metal, roughness), with lights, environments, animations and augmented reality
- **Cloud** on your own server, with Nextcloud or WebDAV: a backup, or the same drawings on all your devices
- **Other apps**: drag files in and out, “Open with” and “Share”, photos from the camera, export of several drawings at once
- **Accessibility**: one-finger controls, screen reader, high contrast, larger text, color names, sounds, a filter for shaky hands and tolerant touch
- Signature and author, canvas on an external display, widget with the last drawing, light and dark theme

| | Import | Export |
|---|---|---|
| Images | PNG, JPEG, WebP and Android's other formats, PSD, OpenRaster | PNG, JPEG, TIFF, PDF, PSD, OpenRaster, one PNG per layer |
| Pages | PDF | multi-page PDF, archive of PNGs |
| Motion | MP4 and Android's other videos | MP4 (H.264 or HEVC), transparent WebM, GIF, animated PNG, PNG sequence |
| 3D models | OBJ, STL, glTF, GLB, USDZ, USD | GLB, USDZ, OBJ, textures as PNG |
| Brushes | `.brush`, `.brushset`, `.abr`, `.probrush`, images | `.probrush` |
| Palettes | `.swatches`, `.ase`, `.aco`, `.gpl`, images, camera | `.ase` |

## Install
Download the APK from the [latest release](https://github.com/EMs1-Dev/ProDraw/releases/latest) and open it on the device: Android asks you to allow installing from this source. With [Obtainium](https://obtainium.imranr.dev) you also get the updates.

Updates install over the previous version without losing your drawings.

Found a problem? [Report it here](https://github.com/EMs1-Dev/ProDraw/issues).

## Cloud
In Settings › Cloud, type the address of your Nextcloud and approve the access in the browser: ProDraw gets a password of its own, which you can revoke at any time. For other services choose “Another WebDAV server” and enter address, name and password.

- **Sync** keeps the same drawings on all connected devices, deletions included. **Backup only** just sends them to the server.
- If the same drawing changes in two places, both versions are kept.
- Drawings deleted from a device can be recovered from the server for 30 days.
- Brushes, palettes and settings stay on the device.

On the server everything is in the `ProDraw` folder: `index` has one small file per drawing, `drawings` has their contents. Leave them as they are; to get images out, export them from the app.

## Privacy
ProDraw has no accounts, ads, statistics or servers of its own. It uses the network only if you connect a cloud, and then only to talk to the server you chose. The password is stored encrypted with a key that never leaves the device. Drawings on the server are not encrypted: whoever runs it can read them.

The camera is used only for photos, palettes and augmented reality, when you ask for them. Augmented reality is provided by Google (see [License](#license)).

## Translate
The texts in the code are in Italian and act as keys; each language is a [gettext](https://www.gnu.org/software/gettext/) file, which translation programs such as Poedit can open. To add one:
1. Copy `app/src/main/assets/lang/en.po` to `<code>.po` and translate it.
2. Copy `app/src/main/res/values` (only `strings.xml`) to `values-<code>`, translate it and set `lang` to the code.
3. Add the language to `Lang.all` in `Lang.kt` and to `app/src/main/res/xml/locales.xml`.

`LangLogicTest` tells what is missing. A text without a translation is shown in Italian.

## Build
Kotlin and Jetpack Compose, with its own graphics engine in OpenGL ES 3.0. You need JDK 17 or later and the Android SDK.

    ./gradlew assembleDebug

The APK ends up in `app/build/outputs/apk/debug/app-debug.apk`. Run the tests on the computer with `./gradlew testDebugUnitTest`, and those on a connected device with `./gradlew connectedDebugAndroidTest`.

`build.sh` is a shortcut that uses the tools in another folder of my computer, if they are there.

## Structure
In `app/src/main/java/com/enricomika/prodraw`:
- `engine/` – engine: layers, strokes, adjustments, history (`Engine.kt`), shaders (`Shaders.kt`), immutable document (`Doc.kt`), 3D models (`Mesh.kt`, `Solid.kt`, `Rig.kt` for animations, `Scene.kt` for lights and environments), color and profiles (`Color.kt`)
- `brush/` – brush parameters and built-in brushes
- `input/` – pen, fingers, gestures, shapes, transformations and alignment
- `io/` – drawing storage (`ArtworkStore.kt`), import and export (`Psd.kt`, `Abr.kt`, `Models.kt`, `Usd.kt`, `Film.kt` for videos and PDF, `Export.kt`, `WebM.kt`, `Lapse.kt`), repeating textures (`Seamless.kt`), signature and author (`Signature.kt`), ICC profiles (`Profiles.kt`), cloud (`Dav.kt` for WebDAV, `CloudSync.kt` for the comparison, `Cloud.kt` for account and timing)
- `ui/` – interface
- `Lang.kt` – languages
- `Editor.kt` – editor state and actions
- `WhatsNew.kt` – the news shown after an update
- `ArActivity.kt` – augmented reality
- `Projector.kt` – canvas on an external display
- `LastWidget.kt` – widget with the last drawing

## Publish a version
1. Update `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Add the `## <version> - <date>` section to `CHANGELOG.md`: it becomes the text of the GitHub release. Update `WhatsNew.kt` too: a test checks that they match.
3. Push the `v<version>` tag: GitHub Actions runs the tests, builds the signed APK and publishes the release.

The secrets `RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASSWORD` are required.

## License
Copyright © 2026 EMs1-Dev

ProDraw is free software: you can use, modify and redistribute it under the terms of the [GNU General Public License, version 3](LICENSE). If you distribute a modified version you must publish its code under the same license. The program comes with no warranty.

Additional permission under section 7 of the GPL 3: you may combine ProDraw with Google's ARCore SDK and distribute the result, even though that SDK is not covered by the GPL.

Third-party components:
- AndroidX, Jetpack Compose, the Kotlin libraries, [OkHttp](https://square.github.io/okhttp/) and Okio: Apache 2.0 license;
- bundled CMYK print profile (`app/src/main/assets/icc`): [Compact ICC Profiles](https://github.com/saucecontrol/Compact-ICC-Profiles), public domain (CC0);
- ARCore SDK, © Google LLC, under [its own terms](https://developers.google.com/ar/develop/terms). Augmented reality uses [Google Play Services for AR](https://play.google.com/store/apps/details?id=com.google.ar.core), provided by Google and governed by the [Google Privacy Policy](https://policies.google.com/privacy).

ProDraw is an independent project, not affiliated with the makers of the programs whose files it reads.
