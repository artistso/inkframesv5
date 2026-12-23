#version 300 es
// Copies a texture unchanged. Used to duplicate a cel's pixels into a new surface.
precision highp float;

uniform sampler2D uSource;

in vec2 vUv;
out vec4 fragColor;

void main() {
    fragColor = texture(uSource, vUv);
}
