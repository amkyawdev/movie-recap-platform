/**
 * Subtitle renderer: mirrors the Kotlin subtitle config (position, size,
 * outline) into the DOM layer on top of the WebGL canvas.
 */
(function (root) {
  'use strict';
  function update(cues, container) {
    container.textContent = cues.length ? cues.map((c) => c.text).join(' ') : '';
  }
  root.PREVIEW_SUBTITLES = { update };
})(window);
