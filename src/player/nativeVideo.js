/**
 * Stand-in for the player's <video> element on Android, backed by the
 * wrapper's native ExoPlayer (android/.../NativeVideo.kt).
 *
 * The WebView's own <video> couldn't reach a Stash server at a private http
 * address and plays few formats, so on Android the picture comes from a
 * native player drawn *under* the (transparent) page, and this element only
 * relays: it is an empty <div> in the layout, with the parts of the
 * HTMLMediaElement API the player screen uses (src, play(), pause(),
 * currentTime, duration, paused, readyState, seeking, buffered,
 * playbackRate, error, load(), and <track> children for subtitles). The
 * native side reports media events (playing, pause, timeupdate, ...), which
 * this element dispatches as if a <video> had fired them, after updating
 * the values it reports.
 *
 * Only the player screen uses it; webOS and desktop browsers keep <video>.
 */

import { h } from '../util/dom.js';

/**
 * The state the native player sends with every event (seconds).
 * @typedef {Object} NativeState
 * @property {number} t       current position
 * @property {number} d       duration (0 while unknown)
 * @property {number} b       buffered up to
 * @property {boolean} paused
 * @property {boolean} [seeking]
 * @property {number} [rate]
 * @property {boolean} [ended]
 * @property {number} rs      readyState (0 nothing, 1 metadata, 4 can play)
 * @property {number} [w]     picture width in pixels (0 while unknown)
 * @property {number} [h]     picture height
 * @property {{code: number, message: string}} [err]
 */

/**
 * The bridge methods this needs (HostBridge.kt).
 * @typedef {Object} NativeVideoBridge
 * @property {() => boolean} hasNativeVideo
 * @property {(url: string, startMs: number) => void} videoLoad
 * @property {() => void} videoPlay
 * @property {() => void} videoPause
 * @property {(positionMs: number) => void} videoSeek
 * @property {(rate: number) => void} videoRate
 * @property {(vtt: string) => void} videoSubtitles
 * @property {() => void} videoStop
 */

/** The element currently relaying (only one player screen exists at a time). */
let active = null;

/** @returns {NativeVideoBridge|null} */
function bridge() {
  const host = /** @type {any} */ (window).AndroidHost;
  return host && typeof host.hasNativeVideo === 'function' && host.hasNativeVideo() ? host : null;
}

/** True when the Android wrapper can play natively. */
export function hasNativeVideo() {
  return bridge() !== null;
}

/**
 * Called by host.js for window.stashHost.video(event, state).
 * @param {string} event
 * @param {NativeState} state
 */
export function nativeVideoEvent(event, state) {
  if (active) active.receive(event, state);
}

/**
 * Makes the stand-in element. Give it the class the <video> would have had.
 * @param {string} className
 * @returns {HTMLElement} a <div> that behaves like the player's <video>
 */
export function createNativeVideo(className) {
  const el = h('div', { class: `${className} native-video` });
  const relay = new NativeRelay(el);
  active = relay;
  return el;
}

/** Keeps the reported values and implements the element's API on `el`. */
class NativeRelay {
  /** @param {HTMLElement} el */
  constructor(el) {
    const host = /** @type {NativeVideoBridge} */ (bridge());
    this.el = el;
    /** @type {NativeState} */
    this.state = { t: 0, d: 0, b: 0, paused: true, rs: 0 };
    this.src = '';
    /** The <track> child, if subtitles are shown. @type {HTMLTrackElement|null} */
    this.track = null;
    const relay = this;

    // TextTrack stand-in: the player sets mode 'showing' after adding a <track>.
    const textTrack = {
      get mode() { return relay.track ? 'showing' : 'disabled'; },
      set mode(value) { if (value !== 'showing') host.videoSubtitles(''); },
    };

    Object.defineProperties(el, {
      src: {
        get: () => relay.src,
        set: (url) => {
          relay.src = String(url || '');
          relay.state = { t: 0, d: 0, b: 0, paused: false, rs: 0 };
          if (relay.src) host.videoLoad(relay.src, 0);
          else host.videoStop();
        },
      },
      currentTime: {
        get: () => relay.state.t,
        set: (seconds) => {
          relay.state.t = Number(seconds) || 0;
          relay.state.seeking = true;
          host.videoSeek(relay.state.t * 1000);
        },
      },
      duration: { get: () => (relay.state.d > 0 ? relay.state.d : NaN) },
      videoWidth: { get: () => relay.state.w || 0 },
      videoHeight: { get: () => relay.state.h || 0 },
      paused: { get: () => relay.state.paused },
      ended: { get: () => !!relay.state.ended },
      seeking: { get: () => !!relay.state.seeking },
      readyState: { get: () => relay.state.rs },
      error: { get: () => relay.state.err || null },
      playbackRate: {
        get: () => relay.state.rate || 1,
        set: (rate) => host.videoRate(Number(rate) || 1),
      },
      buffered: {
        get: () => ({
          length: relay.state.b > 0 ? 1 : 0,
          start: () => 0,
          end: () => relay.state.b,
        }),
      },
      textTracks: { get: () => (relay.track ? [textTrack] : []) },
      play: {
        value: () => {
          relay.state.paused = false;
          host.videoPlay();
          return Promise.resolve();
        },
      },
      pause: {
        value: () => {
          relay.state.paused = true;
          host.videoPause();
        },
      },
      load: { value: () => {} },
      // removeAttribute('src') is how the player lets go of a video.
      removeAttribute: {
        value: (name) => {
          if (name === 'src') {
            relay.src = '';
            host.videoStop();
            if (active === relay) active = null;
          }
          Element.prototype.removeAttribute.call(el, name);
        },
      },
      // Subtitles: the player adds a <track> whose src is a blob: URL of the
      // VTT text; hand the text to the native player instead.
      appendChild: {
        value: (child) => {
          if (child && child.tagName === 'TRACK') {
            relay.track = child;
            fetch(child.src)
              .then((res) => res.text())
              .then((vtt) => { if (relay.track === child) host.videoSubtitles(vtt); })
              .catch(() => {});
            return child;
          }
          return Element.prototype.appendChild.call(el, child);
        },
      },
      removeChild: {
        value: (child) => {
          if (child === relay.track) {
            relay.track = null;
            host.videoSubtitles('');
            return child;
          }
          return Element.prototype.removeChild.call(el, child);
        },
      },
      querySelector: {
        value: (selector) => (selector === 'track' ? relay.track : Element.prototype.querySelector.call(el, selector)),
      },
    });
  }

  /**
   * A native event: update the values, then fire it on the element.
   * @param {string} event
   * @param {NativeState} state
   */
  receive(event, state) {
    if (!this.src) return; // let go of already
    this.state = state;
    this.el.dispatchEvent(new Event(event));
  }
}
