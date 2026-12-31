/**
 * Video player.
 *
 * Remote controls
 * - OK: play/pause and show the controls
 * - Left/Right: seek back/forward (presses add up; the jump happens when
 *   you stop pressing), with sprite thumbnails when Stash generated them
 * - Up/Down: show the controls
 * - Play, Pause, Stop, Rewind, Fast-forward: as labelled
 * - Channel up/down: forward/back a minute (presses add up like Left/Right)
 * - Colour buttons, left to right: Red start over, Green previous video,
 *   Yellow play/pause, Blue next video (previous/next when playing a queue;
 *   the matching control buttons carry a dot of that colour)
 * - Set cover (with editing on): the frame on screen becomes the scene's cover
 * - Markers button: jump to a marker, or (with editing on) add a marker at
 *   the current time and edit or delete markers (see ui/markerEditor.js)
 * - Previous / Next buttons (when playing a queue): the scene before or
 *   after this one in the list
 * - Back: hide the controls, or leave the player (progress is saved)
 *
 * Touch and pointer (phones and tablets in the Android wrapper, the Magic
 * Remote): a tap on the picture shows or hides the controls, a double tap on
 * the left or right third skips back or forward, and the seek bar can be
 * tapped or dragged. On Android the player also drives the media
 * notification (lock screen, headset buttons), picture-in-picture (Small
 * window), and keeps the screen on while playing (see host.js).
 *
 * Queue: when opened with `queue` (Play all or Shuffle on a scene list, see
 * ui/playQueue.js), the next scene starts automatically a few seconds after
 * one ends, the controls get Previous and Next buttons, and the top shows the
 * position in the queue ("3 of 20").
 *
 * Progress is saved to Stash with the same rules as other Stash TV clients:
 * nothing under 5 s watched; within the last 30 s the resume point is
 * cleared; play count goes up once per viewing after Stash's
 * "minimum play percent" (at least 5 s).
 */
import { Screen } from '../ui/router.js';
import { h, icon } from '../util/dom.js';
import { focus, getFocused } from '../nav/focus.js';
import { chooseOption, confirmDialog, toast } from '../ui/overlay.js';
import { KEY, isBack } from '../util/keys.js';
import { formatDuration, sceneTitle } from '../util/format.js';
import { getSettings } from '../settings.js';
import { getServerInfo } from '../session.js';
import * as api from '../api/stash.js';
import { allSources, buildSources, probeSource, withStart } from '../player/sources.js';
import { SeekPreview } from '../player/seekPreview.js';
import { canEdit } from '../ui/editor.js';
import {
  addMarker, editMarker, markerName, markerTime,
} from '../ui/markerEditor.js';
import {
  canPip, deviceNoun, enterPip, isAndroidHost, onMediaCommand, onPipChange, reportPlayback,
  startMediaSession, stopMediaSession, updateMediaSession,
} from '../host.js';

const HIDE_CONTROLS_MS = 5000;
const SEEK_COMMIT_MS = 700;
const SAVE_EVERY_S = 30;
const START_TIMEOUT_MS = 20000;

/** Plain words for the HTML MediaError codes. */
const MEDIA_ERRORS = {
  1: 'stopped',
  2: 'network error',
  3: 'could not be decoded',
  4: 'format not supported, or the server refused it',
};

/**
 * Short reason for a <video> error, with the browser's own detail when it
 * gives one (Chromium names the failing step, e.g. "DEMUXER_ERROR_COULD_NOT_OPEN").
 * @param {MediaError|null} error
 * @returns {string}
 */
function describeMediaError(error) {
  if (!error) return 'unknown error';
  const words = MEDIA_ERRORS[error.code] || `error ${error.code}`;
  return error.message ? `${words} (${error.message})` : words;
}
/** Seconds Channel up/down jump forward/back. */
const CHANNEL_SEEK_S = 60;
/** How long after a seek the position is checked (see verifySeek). */
const SEEK_CHECK_MS = 2000;
/** Seconds a seek may land away from its target (keyframes) and still count. */
const SEEK_TOLERANCE_S = 10;
/** Two taps closer together than this are a double tap (skip). */
const DOUBLE_TAP_MS = 300;

export class PlayerScreen extends Screen {
  /**
   * @param {Object} scene   full scene (from getScene) or at least {id}
   * @param {{start?: number, queue?: Array<Object>, queueIndex?: number}} [opts]
   *   queue: scenes to play in order; queueIndex: position of `scene` in it
   */
  constructor(scene, opts) {
    super();
    this.fullscreen = true;
    this.scene = scene;
    this.startAt = (opts && opts.start) || 0;
    this.queue = (opts && opts.queue) || null;
    this.queueIndex = (opts && opts.queueIndex) || 0;
    this.nextTimer = null;
    this.el.classList.add('screen-player', 'no-scroll');

    this.sources = [];
    /**
     * Why each source tried so far failed, shown when none plays; `server`
     * is what probeSource found when it asked for the same address.
     * @type {Array<{label: string, reason: string, server: string}>}
     */
    this.failures = [];
    this.sourceIndex = 0;
    this.source = null;
    /** Seconds the current progressive transcode started at (see sources.js). */
    this.offset = 0;
    this.duration = 0;

    // Activity tracking
    this.lastPos = null;
    this.watched = 0;
    this.unsaved = 0;
    this.playCounted = false;

    this.seekTarget = null;
    this.seekTimer = null;
    this.verifyTimer = null;
    this.hideTimer = null;
    this.startTimer = null;
    this.subtitleUrl = null;

    /** Hides the double-tap bubble. */
    this.bubbleTimer = null;
    /** Stops taking the media notification's buttons (Android). */
    this.stopMediaCommands = () => {};

    this.build();
    this.onVisibility = () => {
      if (!document.hidden) return;
      this.saveProgress();
      // Android with "Keep playing in the background": the sound goes on,
      // controlled from the notification. Everywhere else it pauses.
      if (!(isAndroidHost() && getSettings().backgroundPlay)) this.video.pause();
    };
    // In the small window only the picture shows.
    this.stopPipListener = onPipChange((inPip) => {
      if (inPip && !this.destroyed) this.hideControls();
    });
  }

