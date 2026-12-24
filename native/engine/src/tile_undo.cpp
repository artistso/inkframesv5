#include "inkframe/tile_undo.hpp"

#include "inkframe/lz4_block.hpp"

#include <utility>

namespace inkframe {

void TileUndoRing::push(int32_t tileX, int32_t tileY, std::span<const uint8_t> before,
                        std::span<const uint8_t> after) {
    // A new edit invalidates the redo tail.
    while (entries_.size() > cursor_) {
        retainedBytes_ -= entries_.back().retainedBytes();
        entries_.pop_back();
    }
    TileDeltaRecord record;
    record.tileX = tileX;
    record.tileY = tileY;
    record.beforeLz4 = lz4Compress(before);
    record.afterLz4 = lz4Compress(after);
    retainedBytes_ += record.retainedBytes();
    entries_.push_back(std::move(record));
    cursor_ = entries_.size();
    evictOldest();
}

bool TileUndoRing::undo(std::span<uint8_t> outTile) {
    if (!canUndo()) return false;
    const TileDeltaRecord& record = entries_[cursor_ - 1];
    const auto written = lz4Decompress(record.beforeLz4, outTile);
    if (!written.has_value()) return false;
    cursor_--;
    return true;
}

bool TileUndoRing::redo(std::span<uint8_t> outTile) {
    if (!canRedo()) return false;
    const TileDeltaRecord& record = entries_[cursor_];
    const auto written = lz4Decompress(record.afterLz4, outTile);
    if (!written.has_value()) return false;
    cursor_++;
    return true;
}

void TileUndoRing::evictOldest() {
    while (entries_.size() > 1 &&
           (entries_.size() > capacity_ || retainedBytes_ > ramBudgetBytes_)) {
        TileDeltaRecord evicted = std::move(entries_.front());
        entries_.pop_front();
        retainedBytes_ -= evicted.retainedBytes();
        spilledCount_++;
        if (cursor_ > 0) cursor_--;
        if (spill_) spill_(evicted);
    }
}

} // namespace inkframe
