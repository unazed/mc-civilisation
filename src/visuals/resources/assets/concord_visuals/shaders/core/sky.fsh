#version 150

// The sky and its clouds, drawn over whatever the world left empty. Worked out per pixel from the way the eye
// looks: bands of sky dithered into each other, thin high streaks, stars, and clouds made of real blocks (a ray
// walked through a grid of cells until it meets a full one). The colours are ramps handed in by Sky.

in vec3 vDir;
out vec4 fragColor;

uniform vec3 uEye;
uniform vec3 uSun;
uniform float uSunEl;
uniform int uSeed, uSteps;
uniform float uAmountW, uAmountE, uFrontX, uMorph, uScale, uShade, uRays, uTime, uHalo, uShoot, uFlash;
uniform vec2 uMoon;
uniform vec3 uShootA, uShootB;
uniform float uSize, uPuff, uBase, uCell, uDrift, uDither, uHigh, uLumps, uSoft, uBlend, uBands, uStreak, uSkyDither, uSkyDot;
uniform float uPixel, uStars, uSunShow;
uniform vec2 uTurn;
uniform sampler2D MapSampler;
// The second pass, over the land: the sky laid over each pixel by how far into the fog what's there is, so far
// land fades into the sky behind it and not into one colour for the whole screen.
uniform sampler2D DepthSampler;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float uOver;
uniform vec2 uScreen, uFog;
uniform vec3 SKY[7], CLOUD[7], FAR[7], HIGHC[3];
uniform vec3 uSunCol, uMoonCol, uStarCol;

const float B4[16] = float[16](0., 8., 2., 10., 12., 4., 14., 6., 3., 11., 1., 9., 15., 7., 13., 5.);

float bayer(ivec2 p) { return (B4[(p.y & 3) * 4 + (p.x & 3)] + .5) / 16.; }
float bayer8(ivec2 p) { return (4. * B4[(p.y & 3) * 4 + (p.x & 3)] + B4[((p.y >> 2) & 3) * 4 + ((p.x >> 2) & 3)] + .5) / 64.; }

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

float h3(ivec3 i, int s) { return float(hashu(uvec3(i) + uvec3(uint(s * 7919 + uSeed * 131)))) / 4294967296.; }
float noise3(vec3 p, int s) {
  vec3 i = floor(p), f = fract(p);
  f = f * f * (3. - 2. * f);
  ivec3 c = ivec3(i);
  return mix(mix(mix(h3(c, s), h3(c + ivec3(1, 0, 0), s), f.x), mix(h3(c + ivec3(0, 1, 0), s), h3(c + ivec3(1, 1, 0), s), f.x), f.y),
             mix(mix(h3(c + ivec3(0, 0, 1), s), h3(c + ivec3(1, 0, 1), s), f.x), mix(h3(c + ivec3(0, 1, 1), s), h3(c + ivec3(1, 1, 1), s), f.x), f.y), f.z);
}

// How much cloud at a place. One map says where cloud is and how tall (thickest in the middle of a cloud); inside
// that, a cloud is full at its heart and eaten away toward its outside by a noise in all three directions, more
// with height: so it has lumps on its sides and top, and a flattish base.
// How much cloud there is at a place east to west: a front (cloud coming in before rain, or clearing after it)
// has one amount to its west and another to its east.
float amountAt(float x) { return mix(uAmountW, uAmountE, smoothstep(-900., 900., x - uFrontX)); }

// How far inside cloud a cell of the map is (0 outside, 1 well in).
float insideAt(ivec2 c, float amount) {
  vec4 m = texelFetch(MapSampler, c & 1023, 0);
  return clamp((m.r + m.g / 255. - (1. - amount - .12 * (m.b - .5) * 2.)) / .2, 0., 1.);
}
// The same at any place, smoothly between cells: what shades the ground.
float cloudOver(vec2 xz) {
  float amount = amountAt(xz.x);
  vec2 g = vec2(xz.x + uDrift, xz.y) / uCell - .5;
  ivec2 c = ivec2(floor(g));
  vec2 f = fract(g);
  f = f * f * (3. - 2. * f);
  return mix(mix(insideAt(c, amount), insideAt(c + ivec2(1, 0), amount), f.x),
             mix(insideAt(c + ivec2(0, 1), amount), insideAt(c + ivec2(1, 1), amount), f.x), f.y);
}