  // -------------------------------------------------------------------------
  // DOM
  // -------------------------------------------------------------------------

  build() {
    this.video = h('video', { class: 'player-video', preload: 'auto', playsinline: true });
    if (isAndroidHost()) {
      // Android: the page comes from https://appassets.androidplatform.net and
      // the server is usually at a private address (192.168.x.x). Chromium
      // doesn't send a plain ("no-cors") media request from such a page to a
      // private network, so every source failed with MEDIA_ERR_SRC_NOT_SUPPORTED
      // although the server never saw a request. As a CORS request, like the
      // fetch() calls that load the library and images, it goes through; Stash
      // answers streams, transcodes and captions with
      // Access-Control-Allow-Origin: *. webOS loads the page from a file and
      // keeps the plain request.
      this.video.crossOrigin = 'anonymous';
    }
    this.spinner = h('div', { class: 'player-spinner' });
    this.message = h('div', { class: 'player-message' });

    this.played = h('div', { class: 'progress-played' });
    this.buffered = h('div', { class: 'progress-buffered' });
    this.seekMark = h('div', { class: 'progress-seek' });
    this.ticks = h('div', { class: 'progress-ticks' });
    this.preview = h('div', { class: 'seek-preview' }, [h('div', { class: 'seek-frame' }), h('div', { class: 'seek-time' })]);
    this.progress = h('div', { class: 'progress focusable', onSelect: () => this.togglePlay() }, [
      h('div', { class: 'progress-track' }, [this.buffered, this.played, this.ticks, this.seekMark]),
      this.preview,
    ]);
    this.timeNow = h('span', { class: 'time-now' }, '0:00');
    this.timeEnd = h('span', { class: 'time-end' }, '0:00');
    this.playButton = this.ctrl('play', 'Play', () => this.togglePlay(), 'yellow');

    this.controlsRow = h('div', { class: 'controls-row nav-group', 'data-no-memory': true }, [
      this.ctrl('restart', 'Start over', () => this.seekTo(0), 'red'),
      this.ctrl('back10', 'Back', () => this.seekBy(-getSettings().skipBack)),
      this.playButton,
      this.ctrl('fwd30', 'Forward', () => this.seekBy(getSettings().skipForward)),
      this.markersButton = this.ctrl('markers', 'Markers', () => this.pickMarker()),
      this.captionsButton = this.ctrl('captions', 'Subtitles', () => this.pickSubtitles()),
      this.ctrl('stream', 'Source', () => this.pickSource()),
      // Android: a small window over other apps.
      canPip() ? this.ctrl('pip', 'Small window', () => this.shrink()) : null,
      canEdit() ? this.ctrl('image', 'Set cover', () => this.setCover()) : null,
      // Queue: both buttons, so the row keeps its layout (see queueCtrl).
      this.queue && this.queue.length > 1 ? this.queueCtrl('prev', 'Previous', this.previousScene(), () => this.playPrevious(), 'green') : null,
      this.queue && this.queue.length > 1 ? this.queueCtrl('next', 'Next', this.nextScene(), () => this.playNext(), 'blue') : null,
    ]);
    this.title = h('div', { class: 'player-title' }, sceneTitle(this.scene));
    this.sourceLabel = h('div', { class: 'player-source' });
    const queueLabel = this.queue && this.queue.length > 1
      ? h('div', { class: 'player-source player-queue' }, `${this.queueIndex + 1} of ${this.queue.length}`)
      : null;

    this.controls = h('div', { class: 'player-controls' }, [
      h('div', { class: 'player-top' }, [this.title, queueLabel, this.sourceLabel]),
      h('div', { class: 'player-bottom' }, [
        this.progress,
        h('div', { class: 'time-row' }, [this.timeNow, this.timeEnd]),
        this.controlsRow,
      ]),
    ]);

    // Mini bar shown while seeking with the controls hidden.
    this.osdPlayed = h('div', { class: 'progress-played' });
    this.osdSeek = h('div', { class: 'progress-seek' });
    this.osdPreview = h('div', { class: 'seek-preview' }, [h('div', { class: 'seek-frame' }), h('div', { class: 'seek-time' })]);
    this.osd = h('div', { class: 'player-osd' }, [
      h('div', { class: 'progress' }, [h('div', { class: 'progress-track' }, [this.osdPlayed, this.osdSeek]), this.osdPreview]),
    ]);

    this.el.appendChild(this.video);
    this.el.appendChild(this.spinner);
    this.el.appendChild(this.message);
    this.el.appendChild(this.osd);
    this.el.appendChild(this.controls);

    // Every handler is ignored once the player is closing: tearing the
    // video down fires pause/error events we must not react to.
    const on = (name, fn) => this.video.addEventListener(name, () => {
      if (!this.destroyed) fn();
    });
    on('timeupdate', () => this.onTime());
    on('playing', () => this.onPlaying());
    on('pause', () => this.onPause());
    on('waiting', () => this.el.classList.add('buffering'));
    on('canplay', () => this.el.classList.remove('buffering'));
    on('ended', () => this.onEnded());
    on('error', () => this.onError(describeMediaError(this.video.error)));
    on('progress', () => this.drawBuffered());
    // The media notification's play/pause button and seek bar (Android).
    on('seeked', () => this.reportMedia());
    on('ratechange', () => this.reportMedia());

    this.listenToPointer();
  }

