#version 450
// Vulkan fragment compositor: mirrors engine-gl composite.frag (GL ES 3.00)
// dispatch-for-dispatch so the shipping GL preview and the Vulkan present pass
// produce identical pixels for every BlendMode ordinal (0..18, see blend.comp).

layout(location = 0) in vec2 vUv;
layout(location = 0) out vec4 fragColor;

layout(set = 0, binding = 0) uniform sampler2D uLayer;
layout(set = 0, binding = 1) uniform sampler2D uBelow;
layout(set = 0, binding = 2) uniform sampler2D uClip;

layout(push_constant) uniform Push {
    float opacity;
    int mode;
    vec3 tint;
    float tintStrength;
    int useClip;
} pc;

float lumOf(vec3 c) { return dot(c, vec3(0.3, 0.59, 0.11)); }
float satOf(vec3 c) { return max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b)); }

vec3 clipColor(vec3 c) {
    float l = lumOf(c);
    float n = min(c.r, min(c.g, c.b));
    float x = max(c.r, max(c.g, c.b));
    if (n < 0.0) c = l + ((c - l) * l) / (l - n);
    if (x > 1.0) c = l + ((c - l) * (1.0 - l)) / (x - l);
    return c;
}

vec3 setLum(vec3 c, float l) {
    float d = l - lumOf(c);
    return clipColor(c + d);
}

vec3 setSat(vec3 c, float s) {
    float mn = min(c.r, min(c.g, c.b));
    float mx = max(c.r, max(c.g, c.b));
    if (mx <= mn) return vec3(lumOf(c));
    float mid = c.r + c.g + c.b - mn - mx;
    float md = mn + (mid - mn) * (s / (mx - mn));
    float hi = mn + s;
    return vec3(
        c.r == mn ? mn : (c.r == mx ? hi : md),
        c.g == mn ? mn : (c.g == mx ? hi : md),
        c.b == mn ? mn : (c.b == mx ? hi : md));
}

float colorBurnCh(float b, float s) {
    if (s <= 0.0) return 0.0;
    return 1.0 - min(1.0, (1.0 - b) / s);
}

float colorDodgeCh(float b, float s) {
    if (s >= 1.0) return 1.0;
    return min(1.0, b / (1.0 - s));
}

vec3 applyBlend(vec3 base, vec3 src, int mode) {
    if (mode == 1) return base * src;
    if (mode == 2) return 1.0 - (1.0 - base) * (1.0 - src);
    if (mode == 3) return mix(2.0 * base * src, 1.0 - 2.0 * (1.0 - base) * (1.0 - src), step(0.5, base));
    if (mode == 4) return clamp(base + src, 0.0, 1.0);
    if (mode == 5) return min(base, src);
    if (mode == 6) return max(base, src);
    if (mode == 7) return abs(base - src);
    if (mode == 8) return vec3(colorBurnCh(base.r, src.r), colorBurnCh(base.g, src.g), colorBurnCh(base.b, src.b));
    if (mode == 9) return clamp(base + src - 1.0, 0.0, 1.0);
    if (mode == 10) return vec3(colorDodgeCh(base.r, src.r), colorDodgeCh(base.g, src.g), colorDodgeCh(base.b, src.b));
    if (mode == 11) return (1.0 - 2.0 * src) * base * base + 2.0 * src * base;
    if (mode == 12) return mix(2.0 * base * src, 1.0 - 2.0 * (1.0 - base) * (1.0 - src), step(0.5, src));
    if (mode == 13) {
        vec3 s2 = mix(2.0 * src, 2.0 * (src - 0.5), step(0.5, src));
        vec3 burn = vec3(colorBurnCh(base.r, s2.r), colorBurnCh(base.g, s2.g), colorBurnCh(base.b, s2.b));
        vec3 dodge = vec3(colorDodgeCh(base.r, s2.r), colorDodgeCh(base.g, s2.g), colorDodgeCh(base.b, s2.b));
        return mix(burn, dodge, step(0.5, src));
    }
    if (mode == 14) return base + src - 2.0 * base * src;
    if (mode == 15) return setLum(setSat(src, satOf(base)), lumOf(base));
    if (mode == 16) return setLum(setSat(base, satOf(src)), lumOf(base));
    if (mode == 17) return setLum(src, lumOf(base));
    if (mode == 18) return setLum(base, lumOf(src));
    return src;
}

void main() {
    vec4 below = texture(uBelow, vUv);
    vec4 layer = texture(uLayer, vUv);
    layer.a *= pc.opacity;
    if (pc.useClip == 1) layer.a *= texture(uClip, vUv).a;
    layer.rgb = mix(layer.rgb, pc.tint, pc.tintStrength);

    vec3 blended = applyBlend(below.rgb, layer.rgb, pc.mode);
    vec3 srcRgb = mix(layer.rgb, blended, below.a);
    float outA = layer.a + below.a * (1.0 - layer.a);
    vec3 outRgb = srcRgb * layer.a + below.rgb * below.a * (1.0 - layer.a);
    if (outA > 0.0) outRgb /= outA;
    fragColor = vec4(clamp(outRgb, 0.0, 1.0), clamp(outA, 0.0, 1.0));
}
