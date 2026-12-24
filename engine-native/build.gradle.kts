// Native C++20 engine core (native/engine) as an Android library module.
//
// The Kotlin-free compute core (blend modes, LZ4 tile codec, spline resampling,
// flood fill, tile undo) is built by CMake through the NDK for arm64-v8a — the
// Galaxy Tab S10/S12 family's only ABI — and linked into the app. The shipping
// renderer remains the OpenGL ES engine in engine-gl; this module promotes the
// stage-gated native core (see native/README.md) so its JNI surface is built,
// packaged, and exercised by the app's release pipeline. Vulkan compute shaders
// under native/engine/shaders are compiled to SPIR-V in CI (glslangValidator),
// not yet by this module.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.inkframe.vulkan"
    compileSdk = 34

    defaultConfig {
        minSdk = 26
        ndk {
            abiFilters += "arm64-v8a"
        }
        externalNativeBuild {
            cmake {
                cppFlags += "-std=c++20"
                arguments += "-DANDROID_STL=c++_static"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("../native/engine/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    buildFeatures { compose = false }

    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }
}

dependencies {
    implementation(project(":core-common"))
    implementation(project(":core-model"))
    implementation(libs.kotlin.stdlib)
    testImplementation(libs.junit)   // host JVM tests assert graceful absence off-device
}