  /**
   * A control button with an icon and a label under it.
   * @param {string} iconName
   * @param {string} label
   * @param {Function} fn
   * @param {'red'|'green'|'yellow'|'blue'} [colourKey]  the remote's colour
   *   button that does the same; shown as a dot in that colour (drawn by CSS,
   *   so the icon and label can still be swapped, e.g. Play ↔ Pause)
   */
  ctrl(iconName, label, fn, colourKey) {
    const cls = `ctrl focusable${colourKey ? ` key-hint key-hint-${colourKey}` : ''}`;
    return h('div', { class: cls, onSelect: fn }, [icon(iconName), h('span', { class: 'ctrl-label' }, label)]);
  }

  /**
   * Previous / Next for a queue. At the start or end of the list the button
   * is dimmed and skipped by the highlight (the row keeps its layout).
   * @param {string} iconName
   * @param {string} label
   * @param {Object|null} target  the scene it goes to
   * @param {Function} fn
   * @param {'green'|'blue'} colourKey  the colour button that does the same
   */
  queueCtrl(iconName, label, target, fn, colourKey) {
    const b = this.ctrl(iconName, label, () => { if (target) fn(); }, colourKey);
    if (!target) b.classList.add('disabled');
    return b;
  }

  // -------------------------------------------------------------------------
  // Lifecycle
  // -------------------------------------------------------------------------

  async mount() {
    document.addEventListener('visibilitychange', this.onVisibility);
    this.el.classList.add('buffering');
    try {
      if (!this.scene.sceneStreams) this.scene = await api.getScene(this.scene.id);
    } catch (err) {
      this.fail(`Couldn't load the scene: ${err.message}`);
      return;
    }
    if (this.destroyed) return; // user left while loading
    const s = this.scene;
    const file = s.files && s.files[0];
    this.duration = (file && file.duration) || 0;
    this.title.textContent = sceneTitle(s);
    this.timeEnd.textContent = formatDuration(this.duration);
    this.setMarkers(s.scene_markers || []);
    this.captionsButton.style.display = (s.captions && s.captions.length) ? '' : 'none';
    this.drawTicks();

    this.seekPreview = getSettings().seekPreview ? new SeekPreview(s.paths && s.paths.vtt) : null;
    if (this.seekPreview) this.seekPreview.load();

    this.sources = buildSources(s, getSettings());
    this.failures = [];
    if (!this.sources.length) {
      this.fail('Stash offers no stream for this scene.');
      return;
    }
    this.startMedia(s);
    this.play(0, this.startAt);
  }

  focusDefault() {
    focus(this.playButton, { scroll: false });
  }

  onHide() {
    this.saveProgress(true);
  }

  destroy() {
    this.destroyed = true;
    document.removeEventListener('visibilitychange', this.onVisibility);
    this.stopPipListener();
    this.stopMediaCommands();
    stopMediaSession();
    reportPlayback(false, this.video);
    clearTimeout(this.bubbleTimer);
    clearTimeout(this.hideTimer);
    clearTimeout(this.seekTimer);
    clearTimeout(this.verifyTimer);
    clearTimeout(this.startTimer);
    clearTimeout(this.nextTimer);
    // Release the hardware decoder right away; TVs only have one or two.
    this.video.pause();
    this.video.removeAttribute('src');
    try { this.video.load(); } catch (e) { /* ignore */ }
    if (this.seekPreview) this.seekPreview.destroy();
    if (this.subtitleUrl) URL.revokeObjectURL(this.subtitleUrl);
    super.destroy();
  }

  // -------------------------------------------------------------------------
  // Sources
  // -------------------------------------------------------------------------

  /**
   * Starts a source at a position.
   * @param {number} index  index in this.sources
   * @param {number} at     seconds
   */
  play(index, at) {
    this.sourceIndex = index;
    this.source = this.sources[index];
    this.offset = this.source.type === 'progressive' ? at : 0;
    this.sourceLabel.textContent = this.source.label;
    this.message.textContent = '';
    this.el.classList.remove('failed');
    this.el.classList.add('buffering');
    this.lastPos = null;
    clearTimeout(this.verifyTimer);

    const v = this.video;
    v.src = withStart(this.source, at);
    if (this.source.type !== 'progressive' && at > 0) {
      const seekWhenReady = () => {
        v.removeEventListener('loadedmetadata', seekWhenReady);
        if (this.destroyed) return;
        try { v.currentTime = at; } catch (e) { /* ignore */ }
        this.verifySeek(at);
      };
      v.addEventListener('loadedmetadata', seekWhenReady);
    }
    const p = v.play();
    if (p && p.catch) p.catch(() => { /* autoplay errors surface as 'error' */ });

    clearTimeout(this.startTimer);
    this.startTimer = setTimeout(() => {
      if (v.readyState < 2) this.onError(`nothing to show after ${START_TIMEOUT_MS / 1000} s`);
    }, START_TIMEOUT_MS);
  }

  /**
   * Falls back to the next source, keeping the position.
   * @param {string} reason  why the current source failed (shown if none plays)
   */
  onError(reason) {
    clearTimeout(this.startTimer);
    if (this.destroyed || !this.source) return;
    const failure = { label: this.source.label, reason, server: '' };
    this.failures.push(failure);
    // HLS playlists can't be read by Android's player anyway; ask the server
    // about the others. The answer arrives later and updates the message.
    if (this.source.type !== 'hls') {
      const failures = this.failures;
      probeSource(this.source.url).then((server) => {
        if (this.destroyed || this.failures !== failures || !server) return;
        failure.server = server;
        if (this.el.classList.contains('failed')) this.message.textContent = this.failureText();
      });
    }
    const pos = this.position();
    if (this.sourceIndex + 1 < this.sources.length) {
      const next = this.sources[this.sourceIndex + 1];
      toast(`${this.source.label} didn't play (${reason}). Trying ${next.label}.`);
      this.play(this.sourceIndex + 1, pos);
    } else {
      this.fail(this.failureText());
    }
  }

