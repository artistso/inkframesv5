#include "inkframe/flood_fill.hpp"

#include <algorithm>
#include <cstdlib>
#include <vector>

namespace inkframe {
namespace {

int channelDiff(uint32_t c, uint32_t t, int shift) {
    const int a = static_cast<int>((c >> shift) & 0xFFu);
    const int b = static_cast<int>((t >> shift) & 0xFFu);
    return std::abs(a - b);
}

// Separable sliding-window passes shared by dilate/erode (any=all-of-window).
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

FillResult floodFill(uint32_t* argb, int width, int height, int seedX, int seedY,
                     uint32_t fillArgb, int tolerance, const uint32_t* referenceArgb,
                     int gapClosing, const SelectionMask* selectionMask) {
    FillResult result;
    if (argb == nullptr || width < 1 || height < 1) return result;
    if (seedX < 0 || seedY < 0 || seedX >= width || seedY >= height) return result;

    const uint32_t* source = referenceArgb != nullptr ? referenceArgb : argb;
    const uint32_t target = source[static_cast<std::size_t>(seedY * width + seedX)];
    if (target == fillArgb && referenceArgb == nullptr) return result;

    const int tol = std::clamp(tolerance, 0, 255);
    auto matchesSource = [&](uint32_t c) {
        return channelDiff(c, target, 24) <= tol && channelDiff(c, target, 16) <= tol &&
               channelDiff(c, target, 8) <= tol && channelDiff(c, target, 0) <= tol;
    };

    const int gap = std::clamp(gapClosing, 0, kMaxGapClosing);
    const int64_t pixelCount = static_cast<int64_t>(width) * height;
    std::vector<uint8_t> closedBarrier;
    if (gap > 0 && pixelCount <= kMaxGapPixels) {
        closedBarrier.assign(static_cast<std::size_t>(pixelCount), 0);
        for (int64_t i = 0; i < pixelCount; ++i) {
            const std::size_t idx = static_cast<std::size_t>(i);
            closedBarrier[idx] =
                (argb[idx] == fillArgb || matchesSource(source[idx])) ? 0 : 1;
        }
        std::vector<uint8_t> scratch;
        windowPass(closedBarrier, width, height, true, gap, scratch, true);
        windowPass(closedBarrier, width, height, false, gap, scratch, true);
        windowPass(closedBarrier, width, height, true, gap, scratch, false);
        windowPass(closedBarrier, width, height, false, gap, scratch, false);
    }
    const bool useGap = !closedBarrier.empty();

    const SelectionMask* mask =
        (selectionMask != nullptr && selectionMask->width() == width &&
         selectionMask->height() == height)
            ? selectionMask
            : nullptr;
    if (mask != nullptr && mask->get(seedX, seedY) < 128) return result;

    auto passable = [&](int index) {
        const std::size_t idx = static_cast<std::size_t>(index);
        if (argb[idx] == fillArgb) return false;
        if (mask != nullptr && mask->alpha()[idx] < 128) return false;
        // With gap closing active the closed barrier decides passability outright:
        // a matching-colour pixel inside the (bridged) barrier — the white gap in
        // black line art — must stay blocked, or the fill leaks straight through.
        if (useGap) return closedBarrier[idx] == 0;
        return matchesSource(source[idx]);
    };

    int minX = seedX, minY = seedY, maxX = seedX, maxY = seedY;
    int filled = 0;
    std::vector<int32_t> stack;
    stack.push_back(seedY * width + seedX);

    while (!stack.empty()) {
        const int32_t seed = stack.back();
        stack.pop_back();
        const int py = seed / width;
        const int px = seed - py * width;
        const int rowBase = py * width;
        if (!passable(rowBase + px)) continue;

        int left = px;
        while (left - 1 >= 0 && passable(rowBase + left - 1)) --left;
        int right = px;
        while (right + 1 < width && passable(rowBase + right + 1)) ++right;

        for (int x = left; x <= right; ++x) {
            argb[static_cast<std::size_t>(rowBase + x)] = fillArgb;
            ++filled;
        }
        minX = std::min(minX, left);
        maxX = std::max(maxX, right);
        minY = std::min(minY, py);
        maxY = std::max(maxY, py);

        auto queueRow = [&](int y) {
            const int base = y * width;
            int x = left;
            while (x <= right) {
                while (x <= right && !passable(base + x)) ++x;
                if (x > right) break;
                stack.push_back(base + x);
                while (x <= right && passable(base + x)) ++x;
            }
        };
        if (py > 0) queueRow(py - 1);
        if (py < height - 1) queueRow(py + 1);
    }

    result.changed = filled > 0;
    result.minX = minX;
    result.minY = minY;
    result.maxX = maxX;
    result.maxY = maxY;
    result.pixelsFilled = filled;
    return result;
}

} // namespace inkframe
