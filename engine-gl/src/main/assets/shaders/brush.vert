#version 300 es
// Brush dab quad vertex shader.
// Renders each dab as a 2-triangle quad in canvas pixel space instead of GL_POINTS,
// eliminating GPU-specific gl_PointSize caps, edge clipping, and gl_PointCoord quirks.
precision highp float;

layout(location = 0) in vec2 aPos;     // vertex position in canvas pixels
layout(location = 1) in vec2 aLocal;   // local quad coords in [-1, 1]
layout(location = 2) in float aFlow;   // per-dab coverage 0..1

uniform vec2 uCanvasSize;              // target framebuffer size in pixels

out vec2 vLocal;
out float vFlow;
out vec2 vCanvasPos;

void main() {
    // Map canvas-pixel coords to clip space [-1, 1]. Y is flipped so (0,0) is top-left.
    vec2 ndc = (aPos / uCanvasSize) * 2.0 - 1.0;
    ndc.y = -ndc.y;
    gl_Position = vec4(ndc, 0.0, 1.0);
    vLocal = aLocal;
    vFlow = aFlow;
    vCanvasPos = aPos;
}