float gUp;  // how far up its cloud the last full place asked about was (0 its base, 1 its top)
float density(vec3 p, float sc) {
  float amount = amountAt(p.x);
  p.x += uDrift;
  vec3 cs = vec3(uCell, uCell * .5, uCell) * sc;
  p = (floor(p / cs) + .5) * cs;
  if (p.y < uBase || p.y > uBase + uPuff) return 0.;
  float sz = 1000. * uSize;
  // Where cloud is, how much more or less of it there is round here, and how tall: read from the map (sky_map),
  // one texel to a cell, wrapped. Working the noise out here, for every cell of every ray, was most of the cost.
  vec4 m = texelFetch(MapSampler, ivec2(floor(p.xz / uCell)) & 1023, 0);
  float thr = 1. - amount - .12 * (m.b - .5) * 2.;
  float inside = (m.r + m.g / 255. - thr) / .2;
  if (inside <= 0.) return 0.;
  float tall = uPuff * sqrt(clamp(inside, 0., 1.)) * (.45 + .55 * m.a);
  float f = (p.y - uBase) / max(tall, 1.);
  if (f >= 1.) return 0.;
  gUp = f;
  float heart = clamp(inside, 0., 1.) * (1. - f * f) * smoothstep(0., .06, f + .03);
  // What eats it changes slowly: a cloud billows and thins as it goes.
  vec3 e = vec3(p.x, p.y * 1.4, p.z) / (.16 * sz) + vec3(0., -uMorph, .6 * uMorph);
  float eaten = .65 * noise3(e, 40) + .35 * noise3(e * 2.3, 41);
  return smoothstep(.0, mix(.12, .5, uSoft), heart - (.35 + .55 * f) * eaten * uLumps);
}

