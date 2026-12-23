#version 300 es
// Shows the wet stroke over its cel. The scratch buffer already holds the whole stroke's
// flattened coverage, so overlapping dabs do not darken: opacity is applied once, here.
//
// Cels store straight (non-premultiplied) alpha. Fixed-function blending cannot divide by
// the resulting alpha, which made soft edges over transparent areas look too dark until the
// stroke was committed. This shader uses the same formula as CpuStrokeRasterizer instead.
precision highp float;

uniform sampler2D uCel;     // untouched cel, straight alpha
uniform sampler2D uStroke;  // stroke scratch; only its alpha (coverage) is used
uniform vec4 uColor;        // brush RGB; a = overall stroke opacity
uniform int uErase;         // 1 = remove coverage from the cel instead of painting

in vec2 vUv;
out vec4 fragColor;

void main() {
    vec4 cel = texture(uCel, vUv);
    float amount = texture(uStroke, vUv).a * uColor.a;

    if (uErase == 1) {
        float left = cel.a * (1.0 - amount);
        fragColor = left > 0.0001 ? vec4(cel.rgb, left) : vec4(0.0);
        return;
    }

    float outA = amount + cel.a * (1.0 - amount);
    vec3 rgb = outA > 0.0
        ? (uColor.rgb * amount + cel.rgb * cel.a * (1.0 - amount)) / outA
        : cel.rgb;
    fragColor = vec4(rgb, outA);
}
