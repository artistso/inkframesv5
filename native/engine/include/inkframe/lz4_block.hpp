#pragma once

#include <cstddef>
#include <cstdint>
#include <optional>
#include <span>
#include <vector>

namespace inkframe {

// LZ4 block format (not the framed container): the raw sequence stream used for
// compressed tile-delta undo snapshots and stroke-command payloads. The encoder
// is the plain greedy matcher (hash table of 4-byte sequences, MFLIMIT-safe tail)
// and the decoder is bounds-checked — corrupt input yields nullopt, never UB.
// Compressed size is bounded by lz4MaxCompressedSize().

std::size_t lz4MaxCompressedSize(std::size_t srcSize);

std::vector<uint8_t> lz4Compress(std::span<const uint8_t> src);

// Decompresses into `dst`; returns bytes written, or nullopt on malformed input.
std::optional<std::size_t> lz4Decompress(std::span<const uint8_t> src,
                                         std::span<uint8_t> dst);

} // namespace inkframe