  /**
   * The message when no source played: what was tried and why each failed,
   * and the file's format, so the cause can be told apart (a format this
   * device can't decode, a transcode Stash couldn't start, the network).
   * @returns {string}
   */
  failureText() {
    const file = this.scene && this.scene.files && this.scene.files[0];
    const format = file
      ? [file.format, file.video_codec, file.audio_codec].filter(Boolean).join(', ')
      : '';
    const tried = this.failures
      .map((f) => `${f.label}: ${f.reason}` + (f.server ? `\n    → ${f.server}` : ''))
      .join('\n');
    return `This video could not be played on this ${deviceNoun()}.`
      + (format ? `\nFile: ${format}` : '')
      + (tried ? `\n\n${tried}` : '')
      + '\n\nTry another source under Source, or check Stash’s transcoding settings.';
  }

  fail(text) {
    this.el.classList.remove('buffering');
    this.el.classList.add('failed');
    this.message.textContent = text;
    this.showControls(true);
  }

  async pickSource() {
    const list = allSources(this.scene);
    const url = await chooseOption({
      title: 'Source',
      options: list.map((s) => ({ label: s.label, value: s.url })),
      selected: this.source && this.source.url,
    });
    if (!url || (this.source && url === this.source.url)) return;
    const chosen = list.find((s) => s.url === url);
    // Put the chosen source first and keep the others as fallbacks.
    this.sources = [chosen].concat(this.sources.filter((s) => s.url !== url));
    this.failures = [];
    this.play(0, this.position());
  }

  // -------------------------------------------------------------------------
  // Position / seeking
  // -------------------------------------------------------------------------

  /** Current position in the scene (accounts for transcode start offsets). */
  position() {
    return (this.video.currentTime || 0) + this.offset;
  }

  totalDuration() {
    return this.duration || this.video.duration || 0;
  }

  /** Jumps to a position. */
  seekTo(t) {
    const d = this.totalDuration();
    const target = Math.max(0, d ? Math.min(t, d - 1) : t);
    if (this.source && this.source.type === 'progressive') {
      this.play(this.sourceIndex, target); // live transcode: restart at target
    } else {
      this.video.currentTime = target;
      this.verifySeek(target);
    }
    this.lastPos = null; // a jump is not watching
    this.drawTime(target);
  }

  /**
   * Checks that a seek really landed. Some files can't be seeked when played
   * directly (an MP4 with its index at the end, an MKV without cues): the TV
   * then quietly starts again from 0. The seek is tried once more, then the
   * player switches to a transcode that starts at the target.
   * @param {number} target  seconds
   * @param {boolean} [retried]
   */
  verifySeek(target, retried) {
    clearTimeout(this.verifyTimer);
    if (target < SEEK_TOLERANCE_S) return; // can't tell a failed seek from a short one
    const started = Date.now();
    const check = () => {
      if (this.destroyed) return;
      const v = this.video;
      if (v.seeking || v.readyState < 2) {
        if (Date.now() - started < START_TIMEOUT_MS) this.verifyTimer = setTimeout(check, 500);
        return;
      }
      if (Math.abs(this.position() - target) <= SEEK_TOLERANCE_S) return;
      if (!retried) {
        try { v.currentTime = target; } catch (e) { /* ignore */ }
        this.verifySeek(target, true);
        return;
      }
      this.seekFailed(target);
    };
    this.verifyTimer = setTimeout(check, SEEK_CHECK_MS);
  }

  /** The source can't seek: carries on from `target` with the next one that can. */
  seekFailed(target) {
    const type = this.source.type;
    let index = -1;
    for (let i = 0; i < this.sources.length; i++) {
      if (i !== this.sourceIndex && this.sources[i].type !== type) {
        index = i;
        break;
      }
    }
    if (index < 0) {
      toast(`This video can't jump to that point on this ${deviceNoun()}.`, 'error');
      return;
    }
    toast(`Can't jump in ${this.source.label}. Switching to ${this.sources[index].label}.`);
    this.play(index, target);
  }

  seekBy(delta) {
    this.seekTo(this.position() + delta);
  }

  /**
   * Accumulates Left/Right presses and seeks once they stop, so holding the
   * key scrubs smoothly instead of firing dozens of network seeks.
   * @param {number} direction  1 forward, -1 back
   * @param {number} [seconds]  step size (default: the skip settings)
   */
  nudge(direction, seconds) {
    const s = getSettings();
    // `seconds` (Channel up/down) overrides the skip settings.
    const step = direction > 0 ? (seconds || s.skipForward) : -(seconds || s.skipBack);
    const base = this.seekTarget === null ? this.position() : this.seekTarget;
    const d = this.totalDuration();
    this.seekTarget = Math.max(0, d ? Math.min(base + step, d - 1) : base + step);
    this.el.classList.add('seeking');
    this.drawSeek(this.seekTarget);
    clearTimeout(this.seekTimer);
    this.seekTimer = setTimeout(() => this.commitSeek(), SEEK_COMMIT_MS);
  }

  commitSeek() {
    if (this.seekTarget === null) return;
    const t = this.seekTarget;
    this.seekTarget = null;
    this.el.classList.remove('seeking');
    this.seekTo(t);
  }

  // -------------------------------------------------------------------------
  // Markers / subtitles
  // -------------------------------------------------------------------------

  markerLabel(m) {
    return markerName(m);
  }

