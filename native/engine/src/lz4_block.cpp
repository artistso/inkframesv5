#include "inkframe/lz4_block.hpp"

#include <algorithm>
#include <cstring>

namespace inkframe {
namespace {

constexpr uint32_t kHashLog = 12;
constexpr uint32_t kHashTableSize = 1u << kHashLog;
constexpr std::size_t kMinMatch = 4;
constexpr std::size_t kMfLimit = 12; // matches must start at least this far from the end
constexpr std::size_t kLastLiterals = 5;

inline uint32_t read32(const uint8_t* p) {
    uint32_t v;
    std::memcpy(&v, p, 4);
    return v;
}

inline uint32_t hashSequence(uint32_t sequence) {
    return (sequence * 2654435761u) >> (32 - kHashLog);
}

void writeLengthExt(std::vector<uint8_t>& out, std::size_t len) {
    while (len >= 255) {
        out.push_back(255);
        len -= 255;
    }
    out.push_back(static_cast<uint8_t>(len));
}

// Emits one sequence: literal run, then (when matchLength >= 0) offset + match.
void emitSequence(std::vector<uint8_t>& out, const uint8_t* literals, std::size_t literalLen,
                  uint32_t offset, std::size_t matchLength) {
    const bool hasMatch = matchLength >= kMinMatch;
    const std::size_t mlCode = hasMatch ? matchLength - kMinMatch : 0;
    uint8_t token = static_cast<uint8_t>(
        (std::min<std::size_t>(literalLen, 15) << 4) | std::min<std::size_t>(mlCode, 15));
    out.push_back(token);
    if (literalLen >= 15) writeLengthExt(out, literalLen - 15);
    out.insert(out.end(), literals, literals + literalLen);
    if (hasMatch) {
        out.push_back(static_cast<uint8_t>(offset & 0xFF));
        out.push_back(static_cast<uint8_t>((offset >> 8) & 0xFF));
        if (mlCode >= 15) writeLengthExt(out, mlCode - 15);
    }
}

} // namespace

std::size_t lz4MaxCompressedSize(std::size_t srcSize) {
    // One token per sequence worst case plus literal-length extension bytes.
    return srcSize + srcSize / 255 + 16;
}

std::vector<uint8_t> lz4Compress(std::span<const uint8_t> src) {
    std::vector<uint8_t> out;
    out.reserve(lz4MaxCompressedSize(src.size()));
    if (src.empty()) return out;
    if (src.size() < 13) {
        emitSequence(out, src.data(), src.size(), 0, 0);
        return out;
    }

    std::vector<int32_t> table(kHashTableSize, -1);
    const uint8_t* const base = src.data();
    const std::size_t size = src.size();
    std::size_t anchor = 0;
    std::size_t ip = 0;
    const std::size_t matchLimit = size - kMfLimit;

    while (ip <= matchLimit) {
        const uint32_t sequence = read32(base + ip);
        const uint32_t hash = hashSequence(sequence);
        const int32_t candidate = table[hash];
        table[hash] = static_cast<int32_t>(ip);
        if (candidate < 0 || ip - static_cast<std::size_t>(candidate) > 0xFFFF ||
            read32(base + candidate) != sequence) {
            ++ip;
            continue;
        }
        // Extend the match, keeping the last kLastLiterals bytes as literals.
        std::size_t matchEnd = ip + kMinMatch;
        const std::size_t maxEnd = size - kLastLiterals;
        while (matchEnd < maxEnd && base[candidate + (matchEnd - ip)] == base[matchEnd]) {
            ++matchEnd;
        }
        const std::size_t matchLength = matchEnd - ip;
        emitSequence(out, base + anchor, ip - anchor,
                     static_cast<uint32_t>(ip - static_cast<std::size_t>(candidate)), matchLength);
        ip = matchEnd;
        anchor = ip;
        // Insert the last two positions of the match, as the reference encoder does,
        // to improve the next search at negligible cost.
        if (ip >= 2 && ip + 2 <= matchLimit) {
            table[hashSequence(read32(base + ip - 2))] = static_cast<int32_t>(ip - 2);
            table[hashSequence(read32(base + ip - 1))] = static_cast<int32_t>(ip - 1);
        }
    }
    emitSequence(out, base + anchor, size - anchor, 0, 0);
    return out;
}

std::optional<std::size_t> lz4Decompress(std::span<const uint8_t> src,
                                         std::span<uint8_t> dst) {
    std::size_t ip = 0;
    std::size_t op = 0;
    const std::size_t srcSize = src.size();
    const std::size_t dstSize = dst.size();

    auto readLength = [&](std::size_t& length) -> bool {
        uint8_t byte = 0;
        do {
            if (ip >= srcSize) return false;
            byte = src[ip++];
            length += byte;
        } while (byte == 255);
        return true;
    };

    while (ip < srcSize) {
        const uint8_t token = src[ip++];
        std::size_t literalLen = token >> 4;
        if (literalLen == 15 && !readLength(literalLen)) return std::nullopt;
        if (ip + literalLen > srcSize || op + literalLen > dstSize) return std::nullopt;
        std::memcpy(dst.data() + op, src.data() + ip, literalLen);
        ip += literalLen;
        op += literalLen;
        if (ip >= srcSize) break; // final literals-only sequence

        if (ip + 2 > srcSize) return std::nullopt;
        const std::size_t offset =
            static_cast<std::size_t>(src[ip] | (src[ip + 1] << 8));
        ip += 2;
        if (offset == 0 || offset > op) return std::nullopt;

        std::size_t matchLen = token & 0x0F;
        if (matchLen == 15 && !readLength(matchLen)) return std::nullopt;
        matchLen += kMinMatch;
        if (op + matchLen > dstSize) return std::nullopt;
        std::size_t matchPos = op - offset;
        for (std::size_t i = 0; i < matchLen; ++i) {
            dst[op++] = dst[matchPos++];
        }
    }
    if (ip != srcSize) return std::nullopt;
    return op;
}

} // namespace inkframe
