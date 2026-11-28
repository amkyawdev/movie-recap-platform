/**
 * WebGL2/Three.js incremental preview renderer.
 * Consumes the shared timeline model (WEBGL_TIMELINE) and paints ONE frame per
 * RAF using the current preview position. This is a PREVIEW, not the export.
 */
(function (root) {
  'use strict';
  const THREE = (typeof window !== 'undefined' && window.THREE) || root.THREE;

  class PreviewRenderer {
    constructor(canvas) {
      this.renderer = new THREE.WebGLRenderer({ canvas, antialias: true });
      this.renderer.setClearColor(0x050505);
      this.scene = root.PREVIEW_SCENES.build(root.WEBGL_TIMELINE.createEmptyPreviewState());
      this.camera = root.PREVIEW_SCENES.makeCamera();
      this.state = root.WEBGL_TIMELINE.createEmptyPreviewState();
      this.positionMs = 0;
      this.playing = false;
    }

    resize(w, h) {
      this.renderer.setSize(w, h, false);
      this.camera.aspect = w / h;
      this.camera.updateProjectionMatrix();
    }

    applyState(nextState) {
      this.state = nextState;
      this.scene = root.PREVIEW_SCENES.build(nextState);
    }

    /** Update visibility/animation of cards based on current position. */
    frame() {
      const T = root.WEBGL_TIMELINE;
      const clip = T.clipAtTime(this.state, this.positionMs);
      const scene = clip.scene;
      for (const card of this.scene.userData.scenes) {
        const on = scene && card.id === scene.id;
        card.card.visible = !!on;
        if (on) {
          const rel = this.positionMs - card.startMs;
          const fx = root.PREVIEW_EFFECTS.apply({ type: card.transition }, rel, card.endMs - card.startMs, {});
          const mat = card.card.material;
          mat.opacity = 0.85 * fx.intensity;
          mat.needsUpdate = true;
        }
      }
      root.PREVIEW_SUBTITLES.update(T.cuesAtTime(this.state, this.positionMs), document.getElementById('subtitles'));
      this.renderer.render(this.scene, this.camera);
    }

    play() { this.playing = true; }
    pause() { this.playing = false; }
    seek(ms) { this.positionMs = Math.max(0, ms); }

    release() {
      this.pause();
      this.renderer.dispose();
    }
  }

  root.PREVIEW_RENDERER = { PreviewRenderer };
})(window);
