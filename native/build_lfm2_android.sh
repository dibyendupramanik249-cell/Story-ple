#!/usr/bin/env bash
set -euo pipefail

NDK="${NDK:-$ANDROID_SDK_ROOT/ndk/28.2.13676358}"
CLANGXX="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android24-clang++"
STRIP="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"
LLAMA_SRC="${LLAMA_SRC:-/tmp/llama.cpp}"
LLAMA_BUILD="${LLAMA_BUILD:-/tmp/llama-android-build}"

mkdir -p app/src/main/jniLibs/arm64-v8a

echo "Linking lfm2_jni.cpp + llama.cpp static libs -> liblfm2_jni.so (arm64-v8a, 16KB page aligned)..."
"$CLANGXX" \
  -std=c++17 -shared -fPIC -O3 \
  -Wall -Wextra \
  -I"$LLAMA_SRC/include" \
  -I"$LLAMA_SRC/ggml/include" \
  -Wl,-z,max-page-size=16384 \
  -Wl,--gc-sections \
  -Wl,--exclude-libs,ALL \
  native/lfm2_jni.cpp \
  "$LLAMA_BUILD/src/libllama.a" \
  "$LLAMA_BUILD/ggml/src/libggml.a" \
  "$LLAMA_BUILD/ggml/src/libggml-cpu.a" \
  "$LLAMA_BUILD/ggml/src/libggml-base.a" \
  -static-libstdc++ \
  -llog -ldl -lm -lc \
  -o app/src/main/jniLibs/arm64-v8a/liblfm2_jni.so

"$STRIP" --strip-unneeded app/src/main/jniLibs/arm64-v8a/liblfm2_jni.so

ls -lh app/src/main/jniLibs/arm64-v8a/liblfm2_jni.so
"$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf" -l app/src/main/jniLibs/arm64-v8a/liblfm2_jni.so | grep -E 'LOAD|Align'
