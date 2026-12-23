#version 300 es
// Brush dab fragment shader for 2-triangle dab quads.
// Produces a soft-edged round dab scaled by per-dab flow.
precision highp float;

uniform vec4 uColor;       // brush color; uColor.a is a global multiplier (usually 1)
uniform float uHardness;   // 0 = very soft, 1 = crisp edge
uniform float uGrainAmount; // 0 = smooth, 1 = strong canvas-anchored paper tooth
uniform float uWetEdge;     // 0 = uniform, 1 = watercolor/marker rim pigment pooling

in vec2 vLocal;
in float vFlow;
in vec2 vCanvasPos;
out vec4 fragColor;

void main() {
    float dist = length(vLocal);
    if (dist >= 1.0) discard;

    // Smooth radial falloff. Inner radius grows with hardness.
    float inner = clamp(uHardness, 0.0, 0.98);
    float falloff = 1.0 - smoothstep(inner, 1.0, dist);

    // Subtle watercolor / marker edge pigment pooling.
    if (uWetEdge > 0.001) {
        float w = clamp(uWetEdge, 0.0, 1.0);
        float rim = smoothstep(0.55, 0.92, dist) * (1.0 - smoothstep(0.92, 1.0, dist));
        falloff = clamp(falloff * (1.0 - 0.32 * w) + rim * w * 0.85, 0.0, 1.0);
    }

    // Canvas-anchored procedural paper tooth so overlapping dabs share the same grain.
    if (uGrainAmount > 0.001) {
        float g = clamp(uGrainAmount, 0.0, 1.0);
        float grain = fract(sin(dot(floor(vCanvasPos * 0.5), vec2(12.9898, 78.233))) * 43758.5453);
        falloff *= mix(1.0, 0.35 + 0.65 * grain, g);
    }

    float alpha = falloff * vFlow * uColor.a;
    if (alpha <= 0.0) discard;

    fragColor = vec4(uColor.rgb, alpha);
}
