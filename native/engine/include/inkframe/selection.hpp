#pragma once

#include <algorithm>
#include <array>
#include <cstddef>
#include <cstdint>
#include <optional>
#include <span>
#include <vector>

#include "inkframe/spline.hpp"

namespace inkframe {

// 8-bit selection mask: 0 = unselected, 255 = fully selected, intermediate values
// are feathered edges. Mirrors com.inkframe.core.common.SelectionMask semantics
// (threshold-128 morphology, replicate-edge box feather, even-odd polygon fill) so
// document behaviour is identical between the Kotlin model and the native engine.
class SelectionMask {
public:
    SelectionMask(int width, int height)
        : width_(width), height_(height),
          alpha_(static_cast<std::size_t>(width) * static_cast<std::size_t>(height), 0) {}

    int width() const { return width_; }
    int height() const { return height_; }
    std::vector<uint8_t>& alpha() { return alpha_; }
    const std::vector<uint8_t>& alpha() const { return alpha_; }

    uint8_t get(int x, int y) const {
        if (x < 0 || y < 0 || x >= width_ || y >= height_) return 0;
        return alpha_[static_cast<std::size_t>(y * width_ + x)];
    }
    void set(int x, int y, int value) {
        if (x < 0 || y < 0 || x >= width_ || y >= height_) return;
        alpha_[static_cast<std::size_t>(y * width_ + x)] =
            static_cast<uint8_t>(std::clamp(value, 0, 255));
    }

    bool isEmpty() const;
    void clear();
    void invert();
    void fillRect(int x, int y, int w, int h, int value = 255);
    void fillEllipse(float centerX, float centerY, float radiusX, float radiusY,
                     int value = 255);
    void fillPolygon(std::span<const Vec2f> points, int value = 255);

    // Separable box-blur feather (replicate edges), expand/contract morphology.
    void feather(int radius);
    void expand(int radius);
    void contract(int radius);

    int countSelected(int threshold = 128) const;
    // {x, y, w, h} of pixels >= threshold, or nullopt when none qualify.
    std::optional<std::array<int, 4>> boundingBox(int threshold = 1) const;

    // Contiguous colour-range wand over top-down ARGB (0xAARRGGBB) pixels.
    static SelectionMask fromColorRegion(const uint32_t* argb, int width, int height,
                                         int seedX, int seedY, int tolerance = 0);

private:
    void morph(int radius, bool dilate);

    int width_;
    int height_;
    std::vector<uint8_t> alpha_;
};

inline constexpr int kMaxMorphRadius = 128;

} // namespace inkframe
