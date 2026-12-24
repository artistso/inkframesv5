#pragma once

#include <cstdint>

#include "inkframe/selection.hpp"

namespace inkframe {

struct FillResult {
    bool changed = false;
    int minX = 0;
    int minY = 0;
    int maxX = 0;
    int maxY = 0;
    int pixelsFilled = 0;
};

inline constexpr int kMaxGapClosing = 16;
inline constexpr int64_t kMaxGapPixels = 100'000'000;

// Scanline flood fill over a top-down ARGB array (0xAARRGGBB), modified in place.
// Mirrors com.inkframe.core.common.FloodFill:
//  - tolerance is a per-channel budget (incl. alpha) against the seed colour;
//  - referenceArgb (optional) supplies matching/boundaries (reference ink layer)
//    while fillArgb is written into argb;
//  - gapClosing 1..16 bridges barrier breaks via separable morphological closing
//    of the barrier mask, O(w*h) time and one byte per pixel transiently.
FillResult floodFill(uint32_t* argb, int width, int height, int seedX, int seedY,
                     uint32_t fillArgb, int tolerance = 0,
                     const uint32_t* referenceArgb = nullptr, int gapClosing = 0,
                     const SelectionMask* selectionMask = nullptr);

} // namespace inkframe
