#version 150

// A chimney's plume, raymarched through its box. Everything is relative to the camera at the origin;
// the smoke's own pattern is anchored to the chimney (q, below), so it doesn't swim as the camera moves.

in vec3 vPos;
in vec4 vClip;

uniform vec3 Source;   // the mouth of the vent: the column's foot, at its middle
uniform vec3 Size;     // the column's width, how high it rises, and the radius of the mouth (blocks)
uniform vec4 Params;   // thickness (0 to 1), how far its smoke has risen (m), the glow of a hot mouth (0 to 1), time (s)
uniform float Light;   // the light where it stands (0 to 1)
uniform float Steps;   // samples along each ray
uniform vec4 Wind;     // where the top is blown to (x, z blocks from the mouth), the length of its path (blocks), dilution (0 to 1)
uniform vec4 Sun;      // toward the sun (or the moon by night), and how strong its light is here (0 to 1)
uniform vec3 SunColor;
uniform vec3 BoxLo;    // the box it's drawn in, relative to the camera
uniform vec3 BoxHi;
uniform mat4 ProjMat;
uniform sampler2D DepthSampler;   // the scene's depth, full size: the smoke stops at what's in front of it

out vec4 fragColor;

float hash(vec3 p) {
    p = fract(p * 0.3183099 + vec3(0.11, 0.17, 0.13));
    p *= 17.0;
    return fract(p.x * p.y * p.z * (p.x + p.y + p.z));
}

float noise(vec3 x) {
    vec3 i = floor(x);
    vec3 f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(mix(hash(i), hash(i + vec3(1, 0, 0)), f.x),
                   mix(hash(i + vec3(0, 1, 0)), hash(i + vec3(1, 1, 0)), f.x), f.y),
               mix(mix(hash(i + vec3(0, 0, 1)), hash(i + vec3(1, 0, 1)), f.x),
                   mix(hash(i + vec3(0, 1, 1)), hash(i + vec3(1, 1, 1)), f.x), f.y), f.z);
}

float fbm(vec3 p, int octaves) {
    float sum = 0.0, amp = 0.5;
    for (int i = 0; i < 4; i++) {
        if (i >= octaves) break;
        sum += amp * noise(p);
        p = p * 2.03 + vec3(1.7, 9.2, 3.1);
        amp *= 0.5;
    }
    return sum;
}

// The column's middle at height h (0 to 1): it rises first, then bends over downwind, wandering a little.
vec2 centre(float h, float time) {
    float calm = 1.0 / (1.0 + length(Wind.xy) / max(Size.y, 1.0) * 2.0);
    vec2 wander = vec2(sin(time * 0.21 + h * 2.6), cos(time * 0.17 + h * 2.1)) * h * Size.x * 0.15 * calm;
    return Wind.xy * pow(h, 1.5) + wander;
}

// How much smoke there is at q (relative to the mouth), 0 outside the column.
// fine: the full pattern (warped, three octaves); otherwise a cheap one for shading (two, unwarped).
float density(vec3 q, float thick, float scroll, float time, bool fine) {
    float h = q.y / Size.y;                     // 0 at the mouth, 1 at the top
    if (h < 0.0 || h > 1.0) return 0.0;
    // The column widens from the mouth, around its bent middle.
    vec2 c = centre(h, time);
    float r = mix(Size.z, Size.x * 0.5, pow(h, 0.6));
    vec2 off = (q.xz - c) / r;
    float radial = exp(-dot(off, off) * 2.2);
    if (radial < 0.02) return 0.0;
    // Billows carried along the path with the gas (scroll: how far it has gone), warped so they
    // curl, finer and more broken up the farther they get. Measured along the path, so a bent
    // plume's billows stream downwind.
    vec2 across = q.xz - c;
    vec3 p = vec3(across.x * 0.8, h * Wind.z * 0.5 - scroll * 0.7, across.y * 0.8);
    if (fine) {
        float w = noise(p * 0.6 + vec3(0.0, 0.0, time * 0.07));   // one warp sample, turned three ways
        p += 0.9 * vec3(w, 0.6 - w, w * 0.8 - 0.4);
    }
    float base = fbm(p, fine ? 3 : 2);
    float cover = mix(0.40, 0.55, h);           // broken up from the mouth, into puffs higher up
    float den = max(base - cover, 0.0) * 16.0 * radial;
    den *= smoothstep(0.0, 0.06, h) * pow(1.0 - h, 1.6);
    return den * (0.7 + 1.5 * thick) * Wind.w;
}

