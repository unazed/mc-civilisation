#version 150

// Air shimmering over something hot: the scene behind it, looked at through a rising column of warm
// air, is bent a little this way and that. How far it's bent goes with how much hot air the eye looks
// through, and how hot. Everything is relative to the camera at the origin.

in vec3 vPos;
in vec4 vClip;

uniform vec3 Source;   // the foot of the column, at its middle
uniform vec3 Size;     // its width and height (blocks), and how strongly it shimmers (0 to 1)
uniform float Time;    // s
uniform mat4 ProjMat;
uniform sampler2D SceneSampler;   // the scene as drawn so far (a copy)
uniform sampler2D DepthSampler;   // its depth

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

// The distance to the scene at a point on the screen (very far for the sky).
float scene(vec2 uv) {
    float depth = texture(DepthSampler, uv).r;
    if (depth >= 1.0) return 1e6;
    vec4 v = inverse(ProjMat) * vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    return length(v.xyz / v.w);
}

void main() {
    vec3 lo = Source - vec3(Size.x * 0.5, 0.0, Size.x * 0.5);
    vec3 hi = Source + vec3(Size.x * 0.5, Size.y, Size.x * 0.5);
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
    vec2 uv = vClip.xy / vClip.w * 0.5 + 0.5;
    tf = min(tf, scene(uv));   // only air in front of the scene bends it
    if (tf <= tn) discard;

    // How much hot air the eye looks through: a soft column, strongest low down and in the middle.
    float through = 0.0;
    float dt = (tf - tn) / 6.0;
    for (int i = 0; i < 6; i++) {
        vec3 q = d * (tn + (float(i) + 0.5) * dt) - Source;
        float h = q.y / Size.y;
        if (h < 0.0 || h > 1.0) continue;
        float r = Size.x * 0.5 * (0.55 + 0.6 * h);
        through += exp(-dot(q.xz, q.xz) / (r * r) * 2.0) * pow(1.0 - h, 1.2) * smoothstep(0.0, 0.08, h) * dt;
    }
    if (through < 0.003) discard;

    // Ripples rising with the warm air, anchored to the column so they don't swim as the eye moves.
    float mid = (tn + tf) * 0.5;
    vec3 q = d * mid - Source;
    vec3 np = vec3(q.x * 3.5, q.y * 2.2 - Time * 2.8, q.z * 3.5);
    vec2 wobble = vec2(noise(np), noise(np + vec3(5.2, 1.3, 8.1))) - 0.5;
    wobble += 0.5 * (vec2(noise(np * 2.1 + vec3(2.7, 0.0, 4.4)), noise(np * 2.1 + vec3(9.1, 3.3, 1.7))) - 0.5);
    vec2 bent = uv + wobble * Size.z * through * 0.13 / max(mid, 1.0);
    // Never pull in what stands in front of the column: there, the scene as it is.
    if (scene(bent) < tn) bent = uv;

    float a = smoothstep(0.0, 0.08, through);
    fragColor = vec4(texture(SceneSampler, bent).rgb * a, a);   // premultiplied
}