void main() {
  ivec2 px = ivec2(gl_FragCoord.xy / uPixel);
  float b4 = mix(.5, bayer(px), uDither), b8 = mix(.5, bayer8(px), uDither), bc = mix(.5, bayer(px / 2), uDither);
  float cover = 1., shade = 0.;
  if (uOver > .5) {
    vec2 uv = gl_FragCoord.xy / uScreen;
    float depth = texture(DepthSampler, uv).r;
    if (depth >= 1.) discard;
    vec4 v = inverse(ProjMat) * vec4(uv * 2. - 1., depth * 2. - 1., 1.);
    vec3 rel = transpose(mat3(ModelViewMat)) * (v.xyz / v.w);
    // The game's own fog: by how far off, across or up and down, whichever's more.
    cover = smoothstep(uFog.x, uFog.y, max(length(rel.xz), abs(rel.y)));
    // And the clouds' shade on the land: whatever cloud lies between a place and the sun.
    if (uShade > 0.) {
      vec3 at = uEye + rel / uScale;
      if (at.y < uBase) shade = uShade * smoothstep(0., .7, cloudOver(at.xz + uSun.xz * ((uBase + .25 * uPuff - at.y) / uSun.y)));
    }
    if (cover <= 0.) {
      if (shade <= 0.) discard;
      fragColor = vec4(0., 0., 0., shade);
      return;
    }
  }
  vec3 d = normalize(vDir);
  vec3 sun = uSun;
  float toward = dot(d, sun);

  // The sky: bands by height, warmer toward the sun.
  float upness = clamp(d.y, 0., 1.);
  float warm = pow(clamp((toward - .55) / .45, 0., 1.), 1.5);
  float low = clamp(1. - uSunEl / .5, 0., 1.);
  float t = pow(1. - upness, 4.6) * (.70 + .30 * warm) * mix(.45, 1., low) + .06 * warm * low;
  // Between each two of the sky's colours there are a few steps in between, dithered into each other: a soft
  // run of close tones, not seven hard bands.
  float sx = clamp(t, 0., .999) * 6.;
  int si = int(floor(sx));
  float skyDots = mix(.5, bayer(px / int(uSkyDot)), uDither);
  float sub = clamp(floor(fract(sx) * uBands + .5 + (skyDots - .5) * uSkyDither), 0., uBands) / uBands;
  vec3 col = mix(SKY[si], SKY[min(si + 1, 6)], sub);
  col = mix(col, vec3(.82, .85, .95), .3 * uFlash);

  // Rays from a low sun that's partly behind cloud: a fan of faint streaks round it, each only a dither.
  if (uRays > 0. && sun.y > .02 && d.y > -.02) {
    float ang = acos(clamp(toward, -1., 1.));
    float fall = smoothstep(radians(42.), radians(9.), ang) * smoothstep(radians(1.7), radians(5.), ang);
    if (fall > 0.) {
      float hid = 0.;
      for (int i = 0; i < 3; i++) hid += density(uEye + sun * ((uBase + (.2 + .3 * float(i)) * uPuff - uEye.y) / sun.y), 1.);
      vec2 fan = normalize(vec2(dot(d, cross(sun, vec3(0., 0., 1.))), d.z) + 1e-5);
      float n = .6 * noise(fan * 5. + vec2(uMorph * .2, 0.), 70) + .4 * noise(fan * 13., 71);
      if (smoothstep(.5, .7, n) * fall * uRays * smoothstep(.05, .5, hid) * .7 > b8) col = mix(col, uSunCol, .3);
    }
  }

  // Stars: one to a small square of sky here and there, turning with the sky, some of them only a dither.
  if (uStars > 0. && d.y > 0.) {
    vec3 s = vec3(d.x * uTurn.x - d.y * uTurn.y, d.x * uTurn.y + d.y * uTurn.x, d.z);
    vec3 a = abs(s);
    float m = max(a.x, max(a.y, a.z));
    vec3 q = floor(s / m * 220.);
    ivec3 c = a.x >= m ? ivec3(s.x > 0. ? 999 : -999, q.y, q.z) : a.y >= m ? ivec3(q.x, s.y > 0. ? 999 : -999, q.z) : ivec3(q.x, q.y, s.z > 0. ? 999 : -999);
    float h = h3(c, 90);
    if (h > .9974 && uStars * smoothstep(0., .12, d.y) * (.45 + .55 * fract(h * 977.)) * (.72 + .28 * sin(uTime * (2. + 3. * fract(h * 131.)) + h * 6283.)) > b8 * .8) col = uStarCol;
  }
  // A shooting star: a short streak, bright at its head.
  if (uShoot > 0. && d.y > 0.) {
    vec3 ab = uShootB - uShootA;
    float along = clamp(dot(d - uShootA, ab) / max(dot(ab, ab), 1e-8), 0., 1.);
    if (length(d - (uShootA + ab * along)) < .0016 && along * uShoot > b8 * .9) col = uStarCol;
  }

  // Thin high cloud, only ever a dither.
  if (d.y > .02 && uEye.y < 2400.) {
    float th = (2400. - uEye.y) / d.y;
    vec2 hp = uEye.xz + d.xz * th + vec2(uDrift * 1.3, uDrift * .9);
    float streak = fbm(vec2(hp.x / 5200., hp.y / 1300.), 40, 4);
    float gaps = .6 * fbm(hp / 1500., 41, 3) + .4 * fbm(hp / 420., 42, 2);
    float a = clamp((streak - .9 * (gaps - .5) - .56) / .16, 0., 1.) * clamp(1. - th / 60000., 0., 1.) * uHigh;
    float lit = clamp(.15 + .8 * warm + .4 * (streak - .5), 0., .999);
    // Thin cloud takes some of the sky behind it: never a raw colour laid over the sky.
    if (a * 1.6 - .2 > b8) col = mix(col, HIGHC[int(clamp(floor(lit * 2. + b4), 0., 2.))], uStreak);
  }
  // Neither shows under the horizon (past the edge of the land there's sky down there too).
  if (toward > cos(radians(1.7)) && uSunShow > .5 && d.y > 0.) col = uSunCol;
  if (uSunEl < 0. && d.y > 0.) {
    // The moon by its phase: the lit part ends at an ellipse across the disc.
    vec2 mp = vec2(dot(d, cross(sun, vec3(0., 0., 1.))), d.z) / sin(radians(1.5));
    if (-toward > 0. && dot(mp, mp) < 1.) {
      float edge = uMoon.x * sqrt(1. - mp.y * mp.y);
      col = (uMoon.y < .5 ? mp.x <= edge : mp.x >= -edge) ? uMoonCol : mix(col, uMoonCol, .08);
    }
    // On a hazy night, a ring round it.
    if (uHalo > 0. && abs(acos(clamp(-toward, -1., 1.)) - radians(9.)) < radians(.45) && uHalo * .45 > b8) col = mix(col, uMoonCol, .3);
  }

  // The clouds: real blocks. The ray is walked from one cell of the grid to the next until it meets a full one;
  // which face it came in by says how that block is lit. Far off, the cells walked double in size.
  float yLo = uBase, yHi = uBase + uPuff;
  float t0, t1;
  if (abs(d.y) < 1e-4) { t0 = 0.; t1 = (uEye.y > yLo && uEye.y < yHi) ? 14000. : -1.; }
  else {
    float ta = (yLo - uEye.y) / d.y, tb = (yHi - uEye.y) / d.y;
    t0 = max(min(ta, tb), 0.); t1 = min(max(ta, tb), 14000.);
  }
  if (t1 > t0) {
    vec3 dd = vec3(abs(d.x) < 1e-5 ? 1e-5 : d.x, abs(d.y) < 1e-5 ? 1e-5 : d.y, abs(d.z) < 1e-5 ? 1e-5 : d.z);
    vec3 stp = sign(dd);
    float sc = 1., t = t0 + .01;
    int axis = t0 > 0. ? 1 : -1;
    bool hit = false;
    vec3 cs, cell, tMax, tDelta;
    for (int i = 0; i < uSteps; i++) {
      if (i % 48 == 0) {
        if (i > 0) { sc *= 2.; t += .01; }
        cs = vec3(uCell, uCell * .5, uCell) * sc;
        vec3 pos = uEye + vec3(uDrift, 0., 0.) + dd * t;
        cell = floor(pos / cs);
        tMax = t + ((cell + max(stp, 0.)) * cs - pos) / dd;
        tDelta = abs(cs / dd);
      }
      vec3 centre = (cell + .5) * cs - vec3(uDrift, 0., 0.);
      float dn = density(centre, sc);
      // A thin outer block is only a dither of one.
      // The outer blocks thin out: big dots of them nearest the cloud, finer and fewer further out.
      float thin = dn * 2.;
      if (dn > 0. && (thin >= 1. || (thin > .5 ? thin > bc : thin > b4))) {
        hit = true;
        float upIn = gUp;
        vec3 n = axis == 0 ? vec3(-stp.x, 0., 0.) : axis == 1 ? vec3(0., -stp.y, 0.) : axis == 2 ? vec3(0., 0., -stp.z) : -d;
        float L = uCell * sc;
        vec3 c = centre + vec3(0., cs.y, 0.);
        float sh = density(c + sun * 1.6 * L, sc) * 1.6 + density(c + sun * 4. * L, sc) * 4. + density(c + sun * 10. * L, sc) * 10.;
        float sunlit = exp(-sh * L * .012);
        // A low sun lights a cloud from underneath: its belly is the bright part and its top the dull one, and the
        // light comes up at it. Once the sun's well down, the low clouds lose it altogether.
        float under = smoothstep(radians(11.), radians(1.), uSunEl);
        sunlit *= smoothstep(radians(-9.), radians(-3.), uSunEl);
        upIn = mix(upIn, 1. - upIn, under);
        vec3 flat_ = normalize(vec3(sun.x, mix(.35, -.55, under), sun.z));
        // Mostly where in its cloud a block is (dull at the base, bright at the top) and whether the sun reaches it;
        // which way a face points only nudges it, so a lit side isn't one flat slab of the brightest tone.
        float l = .3 * uFlash + .16 + .26 * upIn + .34 * sunlit * (.55 + .45 * upIn) + .14 * sunlit * max(dot(n, flat_), 0.) + .05 * n.y * (1. - 2. * under);
        int tone = int(clamp(floor(clamp(l, 0., .999) * 6. + .5 + (bc - .5) * uBlend), 0., 6.));
        col = clamp((t - 1500.) / 6500., 0., 1.) > b8 ? FAR[tone] : CLOUD[tone];
        break;
      }
      if (tMax.x < tMax.y && tMax.x < tMax.z) { t = tMax.x; tMax.x += tDelta.x; cell.x += stp.x; axis = 0; }
      else if (tMax.y < tMax.z) { t = tMax.y; tMax.y += tDelta.y; cell.y += stp.y; axis = 1; }
      else { t = tMax.z; tMax.z += tDelta.z; cell.z += stp.z; axis = 2; }
      if (t > t1) break;
    }
  }
  // Over the land: the sky by the fog, and under it the land darkened by the shade (colour times alpha already).
  fragColor = uOver > .5 ? vec4(col * cover, 1. - (1. - shade) * (1. - cover)) : vec4(col, 1.);
}