  /**
   * Stores the scene's markers in time order and updates the timeline ticks
   * and the Markers button (shown when there are markers or editing is on,
   * since the menu can add one).
   */
  setMarkers(list) {
    this.markers = list.slice().sort((a, b) => a.seconds - b.seconds);
    this.markersButton.style.display = this.markers.length || canEdit() ? '' : 'none';
    this.drawTicks();
  }

  /**
   * The Markers menu: choosing a marker jumps to it. With editing on it
   * also offers adding a marker at the current time and editing one.
   */
  async pickMarker() {
    const now = Math.floor(this.position());
    const editing = canEdit();
    const options = this.markers.map((m) => ({ label: this.markerLabel(m), hint: markerTime(m), value: m.id }));
    if (editing) {
      options.unshift({ label: `Add a marker at ${formatDuration(now)}…`, value: '__add' });
      if (this.markers.length) options.push({ label: 'Edit a marker…', value: '__edit' });
    }
    const value = await chooseOption({ title: 'Markers', options });
    if (value === undefined) return;
    if (value === '__add') {
      const m = await addMarker(this.scene.id, now);
      if (m) this.setMarkers(this.markers.concat([m]));
      return;
    }
    if (value === '__edit') {
      const id = await chooseOption({
        title: 'Edit a marker',
        options: this.markers.map((m) => ({ label: this.markerLabel(m), hint: markerTime(m), value: m.id })),
      });
      const m = this.markers.find((x) => x.id === id);
      if (!m) return;
      const res = await editMarker(m, { now: () => this.position(), duration: this.totalDuration() });
      if (res.deleted) this.setMarkers(this.markers.filter((x) => x.id !== m.id));
      else if (res.changed) this.setMarkers(this.markers);
      return;
    }
    const m = this.markers.find((x) => x.id === value);
    if (m) this.seekTo(m.seconds);
  }

  /** Makes the frame on screen the scene's cover (after confirming). */
  async setCover() {
    const at = this.position();
    const ok = await confirmDialog({
      title: 'Set as cover?',
      message: `The frame at ${formatDuration(at)} becomes this scene's cover image in Stash.`,
      confirm: 'Set cover',
    });
    if (!ok) return;
    try {
      await api.sceneScreenshot(this.scene.id, at);
      toast('Cover saved');
    } catch (err) {
      toast(`Couldn't set the cover: ${err.message}`, 'error');
    }
  }

  async pickSubtitles() {
    const caps = this.scene.captions || [];
    const value = await chooseOption({
      title: 'Subtitles',
      options: [{ label: 'Off', value: 'off' }].concat(caps.map((c, i) => ({
        label: (c.language_code || 'Unknown').toUpperCase(), hint: c.caption_type, value: String(i),
      }))),
      selected: this.subtitleChoice || 'off',
    });
    if (value === undefined) return;
    this.subtitleChoice = value;
    this.setSubtitles(value === 'off' ? null : caps[+value]);
  }

  /** Loads a caption as VTT (Stash converts SRT for us) and shows it. */
  async setSubtitles(caption) {
    const old = this.video.querySelector('track');
    if (old) this.video.removeChild(old);
    if (this.subtitleUrl) URL.revokeObjectURL(this.subtitleUrl);
    this.subtitleUrl = null;
    if (!caption) return;
    try {
      const base = this.scene.paths.caption;
      const url = `${base}${base.indexOf('?') >= 0 ? '&' : '?'}lang=${encodeURIComponent(caption.language_code)}&type=${encodeURIComponent(caption.caption_type)}`;
      const res = await fetch(url, { headers: api.getClient().authHeaders(), cache: 'no-store', credentials: 'omit' });
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      let text = await res.text();
      // Progressive transcodes restart at `offset`: shift cues to match.
      if (this.offset) text = shiftVtt(text, -this.offset);
      this.subtitleUrl = URL.createObjectURL(new Blob([text], { type: 'text/vtt' }));
      const track = h('track', { kind: 'subtitles', srclang: caption.language_code, src: this.subtitleUrl, default: true });
      this.video.appendChild(track);
      if (this.video.textTracks[0]) this.video.textTracks[0].mode = 'showing';
    } catch (err) {
      toast(`Couldn't load subtitles: ${err.message}`, 'error');
    }
  }

  // -------------------------------------------------------------------------
  // Events
  // -------------------------------------------------------------------------

  onPlaying() {
    clearTimeout(this.startTimer);
    this.el.classList.remove('buffering', 'paused');
    this.playButton.replaceChild(icon('pause'), this.playButton.firstChild);
    this.playButton.lastChild.textContent = 'Pause';
    this.scheduleHide();
    reportPlayback(true, this.video);
    this.reportMedia();
  }

  onPause() {
    this.el.classList.add('paused');
    this.playButton.replaceChild(icon('play'), this.playButton.firstChild);
    this.playButton.lastChild.textContent = 'Play';
    this.showControls(true);
    this.saveProgress();
    reportPlayback(false, this.video);
    this.reportMedia();
  }

  onEnded() {
    reportPlayback(false, this.video);
    this.countPlay(true);
    this.saveProgress(true, true);
    const next = this.nextScene();
    if (next) {
      toast(`Up next: ${sceneTitle(next)}`);
      this.nextTimer = setTimeout(() => this.playNext(), 4000);
      return;
    }
    this.showControls(true);
  }

  /** The scene after this one in the queue, if any. */
  nextScene() {
    return this.queue ? this.queue[this.queueIndex + 1] || null : null;
  }

  /** The scene before this one in the queue, if any. */
  previousScene() {
    return this.queue ? this.queue[this.queueIndex - 1] || null : null;
  }

  /** Replaces this player with one for the next queued scene. */
  playNext() {
    this.playQueued(this.queueIndex + 1);
  }

