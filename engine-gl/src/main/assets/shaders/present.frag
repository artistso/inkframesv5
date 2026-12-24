#version 300 es
// Presents the composited canvas onto the screen under the viewport transform
// (pan / zoom / rotate), over a dark plum stage matte so zoom/pan paper boundaries
// and circular canvas masks are crisp and unmistakable.
precision highp float;

uniform sampler2D uCanvas;
uniform vec2 uScreenSize;   // viewport size in pixels
uniform vec2 uCanvasSize;   // canvas size in pixels
uniform vec4 uInv;          // inverse affine: (iax, iay, ibx, iby)
uniform int uShowChecker;
uniform int uIsCircular;
uniform int uMirrorView;
uniform vec3 uBackground;
uniform vec3 uSurround;

out vec4 fragColor;

vec3 checker(vec2 screenPx) {
    float s = 16.0;
    vec2 c = floor(screenPx / s);
    float m = mod(c.x + c.y, 2.0);
    return mix(vec3(0.80), vec3(0.92), m);
}

void main() {
    // Screen pixel in top-left origin (gl_FragCoord is bottom-left origin).
    vec2 vp = vec2(gl_FragCoord.x, uScreenSize.y - gl_FragCoord.y);
    if (uMirrorView == 1) {
        vp.x = uScreenSize.x - vp.x;
    }

    // Inverse transform: canvas = (iax + i*iay) * view + (ibx + i*iby)
    vec2 cp;
    cp.x = uInv.x * vp.x - uInv.y * vp.y + uInv.z;
    cp.y = uInv.y * vp.x + uInv.x * vp.y + uInv.w;

    vec3 stageMatte = uSurround;
    vec2 norm = cp / uCanvasSize;

    bool outside = (norm.x < 0.0 || norm.x > 1.0 || norm.y < 0.0 || norm.y > 1.0);
    if (!outside && uIsCircular == 1) {
        vec2 centered = (norm - vec2(0.5)) * 2.0;
        if (dot(centered, centered) > 1.0) {
            outside = true;
        }
    }

    if (outside) {
        // Subtle 1.5-screen-pixel rim around the paper edge when zoomed/panned.
        float pixelScale = max(length(uInv.xy), 0.0001);
        float borderCanvasPx = 1.5 * pixelScale;
        float distOut = 0.0;
        if (uIsCircular == 1) {
            vec2 halfSize = uCanvasSize * 0.5;
            vec2 rel = (cp - halfSize) / halfSize;
            distOut = (length(rel) - 1.0) * min(halfSize.x, halfSize.y);
        } else {
            float dx = max(max(-cp.x, cp.x - uCanvasSize.x), 0.0);
            float dy = max(max(-cp.y, cp.y - uCanvasSize.y), 0.0);
            distOut = length(vec2(dx, dy));
        }
        if (distOut > 0.0 && distOut <= borderCanvasPx) {
            fragColor = vec4(0.97, 0.79, 0.79, 0.55);
        } else {
            fragColor = vec4(stageMatte, 1.0);
        }
        return;
    }

    vec3 bg = (uShowChecker == 1) ? checker(vp) : uBackground;

    // Canvas texture has v=0 at the bottom; canvas pixel y=0 is the top row.
    vec2 uv = vec2(norm.x, 1.0 - norm.y);

    vec4 col = texture(uCanvas, uv);
    vec3 outRgb = mix(bg, col.rgb, col.a);
    fragColor = vec4(outRgb, 1.0);
}
