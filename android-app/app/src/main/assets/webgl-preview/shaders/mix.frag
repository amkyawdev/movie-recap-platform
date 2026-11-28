precision mediump float;
varying vec2 v_uv;
uniform sampler2D u_frameA;
uniform sampler2D u_frameB;
uniform float u_mix;
void main() {
  vec4 a = texture2D(u_frameA, v_uv);
  vec4 b = texture2D(u_frameB, v_uv);
  gl_FragColor = mix(a, b, u_mix);
}
