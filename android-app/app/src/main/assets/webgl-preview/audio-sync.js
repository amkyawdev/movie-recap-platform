/**
 * Audio sync: drives narration/music volume + playback from the preview clock.
 * Uses HTMLAudioElement for reliable timing in the WebView. Preview only.
 */
(function (root) {
  'use strict';
  class AudioSync {
    constructor() {
      this.players = new Map(); // id -> { el, kind, startMs }
      this.masterVolume = 1;
    }
    setTracks(tracks) {
      // tracks: [{ id, kind, startMs, endMs, src }]
      const keep = new Set(tracks.map((t) => t.id));
      for (const id of [...this.players.keys()]) {
        if (!keep.has(id)) {
          const p = this.players.get(id);
          if (p && p.el) p.el.pause();
          this.players.delete(id);
        }
      }
      for (const t of tracks) {
        if (this.players.has(t.id)) continue;
        const el = new Audio();
        el.src = t.src;
        el.preload = 'auto';
        el.volume = this.masterVolume * (t.kind === 'narration' ? 1 : 0.5);
        this.players.set(t.id, { el, kind: t.kind, startMs: t.startMs, endMs: t.endMs });
      }
    }
    setClock(positionMs, playing) {
      for (const [, p] of this.players) {
        const within = positionMs >= p.startMs && positionMs < p.endMs;
        if (playing && within && p.el.paused) {
          p.el.currentTime = Math.max(0, (positionMs - p.startMs) / 1000);
          p.el.play().catch(() => {});
        } else if ((!playing || !within) && !p.el.paused) {
          p.el.pause();
        }
      }
    }
    setMaster(v) {
      this.masterVolume = v;
      for (const [, p] of this.players) p.el.volume = v * (p.kind === 'narration' ? 1 : 0.5);
    }
    release() {
      for (const [, p] of this.players) p.el.pause();
      this.players.clear();
    }
  }
  root.PREVIEW_AUDIO = { AudioSync };
})(window);
