#pragma once

#include <cstddef>
#include <cstdint>
#include <optional>
#include <unordered_map>
#include <unordered_set>
#include <vector>

namespace inkframe {

// Sparse-tile canvas backing: the document is a grid of 256x256 RGBA16F tiles and
// VRAM is allocated only for tiles that have been drawn into. A 16K x 16K canvas
// costs nothing until a stroke touches a tile; the viewport uploads only the
// frustum-visible tiles of the current mip level.
inline constexpr int32_t kTileSize = 256;
inline constexpr std::size_t kTileBytesRgba16F =
    static_cast<std::size_t>(kTileSize) * static_cast<std::size_t>(kTileSize) * 8u;

struct TileCoord {
    int32_t x = 0;
    int32_t y = 0;
    bool operator==(const TileCoord& other) const { return x == other.x && y == other.y; }
};

struct TileCoordHash {
    std::size_t operator()(const TileCoord& c) const noexcept {
        // Splitmix-style mix of the packed coordinate; stable across runs.
        uint64_t h = (static_cast<uint64_t>(static_cast<uint32_t>(c.x)) << 32) |
                     static_cast<uint32_t>(c.y);
        h ^= h >> 33;
        h *= 0xff51afd7ed558ccdULL;
        h ^= h >> 33;
        return static_cast<std::size_t>(h);
    }
};

/**
 * Slab allocator over a fixed tile pool. acquire() returns a stable slot index for
 * a tile coordinate (refcounted, so shared/preview tiles are safe), release()
 * returns the slot to the free list at zero refs. Dirty tracking feeds the
 * compositor's dirty-tile uploads and the undo delta capture.
 */
class TileAllocator {
public:
    explicit TileAllocator(std::size_t maxTiles)
        : maxTiles_(maxTiles) {}

    // --- canvas geometry -------------------------------------------------------
    static int32_t tilesAcross(int32_t canvasWidth) {
        return (canvasWidth + kTileSize - 1) / kTileSize;
    }
    static std::size_t tilesForCanvas(int32_t width, int32_t height) {
        return static_cast<std::size_t>(tilesAcross(width)) *
               static_cast<std::size_t>(tilesAcross(height));
    }
    static TileCoord tileOf(int32_t pixelX, int32_t pixelY) {
        return TileCoord{pixelX / kTileSize, pixelY / kTileSize};
    }
    // Mip level for a zoom where 1.0 shows one canvas pixel per screen pixel:
    // level 0 at >=1x, each halving of zoom adds a level, clamped at 7.
    static int32_t mipLevelForZoom(float pixelsPerCanvasPixel) {
        int32_t level = 0;
        float scale = pixelsPerCanvasPixel;
        while (scale < 0.5f && level < 7) {
            scale *= 2.0f;
            level++;
        }
        return level;
    }

    // --- allocation --------------------------------------------------------------
    // Returns the slot index for `coord`, or nullopt when the pool is exhausted.
    std::optional<int32_t> acquire(TileCoord coord) {
        auto it = index_.find(coord);
        if (it != index_.end()) {
            refcounts_[static_cast<std::size_t>(it->second)]++;
            return it->second;
        }
        int32_t slot;
        if (!freeList_.empty()) {
            slot = freeList_.back();
            freeList_.pop_back();
            slots_[static_cast<std::size_t>(slot)] = coord;
        } else if (slots_.size() < maxTiles_) {
            slot = static_cast<int32_t>(slots_.size());
            slots_.push_back(coord);
            refcounts_.push_back(0);
        } else {
            return std::nullopt;
        }
        refcounts_[static_cast<std::size_t>(slot)] = 1;
        index_.emplace(coord, slot);
        allocated_++;
        return slot;
    }

    // Drops one reference; frees the slot at zero and returns true when freed.
    bool release(TileCoord coord) {
        auto it = index_.find(coord);
        if (it == index_.end()) return false;
        const int32_t slot = it->second;
        int32_t& refs = refcounts_[static_cast<std::size_t>(slot)];
        if (--refs > 0) return false;
        index_.erase(it);
        freeList_.push_back(slot);
        allocated_--;
        return true;
    }

    bool contains(TileCoord coord) const { return index_.find(coord) != index_.end(); }

    std::optional<int32_t> slotOf(TileCoord coord) const {
        auto it = index_.find(coord);
        if (it == index_.end()) return std::nullopt;
        return it->second;
    }

    std::size_t allocatedTiles() const { return index_.size(); }
    std::size_t maxTiles() const { return maxTiles_; }
    std::size_t vramBytes() const { return allocatedTiles() * kTileBytesRgba16F; }

    // --- dirty tracking ------------------------------------------------------------
    void markDirty(TileCoord coord) { dirty_.insert(coord); }
    bool isDirty(TileCoord coord) const { return dirty_.find(coord) != dirty_.end(); }
    std::size_t dirtyCount() const { return dirty_.size(); }

    // Drains the dirty set (compositor uploads these tiles, then starts clean).
    std::vector<TileCoord> takeDirty() {
        std::vector<TileCoord> out(dirty_.begin(), dirty_.end());
        dirty_.clear();
        return out;
    }

private:
    std::size_t maxTiles_;
    std::unordered_map<TileCoord, int32_t, TileCoordHash> index_;
    std::vector<TileCoord> slots_;
    std::vector<int32_t> refcounts_;
    std::vector<int32_t> freeList_;
    std::unordered_set<TileCoord, TileCoordHash> dirty_;
    std::size_t allocated_ = 0;
};

} // namespace inkframe
