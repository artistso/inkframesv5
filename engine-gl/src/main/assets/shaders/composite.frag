#version 300 es
// Composites one layer texture over the accumulator with a chosen blend mode and
// per-layer opacity. Blending of src OVER dst uses standard alpha; the blend mode
// affects how RGB are combined before the OVER step.
precision highp float;

uniform sampler2D uLayer;   // current layer (straight alpha)
uniform sampler2D uBelow;   // accumulated result below this layer (straight alpha)
uniform float uOpacity;     // layer opacity 0..1
uniform int uBlend;         // matches BlendMode ordinal
uniform vec3 uTint;         // onion-skin tint colour
uniform float uTintStrength;// 0 = no tint (normal layer), 1 = fully tinted
uniform sampler2D uClip;    // clipping-group base layer (alpha source) when uUseClip == 1
uniform int uUseClip;       // 1 = clip-to-below: layer alpha is modulated by uClip alpha

in vec2 vUv;
out vec4 fragColor;

// Dispatch ordinals MUST match com.inkframe.core.model.BlendMode.ordinal exactly,
// BlendMath.kt (CPU mirror) and native/engine/shaders/blend.comp (Vulkan compute).
// Hue/Saturation/Color/Luminosity use the W3C compositing equations
// (https://www.w3.org/TR/compositing-1/#blending), including ClipColor.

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
    vec3 r;
    r.r = (c.r == mn) ? mn : ((c.r == mx) ? hi : md);
    r.g = (c.g == mn) ? mn : ((c.g == mx) ? hi : md);
    r.b = (c.b == mn) ? mn : ((c.b == mx) ? hi : md);
    return r;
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
    if (mode == 1) return base * src;                                   // MULTIPLY
    if (mode == 2) return 1.0 - (1.0 - base) * (1.0 - src);             // SCREEN
    if (mode == 3) return mix(2.0*base*src, 1.0-2.0*(1.0-base)*(1.0-src), step(0.5, base)); // OVERLAY
    if (mode == 4) return clamp(base + src, 0.0, 1.0);                  // ADD / LINEAR DODGE
    if (mode == 5) return min(base, src);                              // DARKEN
    if (mode == 6) return max(base, src);                              // LIGHTEN
    if (mode == 7) return abs(base - src);                            // DIFFERENCE
    if (mode == 8) return vec3(colorBurnCh(base.r, src.r), colorBurnCh(base.g, src.g), colorBurnCh(base.b, src.b)); // COLOR BURN
    if (mode == 9) return clamp(base + src - 1.0, 0.0, 1.0);            // LINEAR BURN
    if (mode == 10) return vec3(colorDodgeCh(base.r, src.r), colorDodgeCh(base.g, src.g), colorDodgeCh(base.b, src.b)); // COLOR DODGE
    if (mode == 11) return (1.0 - 2.0*src)*base*base + 2.0*src*base;    // SOFT LIGHT (Pegtop)
    if (mode == 12) return mix(2.0*base*src, 1.0-2.0*(1.0-base)*(1.0-src), step(0.5, src)); // HARD LIGHT
    if (mode == 13) {                                                   // VIVID LIGHT
        vec3 s2 = mix(2.0*src, 2.0*(src - 0.5), step(0.5, src));
        vec3 burn = vec3(colorBurnCh(base.r, s2.r), colorBurnCh(base.g, s2.g), colorBurnCh(base.b, s2.b));
        vec3 dodge = vec3(colorDodgeCh(base.r, s2.r), colorDodgeCh(base.g, s2.g), colorDodgeCh(base.b, s2.b));
        return mix(burn, dodge, step(0.5, src));
    }
    if (mode == 14) return base + src - 2.0*base*src;                   // EXCLUSION
    if (mode == 15) return setLum(setSat(src, satOf(base)), lumOf(base)); // HUE
    if (mode == 16) return setLum(setSat(base, satOf(src)), lumOf(base)); // SATURATION
    if (mode == 17) return setLum(src, lumOf(base));                    // COLOR
    if (mode == 18) return setLum(base, lumOf(src));                    // LUMINOSITY
    return src;                                                         // NORMAL (0) and unknown modes fail open to src
}

void main() {
    vec4 below = texture(uBelow, vUv);
    vec4 layer = texture(uLayer, vUv);
    layer.a *= uOpacity;
    // Clip-to-below: the layer only shows where the group base layer has alpha.
    if (uUseClip == 1) layer.a *= texture(uClip, vUv).a;

    // Onion-skin tint: blend the layer's own colour toward the tint colour. Strength 0
    // leaves normal layers untouched; ghosts pull toward red (past) / blue (future).
    layer.rgb = mix(layer.rgb, uTint, uTintStrength);

    vec3 blended = applyBlend(below.rgb, layer.rgb, uBlend);
    // The blended RGB is what the layer "contributes"; mix toward it by layer alpha.
    vec3 srcRgb = mix(layer.rgb, blended, below.a);

    float outA = layer.a + below.a * (1.0 - layer.a);
    vec3 outRgb = (srcRgb * layer.a + below.rgb * below.a * (1.0 - layer.a));
    if (outA > 0.0) outRgb /= outA;

    fragColor = vec4(outRgb, outA);
}
