#include "inkframe/brush_stamp.hpp"

#include <algorithm>

namespace inkframe {

float stampCoverage(float shape, float grain, float grainAmount) {
    const float s = std::clamp(shape, 0.0f, 1.0f);
    const float g = std::clamp(grain, 0.0f, 1.0f);
    const float amount = std::clamp(grainAmount, 0.0f, 1.0f);
    // Premultiplied combination: grain scales the tip rather than adding to it,
    // so a zero shape sample can never deposit paint through grain alone.
    const float grained = s * (1.0f - amount + amount * g);
    return std::clamp(grained, 0.0f, 1.0f);
}

float accumulateCoverage(float destination, float stamp, float flow, bool buildUp) {
    const float dst = std::clamp(destination, 0.0f, 1.0f);
    const float src = std::clamp(stamp * std::clamp(flow, 0.0f, 1.0f), 0.0f, 1.0f);
    if (buildUp) {
        return std::clamp(src + dst * (1.0f - src), 0.0f, 1.0f);
    }
    return std::max(dst, src);
}

} // namespace inkframe
