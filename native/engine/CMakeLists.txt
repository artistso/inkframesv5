# InkFrame native engine (C++20 core + Vulkan shaders).
#
# Android (NDK toolchain, arm64-v8a):
#   cmake -B build-android -DCMAKE_TOOLCHAIN_FILE=$NDK/build/cmake/android.toolchain.cmake \
#         -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 \
#         -DCMAKE_ANDROID_NDK=$NDK -DCMAKE_BUILD_TYPE=Release
#   cmake --build build-android
#   -> libinkframe_engine.so (links vulkan, android, log)
#
# Host (tests only, no Vulkan SDK needed):
#   cmake -B build-host -DINKFRAME_BUILD_HOST_TESTS=ON && cmake --build build-host
#   ctest --test-dir build-host
#
# Gradle: the :engine-native module (engine-native/build.gradle.kts) drives this
# same CMakeLists through externalNativeBuild for arm64-v8a and packages
# libinkframe_engine.so into the app. The shipping renderer remains the GL ES
# engine in engine-gl until the Vulkan swapchain passes on-device acceptance on
# the target tablets; see native/README.md.

cmake_minimum_required(VERSION 3.22)
project(inkframe_engine LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

if(NOT CMAKE_BUILD_TYPE)
    set(CMAKE_BUILD_TYPE Release)
endif()

set(INKFRAME_CORE_SOURCES
    src/blend.cpp
    src/brush_stamp.cpp
    src/flood_fill.cpp
    src/lz4_block.cpp
    src/selection.cpp
    src/spline.cpp
    src/symmetry.cpp
    src/tile_undo.cpp
)

if(ANDROID)
    add_library(inkframe_engine SHARED
        ${INKFRAME_CORE_SOURCES}
        jni/inkframe_jni.cpp
    )
    target_include_directories(inkframe_engine PUBLIC include)
    target_compile_options(inkframe_engine PRIVATE -Wall -Wextra -ffast-math)
    target_link_libraries(inkframe_engine PRIVATE vulkan android log)
    # Release symbol stripping mirrors the app module's packaging rules.
    set_target_properties(inkframe_engine PROPERTIES
        CXX_VISIBILITY_PRESET hidden
        VISIBILITY_INLINES_HIDDEN ON
    )
else()
    add_library(inkframe_engine STATIC ${INKFRAME_CORE_SOURCES})
    target_include_directories(inkframe_engine PUBLIC include)
    target_compile_options(inkframe_engine PRIVATE -Wall -Wextra)

    option(INKFRAME_BUILD_HOST_TESTS "Build the host test executable" OFF)
    if(INKFRAME_BUILD_HOST_TESTS)
        enable_testing()
        add_executable(host_test tests/host_test.cpp)
        target_link_libraries(host_test PRIVATE inkframe_engine pthread)
        add_test(NAME inkframe_host_test COMMAND host_test)
    endif()
endif()
