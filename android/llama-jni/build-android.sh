#!/usr/bin/env bash
# 1.10：重新编译 libomni_llm.so（arm64-v8a，静态链接 llama.cpp + ggml CPU 后端）
# 依赖：Android NDK r27d、CMake >= 3.22、Ninja、git、curl。
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
LLAMA_COMMIT="02c61cb395bddf6fd516077b73d95982cfd18b29"   # ggml/llama.cpp v1.3.0+ (2027-01-01)
LLAMA_SRC="${LLAMA_SRC:-/tmp/llama.cpp}"
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-$HOME/.sdk/android-ndk-r27d}}"
BUILD_DIR="${BUILD_DIR:-$HERE/build-arm64}"

if [ ! -f "$LLAMA_SRC/include/llama.h" ]; then
  git clone --filter=blob:none https://github.com/ggml-org/llama.cpp.git "$LLAMA_SRC"
  git -C "$LLAMA_SRC" checkout "$LLAMA_COMMIT"
fi
cmake -S "$HERE" -B "$BUILD_DIR" -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-24 -DANDROID_STL=c++_static \
  -DCMAKE_BUILD_TYPE=Release -DLLAMA_SRC="$LLAMA_SRC"
cmake --build "$BUILD_DIR" --target omni_llm -j2
STRIP="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"
"$STRIP" --strip-unneeded "$BUILD_DIR/libomni_llm.so"
mkdir -p "$HERE/../app/src/main/jniLibs/arm64-v8a"
cp "$BUILD_DIR/libomni_llm.so" "$HERE/../app/src/main/jniLibs/arm64-v8a/libomni_llm.so"
ls -lh "$HERE/../app/src/main/jniLibs/arm64-v8a/libomni_llm.so"
sha256sum "$HERE/../app/src/main/jniLibs/arm64-v8a/libomni_llm.so"
