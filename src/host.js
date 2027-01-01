/**
 * The app that hosts this page, when it isn't webOS itself.
 *
 * On webOS the page is the app: keys arrive as webOS key codes, `window.close()`
 * closes it, and the luna bus offers the sign-in service. The Android wrapper
 * (android/) shows the same page in a WebView and talks to it through two
 * objects:
 *
 * - `window.AndroidHost`, which it adds (a Java interface, see
 *   android/.../HostBridge.kt): closing the app, signing in with a username and
 *   password, keeping the screen on while a video plays, opening links,
 *   picture-in-picture, the media notification (and lock screen, headset
 *   buttons) and installing an update (see updates.js).
 * - `window.stashHost`, which this module adds: the wrapper hands it the
 *   remote's keys that a WebView doesn't pass to pages (Back, the media and
 *   colour keys), as the webOS key codes the rest of the app understands, and
 *   answers to the calls above that take time (sign-in, update download).
 *
 * Ported from PeerTube for webOS (src/host.ts), which grew out of this app.
 */
import { updateCallbacks } from './updates.js';

/**
 * What the Android wrapper offers (see android/.../HostBridge.kt).
 * @typedef {Object} AndroidHostBridge
 * @property {function(): void} exit  closes the app
 * @property {function(number, string, string, string): void} login
 *   (id, serverUrl, username, password): signs in; the answer comes to {@link PageApi}.loginDone
 * @property {function(string): void} openUrl  opens a web page in the device's browser
 * @property {function(string, string): void} installUpdate  (apkUrl, version)
 * @property {function(): boolean} canPip  the device can show a video in a small window
 * @property {function(): void} enterPip  shrinks the app to a small window
 * @property {function(boolean, number, number): void} setPlayback  (playing, width, height)
 * @property {function(string): void} mediaStart  a {@link MediaInfo} as JSON
 * @property {function(boolean, number, number, number): void} mediaState  (playing, position, duration, rate)
 * @property {function(): void} mediaStop
 * @property {function(): boolean} isTv  Android TV / Google TV / Fire TV
 */

/**
 * What the media notification shows about the scene playing.
 * @typedef {Object} MediaInfo
 * @property {string} title
 * @property {string} artist     the performers (or the studio)
 * @property {string} artwork    the scene's cover URL (absolute), or ''
 * @property {number} duration   seconds
 * @property {boolean} live      always false for Stash (kept for the wrapper's format)
 * @property {boolean} hasPrevious  a queue has a scene before this one
 * @property {boolean} hasNext      … after this one
 * @property {boolean} background   keep playing when the app is left (the setting)
 */

/**
 * What the notification's (or a headset's) buttons ask of the player.
 * @typedef {'play'|'pause'|'toggle'|'back'|'forward'|'previous'|'next'|'seek'} MediaCommand
 */

/** True inside the Android wrapper. */
export function isAndroidHost() {
  return typeof window !== 'undefined' && !!window.AndroidHost;
}

/** True on a TV: webOS, or the Android wrapper on Android TV. */
export function isTv() {
  return !isAndroidHost() || window.AndroidHost.isTv();
}

/** What to call the device in texts: "TV" on a TV, "device" on a phone or tablet. */
export function deviceNoun() {
  return isTv() ? 'TV' : 'device';
}

/**
 * Android TV: always the TV layout. Many TVs report a 960×540 screen to apps
 * (1080p at double density), which would otherwise get the phone layout (see
 * app.css); laying the page out 1920 wide, as on webOS, and letting the
 * WebView scale it to the screen gives the same picture as on webOS.
 */
function useTvLayout() {
  const meta = document.querySelector('meta[name="viewport"]');
  if (meta) meta.content = 'width=1920, user-scalable=no';
}

/** Closes the app (on webOS, and in the Android wrapper). */
export function exitApp() {
  if (isAndroidHost()) window.AndroidHost.exit();
  else window.close(); // webOS; in a desktop browser this does nothing
}

/**
 * Opens a web page in the device's own browser.
 * @param {string} url
 * @returns {boolean} false when there is no host app to ask (webOS has its own way)
 */
export function openInHostBrowser(url) {
  if (!isAndroidHost()) return false;
  window.AndroidHost.openUrl(url);
  return true;
}

// ---------------------------------------------------------------------------
// Media
// ---------------------------------------------------------------------------

/** Where the Android wrapper serves proxied media (MediaProxy.kt). */
const MEDIA_PROXY = 'https://appassets.androidplatform.net/media?u=';

/**
 * The address the player should load `url` from. On Android the wrapper
 * fetches the video itself and hands it to the WebView as a file of the app's
 * own origin, because the WebView doesn't send `<video>` requests from the
 * app's https page to a server at a private address (see MediaProxy.kt).
 * Elsewhere the address is used as it is.
 * @param {string} url
 * @returns {string}
 */
export function mediaUrl(url) {
  return isAndroidHost() ? MEDIA_PROXY + encodeURIComponent(url) : url;
}

