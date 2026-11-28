/**
 * Narrow, validated Kotlin <-> JS bridge for the WebGL preview.
 *
 * Surface exposed to the Android WebView (called only via evaluateJavascript):
 *   window.PreviewBridge.applyUpdate(updateJson)
 *   window.PreviewBridge.play() / pause() / seek(ms) / setPlaybackRate(rate)
 *   window.PreviewBridge.resize(w,h) / destroy()
 *
 * JS -> Kotlin is restricted to the `PreviewBridgeNative` interface added with
 * addJavascriptInterface. No auth tokens or unrestricted native methods are
 * ever exposed; unknown messages are ignored.
 */
(function (root) {
  'use strict';
  const T = root.WEBGL_TIMELINE;
  const MAX_UPDATE_BYTES = 1_000_000;

  const state = { renderer: null, timeline: T.createEmptyPreviewState(), clock: 0, rate: 1 };

  function ensureRenderer() {
    if (state.renderer) return state.renderer;
    const canvas = document.getElementById('canvas');
    if (!canvas || !(root.THREE)) return null;
    state.renderer = new root.PREVIEW_RENDERER.PreviewRenderer(canvas);
    return state.renderer;
  }

  function notify(type, payload) {
    // Guard: only ever call whitelisted methods on the native bridge.
    const native = root.AndroidBridge;
    if (!native || typeof native.onPreviewEvent !== 'function') return;
    try { native.onPreviewEvent(type, JSON.stringify(payload || {})); } catch (_e) { /* never throw across the bridge */ }
  }

  const PreviewBridge = {
    applyUpdate(updateJson) {
      if (typeof updateJson !== 'string' || updateJson.length > MAX_UPDATE_BYTES) {
        notify('bridge_rejected', { reason: 'invalid payload' });
        return false;
      }
      let update;
      try { update = JSON.parse(updateJson); } catch { notify('bridge_rejected', { reason: 'bad json' }); return false; }
      if (!update || typeof update !== 'object') return false;
      state.timeline = T.applyIncrementalUpdate(state.timeline, update);
      const r = ensureRenderer();
      if (r) r.applyState(state.timeline);
      document.getElementById('status').textContent = 'preview ' + state.timeline.status + ' · v' + state.timeline.version;
      notify('state', { version: state.timeline.version, status: state.timeline.status, durationMs: T.totalDurationMs(state.timeline) });
      return true;
    },
    play() {
      state.clock = performance.now();
      const r = ensureRenderer();
      if (r) r.play();
      root.PREVIEW_AUDIO.setClock(state.timeline && state.timeline.durationMs ? state.clock : 0, true);
      notify('play', {});
    },
    pause() {
      const r = ensureRenderer();
      if (r) r.pause();
      if (root.PREVIEW_AUDIO) notify('pause', {});
      notify('pause', {});
    },
    seek(ms) {
      const time = Math.max(0, Number(ms) || 0);
      const r = ensureRenderer();
      if (r) r.seek(time);
      notify('seek', { positionMs: time });
    },
    setPlaybackRate(rate) {
      state.rate = Math.max(0.25, Math.min(4, Number(rate) || 1));
      notify('playback_rate', { rate: state.rate });
    },
    resize(w, h) {
      const r = ensureRenderer();
      if (r) r.resize(Number(w) || 1, Number(h) || 1);
    },
    destroy() {
      if (state.renderer) state.renderer.release();
      state.renderer = null;
    },
  };

  // RAF loop
  function tick() {
    requestAnimationFrame(tick);
    const r = state.renderer;
    if (!r) return;
    if (r.playing) {
      r.positionMs += (16.7 * state.rate);
      const total = T.totalDurationMs(state.timeline);
      if (r.positionMs >= total) { r.positionMs = total; r.pause(); notify('ended', {}); }
      const slider = document.getElementById('progress');
      if (slider && total) {
        slider.max = String(total);
        slider.value = String(r.positionMs);
        document.getElementById('time').textContent = fmt(r.positionMs);
      }
      root.PREVIEW_AUDIO.setClock(r.positionMs, true);
    }
    r.frame();
  }
  function fmt(ms) {
    const s = Math.floor(ms / 1000);
    return Math.floor(s / 60) + ':' + String(s % 60).padStart(2, '0');
  }
  requestAnimationFrame(tick);

  root.PreviewBridge = PreviewBridge;
  notify('ready', { api: 'movie-recap-preview' });
})(window);
