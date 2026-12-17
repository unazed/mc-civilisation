#version 150

// The map of where cloud is: a texel to each cloud cell, wrapped (a cell's texel is its number's low ten bits),
// holding the cells within 512 of uCentre. Red and green: the noise cloud is cut from (16 bits). Blue: how much
// more or less cloud there is round here. Alpha: how tall. The sky's shader reads it in place of the noise.

out vec4 fragColor;

uniform int uSeed;
uniform ivec2 uCentre;
uniform float uSize, uCell;

uint hashu(uvec3 v) {
  v = v * 1664525u + 1013904223u;
  v.x += v.y * v.z; v.y += v.z * v.x; v.z += v.x * v.y;
  v ^= v >> 16u;
  v.x += v.y * v.z; v.y += v.z * v.x; v.z += v.x * v.y;
  return v.x ^ v.y ^ v.z;
}
float h2(ivec2 i, int s) { return float(hashu(uvec3(ivec3(i, s + uSeed * 131)))) / 4294967296.; }
float noise(vec2 p, int s) {
  vec2 i = floor(p), f = fract(p);
  f = f * f * (3. - 2. * f);
  ivec2 ii = ivec2(i);
  return mix(mix(h2(ii, s), h2(ii + ivec2(1, 0), s), f.x), mix(h2(ii + ivec2(0, 1), s), h2(ii + ivec2(1, 1), s), f.x), f.y);
}
float fbm(vec2 p, int s, int oct) {
  float v = 0., a = 1., t = 0.;
  for (int o = 0; o < oct; o++) { v += a * noise(p, s + o * 17); t += a; p *= 2.03; a *= .5; }
  return v / t;
}

void main() {
  ivec2 cell = uCentre + ((ivec2(gl_FragCoord.xy) - uCentre + 512) & 1023) - 512;
  vec2 p = (vec2(cell) + .5) * uCell;
  float sz = 1000. * uSize;
  vec2 q = p + .35 * sz * (vec2(fbm(p / (1.6 * sz), 5, 2), fbm(p / (1.6 * sz), 6, 2)) - .5);
  float n = clamp(fbm(q / sz, 0, 3), 0., .9999) * 255.;
  fragColor = vec4(floor(n) / 255., fract(n), fbm(p / (6. * sz), 9, 2), fbm(q / (.45 * sz), 30, 2));
}