// ---------------------------------------------------------------------------
// Sign-in (see api/login.js)
// ---------------------------------------------------------------------------

/** Sign-ins waiting for the wrapper's answer, by id. */
const pendingLogins = new Map();
let nextLoginId = 1;

/**
 * Signs in through the wrapper (the Android counterpart of the webOS service).
 * @param {string} serverUrl
 * @param {string} username
 * @param {string} password
 * @returns {Promise<Object>} the webOS service's answer: {returnValue, apiKey}
 *   or {returnValue: false, errorCode, errorText}
 */
export function hostLogin(serverUrl, username, password) {
  return new Promise((resolve) => {
    const id = nextLoginId;
    nextLoginId += 1;
    pendingLogins.set(id, resolve);
    window.AndroidHost.login(id, serverUrl, username, password);
  });
}

// ---------------------------------------------------------------------------
// Playback
// ---------------------------------------------------------------------------

/** True where the player can offer picture-in-picture. */
export function canPip() {
  return isAndroidHost() && window.AndroidHost.canPip();
}

/** Shrinks the app to a picture-in-picture window. */
export function enterPip() {
  if (isAndroidHost()) window.AndroidHost.enterPip();
}

/**
 * Tells the host whether a video plays. webOS keeps the screen awake by
 * itself; Android needs to be told, and uses it for picture-in-picture.
 * @param {boolean} playing
 * @param {HTMLVideoElement} video  the player's video element (its size shapes the small window)
 */
export function reportPlayback(playing, video) {
  if (isAndroidHost()) window.AndroidHost.setPlayback(playing, video.videoWidth, video.videoHeight);
}

/**
 * Shows the media notification for a scene (Android).
 * @param {MediaInfo} info
 */
export function startMediaSession(info) {
  if (isAndroidHost()) window.AndroidHost.mediaStart(JSON.stringify(info));
}

/** Updates the notification's play/pause button and seek bar. */
export function updateMediaSession(playing, position, duration, rate) {
  if (isAndroidHost()) window.AndroidHost.mediaState(playing, position, duration, rate);
}

/** Removes the media notification. */
export function stopMediaSession() {
  if (isAndroidHost()) window.AndroidHost.mediaStop();
}

/** The player listening to media commands, if one is open. */
let mediaHandler = null;

/**
 * Sends the notification's buttons to `fn` (the open player).
 * @param {function(MediaCommand, number): void} fn
 * @returns {function(): void} stops (if `fn` is still the one listening)
 */
export function onMediaCommand(fn) {
  mediaHandler = fn;
  return () => {
    if (mediaHandler === fn) mediaHandler = null;
  };
}

/** Listeners for {@link onPipChange}. */
const pipListeners = [];

/**
 * Runs whenever the app enters or leaves picture-in-picture.
 * @param {function(boolean): void} fn
 * @returns {function(): void} stops listening
 */
export function onPipChange(fn) {
  pipListeners.push(fn);
  return () => {
    const i = pipListeners.indexOf(fn);
    if (i >= 0) pipListeners.splice(i, 1);
  };
}

/**
 * Lets the wrapper reach the page: keys become keydown events on the
 * document (with their keyCode set, so the usual key handling runs), and
 * answers to slow calls are routed to whoever is waiting.
 */
export function listenToHost() {
  if (!isAndroidHost()) return;
  if (window.AndroidHost.isTv()) useTvLayout();
  document.body.classList.add('android');
  window.stashHost = {
    /** @param {number} keyCode  a webOS key code (see util/keys.js) */
    key(keyCode) {
      const e = document.createEvent('KeyboardEvent');
      e.initEvent('keydown', true, true);
      // keyCode is read-only on real events; define it on this one.
      Object.defineProperty(e, 'keyCode', { get: () => keyCode });
      Object.defineProperty(e, 'which', { get: () => keyCode });
      document.dispatchEvent(e);
    },
    /**
     * The answer to {@link hostLogin}.
     * @param {number} id
     * @param {string} answer  JSON
     */
    loginDone(id, answer) {
      const resolve = pendingLogins.get(id);
      if (!resolve) return;
      pendingLogins.delete(id);
      try {
        resolve(JSON.parse(answer));
      } catch (e) {
        resolve({ returnValue: false, errorCode: 'service', errorText: 'The sign-in gave an unreadable answer.' });
      }
    },
    updateProgress: (fraction) => updateCallbacks.progress(fraction),
    updateReady: () => updateCallbacks.ready(),
    updateFailed: (message) => updateCallbacks.failed(message),
    /** @param {MediaCommand} command  @param {number} value  seconds, for "seek" */
    media: (command, value) => {
      if (mediaHandler) mediaHandler(command, value);
    },
    /** @param {boolean} inPip */
    pipChanged: (inPip) => {
      // The small window shows only the video (see .pip in app.css).
      document.body.classList.toggle('pip', inPip);
      pipListeners.forEach((fn) => fn(inPip));
    },
  };
}
