#!/usr/bin/env bash
set -euo pipefail

NDK="${NDK:-$ANDROID_SDK_ROOT/ndk/28.2.13676358}"
CLANGXX="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android24-clang++"
STRIP="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"
BITNET_SRC="${BITNET_SRC:-/tmp/BitNet/3rdparty/llama.cpp}"
BITNET_BUILD="${BITNET_BUILD:-/tmp/bitnet-android-build}"

mkdir -p app/src/main/jniLibs/arm64-v8a

echo "Linking bitnet_jni.cpp + bitnet.cpp static libs -> libbitnet_jni.so (arm64-v8a, 16KB page aligned)..."
"$CLANGXX" \
  -std=c++17 -shared -fPIC -O3 \
  -Wall -Wextra \
  -I"$BITNET_SRC/include" \
  -I"$BITNET_SRC/ggml/include" \
  -Wl,-z,max-page-size=16384 \
  -Wl,--gc-sections \
  -Wl,--exclude-libs,ALL \
  native/bitnet_jni.cpp \
  "$BITNET_BUILD/src/libllama.a" \
  "$BITNET_BUILD/ggml/src/libggml.a" \
  "$BITNET_BUILD/ggml/src/libggml-cpu.a" \
  "$BITNET_BUILD/ggml/src/libggml-base.a" \
  -static-libstdc++ \
  -llog -ldl -lm -lc \
  -o app/src/main/jniLibs/arm64-v8a/libbitnet_jni.so

"$STRIP" --strip-unneeded app/src/main/jniLibs/arm64-v8a/libbitnet_jni.so

ls -lh app/src/main/jniLibs/arm64-v8a/libbitnet_jni.so
"$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf" -l app/src/main/jniLibs/arm64-v8a/libbitnet_jni.so | grep -E 'LOAD|Align'
