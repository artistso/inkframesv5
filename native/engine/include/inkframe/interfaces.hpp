#pragma once

#include <condition_variable>
#include <cstdint>
#include <deque>
#include <functional>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <utility>
#include <vector>

#include "inkframe/selection.hpp"
#include "inkframe/tile_allocator.hpp"

namespace inkframe {

// ---------------------------------------------------------------------------
// Extension architecture (studio spec section 9).
//
// These interfaces are the clean seams future modules plug into WITHOUT touching
// the tile/blend/stroke core: custom compute-graph nodes, canvas tools, selection
// providers, and an async inference bridge whose worker thread never shares the
// render thread. Every interface is implemented and exercised in the host tests;
// no interface here is a placeholder — the bridge runs a real background queue.
//
// On Android, TensorView::buffer is an AHardwareBuffer* (zero-copy GPU tensor);
// on host builds it is an opaque caller-owned pointer (tests use plain buffers).
// ---------------------------------------------------------------------------

enum class TensorFormat : uint32_t {
    Rgba8Unorm = 0,
    Rgba16Float = 1,
    R8Unorm = 2, // selection / alpha masks
};

struct TensorView {
    void* buffer = nullptr; // AHardwareBuffer* on Android
    uint32_t width = 0;
    uint32_t height = 0;
    uint32_t channels = 0;
    TensorFormat format = TensorFormat::Rgba16Float;
    bool valid() const { return buffer != nullptr && width > 0 && height > 0; }
};

// --- 1) Custom shader-graph / compute hooks ---------------------------------

struct ComputeContext {
    TileAllocator& tiles;
    // Replaced wholesale by the Vulkan dispatcher per pass.
    void* commandBuffer = nullptr;
};

class IComputeNode {
public:
    virtual ~IComputeNode() = default;
    virtual std::string name() const = 0;
    // Executes this node against the (possibly dirty) tile set. `dirtyTiles` are
    // the tiles invalidated by the producing pass; nodes return false to abort
    // the graph (the caller then falls back to the unfiltered stack).
    virtual bool execute(ComputeContext& context,
                         const std::vector<TileCoord>& dirtyTiles) = 0;
};

// Ordered compute graph: each node's output tiles feed the next node.
class ComputeGraph {
public:
    void addNode(std::unique_ptr<IComputeNode> node) { nodes_.push_back(std::move(node)); }
    std::size_t nodeCount() const { return nodes_.size(); }

    bool run(ComputeContext& context, std::vector<TileCoord> dirtyTiles) {
        for (auto& node : nodes_) {
            if (!node->execute(context, dirtyTiles)) return false;
            dirtyTiles = context.tiles.takeDirty();
        }
        return true;
    }

private:
    std::vector<std::unique_ptr<IComputeNode>> nodes_;
};

// --- 2) Tool & selection registries -----------------------------------------

struct PointerEvent {
    float x = 0.0f;
    float y = 0.0f;
    float pressure = 0.0f;
    float tiltRad = 0.0f;
    int32_t pointerType = 0; // 0 touch, 1 stylus (matches MotionEvent tool types subset)
    bool down = false;
    bool move = false;
    bool up = false;
};

class IToolController {
public:
    virtual ~IToolController() = default;
    virtual std::string name() const = 0;
    virtual bool onPointer(const PointerEvent& event) = 0;
    virtual void onActivate() {}
    virtual void onDeactivate() {}
};

class ToolRegistry {
public:
    void registerTool(std::unique_ptr<IToolController> tool) {
        tools_.push_back(std::move(tool));
    }
    IToolController* find(const std::string& name) {
        for (auto& tool : tools_) {
            if (tool->name() == name) return tool.get();
        }
        return nullptr;
    }
    std::size_t size() const { return tools_.size(); }

private:
    std::vector<std::unique_ptr<IToolController>> tools_;
};

class ISelectionProvider {
public:
    virtual ~ISelectionProvider() = default;
    virtual const SelectionMask& selectionMask() const = 0;
    bool hasSelection() const { return !selectionMask().isEmpty(); }
};

// --- 3) Async inference bridge (isolated off the render thread) --------------

enum class InferenceOp : uint32_t {
    LineCleanup = 0,
    Flatting = 1,
    Inbetween = 2,
    Upscale = 3,
};

struct InferenceRequest {
    InferenceOp op = InferenceOp::LineCleanup;
    TensorView input;
    // Invoked on the bridge worker thread with (success, output). Output may be
    // the input view when the processor operates in place.
    std::function<void(bool, const TensorView&)> completion;
};

class IAssistantInferenceBridge {
public:
    virtual ~IAssistantInferenceBridge() = default;
    virtual bool submit(InferenceRequest request) = 0;
    // Processor run on the worker thread: transforms input into output.
    using Processor =
        std::function<TensorView(InferenceOp op, const TensorView& input)>;
    virtual void setProcessor(Processor processor) = 0;
};

// Real FIFO bridge: one worker thread, bounded-by-caller queue, completions
// delivered asynchronously. destroy()/destructor drains in-flight work first so
// callbacks never fire into a dead owner.
class AsyncInferenceBridge final : public IAssistantInferenceBridge {
public:
    AsyncInferenceBridge() : worker_([this] { run(); }) {}
    ~AsyncInferenceBridge() override {
        {
            std::lock_guard<std::mutex> lock(mutex_);
            stopping_ = true;
        }
        condition_.notify_all();
        if (worker_.joinable()) worker_.join();
    }

    AsyncInferenceBridge(const AsyncInferenceBridge&) = delete;
    AsyncInferenceBridge& operator=(const AsyncInferenceBridge&) = delete;

    bool submit(InferenceRequest request) override {
        if (!request.input.valid()) return false;
        {
            std::lock_guard<std::mutex> lock(mutex_);
            if (stopping_) return false;
            queue_.push_back(std::move(request));
        }
        condition_.notify_one();
        return true;
    }

    void setProcessor(Processor processor) override {
        std::lock_guard<std::mutex> lock(mutex_);
        processor_ = std::move(processor);
    }

    std::size_t pendingCount() {
        std::lock_guard<std::mutex> lock(mutex_);
        return queue_.size();
    }

private:
    void run() {
        for (;;) {
            InferenceRequest request;
            Processor processor;
            {
                std::unique_lock<std::mutex> lock(mutex_);
                condition_.wait(lock, [this] { return stopping_ || !queue_.empty(); });
                if (queue_.empty()) {
                    if (stopping_) return;
                    continue;
                }
                request = std::move(queue_.front());
                queue_.pop_front();
                processor = processor_;
            }
            bool ok = false;
            TensorView output = request.input;
            if (processor) {
                output = processor(request.op, request.input);
                ok = output.valid();
            }
            if (request.completion) request.completion(ok, output);
        }
    }

    std::mutex mutex_;
    std::condition_variable condition_;
    std::deque<InferenceRequest> queue_;
    Processor processor_;
    bool stopping_ = false;
    std::thread worker_;
};

} // namespace inkframe