void main() {
    float thick = Params.x, scroll = Params.y, glow = Params.z, time = Params.w;
    vec3 lo = BoxLo, hi = BoxHi;

    // Where the ray from the eye meets the box, and leaves it.
    vec3 d = normalize(vPos);
    vec3 inv = 1.0 / d;
    vec3 t0 = lo * inv, t1 = hi * inv;
    vec3 tmin = min(t0, t1), tmax = max(t0, t1);
    float tn = max(max(max(tmin.x, tmin.y), tmin.z), 0.0);
    float tf = min(min(tmax.x, tmax.y), tmax.z);
    // Every face is drawn, with no culling: keep only the face the ray leaves the box by, so each
    // pixel is marched once whether the eye is outside or inside. (Choosing faces by winding and an
    // inside test left wedges of the column undrawn from some places.)
    if (length(vPos) < 0.5 * (max(max(tmin.x, tmin.y), tmin.z) + tf)) discard;
    // Drawn smaller than the screen with no depth test of its own: stop at the scene instead.
    // From where this point lands on the screen, not gl_FragCoord over the target's size: that read
    // the depth from the wrong place (half as far across), and the smoke showed through walls.
    vec2 uv = vClip.xy / vClip.w * 0.5 + 0.5;
    float depth = texture(DepthSampler, uv).r;
    if (depth < 1.0) {
        vec4 v = inverse(ProjMat) * vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
        tf = min(tf, length(v.xyz / v.w));
    }
    if (tf <= tn) discard;

    int n = int(Steps);
    float dt = (tf - tn) / float(n);
    float jitter = hash(floor(gl_FragCoord.xyy));   // breaks up the banding of even steps
    float trans = 1.0;
    vec3 col = vec3(0.0);
    vec3 smoke = mix(vec3(0.66, 0.66, 0.67), vec3(0.28, 0.27, 0.26), thick);   // thin: pale grey; thick: dark

    // The sun (or moon): shading is probed toward it, kept a little above the horizon; and smoke
    // between the eye and the light glows at its edges (light scattered forward, a silver lining).
    vec3 toLight = normalize(vec3(Sun.x, max(Sun.y, 0.15), Sun.z));
    float facing = max(dot(d, normalize(Sun.xyz)), 0.0);
    float forward = 0.8 + 2.6 * pow(facing, 4.0);
    vec3 direct = SunColor * Sun.w * forward;
    vec3 sky = vec3(0.34, 0.36, 0.40);          // the light all round, a touch blue

    for (int i = 0; i < 96; i++) {
        if (i >= n) break;
        vec3 q = d * (tn + (float(i) + jitter) * dt) - Source;
        float den = density(q, thick, scroll, time, true);
        if (den <= 0.002) continue;
        // The smoke toward the light shades this point (two cheap samples, near and farther), so
        // the side away from the sun, and the core, go dark while the sunward side takes its colour.
        float over = density(q + toLight * 0.7, thick, scroll, time, false)
                + density(q + toLight * 1.8, thick, scroll, time, false);
        float lit = exp(-over * 2.6);
        float h = q.y / Size.y;
        float a = 1.0 - exp(-den * dt * 1.8);
        // Shaded smoke isn't black: light scattered on through the smoke still reaches it.
        vec3 c = smoke * (Light * sky + direct * (0.42 + 0.75 * lit))
                + vec3(1.0, 0.45, 0.15) * glow * exp(-h * 10.0);
        col += trans * a * c;
        trans *= 1.0 - a;
        if (trans < 0.02) break;
    }

    float alpha = 1.0 - trans;
    if (alpha < 0.004) discard;
    fragColor = vec4(col, alpha);   // premultiplied: several plumes, then the scene, are laid on in turn
}