  /** Replaces this player with one for the previous queued scene. */
  playPrevious() {
    this.playQueued(this.queueIndex - 1);
  }

  /**
   * Green / Blue: the previous (-1) or next (+1) scene in the queue. Unlike
   * the control buttons these keys work with the controls hidden, so when
   * there is nowhere to go a short message says why instead.
   * @param {number} direction  -1 previous, 1 next
   */
  skipQueued(direction) {
    if (!this.queue || this.queue.length < 2) {
      toast('Previous and Next work when playing a list (Play all or Shuffle).');
      return;
    }
    if (!this.queue[this.queueIndex + direction]) {
      toast(direction > 0 ? 'This is the last scene in the list.' : 'This is the first scene in the list.');
      return;
    }
    this.playQueued(this.queueIndex + direction);
  }

  /**
   * Replaces this player with one for another scene in the queue. Progress
   * of this scene is saved by leaving the screen, as with Back.
   * @param {number} index
   */
  playQueued(index) {
    clearTimeout(this.nextTimer);
    const scene = this.queue ? this.queue[index] : null;
    if (!scene || this.destroyed) return;
    this.router.replaceTop(new PlayerScreen(scene, {
      start: 0, queue: this.queue, queueIndex: index,
    }));
  }

  onTime() {
    const pos = this.position();
    if (this.lastPos !== null && !this.video.paused) {
      const delta = pos - this.lastPos;
      // Only count normal playback, not jumps.
      if (delta > 0 && delta < 2) {
        this.watched += delta;
        this.unsaved += delta;
      }
    }
    this.lastPos = pos;
    if (this.seekTarget === null) this.drawTime(pos);
    this.countPlay(false);
    if (this.unsaved >= SAVE_EVERY_S) this.saveProgress();
  }

  // -------------------------------------------------------------------------
  // Activity tracking
  // -------------------------------------------------------------------------

  trackingEnabled() {
    const info = getServerInfo();
    return getSettings().trackActivity && (!info || info.trackActivity);
  }

  /** Adds one play once enough has been watched (or the video ended). */
  countPlay(ended) {
    if (this.playCounted || !this.trackingEnabled() || this.watched < 5) return;
    const info = getServerInfo();
    const pct = info ? info.minimumPlayPercent : 0;
    const needed = (this.totalDuration() * pct) / 100;
    if (ended || this.watched >= needed) {
      this.playCounted = true;
      api.addPlay(this.scene.id).catch(() => { this.playCounted = false; });
    }
  }

  /**
   * Saves the resume point and watched time.
   * @param {boolean} [final]  leaving the player
   * @param {boolean} [ended]  playback reached the end
   */
  saveProgress(final, ended) {
    if (!this.trackingEnabled() || !this.scene || !this.scene.id) return;
    if (this.watched < 5 && !ended) return;
    const pos = this.position();
    const d = this.totalDuration();
    const nearEnd = ended || (d && pos > d - 30);
    const resume = nearEnd ? 0 : pos;
    const played = this.unsaved;
    if (!final && played < 1) return;
    this.unsaved = 0;
    api.saveActivity(this.scene.id, resume, played).catch(() => {
      this.unsaved += played; // try again next time
    });
  }

  // -------------------------------------------------------------------------
  // Drawing
  // -------------------------------------------------------------------------

  drawTime(pos) {
    const d = this.totalDuration();
    const pct = d ? Math.min(100, (pos / d) * 100) : 0;
    this.played.style.width = `${pct}%`;
    this.osdPlayed.style.width = `${pct}%`;
    this.timeNow.textContent = formatDuration(pos);
  }

  drawSeek(t) {
    const d = this.totalDuration();
    const pct = d ? Math.min(100, (t / d) * 100) : 0;
    for (const [mark, preview] of [[this.seekMark, this.preview], [this.osdSeek, this.osdPreview]]) {
      mark.style.left = `${pct}%`;
      const frame = preview.firstChild;
      const hasFrame = this.seekPreview && this.seekPreview.apply(frame, t);
      preview.classList.toggle('no-frame', !hasFrame);
      preview.lastChild.textContent = formatDuration(t);
      // Centre the preview over the position, but keep it on screen.
      const trackWidth = preview.parentElement.clientWidth;
      const half = preview.offsetWidth / 2;
      const x = Math.max(half, Math.min(trackWidth - half, (pct / 100) * trackWidth));
      preview.style.left = `${x}px`;
    }
    this.timeNow.textContent = formatDuration(t);
  }

  drawBuffered() {
    const v = this.video;
    const d = this.totalDuration();
    if (!d || !v.buffered || !v.buffered.length) return;
    const end = v.buffered.end(v.buffered.length - 1) + this.offset;
    this.buffered.style.width = `${Math.min(100, (end / d) * 100)}%`;
  }

  drawTicks() {
    this.ticks.innerHTML = '';
    const d = this.totalDuration();
    if (!d) return;
    for (const m of this.markers) {
      // A marker with an end time is drawn as a band over the stretch it covers.
      const style = { left: `${(m.seconds / d) * 100}%` };
      if (m.end_seconds > m.seconds) style.width = `${((Math.min(m.end_seconds, d) - m.seconds) / d) * 100}%`;
      this.ticks.appendChild(h('span', { class: 'tick' + (style.width ? ' range' : ''), style }));
    }
  }

  // -------------------------------------------------------------------------
  // Controls visibility
  // -------------------------------------------------------------------------

  controlsVisible() {
    return this.el.classList.contains('show-controls');
  }

  /** Shows controls; `stay` keeps them up (paused, errors). */
  showControls(stay) {
    const wasVisible = this.controlsVisible();
    this.el.classList.add('show-controls');
    if (!wasVisible) {
      const f = getFocused();
      if (!f || !this.controls.contains(f)) focus(this.playButton, { scroll: false });
    }
    if (stay) clearTimeout(this.hideTimer);
    else this.scheduleHide();
  }

