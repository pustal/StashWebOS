/**
 * Chooses which Stash stream to play and in what order to try the others.
 *
 * Stash offers, per scene: the original file ("Direct stream"), an MKV
 * remux, and live transcodes as HLS, MP4, WebM and DASH at several
 * resolutions. LG TVs decode H.264, HEVC and VP9 (AV1 on newer models) in
 * MP4/MKV/WebM containers in hardware, so the original file usually plays
 * directly, which costs the server nothing. HLS is the safest fallback:
 * webOS plays it natively and it supports seeking.
 *
 * Android (the wrapper's WebView) is different: which files play directly
 * depends on the device, so the WebView is asked ({@link canPlayDirectHere}),
 * and HLS can't be counted on in a plain <video> element, so the fallback is
 * the MP4 transcode, with HLS last.
 */
import { hasNativeVideo } from './nativeVideo.js';
import { isAndroidHost } from '../host.js';

/** Codecs the TV's hardware decoder handles (lower-case Stash/ffprobe names). */
const DIRECT_VIDEO = ['h264', 'hevc', 'h265', 'vp9', 'vp8', 'av1', 'mpeg4', 'mpeg2video'];
/** Containers webOS opens directly. */
const DIRECT_CONTAINERS = ['mp4', 'mov', 'm4v', 'matroska', 'mkv', 'webm', 'mpegts', 'avi'];
/** Audio codecs webOS decodes (DTS support varies by model, so it is not listed). */
const DIRECT_AUDIO = ['aac', 'mp3', 'ac3', 'eac3', 'opus', 'vorbis', 'flac', 'pcm_s16le', ''];

/**
 * Android: containers a WebView opens in a <video>, with the MIME type to ask
 * it about (Matroska, AVI and MPEG-TS are left out: Chromium doesn't promise
 * them).
 */
const ANDROID_CONTAINERS = { mp4: 'video/mp4', mov: 'video/mp4', m4v: 'video/mp4', webm: 'video/webm' };
/** Android: an RFC 6381 codec string to ask the WebView about, per Stash video codec. */
const ANDROID_VIDEO_CODECS = {
  h264: 'avc1.640028', hevc: 'hvc1.1.6.L120.90', h265: 'hvc1.1.6.L120.90',
  vp9: 'vp09.00.40.08', vp8: 'vp8', av1: 'av01.0.08M.08',
};
/** Android: audio codecs every WebView decodes ('' = no audio track). */
const ANDROID_AUDIO = ['aac', 'mp3', 'opus', 'vorbis', 'flac', ''];

/** Stash resolution names from largest to smallest. */
const RES_ORDER = ['ORIGINAL', 'FOUR_K', 'FULL_HD', 'STANDARD_HD', 'STANDARD', 'LOW'];

/**
 * @typedef {Object} Source
 * @property {string} url
 * @property {string} label       shown in the Source menu
 * @property {'direct'|'hls'|'progressive'} type
 *   progressive = live-transcoded MP4/WebM; seeking restarts it with ?start=
 */

/** Resolution parameter of a Stash stream URL, or null. */
function resolutionOf(url) {
  const m = /[?&]resolution=([A-Z_]+)/.exec(url);
  return m ? m[1] : null;
}

/**
 * Highest-resolution stream of a family that does not exceed `max`.
 * @param {Array<{url: string, label: string}>} streams
 * @param {string} prefix  label prefix, e.g. "HLS"
 * @param {string} max     Stash resolution name
 */
function pickTranscode(streams, prefix, max) {
  const maxIdx = Math.max(0, RES_ORDER.indexOf(max));
  const family = streams.filter((s) => s.label && s.label.indexOf(prefix) === 0);
  family.sort((a, b) => RES_ORDER.indexOf(resolutionOf(a.url)) - RES_ORDER.indexOf(resolutionOf(b.url)));
  return family.find((s) => RES_ORDER.indexOf(resolutionOf(s.url)) >= maxIdx) || family[family.length - 1] || null;
}

/**
 * Readable label for a transcode, e.g. "HLS HD (720p)" → "Transcode HD (720p), HLS".
 * Stash labels the original-resolution stream with the bare format name.
 */
function transcodeLabel(stashLabel, format) {
  const size = stashLabel.slice(format.length).trim() || 'original size';
  return `Transcode ${size}, ${format}`;
}

/**
 * True when the TV should be able to play the original file.
 * @param {Object} file  VideoFile
 */
export function canPlayDirect(file) {
  if (!file) return false;
  const v = (file.video_codec || '').toLowerCase();
  const c = (file.format || '').toLowerCase();
  const a = (file.audio_codec || '').toLowerCase();
  return DIRECT_VIDEO.indexOf(v) >= 0 && DIRECT_CONTAINERS.indexOf(c) >= 0 && DIRECT_AUDIO.indexOf(a) >= 0;
}

/**
 * Android: true when this device's WebView says it can play the original file
 * (its container and video codec, asked with canPlayType; the audio from a
 * list every WebView decodes).
 * @param {Object} file  VideoFile
 */
export function canPlayDirectHere(file) {
  if (!file) return false;
  const mime = ANDROID_CONTAINERS[(file.format || '').toLowerCase()];
  const codec = ANDROID_VIDEO_CODECS[(file.video_codec || '').toLowerCase()];
  const audio = (file.audio_codec || '').toLowerCase();
  if (!mime || !codec || ANDROID_AUDIO.indexOf(audio) < 0) return false;
  const probe = document.createElement('video');
  return probe.canPlayType(`${mime}; codecs="${codec}"`) !== '';
}

