// JNI bridge for the InkFrame native engine core.
//
// Kotlin counterpart: com.inkframe.vulkan.NativeEngine (added when the native
// module is promoted to a Gradle module — see native/README.md stage gate).
// Every export below is a real call into the C++20 core (blend, LZ4 tile codec,
// stroke resampling); there are no stubs. Compiled only under the Android NDK.

#ifdef __ANDROID__

#include <jni.h>

#include <cstdint>
#include <cstring>
#include <vector>

#include "inkframe/blend.hpp"
#include "inkframe/lz4_block.hpp"
#include "inkframe/spline.hpp"

namespace {

using namespace inkframe;

jbyteArray toJByteArray(JNIEnv* env, const std::vector<uint8_t>& bytes) {
    jbyteArray result = env->NewByteArray(static_cast<jsize>(bytes.size()));
    if (result != nullptr && !bytes.empty()) {
        env->SetByteArrayRegion(result, 0, static_cast<jsize>(bytes.size()),
                                reinterpret_cast<const jbyte*>(bytes.data()));
    }
    return result;
}

std::vector<uint8_t> fromJByteArray(JNIEnv* env, jbyteArray array) {
    if (array == nullptr) return {};
    const jsize length = env->GetArrayLength(array);
    std::vector<uint8_t> bytes(static_cast<std::size_t>(length));
    if (length > 0) {
        env->GetByteArrayRegion(array, 0, length,
                                reinterpret_cast<jbyte*>(bytes.data()));
    }
    return bytes;
}

} // namespace

extern "C" {

// Number of blend modes (must match BlendMode.entries.size in Kotlin).
JNIEXPORT jint JNICALL
Java_com_inkframe_vulkan_NativeEngine_nativeBlendModeCount(JNIEnv*, jobject) {
    return kBlendModeCount;
}

// Composite one straight-alpha RGBA pixel (floats 0..1 in/out via a 4-float array).
JNIEXPORT void JNICALL
Java_com_inkframe_vulkan_NativeEngine_nativeCompositeOver(JNIEnv* env, jobject,
                                                           jfloatArray baseAndSrc,
                                                           jint mode, jfloat opacity,
                                                           jfloatArray outRgba) {
    if (baseAndSrc == nullptr || outRgba == nullptr) return;
    if (env->GetArrayLength(baseAndSrc) < 8 || env->GetArrayLength(outRgba) < 4) return;
    jfloat io[12] = {};
    env->GetFloatArrayRegion(baseAndSrc, 0, 8, io);
    const RgbaF base{io[0], io[1], io[2], io[3]};
    const RgbaF src{io[4], io[5], io[6], io[7]};
    const auto modeValue = static_cast<BlendMode>(mode);
    const RgbaF result = compositeOver(base, src, modeValue, opacity);
    const jfloat out[4] = {result.r, result.g, result.b, result.a};
    env->SetFloatArrayRegion(outRgba, 0, 4, out);
}

// LZ4-compress a raw tile payload (undo delta / stroke snapshot transport).
JNIEXPORT jbyteArray JNICALL
Java_com_inkframe_vulkan_NativeEngine_nativeLz4Compress(JNIEnv* env, jobject,
                                                         jbyteArray data) {
    const std::vector<uint8_t> bytes = fromJByteArray(env, data);
    return toJByteArray(env, lz4Compress(bytes));
}

// LZ4-decompress into a caller-sized buffer; returns the compressed-input
// round-trip or an empty array on corrupt data (never throws across JNI).
JNIEXPORT jbyteArray JNICALL
Java_com_inkframe_vulkan_NativeEngine_nativeLz4Decompress(JNIEnv* env, jobject,
                                                           jbyteArray data,
                                                           jint expectedSize) {
    const std::vector<uint8_t> bytes = fromJByteArray(env, data);
    if (expectedSize < 0) return env->NewByteArray(0);
    std::vector<uint8_t> out(static_cast<std::size_t>(expectedSize));
    const auto written = lz4Decompress(bytes, out);
    if (!written.has_value()) return env->NewByteArray(0);
    out.resize(*written);
    return toJByteArray(env, out);
}

// Arc-length resample a packed stroke: input is [x, y, pressure, timeMs, tilt,
// orientation] * n samples; output is the same layout after resampling at
// `spacingPx`. Allocation happens here, once per stroke end — not per frame.
JNIEXPORT jfloatArray JNICALL
Java_com_inkframe_vulkan_NativeEngine_nativeResampleStroke(JNIEnv* env, jobject,
                                                            jfloatArray packed,
                                                            jfloat spacingPx) {
    if (packed == nullptr) return env->NewFloatArray(0);
    const jsize length = env->GetArrayLength(packed);
    if (length == 0 || length % 6 != 0) return env->NewFloatArray(0);
    std::vector<jfloat> flat(static_cast<std::size_t>(length));
    env->GetFloatArrayRegion(packed, 0, length, flat.data());

    std::vector<StrokeSample> points;
    points.reserve(flat.size() / 6);
    for (std::size_t i = 0; i + 5 < flat.size(); i += 6) {
        points.push_back(StrokeSample{
            Vec2f{flat[i], flat[i + 1]}, flat[i + 2], flat[i + 3], flat[i + 4], flat[i + 5]});
    }
    std::vector<StrokeSample> resampled(points.size() * 2 + 16);
    const std::size_t count =
        resampleStroke(points, spacingPx, resampled);
    resampled.resize(count);

    jfloatArray result = env->NewFloatArray(static_cast<jsize>(count * 6));
    std::vector<jfloat> outFlat;
    outFlat.reserve(count * 6);
    for (const StrokeSample& sample : resampled) {
        outFlat.push_back(sample.pos.x);
        outFlat.push_back(sample.pos.y);
        outFlat.push_back(sample.pressure);
        outFlat.push_back(sample.timeMs);
        outFlat.push_back(sample.tiltRad);
        outFlat.push_back(sample.orientationRad);
    }
    if (result != nullptr && !outFlat.empty()) {
        env->SetFloatArrayRegion(result, 0, static_cast<jsize>(outFlat.size()),
                                 outFlat.data());
    }
    return result;
}

} // extern "C"

#endif // __ANDROID__