  hideControls() {
    clearTimeout(this.hideTimer);
    this.el.classList.remove('show-controls');
  }

  scheduleHide() {
    clearTimeout(this.hideTimer);
    if (this.video.paused || this.el.classList.contains('failed')) return;
    this.hideTimer = setTimeout(() => this.hideControls(), HIDE_CONTROLS_MS);
  }

  togglePlay() {
    if (this.el.classList.contains('failed')) {
      this.play(this.sourceIndex, this.position());
      return;
    }
    if (this.video.paused) {
      const p = this.video.play();
      if (p && p.catch) p.catch(() => {});
    } else {
      this.video.pause();
    }
  }

  // -------------------------------------------------------------------------
  // Picture-in-picture (Android)
  // -------------------------------------------------------------------------

  /** Small window: only the video, playing on, over other apps. */
  shrink() {
    this.hideControls();
    enterPip();
  }

  // -------------------------------------------------------------------------
  // Media notification, lock screen and headset buttons (Android)
  // -------------------------------------------------------------------------

  /**
   * Shows the notification for this scene, and takes its buttons.
   * @param {Object} s  the full scene
   */
  startMedia(s) {
    if (!isAndroidHost()) return;
    const performers = (s.performers || []).map((p) => p.name).filter(Boolean);
    startMediaSession({
      title: sceneTitle(s),
      artist: performers.length ? performers.join(', ') : ((s.studio && s.studio.name) || ''),
      // Stash's media URLs already carry the API key where one is needed.
      artwork: (s.paths && s.paths.screenshot) || '',
      duration: this.duration,
      live: false,
      hasPrevious: !!this.previousScene(),
      hasNext: !!this.nextScene(),
      background: getSettings().backgroundPlay,
    });
    this.stopMediaCommands = onMediaCommand((command, value) => this.onMediaCommand(command, value));
    this.reportMedia();
  }

  /** Tells the notification whether the scene plays, and where it is. */
  reportMedia() {
    if (!isAndroidHost() || this.destroyed) return;
    updateMediaSession(!this.video.paused, this.position(), this.totalDuration(), this.video.playbackRate);
  }

  /**
   * A button of the notification, the lock screen or a headset.
   * @param {string} command  see MediaCommand in host.js
   * @param {number} value    seconds, for "seek"
   */
  onMediaCommand(command, value) {
    switch (command) {
      case 'play':
        if (this.video.paused) this.togglePlay();
        break;
      case 'pause':
        this.video.pause();
        break;
      case 'toggle':
        this.togglePlay();
        break;
      case 'back':
        this.seekBy(-getSettings().skipBack);
        break;
      case 'forward':
        this.seekBy(getSettings().skipForward);
        break;
      case 'previous':
        this.skipQueued(-1);
        break;
      case 'next':
        this.skipQueued(1);
        break;
      case 'seek':
        this.seekTo(value);
        break;
      default:
        break;
    }
  }

  // -------------------------------------------------------------------------
  // Touch and pointer (phones, tablets, the Magic Remote's pointer)
  // -------------------------------------------------------------------------

  /**
   * - A tap on the picture shows the controls, or hides them while playing.
   * - A double tap on the left or right third skips back or forward (more
   *   taps add up), with a bubble saying how far.
   * - A tap on the seek bar jumps there; dragging along it scrubs, with the
   *   preview frame, and jumps when the finger lifts.
   * Taps on buttons are left to the focus engine (they select the button).
   */
  listenToPointer() {
    let lastTap = 0;
    let lastSide = 0;
    /** Whether the controls showed before the first tap of a double tap. */
    let controlsBefore = false;
    /** Seconds skipped by the taps in a row so far, for the bubble. */
    let skipped = 0;

    /** A tap (or click) at x on the picture, not on a control. */
    const tap = (x) => {
      const third = this.el.clientWidth / 3;
      const side = x < third ? -1 : (x > third * 2 ? 1 : 0);
      const now = Date.now();
      if (side !== 0 && side === lastSide && now - lastTap < DOUBLE_TAP_MS) {
        // Second (third…) tap on a side: skip, and undo what the first did.
        if (controlsBefore) this.showControls();
        else this.hideControls();
        const s = getSettings();
        skipped += side > 0 ? s.skipForward : s.skipBack;
        // Taps add up like Left/Right presses: one seek once they stop.
        this.nudge(side > 0 ? 1 : -1);
        this.showSkipBubble(side, skipped);
        lastTap = now;
        return;
      }
      lastTap = now;
      lastSide = side;
      skipped = 0;
      controlsBefore = this.controlsVisible();
      if (controlsBefore && !this.video.paused) this.hideControls();
      else this.showControls();
    };
    /** True when the event is on a control, which the focus engine handles. */
    const onControl = (target) => !(target instanceof Element) || !!target.closest('.focusable, .progress');

    // Touch: handled at touchend, which also stops the browser's own
    // (delayed) click, so quick double taps register reliably.
    let touchStart = null;
    this.el.addEventListener('touchstart', (e) => {
      touchStart = e.touches.length === 1 && !onControl(e.target)
        ? { x: e.touches[0].clientX, y: e.touches[0].clientY, t: Date.now() }
        : null;
    }, { passive: true });
    this.el.addEventListener('touchend', (e) => {
      const start = touchStart;
      touchStart = null;
      if (!start || this.destroyed || e.changedTouches.length !== 1) return;
      const t = e.changedTouches[0];
      // A swipe or a long press is not a tap.
      if (Math.abs(t.clientX - start.x) > 20 || Math.abs(t.clientY - start.y) > 20 || Date.now() - start.t > 500) return;
      e.preventDefault();
      tap(t.clientX);
    });
    // Mouse and the Magic Remote's pointer.
    this.el.addEventListener('click', (e) => {
      if (this.destroyed || onControl(e.target)) return;
      tap(e.clientX);
    });

    const bar = this.progress;
    /** The position under a point of the seek bar, in seconds. */
    const timeAt = (clientX) => {
      const track = bar.getBoundingClientRect();
      const fraction = Math.max(0, Math.min(1, (clientX - track.left) / (track.width || 1)));
      return fraction * this.totalDuration();
    };
    // A click (mouse, Magic Remote, or a tap that didn't move) jumps; it
    // doesn't reach the focus engine, where OK on the bar means play/pause.
    bar.addEventListener('click', (e) => {
      e.stopPropagation();
      this.scheduleHide();
      this.seekTo(timeAt(e.clientX));
    });
    let dragging = false;
    bar.addEventListener('touchstart', (e) => {
      if (e.touches.length !== 1) return;
      dragging = true;
      clearTimeout(this.hideTimer);
      clearTimeout(this.seekTimer);
      this.seekTarget = timeAt(e.touches[0].clientX);
      this.el.classList.add('seeking');
      this.drawSeek(this.seekTarget);
    }, { passive: true });
    bar.addEventListener('touchmove', (e) => {
      if (!dragging || e.touches.length !== 1) return;
      e.preventDefault(); // the page must not scroll under the finger
      this.seekTarget = timeAt(e.touches[0].clientX);
      this.drawSeek(this.seekTarget);
    }, { passive: false });
    bar.addEventListener('touchend', () => {
      if (!dragging) return;
      dragging = false;
      this.commitSeek();
      this.scheduleHide();
    });
    bar.addEventListener('touchcancel', () => {
      dragging = false;
      this.seekTarget = null;
      this.el.classList.remove('seeking');
    });
  }