/**
 * Ordered list of sources to try.
 * @param {Object} scene    full scene (sceneStreams, files, paths)
 * @param {{playbackMode: string, maxTranscode: string}} settings
 * @returns {Source[]}
 */
export function buildSources(scene, settings) {
  const streams = scene.sceneStreams || [];
  const directStream = streams.find((s) => s.label === 'Direct stream');
  const direct = directStream
    ? { url: directStream.url, label: 'Original file', type: 'direct' }
    : (scene.paths && scene.paths.stream ? { url: scene.paths.stream, label: 'Original file', type: 'direct' } : null);

  const hlsStream = pickTranscode(streams, 'HLS', settings.maxTranscode);
  const hls = hlsStream ? { url: hlsStream.url, label: transcodeLabel(hlsStream.label, 'HLS'), type: 'hls' } : null;
  const mp4Stream = pickTranscode(streams, 'MP4', settings.maxTranscode);
  const mp4 = mp4Stream ? { url: mp4Stream.url, label: transcodeLabel(mp4Stream.label, 'MP4'), type: 'progressive' } : null;

  const file = scene.files && scene.files[0];
  let order;
  if (hasNativeVideo()) {
    // Android's native player (ExoPlayer) reads MP4, MKV, WebM and HLS and
    // decodes with the device's hardware: try the file itself first, then
    // HLS, which it plays well; the progressive MP4 transcode last.
    if (settings.playbackMode === 'transcode') order = [hls, mp4, direct];
    else order = [direct, hls, mp4];
  } else if (isAndroidHost()) {
    // The WebView's own player: the MP4 transcode before HLS (see the module comment).
    if (settings.playbackMode === 'transcode') order = [mp4, hls, direct];
    else if (settings.playbackMode === 'direct') order = [direct, mp4, hls];
    else order = canPlayDirectHere(file) ? [direct, mp4, hls] : [mp4, direct, hls];
  } else if (settings.playbackMode === 'transcode') order = [hls, mp4, direct];
  else if (settings.playbackMode === 'direct') order = [direct, hls, mp4];
  else order = canPlayDirect(file) ? [direct, hls, mp4] : [hls, mp4, direct];
  return order.filter(Boolean);
}

/**
 * Every playable stream, for the manual Source menu.
 * @returns {Source[]}
 */
export function allSources(scene) {
  const out = [];
  for (const s of scene.sceneStreams || []) {
    if (!s.label || s.label.indexOf('DASH') === 0 || s.label.indexOf('WEBM') === 0) continue;
    let type = 'progressive';
    if (s.label === 'Direct stream' || s.label === 'MKV') type = 'direct';
    else if (s.label.indexOf('HLS') === 0) type = 'hls';
    let label = s.label;
    if (s.label === 'Direct stream') label = 'Original file';
    else if (s.label === 'MKV') label = 'Original file, MKV remux';
    else if (type === 'hls') label = transcodeLabel(s.label, 'HLS');
    else if (s.label.indexOf('MP4') === 0) label = transcodeLabel(s.label, 'MP4');
    out.push({ url: s.url, label, type });
  }
  return out;
}

/**
 * URL for a progressive transcode starting at `seconds`.
 * @param {Source} source
 * @param {number} seconds
 */
export function withStart(source, seconds) {
  if (source.type !== 'progressive' || !seconds) return source.url;
  return source.url + (source.url.indexOf('?') >= 0 ? '&' : '?') + `start=${seconds.toFixed(1)}`;
}

/** How long probeSource waits for the server's answer. */
const PROBE_TIMEOUT_MS = 8000;

/**
 * After a source failed to play: asks the server for the same address with
 * fetch() and describes what came back, so a refusal (an HTTP error and its
 * message) can be told apart from a format the player can't decode.
 *
 * Only the first bytes are asked for, and the request is dropped as soon as
 * the headers arrive, so a live transcode started by the probe ends at once.
 * Resolves to '' when there is nothing useful to add (the server answered
 * normally, or this browser lacks AbortController, as webOS 4 does).
 *
 * @param {string} url
 * @returns {Promise<string>}
 */
export function probeSource(url) {
  if (typeof fetch !== 'function' || typeof AbortController !== 'function') return Promise.resolve('');
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), PROBE_TIMEOUT_MS);
  return fetch(url, { headers: { Range: 'bytes=0-1' }, signal: controller.signal, credentials: 'omit' })
    .then((res) => {
      const type = res.headers.get('content-type') || 'no content type';
      if (res.ok) {
        controller.abort();
        return `the server answered ${res.status}, ${type}`;
      }
      // An error page is short: read a little of it for the reason.
      return res.text().then(
        (body) => `the server answered ${res.status} ${res.statusText}`.trim()
          + (body.trim() ? `: ${body.trim().replace(/\s+/g, ' ').slice(0, 160)}` : ''),
        () => `the server answered ${res.status}`,
      );
    })
    .catch((err) => (controller.signal.aborted
      ? `no answer from the server in ${PROBE_TIMEOUT_MS / 1000} s`
      : `the request failed (${err && err.message ? err.message : 'network error'})`))
    .then((text) => {
      clearTimeout(timer);
      return text;
    });
}
