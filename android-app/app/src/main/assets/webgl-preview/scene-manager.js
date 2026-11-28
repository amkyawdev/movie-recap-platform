/**
 * Scene manager: builds the WebGL scene graph (background, camera rig,
 * transitions) from the shared preview timeline state. Preview-only.
 */
(function (root) {
  'use strict';
  const THREE = (typeof window !== 'undefined' && window.THREE) || root.THREE;

  function makeCamera() {
    const camera = new THREE.PerspectiveCamera(50, 1, 0.1, 100);
    camera.position.set(0, 0, 8);
    return camera;
  }

  function build(state) {
    const group = new THREE.Group();
    group.userData.scenes = state.scenes.map((s) => ({
      id: s.id,
      startMs: s.startMs,
      endMs: s.endMs,
      label: s.label,
      transition: s.transition || 'fade-in',
      card: makeCard(s.label, s.startMs, s.endMs),
    }));
    return group;
  }

  function makeCard(label, startMs, endMs) {
    const geo = new THREE.PlaneGeometry(6.4, 3.6);
    const mat = new THREE.MeshBasicMaterial({ color: 0x16161a, transparent: true, opacity: 0.85 });
    const mesh = new THREE.Mesh(geo, mat);
    mesh.userData.label = label;
    mesh.userData.startMs = startMs;
    mesh.userData.endMs = endMs;
    return mesh;
  }

  root.PREVIEW_SCENES = { makeCamera, build, makeCard };
})(window);
