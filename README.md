<p align="center"><img src="assets/icons/largeIcon.png" width="128" alt="Stash for webOS icon"></p>

# Stash for webOS (and Android)

An unofficial [Stash](https://github.com/stashapp/stash) client for LG webOS TVs, made for the remote and careful with the TV's small storage. Since 1.4 it also runs on Android TV, Google TV, phones and tablets (see [Android](#android)).

It is inspired by the Android TV clients [StashAppAndroidTV](https://github.com/damontecres/StashAppAndroidTV) and [Sinema](https://github.com/visorcraft/Sinema), and was tested against Stash v0.31. It needs Stash v0.27 or newer, the version that renamed movies to groups.

If you enjoy it, please consider [buying me a Ko-fi](https://ko-fi.com/pustal).

## Screenshots

| Home | Scenes |
| :---: | :---: |
| <img src="docs/screenshots/home.png" alt="Home"> | <img src="docs/screenshots/scenes.png" alt="Scenes"> |
| **Scene page** | **Player** |
| <img src="docs/screenshots/scene.png" alt="Scene page"> | <img src="docs/screenshots/player.png" alt="Player"> |
| **Performers** | **Performer page** |
| <img src="docs/screenshots/performers.png" alt="Performers"> | <img src="docs/screenshots/performer.png" alt="Performer page"> |
| **Gallery** | **Filter panel** |
| <img src="docs/screenshots/gallery.png" alt="Gallery"> | <img src="docs/screenshots/filter.png" alt="Filter panel"> |

<sub>Shown with a demo library of procedurally drawn landscapes and fictional performers, on a Stash v0.31 server.</sub>

## Features

- **Home**: Continue watching, Recently added, New releases, Favourite performers, Recent galleries, Groups, Watch again, a shuffled row and Popular tags. The large banner at the top shows whatever card is highlighted. Or, under Settings → Home screen, use the front page you set up in Stash itself (its saved-filter and "recently added/released" rows).
- **Browse**: Scenes, Groups, Markers, Galleries, Images, Performers, Studios and Tags, each with sort options (remembered per section), quick toggles (Unwatched, In progress, Favourites, names-only tags), a **Filter** panel (text search, rating, tags, performers and studios with match all/any and exclusions, organized, resolution, length, date, O-count, number of performers, markers, file path, gender, age, country and scene/image counts, depending on the section, plus **More criteria** for any other number, date, text, yes/no, resolution or tag/performer/studio field the server offers, nested filters such as "performers matching…" or "studios matching…", and **Or match instead…** / **But not…** combinations) and your **saved filters** from Stash, which you can also create, update, rename and delete from the TV.
- **Markers**: browse every scene marker on its own, by date, title, scene, time or duration. Choosing one plays its scene from that point. Tag pages have a Markers tab too. With editing on, markers can be added, changed and deleted (see Editing and Player).
- **Scene page**: Resume / Play from start, details, tech info, performers, studio, groups, galleries, tags and markers. Choosing a marker starts playback at that point.
- **Performer, studio and tag pages** have tabs for their scenes, galleries, images and groups, plus markers on tag pages (empty tabs are hidden). Animated tag images (GIF, WebP, APNG) can stay animated: see Settings → Animated thumbnails. You can mark a performer as a favourite from their page.
- **Galleries**: cover, details, chapters (each opens the viewer at that image), performers, tags, linked scenes and the gallery's images.
- **Groups** (Stash's former "movies"): front and back covers, synopsis, sub-groups and scenes in running order.
- **Play all and Shuffle** on every scene list (the Scenes section, a group, and the Scenes tab of a performer, studio or tag): Play all plays the list back to back in its current sort, with its filters and search; Shuffle plays the same scenes in a random order. Up to 200 scenes are queued at a time.
- **Image viewer**: full screen, Left/Right through the whole result (further pages load as needed), Play for a slideshow (speed in Settings). OK opens a panel with details and **Zoom in/out, Rotate, Slideshow and Edit**. When zoomed in, the arrows move around the image and Back returns to the whole image. Animated GIFs keep moving and short clips play.
- **Editing** (Edit button on scene, gallery, group, performer, studio and tag pages, and in the image viewer). Every change saves straight away:
  - details: titles and names, studio codes, dates, director, photographer, descriptions (in a larger text box), links (URLs), aliases, and for performers gender, birth/death date, country and height; group length
  - images from a URL (performers, studios, tags, group front/back covers; Stash downloads them), and a scene's cover from any frame of the video
  - ratings (half stars), favourites, O-count and Organized
  - a scene's tags, performers, studio, galleries and groups (search-as-you-type picker; for a group you also set the scene's number in it)
  - a scene's markers: add one at a typed time, change its title, tag, extra tags, time or end time, or delete it
  - links of galleries (studio, performers, tags, scenes), images (studio, performers, tags, galleries) and groups (studio, tags), and the tags of performers and studios
  - hierarchies: a tag's parent tags and sub-tags, a studio's parent studio, and the groups a group is part of and its sub-groups
  - new tags, performers and studios: when a search finds nothing with that exact name, the picker offers to create it (name only)
  - **scraping** scenes, galleries, images, groups and performers with the scrapers and stash-box servers set up in Stash, or from a page URL (performers are searched by name): a review panel lists each field that would change (title, date, details, links, studio, performers, tags, cover…), each can be skipped, and missing studios, performers and tags are created when applied
  - **deleting** any item; scenes, images and galleries can also have their files deleted from disk (you choose, then confirm, with Cancel highlighted)
  - **several items at once**: in a browse screen, **Select** turns on selection mode (OK picks cards, Back ends it); **Actions** can select every result (all pages, not just the loaded cards), then add or remove a tag, set the rating, mark them organized or favourite, or delete them

  Settings → Editing → Off hides every Edit button (and the library tasks below), for a view-only TV.
- **PIN lock** (Settings → PIN lock): a 4-digit PIN asked for when the app opens and when it comes back from the background, typed with the remote's number keys or the on-screen keypad. After five wrong PINs it waits 30 seconds. It keeps children and guests out; it is not encryption.
- **Library tasks** (Settings → Library tasks): Scan for new files, Generate, Auto tag, Identify and Clean, with a live status line and Stop. **Task options** sets what Scan and Generate do and Identify's sources (saved in Stash, shared with its Tasks page). **Scrapers** installs, updates and removes scraper packages; **Stash-box servers** adds and removes servers such as StashDB.
- **Stash server** settings (Settings → Stash server):
  - library folders (add one by browsing the server's folders, choose videos/images, remove), transcode sizes, hardware acceleration and parallel tasks
  - plugins: turn on or off, change their settings, run their tasks, install or update plugin packages
  - security: set, change or remove the username and password (the TV signs in again by itself), make a new API key
  - more server settings: paths and files (folders can be browsed), previews and sprites, the web interface's options, DLNA (settings, start/stop now), scraping, log settings and a log viewer, database backup and optimise, session length. These panels are built from Stash's schema, so options added in newer Stash versions show up too; grouped options (such as the web UI's image lightbox) open a panel of their own.
- **Search** covers scenes, groups, galleries, performers, studios, images and tags together.
- **Player**:
  - Plays the original file whenever the TV can decode it, so Stash doesn't have to transcode. Otherwise it uses an HLS transcode, and if a source fails it moves on to the next one automatically. Some files can't be seeked when played directly (an MP4 with its index at the end, an MKV without cues); when a jump or the resume point doesn't land, the player switches to a transcode that starts there.
  - Seek thumbnails come from Stash's sprite sheets.
  - Channel Up/Down jump a minute forward/back (presses add up, like Left/Right).
  - When playing a list (Play all or Shuffle), **Previous** and **Next** in the controls (or the Green and Blue buttons) move through it, the top shows the position ("3 of 20"), and the next scene starts by itself a few seconds after one ends.
  - Markers appear on the timeline and in the Markers list, which jumps to one. With editing on, the Markers menu also adds a marker at the current time and edits markers, including moving one, or its end, to the current time. Markers with an end time show as a band on the timeline.
  - Subtitles, and a manual Source picker.
  - With editing on, **Set cover** makes the frame on screen the scene's cover.
  - Saves your resume position and play count back to Stash.
- **Magic Remote**: point and click works alongside the D-pad.
- **About** (Settings): the app version, a check for Stash updates (always shown, even with editing off), and links to the project on GitHub and to Ko-fi as QR codes.
- **New or upgraded Stash servers**: connecting to a Stash that hasn't been set up yet opens a setup panel on the TV (settings file, library folders browsed on the server, database, generated files, cache, covers), then offers a first scan. A database from an older Stash version can be upgraded from the TV too (with a backup first).

## Storage and the image cache

Android TV clients are known to fill a TV's storage with images, mostly tag and performer pictures. There are three reasons: Stash serves *original* images, each image URL has a `?t=<timestamp>` cache buster so every edit creates a new cache entry, and the disk cache keeps everything.

This app handles images differently (see [`src/cache/imageCache.js`](src/cache/imageCache.js)):

1. **No browser disk cache.** Images are fetched with `cache: 'no-store'`, so Chromium never writes them to its HTTP cache.
2. **Shrunk before storing.** Each image is scaled on a canvas to the size it is shown at and re-encoded. A 2 MB poster becomes a ~5–15 KB thumbnail. Animated images (GIF, WebP, APNG) are flattened to a still too by default. Settings → Animated thumbnails → Animated stores them as they are instead (up to 8 MB each), which keeps them moving but fills the cache much faster. Changing the setting refreshes only the animated images, as they are shown.
3. **One entry per image.** Entries are keyed by image path *without* the `t=` buster. A newer version replaces the old one instead of sitting next to it.
4. **A hard size limit.** Settings → Image cache → Storage limit (default 50 MB; 0 = memory only). When the limit is reached, the least recently used thumbnails are deleted. One image can never take more than a tenth of the limit.
5. **Few writes to flash.** The "last used" time is only rewritten every few hours per image.
6. **Large images stay in memory.** The home banner, scene backdrops, seek sprites and full-screen photos in the image viewer are never stored. Viewer photos are scaled to the screen size first, so a 24-megapixel photo doesn't need ~100 MB of RAM to show. Grid thumbnails start from Stash's own 640 px image thumbnails, and Stash's placeholder artwork isn't downloaded at all.
7. **Bounded memory.** The in-memory tier is a capped LRU of object URLs. Images far off screen release their pixels and reload from the cache if you scroll back.

Settings also shows how much space is used, lets you clear the cache, and has a **Tag images → Names only** option that uses no storage for tags at all.

Settings themselves are a few hundred bytes in `localStorage`.

## Requirements

- An LG TV on **webOS 4.0 (2018) or newer**. The bundle is transpiled for Chromium 53.
- A Stash server on your network. If Stash has a password, sign in either with its **API key** (Stash → Settings → Security → API Key) or with the **username and password** (see below).
- Node.js 20 or newer on your computer (`.nvmrc` pins 22, so with nvm just run `nvm install` in the project folder). `npm install` refuses older versions.

## Install on the TV

1. **Turn on Developer Mode on the TV.** Install the *Developer Mode* app from the LG Content Store, sign in with an LG developer account, and turn on *Dev Mode Status* and *Key Server*. The TV restarts. (Developer Mode expires after 50 hours unless you extend it in the app.)
2. **Install dependencies** (this includes the webOS CLI, `ares-*`):
   ```sh
   npm install
   ```
3. **Register the TV once**, naming it `tv` (the npm scripts use that name):
   ```sh
   npx ares-setup-device        # add: name "tv", IP of the TV, port 9922, user "prisoner"
   npx ares-novacom --device tv --getkey   # enter the passphrase shown in the Developer Mode app
   ```
4. **Build, package, install and launch:**
   ```sh
   npm run tv:deploy
   ```
   Or run the steps one at a time: `npm run package`, `npm run tv:install`, `npm run tv:launch`.
5. On the TV, enter the server address (for example `192.168.1.20:9999`), then either the API key (leave it empty if Stash has no password) or switch to *Username and password*.

To debug on the TV: `npm run tv:inspect` opens Chrome DevTools for the running app.

The `tv:*` scripts read the app id and version from `appinfo.json`. Set `TV_DEVICE` to use a device name other than `tv`.

### Signing in with a username and password

The app always talks to Stash with an API key, or with nothing when Stash has no password. Signing in with a username and password is only a way to get that key:

1. The bundled webOS service (`services/login`, packaged into the same `.ipk`) posts the username and password to Stash's login page.
2. With the resulting session it reads Stash's API key. If Stash has no key yet, it creates one; an existing key is never replaced, so your other clients keep working.
3. The app saves only the key. The password is never stored.

A service is needed because a web app can't keep a Stash login session (Stash's cookie and CORS settings don't allow it), while the service runs in Node.js on the TV and can. If Stash turns out to have no password, nothing is needed and the app connects directly. In a desktop browser there is no webOS service, so use an API key there.

### Rooted TVs

With root access you don't need Developer Mode. Build the package with `npm run package`, then either register the TV with `npx ares-setup-device` using port `22`, user `root` and your SSH key (after that the `tv:*` scripts work), or install over SSH:

```sh
scp out/io.github.pustal.stashwebos_1.4.0_all.ipk root@<TV_IP>:/tmp/stash.ipk
ssh root@<TV_IP> "luna-send -i -f luna://com.webos.appInstallService/dev/install '{\"id\":\"com.ares.defaultName\",\"ipkUrl\":\"/tmp/stash.ipk\",\"subscribe\":true}'"
```

### From 1.2.2 or earlier: a new app ID

Since 1.3.0 the app's ID is `io.github.pustal.stashwebos` (it was `org.stashwebos.app`), as the webOS Homebrew Channel asks for IDs under a domain the author owns. The TV treats it as a new app, installed next to the old one, and the old app's settings are not carried over: set it up again, then remove the old app.

## Android

The Android app (`android/`) is a small wrapper: one full-screen WebView showing the same web app, so every feature above comes along, over a native video player for the scenes. It shows up in the Android TV and Google TV launchers (with a banner) and among a phone's apps, and needs Android 6.0 or newer.

- **Remote**: the TV layout and the D-pad and OK work as on webOS (on Android TV the app always uses the TV layout, whatever screen size the TV reports). Back, the media keys (play, pause, fast-forward, rewind, previous and next in the play queue), Channel Up/Down and the colour keys, where a remote has them, are passed to the app as their webOS equivalents.
- **Phones and tablets**: a phone layout, in portrait and landscape: a tab bar along the bottom (swipe it sideways for the sections that don't fit), readable text, two or three cards per row, and pages that scroll. The screen turns with the device (unless rotation is locked). Tap to open, swipe up and down to scroll, and swipe rows of cards sideways. The Back gesture or button goes back a screen.
- **Player on a touch screen**: tap to show or hide the controls, double-tap the left or right side to skip back or forward (more taps skip more, as the bubble shows), and tap or drag along the seek bar to jump.
- **Picture-in-picture**: **Small window** in the player (or going Home while a scene plays) shrinks it to a window over other apps, with a play/pause button. Needs Android 8 or newer.
- **Media controls**: while a scene is open, a notification (and the lock screen) shows it with back, play/pause, forward, previous and next in the play queue, and a seek bar on Android 13 and newer. Headset and Bluetooth buttons work too. With Settings → **Keep playing in the background** on, the sound goes on when you leave the app or lock the screen; otherwise leaving pauses the scene.
- **Signing in with a username and password** works as on the TV: the wrapper does what the webOS service does (`StashLogin.kt`), and only the API key is saved.
- **Plain `http://` servers** work: a home Stash server usually has no HTTPS, so the wrapper allows unencrypted connections (`res/xml/network_security_config.xml`).
- **Playback** uses a native player (Media3 ExoPlayer, as other Android Stash clients do) drawn under the page, with the app's own controls on top. It plays MP4, MKV, WebM and HLS with the device's hardware decoders (H.264, HEVC, VP9, AV1 where the device has them), so *Auto* plays the file itself and falls back to Stash's HLS transcode, then the MP4 one. (The WebView's own player couldn't reach a server at a home address and plays fewer formats.)
- **Updates**: Settings → Updates → **Check for updates** looks for a newer release on GitHub and installs it when you agree (Android asks to confirm, and the first time to allow Stash to install apps). With **Check when the app starts** on, this happens by itself once a day; only a new version is shown.
- The screen stays on while a scene plays, and links (GitHub, Ko-fi) open in the device's browser when it has one.

### Install on Android

Download `io.github.pustal.stashwebos_<version>.apk` from the [releases](https://github.com/pustal/StashWebOS/releases).

- **Phone or tablet**: open the file and allow installing apps from your browser or file manager when asked.
- **Android TV / Google TV**: install it with an app such as Downloader or a file manager, or from a computer with `adb install io.github.pustal.stashwebos_1.4.0.apk` (Developer options → USB or network debugging).

### Build for Android

Needs a JDK 17 or newer and the Android SDK (Android Studio installs both; point Gradle at the SDK with `ANDROID_HOME` or `android/local.properties`: `sdk.dir=/path/to/sdk`).

```sh
npm run android      # build the web app, then out/io.github.pustal.stashwebos_<version>.apk
```

Or open `android/` in Android Studio (run `npm run build` first: the APK packs `dist/`).

Release builds are signed with the key named in `android/keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`). That file and the keystore stay out of git; keep a backup, because Android only installs updates signed with the same key. Without it, the APK is signed with Android's debug key: fine to try, but it can't update an install signed with the real key.

The version comes from `package.json`, so the `.ipk` and the `.apk` always match.

For the in-app updates to find a release, tag it with its version (`v1.4.0` or `1.4.0`), attach the `.apk`, and don't mark it as a pre-release. The app only installs a build of itself with a higher version, and Android only one signed with the same key.

The launcher icons and the TV banner are made from the same logo as the webOS icons: `npm run icons`.

## Develop in a desktop browser

```sh
npm run watch   # rebuilds dist/ on every change
npm run serve   # http://localhost:8080
```

Use the arrow keys, Enter for OK, Escape or Backspace for Back, and Space for play/pause. Chromium on desktop has no H.264/HEVC decoders, so most videos fall back to transcodes there; a VP9/WebM file plays directly.

## Remote control

| Key | Browsing | Player (controls hidden) | Player (controls shown) |
| --- | --- | --- | --- |
| Arrows | Move | Left/Right seek, Up/Down show controls | Move; Left/Right on the timeline seek |
| OK | Open | Play/pause and show controls | Press the button |
| Back | Go back (Home asks before closing) | Leave the player | Hide controls |
| Play / Pause / Stop | | As labelled | As labelled |
| ⏪ / ⏩ | | Seek | Seek |
| Channel up/down | | Forward/back 1 minute | Forward/back 1 minute |
| Red | | Start over | Start over |
| Green / Blue | | Previous/next video (when playing a list) | Previous/next video (when playing a list) |
| Yellow | | Play/pause | Play/pause |

Seek presses add up: tap Right three times and the player makes one jump when you stop. To jump to a marker, use the Markers button in the player's controls.

In the image viewer: Left/Right (or ⏪/⏩) go to the previous/next image, OK or Up/Down opens the panel (details, Zoom in/out, Rotate, Slideshow, Edit), Play starts the slideshow and Pause or OK stops it. When zoomed in, the arrows move around the image. Back closes the panel, then returns a zoomed or rotated image to normal, then closes the viewer. Rotation is only for viewing and isn't saved to Stash.

## Progress tracking

These rules match the other Stash TV clients:

- Nothing is saved if you watch less than 5 seconds.
- The resume point is saved when you pause, every 30 seconds while playing, and when you leave the player.
- Stopping within the last 30 seconds clears the resume point.
- Play count goes up once per viewing, after Stash's *Minimum play percent* (Stash → Settings → Interface).
- If you turn off *Track activity* in Stash, or *Save progress to Stash* here, nothing is written.

## Project layout

```
appinfo.json          webOS app manifest
build.mjs             esbuild bundling (target: Chromium 53)
index.html
assets/icons/         launcher icons and splash, made from source/stash-logo.jpg by scripts/make-icons.py
scripts/serve.mjs     local static server for development
scripts/tv.mjs        install / launch / inspect on the TV (reads appinfo.json)
scripts/manifest.mjs  Homebrew Channel manifest for the built package (run by npm run package)
scripts/make-icons.py webOS icons and splash, Android launcher icons and TV banner (npm run icons)
android/              Android wrapper (Kotlin): WebView, native player (ExoPlayer), keys, sign-in, media notification, PiP, updates
homebrew/             the entry submitted to the Homebrew Channel's repository
services/login/       webOS JS service: username/password → API key (Node.js, runs on the TV)
src/
  main.js             entry: router, sidebar, key handling, startup
  host.js             the Android wrapper's bridge (nothing happens on webOS)
  updates.js          in-app updates from GitHub releases (Android)
  settings.js         settings and their defaults
  session.js          connecting to a server
  polyfills.js        the few APIs missing on webOS 4
  api/client.js       GraphQL client (ApiKey header, timeouts, readable errors)
  api/stash.js        queries, mutations, sort options and filters
  api/login.js        username/password sign-in through the webOS service (or the Android wrapper)
  api/savedFilters.js Stash saved filters and front page (schema-driven filter conversion)
  api/tasks.js        library tasks, job queue, task options, packages, stash-box servers, server settings,
                      security, logs, database, DLNA, plugin settings
  cache/imageCache.js bounded thumbnail cache (see above)
  nav/focus.js        spatial navigation for the D-pad and Magic Remote
  nav/touch.js        swiping rows of cards on a touch screen (Android)
  player/nativeVideo.js  stand-in <video> for the Android native player
  player/sources.js   choosing direct play vs transcode and fallbacks
  player/seekPreview.js  sprite-sheet seek thumbnails
  ui/                 router, sidebar, rows, grids, tabbed collections, Play all / Shuffle queues (playQueue.js),
                      cards, menus and dialogs, link dialog (QR codes),
                      edit panel (editor.js), marker editor, filter panel, scraper, bulk actions,
                      library setup and Stash server settings panels, schema-built settings (configPanel.js),
                      first-time setup and database upgrade of a Stash server (serverLifecycle.js)
  screens/            Home, Browse, Scene, Entity, Gallery, Group, Viewer, Search, Settings, Setup, Player
  styles/app.css      all styles
```

No UI framework is used. On TV hardware, direct DOM code keeps the package around 170 KB and scrolling smooth.

## Saved filters

Saved filters appear in two places:

- **Browse screens** get a *Saved filters* button. A saved filter brings its own sort until you choose another one. Its criteria show up in the Filter panel, where you can change them; the button then reads "(changed)". The same menu can save the current view (sort, criteria and toggles) as a new filter, and update, rename or delete the active one. These changes are written to Stash, so the web UI and other clients see them; they are hidden when Settings → Editing is Off.
- **Settings → Home screen → Stash's front page** replaces this app's home rows with the front page configured in Stash (Settings → Interface).

Stash saves filters in its web UI's format, not the format its API accepts. [`src/api/savedFilters.js`](src/api/savedFilters.js) converts them by asking the server for the type of each filter field, so new filter fields in future Stash versions keep working. A field the server doesn't know is skipped rather than failing the whole filter. The Filter panel keeps its criteria in that same format and converts them the same way, so filters saved from the TV open normally in Stash. Criteria the panel can't edit (made in the web UI) are kept, and listed under *Other criteria* where they can be removed.

## Not included yet

Everything from earlier lists is now in the app. One thing is out of reach:

- Restarting, shutting down or updating Stash itself: Stash's API has no way to do that, so it's done on the server (the app can tell you when a newer version is out)

## Licence

Stash for webOS is licensed under the [GNU Affero General Public License v3.0](LICENSE) (AGPL-3.0-only), like Stash itself. Third-party components and their licences are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md); the app carries the same files.

## Support

Stash for webOS is free and open source ([github.com/pustal/StashWebOS](https://github.com/pustal/StashWebOS)). If it's useful to you, please consider [buying me a Ko-fi](https://ko-fi.com/pustal). Thank you!

Both links are also in the app, under Settings → About, as QR codes you can scan with your phone.
