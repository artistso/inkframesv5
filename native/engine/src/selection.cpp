#include "inkframe/selection.hpp"

#include <algorithm>
#include <cmath>
#include <limits>

namespace inkframe {
namespace {

// One separable sliding-window pass over a 0/1 mask (dilate = any, erode = all).
void windowPass(std::vector<uint8_t>& mask, int w, int h, bool horizontal, int gap,
                std::vector<uint8_t>& scratch, bool wantAny) {
    const int lines = horizontal ? h : w;
    const int length = horizontal ? w : h;
    scratch.assign(static_cast<std::size_t>(length), 0);
    for (int line = 0; line < lines; ++line) {
        for (int i = 0; i < length; ++i) {
            scratch[static_cast<std::size_t>(i)] =
                horizontal ? mask[static_cast<std::size_t>(line * w + i)]
                           : mask[static_cast<std::size_t>(i * w + line)];
        }
        int sum = 0;
        const int hi0 = std::min(length - 1, gap);
        for (int i = 0; i <= hi0; ++i) sum += scratch[static_cast<std::size_t>(i)];
        for (int pos = 0; pos < length; ++pos) {
            const int window = std::min(length - 1, pos + gap) - std::max(0, pos - gap) + 1;
            const uint8_t out = wantAny ? static_cast<uint8_t>(sum > 0 ? 1 : 0)
                                        : static_cast<uint8_t>(sum == window ? 1 : 0);
            if (horizontal) {
                mask[static_cast<std::size_t>(line * w + pos)] = out;
            } else {
                mask[static_cast<std::size_t>(pos * w + line)] = out;
            }
            const int remove = pos - gap;
            if (remove >= 0) sum -= scratch[static_cast<std::size_t>(remove)];
            const int add = pos + gap + 1;
            if (add < length) sum += scratch[static_cast<std::size_t>(add)];
        }
    }
}

} // namespace

bool SelectionMask::isEmpty() const {
    return std::all_of(alpha_.begin(), alpha_.end(), [](uint8_t v) { return v == 0; });
}

void SelectionMask::clear() { std::fill(alpha_.begin(), alpha_.end(), static_cast<uint8_t>(0)); }

void SelectionMask::invert() {
    for (uint8_t& v : alpha_) v = static_cast<uint8_t>(255 - v);
}

void SelectionMask::fillRect(int x, int y, int w, int h, int value) {
    const uint8_t v = static_cast<uint8_t>(std::clamp(value, 0, 255));
    const int x0 = std::max(0, x);
    const int y0 = std::max(0, y);
    const int x1 = std::min(width_, x + w);
    const int y1 = std::min(height_, y + h);
    for (int row = y0; row < y1; ++row) {
        for (int col = x0; col < x1; ++col) {
            alpha_[static_cast<std::size_t>(row * width_ + col)] = v;
        }
    }
}

void SelectionMask::fillEllipse(float centerX, float centerY, float radiusX, float radiusY,
                                int value) {
    if (radiusX <= 0.0f || radiusY <= 0.0f) return;
    const uint8_t v = static_cast<uint8_t>(std::clamp(value, 0, 255));
    const int x0 = std::max(0, static_cast<int>(std::floor(centerX - radiusX)));
    const int y0 = std::max(0, static_cast<int>(std::floor(centerY - radiusY)));
    const int x1 = std::min(width_ - 1, static_cast<int>(std::ceil(centerX + radiusX)));
    const int y1 = std::min(height_ - 1, static_cast<int>(std::ceil(centerY + radiusY)));
    for (int y = y0; y <= y1; ++y) {
        const float dy = (y + 0.5f - centerY) / radiusY;
        for (int x = x0; x <= x1; ++x) {
            const float dx = (x + 0.5f - centerX) / radiusX;
            if (dx * dx + dy * dy <= 1.0f) {
                alpha_[static_cast<std::size_t>(y * width_ + x)] = v;
            }
        }
    }
}

void SelectionMask::fillPolygon(std::span<const Vec2f> points, int value) {
    if (points.size() < 3) return;
    const uint8_t v = static_cast<uint8_t>(std::clamp(value, 0, 255));
    float minY = std::numeric_limits<float>::max();
    float maxY = std::numeric_limits<float>::lowest();
    for (Vec2f p : points) {
        minY = std::min(minY, p.y);
        maxY = std::max(maxY, p.y);
    }
    const int yStart = std::max(0, static_cast<int>(std::floor(minY)) - 1);
    const int yEnd = std::min(height_ - 1, static_cast<int>(std::ceil(maxY)) + 1);
    std::vector<float> crossings(points.size());
    for (int y = yStart; y <= yEnd; ++y) {
        const float yc = y + 0.5f;
        std::size_t count = 0;
        for (std::size_t i = 0; i < points.size(); ++i) {
            const Vec2f p = points[i];
            const Vec2f q = points[(i + 1) % points.size()];
            if ((p.y <= yc) != (q.y <= yc) && q.y != p.y) {
                crossings[count++] = p.x + (yc - p.y) * (q.x - p.x) / (q.y - p.y);
            }
        }
        if (count < 2) continue;
        std::sort(crossings.begin(), crossings.begin() + static_cast<std::ptrdiff_t>(count));
        for (std::size_t i = 0; i + 1 < count; i += 2) {
            const int xStart = std::max(0, static_cast<int>(std::ceil(crossings[i] - 0.5f)));
            const int xEnd =
                std::min(width_ - 1, static_cast<int>(std::floor(crossings[i + 1] - 0.5f)));
            for (int x = xStart; x <= xEnd; ++x) {
                alpha_[static_cast<std::size_t>(y * width_ + x)] = v;
            }
        }
    }
}

void SelectionMask::feather(int radius) {
    const int r = std::clamp(radius, 0, std::min(width_, height_));
    if (r == 0) return;
    const std::size_t n = alpha_.size();
    std::vector<float> tmp(n, 0.0f);
    std::vector<float> prefix(static_cast<std::size_t>(std::max(width_, height_) + 1), 0.0f);
    const float denom = static_cast<float>(2 * r + 1);
    // Horizontal pass with replicate-edge padding (prefix sums per row).
    for (int y = 0; y < height_; ++y) {
        const std::size_t base = static_cast<std::size_t>(y * width_);
        prefix[0] = 0.0f;
        for (int x = 0; x < width_; ++x) prefix[static_cast<std::size_t>(x + 1)] =
            prefix[static_cast<std::size_t>(x)] + alpha_[base + static_cast<std::size_t>(x)];
        for (int x = 0; x < width_; ++x) {
            const int lo = std::max(0, x - r);
            const int hi = std::min(width_ - 1, x + r);
            float sum = prefix[static_cast<std::size_t>(hi + 1)] - prefix[static_cast<std::size_t>(lo)];
            sum += static_cast<float>(r - (x - lo)) * alpha_[base];
            sum += static_cast<float>((x + r) - hi) * alpha_[base + static_cast<std::size_t>(width_ - 1)];
            tmp[base + static_cast<std::size_t>(x)] = sum / denom;
        }
    }
    // Vertical pass.
    for (int x = 0; x < width_; ++x) {
        prefix[0] = 0.0f;
        for (int y = 0; y < height_; ++y) {
            prefix[static_cast<std::size_t>(y + 1)] = prefix[static_cast<std::size_t>(y)] +
                tmp[static_cast<std::size_t>(y * width_ + x)];
        }
        for (int y = 0; y < height_; ++y) {
            const int lo = std::max(0, y - r);
            const int hi = std::min(height_ - 1, y + r);
            float sum = prefix[static_cast<std::size_t>(hi + 1)] - prefix[static_cast<std::size_t>(lo)];
            sum += static_cast<float>(r - (y - lo)) * tmp[static_cast<std::size_t>(x)];
            sum += static_cast<float>((y + r) - hi) *
                   tmp[static_cast<std::size_t>((height_ - 1) * width_ + x)];
            const int v = static_cast<int>(sum / denom);
            alpha_[static_cast<std::size_t>(y * width_ + x)] =
                static_cast<uint8_t>(std::clamp(v, 0, 255));
        }
    }
}

void SelectionMask::morph(int radius, bool dilate) {
    const int r = std::clamp(radius, 0, kMaxMorphRadius);
    if (r == 0) return;
    std::vector<uint8_t> mask(alpha_.size());
    for (std::size_t i = 0; i < alpha_.size(); ++i) mask[i] = alpha_[i] >= 128 ? 1 : 0;
    std::vector<uint8_t> scratch;
    windowPass(mask, width_, height_, true, r, scratch, dilate);
    windowPass(mask, width_, height_, false, r, scratch, dilate);
    for (std::size_t i = 0; i < alpha_.size(); ++i) alpha_[i] = mask[i] == 1 ? 255 : 0;
}

void SelectionMask::expand(int radius) { morph(radius, true); }
void SelectionMask::contract(int radius) { morph(radius, false); }

int SelectionMask::countSelected(int threshold) const {
    const int t = std::clamp(threshold, 0, 255);
    int n = 0;
    for (uint8_t v : alpha_) {
        if (v >= t) ++n;
    }
    return n;
}

std::optional<std::array<int, 4>> SelectionMask::boundingBox(int threshold) const {
    const int t = std::clamp(threshold, 1, 255);
    int minX = width_, minY = height_, maxX = -1, maxY = -1;
    for (int y = 0; y < height_; ++y) {
        for (int x = 0; x < width_; ++x) {
            if (alpha_[static_cast<std::size_t>(y * width_ + x)] >= t) {
                minX = std::min(minX, x);
                maxX = std::max(maxX, x);
                minY = std::min(minY, y);
                maxY = std::max(maxY, y);
            }
        }
    }
    if (maxX < 0) return std::nullopt;
    return std::array<int, 4>{minX, minY, maxX - minX + 1, maxY - minY + 1};
}

SelectionMask SelectionMask::fromColorRegion(const uint32_t* argb, int width, int height,
                                             int seedX, int seedY, int tolerance) {
    SelectionMask mask(width, height);
    if (seedX < 0 || seedY < 0 || seedX >= width || seedY >= height || argb == nullptr) {
        return mask;
    }
    const uint32_t target = argb[static_cast<std::size_t>(seedY * width + seedX)];
    const int tol = std::clamp(tolerance, 0, 255);
    auto channelDiff = [](uint32_t c, uint32_t t, int shift) {
        const int a = static_cast<int>((c >> shift) & 0xFFu);
        const int b = static_cast<int>((t >> shift) & 0xFFu);
        return std::abs(a - b);
    };
    auto matches = [&](uint32_t c) {
        return channelDiff(c, target, 24) <= tol && channelDiff(c, target, 16) <= tol &&
               channelDiff(c, target, 8) <= tol && channelDiff(c, target, 0) <= tol;
    };
    std::vector<int32_t> stack;
    stack.push_back(seedY * width + seedX);
    mask.alpha_[static_cast<std::size_t>(seedY * width + seedX)] = 255;
    while (!stack.empty()) {
        const int32_t idx = stack.back();
        stack.pop_back();
        const int x = idx % width;
        const int y = idx / width;
        const int32_t neighbours[4] = {
            x > 0 ? idx - 1 : -1,
            x < width - 1 ? idx + 1 : -1,
            y > 0 ? idx - width : -1,
            y < height - 1 ? idx + width : -1,
        };
        for (int32_t nb : neighbours) {
            if (nb >= 0 && mask.alpha_[static_cast<std::size_t>(nb)] == 0 &&
                matches(argb[static_cast<std::size_t>(nb)])) {
                mask.alpha_[static_cast<std::size_t>(nb)] = 255;
                stack.push_back(nb);
            }
        }
    }
    return mask;
}

} // namespace inkframe
