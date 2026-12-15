#!/usr/bin/env bash
# Build the preview-only Android CPU engine using llama.cpp b12088.
set -euo pipefail
: "${ANDROID_NDK_HOME:?Path to Android NDK r27d or later}"
: "${LLAMA_CPP_SOURCE:?Path to the unpacked llama.cpp b12088 source}"
project="$(cd "$(dirname "$0")/.." && pwd)"
build_dir="${LACREME_NATIVE_BUILD_DIR:-$project/app/build/helena-local-arm64}"
cmake -S "$project/app/src/main/cpp" -B "$build_dir" -G Ninja \
  -DCMAKE_BUILD_TYPE=Release -DLLAMA_SOURCE="$LLAMA_CPP_SOURCE" \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=26 -DANDROID_STL=c++_static \
  -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON
cmake --build "$build_dir" --target helena_local -j "${LACREME_NATIVE_JOBS:-4}"
destination="$project/app/src/localPreview/jniLibs/arm64-v8a"
mkdir -p "$destination"
cp "$build_dir/libhelena_local.so" "$destination/"
strippers=("$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin/llvm-strip)
"${strippers[0]}" --strip-unneeded "$destination/libhelena_local.so"
