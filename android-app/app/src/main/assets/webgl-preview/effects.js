/**
 * Preview effects catalog. Pure: each effect is a plain function of
 * (timeMsWithinEffect, sourcePosition) returning a normalized intensity.
 * Final export uses the Kotlin VideoExportPipeline; the values here are
 * intentionally the same parameter names to keep parity reviewable.
 */
(function (root) {
  'use strict';
  const clamp01 = (v) => Math.max(0, Math.min(1, v));

  const effects = {
    'fade-in': (tMs, durMs) => clamp01(tMs / Math.max(1, durMs * 0.4)),
    'zoom-in': (tMs, durMs) => 1 + 0.12 * clamp01(tMs / Math.max(1, durMs)),
    'slide-up': (tMs, durMs) => clamp01(tMs / Math.max(1, durMs * 0.5)),
    'flash': (tMs) => 1 - Math.abs(Math.sin((tMs / 260) * Math.PI)),
  };

  function apply(effect, timeMsWithinEffect, durMs, params) {
    const fn = effects[effect.type || 'fade-in'] || effects['fade-in'];
    const base = fn(timeMsWithinEffect, durMs || 600, params);
    return { type: effect.type, intensity: base, params };
  }

  root.PREVIEW_EFFECTS = { catalog: effects, apply };
})(window);
