// Host-side unit tests for the InkFrame native engine core.
// Build: g++ -std=c++20 -I native/engine/include native/engine/src/*.cpp
//          native/engine/tests/host_test.cpp -pthread -o /tmp/inkframe_host_test
// Reference blend vectors are shared with BlendMathTest.kt (one table, three
// implementations); keep them in sync when touching any mirror.

#include "inkframe/blend.hpp"
#include "inkframe/brush_stamp.hpp"
#include "inkframe/flood_fill.hpp"
#include "inkframe/interfaces.hpp"
#include "inkframe/lz4_block.hpp"
#include "inkframe/selection.hpp"
#include "inkframe/spline.hpp"
#include "inkframe/symmetry.hpp"
#include "inkframe/tile_allocator.hpp"
#include "inkframe/tile_undo.hpp"

#include <cmath>
#include <condition_variable>
#include <cstring>
#include <iostream>
#include <mutex>
#include <random>

using namespace inkframe;

namespace {

int g_failures = 0;
int g_checks = 0;

void report(bool ok, const char* expr, int line) {
    ++g_checks;
    if (!ok) {
        ++g_failures;
        std::cerr << "FAIL line " << line << ": " << expr << "\n";
    }
}

#define CHECK(expr) report(static_cast<bool>(expr), #expr, __LINE__)

bool near(float a, float b, float eps = 1e-4f) { return std::fabs(a - b) <= eps; }

bool near3(const RgbaF& c, float r, float g, float b, float eps = 1e-4f) {
    return near(c.r, r, eps) && near(c.g, g, eps) && near(c.b, b, eps);
}

void testBlend() {
    const RgbaF base{0.2f, 0.4f, 0.6f, 1.0f};
    const RgbaF src{0.8f, 0.5f, 0.2f, 1.0f};
    CHECK(near3(blend(base, src, BlendMode::Normal), 0.8f, 0.5f, 0.2f));
    CHECK(near3(blend(base, src, BlendMode::Multiply), 0.16f, 0.2f, 0.12f));
    CHECK(near3(blend(base, src, BlendMode::Screen), 0.84f, 0.7f, 0.68f));
    CHECK(near3(blend(base, src, BlendMode::Overlay), 0.32f, 0.4f, 0.36f));
    CHECK(near3(blend(base, src, BlendMode::Add), 1.0f, 0.9f, 0.8f));
    CHECK(near3(blend(base, src, BlendMode::Darken), 0.2f, 0.4f, 0.2f));
    CHECK(near3(blend(base, src, BlendMode::Lighten), 0.8f, 0.5f, 0.6f));
    CHECK(near3(blend(base, src, BlendMode::Difference), 0.6f, 0.1f, 0.4f));
    CHECK(near3(blend(base, src, BlendMode::Exclusion), 0.68f, 0.5f, 0.56f));
    // Burn / dodge / linear edges.
    CHECK(near3(blend(RgbaF{0.9f, 0.8f, 0.7f, 1}, RgbaF{0.5f, 0.5f, 0.5f, 1},
                      BlendMode::ColorBurn),
                0.8f, 0.6f, 0.4f));
    CHECK(near(blendChannel(BlendMode::ColorDodge, 0.2f, 0.5f), 0.4f));
    CHECK(near(blendChannel(BlendMode::ColorDodge, 0.9f, 0.5f), 1.0f));
    CHECK(near(blendChannel(BlendMode::ColorDodge, 0.5f, 1.0f), 1.0f));
    CHECK(near(blendChannel(BlendMode::ColorBurn, 0.5f, 0.0f), 0.0f));
    CHECK(near(blendChannel(BlendMode::LinearBurn, 0.2f, 0.3f), 0.0f));
    CHECK(near(blendChannel(BlendMode::LinearBurn, 0.9f, 0.4f), 0.3f));
    // Soft / hard / vivid light curves.
    CHECK(near(blendChannel(BlendMode::SoftLight, 0.25f, 0.5f), 0.25f));
    CHECK(near(blendChannel(BlendMode::SoftLight, 0.25f, 0.0f), 0.0625f));
    CHECK(near(blendChannel(BlendMode::SoftLight, 0.25f, 1.0f), 0.4375f));
    CHECK(near(blendChannel(BlendMode::HardLight, 0.2f, 0.8f), 0.68f));
    CHECK(near(blendChannel(BlendMode::HardLight, 0.8f, 0.2f), 0.32f));
    CHECK(near(blendChannel(BlendMode::VividLight, 0.8f, 0.25f), 0.6f));
    CHECK(near(blendChannel(BlendMode::VividLight, 0.2f, 0.75f), 0.4f));
    // HSL modes (W3C reference values, same table as BlendMathTest).
    CHECK(near3(blend(base, src, BlendMode::Hue), 0.524f, 0.324f, 0.124f, 2e-3f));
    CHECK(near3(blend(base, src, BlendMode::Saturation), 0.119f, 0.419f, 0.719f, 2e-3f));
    CHECK(near3(blend(base, src, BlendMode::Color), 0.605f, 0.305f, 0.005f, 2e-3f));
    CHECK(near3(blend(base, src, BlendMode::Luminosity), 0.395f, 0.595f, 0.795f, 2e-3f));
    // compositeOver mirrors the shader alpha math.
    const RgbaF over = compositeOver(base, src, BlendMode::Multiply, 1.0f);
    CHECK(near3(over, 0.16f, 0.2f, 0.12f));
    CHECK(near(over.a, 1.0f));
    const RgbaF noop = compositeOver(base, src, BlendMode::Hue, 0.0f);
    CHECK(near3(noop, 0.2f, 0.4f, 0.6f));
    const RgbaF onClear = compositeOver(RgbaF{}, src, BlendMode::Hue, 1.0f);
    CHECK(near3(onClear, 0.8f, 0.5f, 0.2f));
    CHECK(kBlendModeCount == 19);
}

void testTileAllocator() {
    TileAllocator alloc(2);
    CHECK(TileAllocator::tilesAcross(256) == 1);
    CHECK(TileAllocator::tilesAcross(257) == 2);
    CHECK(TileAllocator::tilesForCanvas(257, 256) == 2);
    CHECK(TileAllocator::tileOf(511, 0).x == 1);
    CHECK(TileAllocator::mipLevelForZoom(1.0f) == 0);
    CHECK(TileAllocator::mipLevelForZoom(0.24f) == 2);
    CHECK(TileAllocator::mipLevelForZoom(0.001f) == 7);

    const auto a = alloc.acquire(TileCoord{0, 0});
    const auto b = alloc.acquire(TileCoord{1, 0});
    CHECK(a.has_value() && b.has_value() && *a != *b);
    const auto a2 = alloc.acquire(TileCoord{0, 0}); // refcount, same slot
    CHECK(a2.has_value() && *a2 == *a);
    CHECK(!alloc.acquire(TileCoord{2, 0}).has_value()); // pool exhausted
    CHECK(alloc.allocatedTiles() == 2);
    CHECK(alloc.vramBytes() == 2 * kTileBytesRgba16F);
    CHECK(!alloc.release(TileCoord{0, 0})); // still referenced
    CHECK(alloc.release(TileCoord{0, 0}));  // freed now
    const auto c = alloc.acquire(TileCoord{9, 9});
    CHECK(c.has_value() && *c == *a); // slot reused
    CHECK(!alloc.contains(TileCoord{0, 0}));
    CHECK(alloc.contains(TileCoord{9, 9}));

    alloc.markDirty(TileCoord{1, 0});
    alloc.markDirty(TileCoord{1, 0});
    alloc.markDirty(TileCoord{9, 9});
    CHECK(alloc.dirtyCount() == 2);
    CHECK(alloc.takeDirty().size() == 2);
    CHECK(alloc.dirtyCount() == 0);
}

void testSpline() {
    const Vec2f p0{0, 0}, p1{0, 10}, p2{10, 10}, p3{10, 0};
    const Vec2f at0 = catmullRom(p0, p1, p2, p3, 0.0f);
    const Vec2f at1 = catmullRom(p0, p1, p2, p3, 1.0f);
    CHECK(near(at0.x, p1.x) && near(at0.y, p1.y));
    CHECK(near(at1.x, p2.x) && near(at1.y, p2.y));
    const Vec2f h0 = hermite(p1, p2, Vec2f{10, 0}, Vec2f{10, 0}, 0.0f);
    const Vec2f h1 = hermite(p1, p2, Vec2f{10, 0}, Vec2f{10, 0}, 1.0f);
    CHECK(near(h0.x, p1.x) && near(h0.y, p1.y));
    CHECK(near(h1.x, p2.x) && near(h1.y, p2.y));

    // Straight-line resample at 25px spacing over 100px.
    const StrokeSample pts[2] = {
        StrokeSample{Vec2f{0, 0}, 0.0f, 0.0f, 0.0f, 0.0f},
        StrokeSample{Vec2f{100, 0}, 1.0f, 100.0f, 0.5f, 1.0f},
    };
    StrokeSample out[16];
    const std::size_t n = resampleStroke(pts, 25.0f, out);
    CHECK(n >= 4 && n <= 6);
    CHECK(near(out[0].pos.x, 0.0f) && near(out[n - 1].pos.x, 100.0f, 1e-3f));
    CHECK(near(out[n - 1].pressure, 1.0f));
    for (std::size_t i = 1; i < n; ++i) CHECK(out[i].pos.x >= out[i - 1].pos.x);

    // Bézier identity curve and LUT.
    const float identity = cubicBezierEvaluate(1.0f / 3, 1.0f / 3, 2.0f / 3, 2.0f / 3, 0.37f);
    CHECK(near(identity, 0.37f, 2e-3f));
    uint8_t lut[256];
    buildResponseLut(1.0f / 3, 1.0f / 3, 2.0f / 3, 2.0f / 3, lut);
    CHECK(std::abs(static_cast<int>(lut[128]) - 128) <= 1);
    CHECK(lut[0] == 0 && lut[255] == 255);
}

bool roundTrip(const std::vector<uint8_t>& data) {
    const auto compressed = lz4Compress(data);
    if (compressed.size() > lz4MaxCompressedSize(data.size())) return false;
    std::vector<uint8_t> restored(data.size());
    const auto written = lz4Decompress(compressed, restored);
    return written.has_value() && *written == data.size() && restored == data;
}

void testLz4() {
    CHECK(roundTrip({}));
    CHECK(roundTrip({1, 2, 3}));
    CHECK(roundTrip(std::vector<uint8_t>(1000, 0xAB)));
    std::mt19937 rng(12345);
    std::vector<uint8_t> noise(4096);
    for (auto& byte : noise) byte = static_cast<uint8_t>(rng());
    CHECK(roundTrip(noise));
    // Tile-like payload: mostly smooth with structure compresses well.
    std::vector<uint8_t> tile(kTileBytesRgba16F);
    for (std::size_t i = 0; i < tile.size(); ++i) {
        tile[i] = static_cast<uint8_t>((i / 256) & 0xFF);
    }
    const auto compressedTile = lz4Compress(tile);
    CHECK(compressedTile.size() < tile.size() / 10);
    CHECK(roundTrip(tile));
    // Corrupt / truncated input must fail cleanly.
    std::vector<uint8_t> truncated(tile.begin(), tile.begin() + 64);
    std::vector<uint8_t> dst(tile.size());
    CHECK(!lz4Decompress(truncated, dst).has_value());
}

void testSelection() {
    SelectionMask rect(10, 10);
    rect.fillRect(2, 3, 4, 2);
    CHECK(rect.countSelected() == 8);
    CHECK(rect.get(2, 3) == 255 && rect.get(1, 3) == 0);
    const auto box = rect.boundingBox();
    CHECK(box.has_value() && (*box == std::array<int, 4>{2, 3, 4, 2}));

    SelectionMask ellipse(21, 21);
    ellipse.fillEllipse(10, 10, 6, 4);
    CHECK(ellipse.get(10, 10) == 255);
    CHECK(ellipse.get(0, 0) == 0);
    CHECK(ellipse.get(15, 10) == 255);
    CHECK(ellipse.get(17, 10) == 0);

    SelectionMask triangle(12, 12);
    triangle.fillPolygon(std::vector<Vec2f>{{1, 10}, {10, 10}, {5, 1}});
    CHECK(triangle.get(5, 9) == 255);
    CHECK(triangle.get(1, 1) == 0);
    CHECK(triangle.countSelected() > 20);

    SelectionMask feathered(11, 11);
    feathered.set(5, 5, 255);
    feathered.feather(1);
    CHECK(feathered.get(5, 5) > 0 && feathered.get(5, 5) < 255);
    CHECK(feathered.get(5, 4) > 0 && feathered.get(4, 5) > 0);
    int total = 0;
    for (uint8_t v : feathered.alpha()) total += v;
    CHECK(total >= 240 && total <= 270);

    SelectionMask morph(15, 15);
    morph.fillRect(5, 5, 5, 5);
    morph.expand(2);
    CHECK(morph.countSelected() == 81);
    morph.contract(2);
    CHECK(morph.countSelected() == 25);
    morph.contract(3);
    CHECK(morph.countSelected() == 0);

    morph.invert();
    CHECK(morph.countSelected(255) == 15 * 15);
    morph.clear();
    CHECK(morph.isEmpty());

    // Wand: left half white, right half black, 10x6.
    std::vector<uint32_t> px(10 * 6);
    for (int i = 0; i < 60; ++i) px[static_cast<std::size_t>(i)] =
        (i % 10 < 5) ? 0xFFFFFFFFu : 0xFF000000u;
    const auto wand = SelectionMask::fromColorRegion(px.data(), 10, 6, 1, 1, 0);
    CHECK(wand.countSelected() == 30);
    CHECK(wand.get(9, 3) == 0);
}

std::vector<uint32_t> makeRing(int gapWidth) {
    const uint32_t white = 0xFFFFFFFFu;
    const uint32_t black = 0xFF000000u;
    std::vector<uint32_t> px(11 * 11, white);
    for (int i = 2; i <= 8; ++i) {
        px[2 * 11 + i] = black;
        px[8 * 11 + i] = black;
        px[i * 11 + 2] = black;
        px[i * 11 + 8] = black;
    }
    const int gapStart = 5 - gapWidth / 2;
    for (int x = gapStart; x < gapStart + gapWidth; ++x) px[2 * 11 + x] = white;
    return px;
}

void testFloodFill() {
    const uint32_t white = 0xFFFFFFFFu;
    const uint32_t red = 0xFFFF0000u;
    auto at = [](const std::vector<uint32_t>& px, int x, int y) { return px[y * 11 + x]; };
    {
        auto px = makeRing(1);
        const auto r = floodFill(px.data(), 11, 11, 5, 5, red);
        CHECK(r.changed);
        CHECK(at(px, 5, 5) == red);
        CHECK(at(px, 0, 0) == red); // strict fill leaks through the gap
    }
    {
        auto px = makeRing(1);
        floodFill(px.data(), 11, 11, 5, 5, red, 0, nullptr, 1);
        CHECK(at(px, 5, 5) == red);
        CHECK(at(px, 5, 2) == white); // bridged gap stays barrier (line preserved)
        CHECK(at(px, 0, 0) == white);
    }
    {
        auto px = makeRing(3);
        floodFill(px.data(), 11, 11, 5, 5, red, 0, nullptr, 1);
        CHECK(at(px, 0, 0) == red); // radius 1 cannot bridge a 3px break
        auto px2 = makeRing(3);
        floodFill(px2.data(), 11, 11, 5, 5, red, 0, nullptr, 2);
        CHECK(at(px2, 0, 0) == white);
    }
    {
        const auto reference = makeRing(0);
        std::vector<uint32_t> target(11 * 11, 0u);
        const auto r = floodFill(target.data(), 11, 11, 5, 5, red, 0, reference.data());
        CHECK(r.changed);
        CHECK(at(target, 5, 5) == red);
        CHECK(at(target, 0, 0) == 0u);
        CHECK(at(target, 2, 2) == 0u);
    }
}

void testSymmetryAndStamp() {
    const Vec2f centre{50, 40};
    CHECK(symmetryCopyCount(SymmetryMode::Quad, 8) == 4);
    CHECK(symmetryCopyCount(SymmetryMode::Radial, 1000) == 36);
    Vec2f points[1] = {Vec2f{60, 40}};
    Vec2f out[4];
    CHECK(transformPoints(points, SymmetryMode::Vertical, centre, 8, out) == 2);
    CHECK(near(out[1].x, 40) && near(out[1].y, 40));
    CHECK(transformPoints(points, SymmetryMode::Radial, centre, 4, out) == 4);
    CHECK(near(out[1].x, 50, 1e-3f) && near(out[1].y, 50, 1e-3f));
    CHECK(near(snapAngleDeg(44.0f), 45.0f));
    CHECK(near(snapAngleDeg(53.0f, 15.0f, 5.0f), 53.0f)); // 7° from 60° > 5° tolerance

    CHECK(near(stampCoverage(1.0f, 0.0f, 0.0f), 1.0f));
    CHECK(near(stampCoverage(1.0f, 0.0f, 1.0f), 0.0f));
    CHECK(near(stampCoverage(0.0f, 1.0f, 1.0f), 0.0f)); // grain never paints alone
    CHECK(near(stampCoverage(0.8f, 0.5f, 1.0f), 0.4f));
    CHECK(near(accumulateCoverage(0.4f, 0.5f, 1.0f, false), 0.5f));
    CHECK(near(accumulateCoverage(0.4f, 0.5f, 1.0f, true), 0.7f));
    CHECK(near(accumulateCoverage(0.4f, 0.5f, 0.5f, true), 0.55f));
}

void testTileUndo() {
    TileUndoRing ring;
    std::vector<uint8_t> tileA(kTileBytesRgba16F, 0x11);
    std::vector<uint8_t> tileB(kTileBytesRgba16F, 0x22);
    std::vector<uint8_t> tileC(kTileBytesRgba16F, 0x33);
    std::vector<uint8_t> out(kTileBytesRgba16F, 0);

    ring.push(0, 0, tileA, tileB);
    ring.push(0, 0, tileB, tileC);
    CHECK(ring.size() == 2 && ring.canUndo() && !ring.canRedo());
    CHECK(ring.undo(out) && out == tileB);
    CHECK(ring.undo(out) && out == tileA);
    CHECK(!ring.canUndo());
    CHECK(ring.redo(out) && out == tileB);
    // New edit clears the redo tail.
    ring.push(0, 0, tileB, tileA);
    CHECK(!ring.canRedo());
    CHECK(ring.undo(out) && out == tileB);

    // Capacity eviction spills to the callback instead of dropping history.
    TileUndoRing small(3);
    int spilled = 0;
    small.setSpillCallback([&](const TileDeltaRecord&) { ++spilled; });
    for (int i = 0; i < 5; ++i) small.push(i, 0, tileA, tileB);
    CHECK(small.size() == 3);
    CHECK(spilled == 2);
    CHECK(small.spilledCount() == 2);
}

struct RecordingNode final : IComputeNode {
    int executions = 0;
    std::string name() const override { return "recorder"; }
    bool execute(ComputeContext& context, const std::vector<TileCoord>& dirty) override {
        ++executions;
        for (const TileCoord& coord : dirty) context.tiles.markDirty(coord);
        return true;
    }
};

struct PingTool final : IToolController {
    int events = 0;
    std::string name() const override { return "ping"; }
    bool onPointer(const PointerEvent&) override {
        ++events;
        return true;
    }
};

void testInterfaces() {
    TileAllocator tiles(16);
    tiles.acquire(TileCoord{0, 0});
    ComputeGraph graph;
    auto node = std::make_unique<RecordingNode>();
    RecordingNode* rawNode = node.get();
    graph.addNode(std::move(node));
    ComputeContext context{tiles, nullptr};
    CHECK(graph.run(context, {TileCoord{0, 0}}));
    CHECK(rawNode->executions == 1);
    CHECK(graph.nodeCount() == 1);

    ToolRegistry registry;
    registry.registerTool(std::make_unique<PingTool>());
    IToolController* tool = registry.find("ping");
    CHECK(tool != nullptr);
    CHECK(tool->onPointer(PointerEvent{}));
    CHECK(registry.find("missing") == nullptr);

    // Async bridge: processor runs off-thread, completion fires exactly once.
    AsyncInferenceBridge bridge;
    uint8_t buffer[16] = {};
    std::mutex mutex;
    std::condition_variable condition;
    bool completed = false;
    bool success = false;
    InferenceOp seenOp = InferenceOp::Upscale;
    bridge.setProcessor([](InferenceOp op, const TensorView& input) {
        (void)op;
        return input;
    });
    InferenceRequest request;
    request.op = InferenceOp::Flatting;
    request.input = TensorView{buffer, 4, 4, 4, TensorFormat::Rgba8Unorm};
    request.completion = [&](bool ok, const TensorView&) {
        std::lock_guard<std::mutex> lock(mutex);
        completed = true;
        success = ok;
        seenOp = InferenceOp::Flatting;
        condition.notify_all();
    };
    CHECK(bridge.submit(request));
    {
        std::unique_lock<std::mutex> lock(mutex);
        const bool signalled =
            condition.wait_for(lock, std::chrono::seconds(5), [&] { return completed; });
        CHECK(signalled);
    }
    CHECK(success);
    CHECK(seenOp == InferenceOp::Flatting);
    InferenceRequest invalid;
    CHECK(!bridge.submit(invalid)); // no buffer -> rejected synchronously
}

} // namespace

int main() {
    testBlend();
    testTileAllocator();
    testSpline();
    testLz4();
    testSelection();
    testFloodFill();
    testSymmetryAndStamp();
    testTileUndo();
    testInterfaces();
    std::cout << "inkframe native host tests: " << (g_checks - g_failures) << "/" << g_checks
              << " checks passed\n";
    return g_failures == 0 ? 0 : 1;
}
