#pragma once

#include <cstdint>

namespace inkframe {

// Blend-mode ordinals MUST match com.inkframe.core.model.BlendMode, BlendMath.kt,
// and the `uBlend` dispatch in composite.frag / blend.comp. Entries are append-only:
// ordinals are persisted in project archives by name in Kotlin and passed by value
// to every shader, so reordering would corrupt existing documents.
enum class BlendMode : int {
    Normal = 0,
    Multiply,
    Screen,
    Overlay,
    Add, // linear dodge
    Darken,
    Lighten,
    Difference,
    ColorBurn,
    LinearBurn,
    ColorDodge,
    SoftLight,
    HardLight,
    VividLight,
    Exclusion,
    Hue,
    Saturation,
    Color,
    Luminosity,
    Count,
};

inline constexpr int kBlendModeCount = static_cast<int>(BlendMode::Count);

struct RgbaF {
    float r = 0.0f;
    float g = 0.0f;
    float b = 0.0f;
    float a = 0.0f;
};

// W3C luminance weights — identical in Kotlin BlendMath and every shader mirror.
float luminance(float r, float g, float b);
float saturationRange(float r, float g, float b);

// Separable per-channel blend. The non-separable HSL modes return `src` here
// (a single channel cannot carry their result); use blend() for those.
float blendChannel(BlendMode mode, float base, float src);

// Full RGB blend of straight-alpha colours. Alpha of the result is src.a.
RgbaF blend(RgbaF base, RgbaF src, BlendMode mode);

// Straight-alpha "over" compositing mirroring composite.frag main(): src scaled by
// srcOpacity, blended RGB mixed toward the blend result by base alpha, then
// premultiplied accumulation un-premultiplied by the output alpha.
RgbaF compositeOver(RgbaF base, RgbaF src, BlendMode mode, float srcOpacity);

} // namespace inkframe
