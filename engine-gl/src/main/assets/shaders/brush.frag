#version 300 es
// Brush dab fragment shader for 2-triangle dab quads.
// Produces a soft-edged round dab scaled by per-dab flow.
precision highp float;

uniform vec4 uColor;      // brush color; uColor.a is a global multiplier (usually 1)
uniform float uHardness;  // 0 = very soft, 1 = crisp edge

in vec2 vLocal;
in float vFlow;
out vec4 fragColor;

void main() {
    float dist = length(vLocal);
    if (dist >= 1.0) discard;

    // Smooth radial falloff. Inner radius grows with hardness.
    float inner = clamp(uHardness, 0.0, 0.98);
    float falloff = 1.0 - smoothstep(inner, 1.0, dist);
    float alpha = falloff * vFlow * uColor.a;
    if (alpha <= 0.0) discard;

    fragColor = vec4(uColor.rgb, alpha);
}
