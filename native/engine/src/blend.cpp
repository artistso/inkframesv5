#include "inkframe/blend.hpp"

#include <algorithm>
#include <cmath>

namespace inkframe {
namespace {

float clamp01(float v) { return std::clamp(v, 0.0f, 1.0f); }

float colorBurn(float b, float s) {
    if (s <= 0.0f) return 0.0f;
    return 1.0f - std::min(1.0f, (1.0f - b) / s);
}

float colorDodge(float b, float s) {
    if (s >= 1.0f) return 1.0f;
    return std::min(1.0f, b / (1.0f - s));
}

struct C3 {
    float r, g, b;
};

void clipColor(C3& c) {
    const float l = luminance(c.r, c.g, c.b);
    const float n = std::min(c.r, std::min(c.g, c.b));
    const float x = std::max(c.r, std::max(c.g, c.b));
    if (n < 0.0f) {
        const float scale = l / (l - n);
        c.r = l + (c.r - l) * scale;
        c.g = l + (c.g - l) * scale;
        c.b = l + (c.b - l) * scale;
    }
    if (x > 1.0f) {
        const float scale = (1.0f - l) / (x - l);
        c.r = l + (c.r - l) * scale;
        c.g = l + (c.g - l) * scale;
        c.b = l + (c.b - l) * scale;
    }
}

C3& setLum(C3& c, float l) {
    const float d = l - luminance(c.r, c.g, c.b);
    c.r += d;
    c.g += d;
    c.b += d;
    clipColor(c);
    return c;
}

float setSatChannel(float v, float mn, float mx, float md, float hi) {
    if (v == mn) return mn;
    if (v == mx) return hi;
    return md;
}

C3& setSat(C3& c, float s) {
    const float mn = std::min(c.r, std::min(c.g, c.b));
    const float mx = std::max(c.r, std::max(c.g, c.b));
    if (mx <= mn) {
        const float l = luminance(c.r, c.g, c.b);
        c.r = c.g = c.b = l;
        return c;
    }
    const float mid = c.r + c.g + c.b - mn - mx;
    const float md = mn + (mid - mn) * (s / (mx - mn));
    const float hi = mn + s;
    const float r = setSatChannel(c.r, mn, mx, md, hi);
    const float g = setSatChannel(c.g, mn, mx, md, hi);
    const float b = setSatChannel(c.b, mn, mx, md, hi);
    c.r = r;
    c.g = g;
    c.b = b;
    return c;
}

bool isNonSeparable(BlendMode mode) {
    return mode == BlendMode::Hue || mode == BlendMode::Saturation ||
           mode == BlendMode::Color || mode == BlendMode::Luminosity;
}

} // namespace

float luminance(float r, float g, float b) { return 0.3f * r + 0.59f * g + 0.11f * b; }

float saturationRange(float r, float g, float b) {
    return std::max(r, std::max(g, b)) - std::min(r, std::min(g, b));
}

float blendChannel(BlendMode mode, float base, float src) {
    const float b = clamp01(base);
    const float s = clamp01(src);
    float out = s;
    switch (mode) {
        case BlendMode::Normal: break;
        case BlendMode::Multiply: out = b * s; break;
        case BlendMode::Screen: out = 1.0f - (1.0f - b) * (1.0f - s); break;
        case BlendMode::Overlay:
            out = (b < 0.5f) ? 2.0f * b * s : 1.0f - 2.0f * (1.0f - b) * (1.0f - s);
            break;
        case BlendMode::Add: out = clamp01(b + s); break;
        case BlendMode::Darken: out = std::min(b, s); break;
        case BlendMode::Lighten: out = std::max(b, s); break;
        case BlendMode::Difference: out = std::fabs(b - s); break;
        case BlendMode::ColorBurn: out = colorBurn(b, s); break;
        case BlendMode::LinearBurn: out = clamp01(b + s - 1.0f); break;
        case BlendMode::ColorDodge: out = colorDodge(b, s); break;
        case BlendMode::SoftLight: out = (1.0f - 2.0f * s) * b * b + 2.0f * s * b; break;
        case BlendMode::HardLight:
            out = (s < 0.5f) ? 2.0f * b * s : 1.0f - 2.0f * (1.0f - b) * (1.0f - s);
            break;
        case BlendMode::VividLight:
            out = (s < 0.5f) ? colorBurn(b, 2.0f * s) : colorDodge(b, 2.0f * (s - 0.5f));
            break;
        case BlendMode::Exclusion: out = b + s - 2.0f * b * s; break;
        case BlendMode::Hue:
        case BlendMode::Saturation:
        case BlendMode::Color:
        case BlendMode::Luminosity:
        case BlendMode::Count:
            out = s; // non-separable: handled by blend()
            break;
    }
    return clamp01(out);
}

RgbaF blend(RgbaF base, RgbaF src, BlendMode mode) {
    if (!isNonSeparable(mode)) {
        return RgbaF{
            blendChannel(mode, base.r, src.r),
            blendChannel(mode, base.g, src.g),
            blendChannel(mode, base.b, src.b),
            src.a,
        };
    }
    const float baseLum = luminance(base.r, base.g, base.b);
    C3 out{src.r, src.g, src.b};
    switch (mode) {
        case BlendMode::Hue:
            setLum(setSat(out, saturationRange(base.r, base.g, base.b)), baseLum);
            break;
        case BlendMode::Saturation: {
            C3 t{base.r, base.g, base.b};
            setLum(setSat(t, saturationRange(src.r, src.g, src.b)), baseLum);
            out = t;
            break;
        }
        case BlendMode::Color:
            setLum(out, baseLum);
            break;
        case BlendMode::Luminosity: {
            C3 t{base.r, base.g, base.b};
            setLum(t, luminance(src.r, src.g, src.b));
            out = t;
            break;
        }
        default:
            break;
    }
    return RgbaF{clamp01(out.r), clamp01(out.g), clamp01(out.b), src.a};
}

RgbaF compositeOver(RgbaF base, RgbaF src, BlendMode mode, float srcOpacity) {
    const float sa = clamp01(src.a * clamp01(srcOpacity));
    if (sa <= 0.0f) return base;
    const RgbaF blended = blend(base, src, mode);
    const float ba = base.a;
    const float srcR = src.r + (blended.r - src.r) * ba;
    const float srcG = src.g + (blended.g - src.g) * ba;
    const float srcB = src.b + (blended.b - src.b) * ba;
    const float outA = sa + ba * (1.0f - sa);
    if (outA <= 0.0f) return RgbaF{};
    const float keepBelow = ba * (1.0f - sa);
    return RgbaF{
        clamp01((srcR * sa + base.r * keepBelow) / outA),
        clamp01((srcG * sa + base.g * keepBelow) / outA),
        clamp01((srcB * sa + base.b * keepBelow) / outA),
        clamp01(outA),
    };
}

} // namespace inkframe