  /**
   * The bubble on the side of a double tap: "− 10 s" or "+ 30 s", growing
   * with each tap, fading out shortly after the last.
   * @param {-1|1} side
   * @param {number} seconds
   */
  showSkipBubble(side, seconds) {
    let bubble = this.el.querySelector('.tap-skip');
    if (!bubble) {
      bubble = h('div', { class: 'tap-skip' });
      this.el.appendChild(bubble);
    }
    bubble.className = `tap-skip ${side > 0 ? 'right' : 'left'} on`;
    bubble.textContent = `${side > 0 ? '+' : '−'} ${seconds} s`;
    clearTimeout(this.bubbleTimer);
    const el = bubble;
    this.bubbleTimer = setTimeout(() => el.classList.remove('on'), 700);
  }

  // -------------------------------------------------------------------------
  // Keys
  // -------------------------------------------------------------------------

  onKey(e) {
    const k = e.keyCode;
    // Media keys work in every state.
    switch (k) {
      case KEY.PLAY:
        this.video.play();
        return true;
      case KEY.PAUSE:
        this.video.pause();
        return true;
      case KEY.PLAY_PAUSE:
      case KEY.SPACE:
        this.togglePlay();
        return true;
      case KEY.STOP:
        this.router.back();
        return true;
      case KEY.FAST_FORWARD:
        this.nudge(1);
        return true;
      case KEY.REWIND:
        this.nudge(-1);
        return true;
      case KEY.CHANNEL_UP:
        this.nudge(1, CHANNEL_SEEK_S);
        return true;
      case KEY.CHANNEL_DOWN:
        this.nudge(-1, CHANNEL_SEEK_S);
        return true;
      // Colour buttons, in the remote's left-to-right order.
      case KEY.RED:
        this.seekTo(0);
        return true;
      case KEY.GREEN:
        this.skipQueued(-1);
        return true;
      case KEY.YELLOW:
        this.togglePlay();
        return true;
      case KEY.BLUE:
        this.skipQueued(1);
        return true;
      default:
        break;
    }
    if (isBack(e)) return false; // handled by onBack

    if (!this.controlsVisible()) {
      if (k === KEY.LEFT) this.nudge(-1);
      else if (k === KEY.RIGHT) this.nudge(1);
      else if (k === KEY.ENTER) {
        this.togglePlay();
        this.showControls();
      } else if (k === KEY.UP || k === KEY.DOWN) this.showControls();
      return true;
    }

    // Controls visible: any key keeps them up a little longer.
    this.scheduleHide();
    if (getFocused() === this.progress && (k === KEY.LEFT || k === KEY.RIGHT)) {
      this.nudge(k === KEY.RIGHT ? 1 : -1);
      return true;
    }
    return false; // normal navigation between buttons
  }

  onBack() {
    if (this.seekTarget !== null) {
      // Cancel a pending seek.
      clearTimeout(this.seekTimer);
      this.seekTarget = null;
      this.el.classList.remove('seeking');
      this.drawTime(this.position());
      return true;
    }
    if (this.controlsVisible() && !this.video.paused) {
      this.hideControls();
      return true;
    }
    return false;
  }
}

/** Shifts every timestamp in a VTT document by `delta` seconds. */
function shiftVtt(text, delta) {
  const fmt = (s) => {
    const t = Math.max(0, s);
    const hh = Math.floor(t / 3600);
    const mm = Math.floor((t % 3600) / 60);
    const ss = (t % 60).toFixed(3).padStart(6, '0');
    return `${String(hh).padStart(2, '0')}:${String(mm).padStart(2, '0')}:${ss}`;
  };
  return text.replace(/(?:(\d+):)?(\d{2}):(\d{2}\.\d{3})/g, (m, hh, mm, ss) => fmt((+(hh || 0)) * 3600 + (+mm) * 60 + (+ss) + delta));
}
