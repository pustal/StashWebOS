# Third-party notices

Stash for webOS is licensed under the GNU Affero General Public License v3.0
only (`LICENSE`). It ships the following third-party components; their full
licence texts are in `licenses/` (also installed with the app, next to this
file).

| Component | Use | Licence |
|---|---|---|
| [qrcode-generator](https://github.com/kazuhikoarase/qrcode-generator) by Kazuhiko Arase | QR codes in the link dialog and Settings → About (bundled into `app.js`) | MIT (`licenses/qrcode-generator.txt`) |
| [Figtree](https://github.com/erikdkennedy/figtree) by The Figtree Project Authors, via [Fontsource](https://fontsource.org) | Body text font (`fonts/`) | SIL OFL 1.1 (`licenses/Figtree-OFL.txt`) |
| [Bricolage Grotesque](https://github.com/ateliertriay/bricolage) by The Bricolage Grotesque Project Authors, via [Fontsource](https://fontsource.org) | Heading font (`fonts/`) | SIL OFL 1.1 (`licenses/BricolageGrotesque-OFL.txt`) |

The Android app (`android/`) also ships these Android Jetpack libraries by
Google (The Android Open Source Project), and Kotlin's standard library, all under the Apache License 2.0
(`licenses/Apache-2.0.txt`):

| Component | Use |
|---|---|
| [androidx.activity](https://developer.android.com/jetpack/androidx/releases/activity) | The app's screen, and the Back button and gesture |
| [androidx.core](https://developer.android.com/jetpack/androidx/releases/core) | Full screen, links |
| [androidx.media](https://developer.android.com/jetpack/androidx/releases/media) | The media notification and lock-screen controls |
| [androidx.media3](https://developer.android.com/jetpack/androidx/releases/media3) (ExoPlayer, HLS, UI) | Plays the scenes |
| [androidx.webkit](https://developer.android.com/jetpack/androidx/releases/webkit) | Serves the bundled web app to the WebView |
| [Kotlin standard library](https://github.com/JetBrains/kotlin) by JetBrains | The wrapper is written in Kotlin |

The build tools (esbuild, @webos-tools/cli, Gradle, the Android Gradle plugin,
Kotlin) are used to build the apps and are not part of them.

The app icons, splash screen and Android TV banner are based on the logo of
[Stash](https://github.com/stashapp/stash), the media server this app is a
client for (AGPL-3.0). Stash for webOS is an unofficial client, not
affiliated with or endorsed by the Stash project. "QR Code" is a registered
trademark of DENSO WAVE INCORPORATED.
