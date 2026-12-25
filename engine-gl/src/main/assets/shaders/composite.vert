#version 300 es
precision highp float;
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUv;
uniform highp int uMesh;
uniform vec3 uMotionX, uMotionY, uBaseX, uBaseY;
uniform float uWeights[169];
out vec2 vUv;
out vec2 vScreen;

vec2 forwardUv(vec2 uv, vec3 x, vec3 y) {
    mat2 linear = mat2(x.x, y.x, x.y, y.y);
    return inverse(linear) * (uv - vec2(x.z, y.z));
}

void main() {
    if (uMesh != 2) {
        vUv = aUv;
        vScreen = aUv;
        gl_Position = vec4(aPos, 0.0, 1.0);
        return;
    }
    // Six vertices per cell, generated without a per-frame buffer upload.
    int cell = gl_VertexID / 6;
    int corner = gl_VertexID % 6;
    int x = cell % 12 + ((corner == 2 || corner == 4 || corner == 5) ? 1 : 0);
    int y = cell / 12 + ((corner == 1 || corner == 3 || corner == 4) ? 1 : 0);
    vUv = vec2(float(x), float(12 - y)) / 12.0;
    vScreen = mix(forwardUv(vUv, uBaseX, uBaseY), forwardUv(vUv, uMotionX, uMotionY),
                  uWeights[y * 13 + x]);
    gl_Position = vec4(vScreen * 2.0 - 1.0, 0.0, 1.0);
}
