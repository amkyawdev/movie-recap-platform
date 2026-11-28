/**
 * Movie Recap — WebGL preview timeline model (pure, testable).
 *
 * This module is an ES module for unit tests AND attaches itself to the global
 * scope for the WebView (loaded via <script src>). The Android side pushes
 * incremental updates through the (narrow) bridge; the renderer consumes the
 * derived timeline state from these pure functions.
 *
 * IMPORTANT: WebGL/preview is a live preview ONLY. Final MP4 export is the
 * native Kotlin VideoExportPipeline (Media3). The timeline shape below is the
 * shared contract both sides produce.
 */

(function (root, factory) {
  const api = factory();
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  if (root) root.WEBGL_TIMELINE = api;
})(typeof self !== 'undefined' ? self : globalThis, function () {
  'use strict';

  function createEmptyPreviewState() {
    return {
      durationMs: 0,
      subtitles: [], // { id, startMs, endMs, text }
      scenes: [],    // { id, startMs, endMs, label, imageUrl?, transition? }
      audio: [],     // { id, kind: 'narration'|'music'|'sfx', startMs, endMs, src }
      effects: [],   // { id, startMs, endMs, type, params }
      status: 'idle', // idle | transcribing | analyzing | narrating | ready
      version: 0,
    };
  }

  /** Apply ONE incremental update, bumping the version. Replaces whole arrays. */
  function applyIncrementalUpdate(state, update) {
    const next = {
      durationMs: update.durationMs ?? state.durationMs,
      subtitles: update.subtitles ?? state.subtitles,
      scenes: update.scenes ?? state.scenes,
      audio: update.audio ?? state.audio,
      effects: update.effects ?? state.effects,
      status: update.status ?? state.status,
      version: state.version + 1,
    };
    return next;
  }

  function byTime(a, b) {
    return a.startMs - b.startMs;
  }

  /** Subtitles visible at a playback position. */
  function cuesAtTime(state, timeMs) {
    return state.subtitles
      .filter((s) => timeMs >= s.startMs && timeMs < s.endMs)
      .sort(byTime);
  }

  /** Which scene owns a playback position. */
  function sceneAtTime(state, timeMs) {
    const hits = state.scenes.filter((s) => timeMs >= s.startMs && timeMs < s.endMs).sort(byTime);
    return hits.length ? hits[0] : null;
  }

  /** Preview-clip (media) for a position: scene + any transition overlay. */
  function clipAtTime(state, timeMs) {
    const scene = sceneAtTime(state, timeMs);
    const fx = state.effects
      .filter((e) => timeMs >= e.startMs && timeMs < e.endMs)
      .sort(byTime);
    return { scene, effects: fx };
  }

  function totalDurationMs(state) {
    const ends = [state.durationMs].concat(
      state.audio.map((a) => a.endMs),
      state.scenes.map((s) => s.endMs),
    );
    return Math.max(0, ...ends);
  }

  /** Build the canonical segment table the Android PreviewTimelineRepository shares. */
  function segments(state) {
    const segs = [];
    for (const scene of state.scenes) {
      const subs = state.subtitles.filter((s) => s.startMs >= scene.startMs && s.startMs < scene.endMs);
      const audio = state.audio.filter((a) => a.startMs >= scene.startMs && a.startMs < scene.endMs);
      const fx = state.effects.filter((e) => e.startMs >= scene.startMs && e.startMs < scene.endMs);
      segs.push({
        sceneId: scene.id,
        startMs: scene.startMs,
        endMs: scene.endMs,
        label: scene.label,
        subtitleCount: subs.length,
        audioIds: audio.map((a) => a.id),
        effectIds: fx.map((e) => e.id),
        transition: scene.transition ?? null,
      });
    }
    return segs;
  }

  return {
    createEmptyPreviewState,
    applyIncrementalUpdate,
    cuesAtTime,
    sceneAtTime,
    clipAtTime,
    totalDurationMs,
    segments,
  };
});
