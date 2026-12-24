#pragma once

#include <cstddef>
#include <cstdint>
#include <deque>
#include <functional>
#include <span>
#include <vector>

namespace inkframe {

// One recorded tile edit: LZ4-compressed before/after tile payloads (256x256
// RGBA16F raw tile bytes on input). Coordinates identify the tile in canvas space.
struct TileDeltaRecord {
    int32_t tileX = 0;
    int32_t tileY = 0;
    std::vector<uint8_t> beforeLz4;
    std::vector<uint8_t> afterLz4;
    std::size_t retainedBytes() const { return beforeLz4.size() + afterLz4.size(); }
};

/**
 * Lock-free-friendly tile-delta undo ring (single render-thread owner; the ring
 * itself performs no allocation on the undo/redo fast path beyond the caller's
 * output span).
 *
 * Capacity is 256 rapid steps (the studio target), additionally bounded by a RAM
 * byte budget: when either bound is exceeded the oldest delta is evicted and
 * handed to the spill callback (disk journal) instead of being silently dropped,
 * so memory never spikes on huge canvases and long sessions can page history out.
 */
class TileUndoRing {
public:
    static constexpr std::size_t kDefaultCapacity = 256;
    static constexpr std::size_t kDefaultRamBudgetBytes = 96u * 1024u * 1024u;

    explicit TileUndoRing(std::size_t capacity = kDefaultCapacity,
                          std::size_t ramBudgetBytes = kDefaultRamBudgetBytes)
        : capacity_(capacity == 0 ? 1 : capacity), ramBudgetBytes_(ramBudgetBytes) {}

    using SpillCallback = std::function<void(const TileDeltaRecord&)>;

    void setSpillCallback(SpillCallback callback) { spill_ = std::move(callback); }

    // Records an edit whose `after` image is being applied now (push semantics:
    // clears any redo tail). Tile payloads are compressed immediately.
    void push(int32_t tileX, int32_t tileY, std::span<const uint8_t> before,
              std::span<const uint8_t> after);

    // Steps back/forward, decompressing into the caller's tile-sized span.
    // Returns false (span untouched) at the ends of history or on corrupt data.
    bool undo(std::span<uint8_t> outTile);
    bool redo(std::span<uint8_t> outTile);

    bool canUndo() const { return cursor_ > 0; }
    bool canRedo() const { return cursor_ < entries_.size(); }
    std::size_t size() const { return entries_.size(); }
    std::size_t cursor() const { return cursor_; }
    std::size_t retainedBytes() const { return retainedBytes_; }
    std::size_t spilledCount() const { return spilledCount_; }

    void clear() {
        entries_.clear();
        cursor_ = 0;
        retainedBytes_ = 0;
    }

private:
    void evictOldest();

    std::size_t capacity_;
    std::size_t ramBudgetBytes_;
    std::deque<TileDeltaRecord> entries_;
    std::size_t cursor_ = 0; // entries [0, cursor_) are applied; [cursor_, size) redoable
    std::size_t retainedBytes_ = 0;
    std::size_t spilledCount_ = 0;
    SpillCallback spill_;
};

} // namespace inkframe
