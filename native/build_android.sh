#!/usr/bin/env bash
set -euo pipefail

RUSTC="${RUSTC:-$HOME/.cargo/bin/rustc}"
NDK="${NDK:-$ANDROID_SDK_ROOT/ndk/28.2.13676358}"
CLANG="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android24-clang"
STRIP="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"

mkdir -p native/out app/src/main/jniLibs/arm64-v8a

echo "[1/2] Compiling Rust story_engine.rs -> libstory_engine.a (aarch64-linux-android)..."
"$RUSTC" \
  --edition 2021 \
  --target aarch64-linux-android \
  --crate-type=staticlib \
  -C opt-level=3 \
  -C codegen-units=1 \
  -C panic=unwind \
  -C relocation-model=pic \
  native/story_engine.rs \
  -o native/out/libstory_engine.a

echo "[2/2] Linking jni_bridge.c + libstory_engine.a -> libstory_jni.so (arm64-v8a, 16KB page aligned)..."
"$CLANG" \
  -shared -fPIC -O3 \
  -Wall -Wextra \
  -Wl,-z,max-page-size=16384 \
  -Wl,--gc-sections \
  -Wl,--exclude-libs,ALL \
  native/jni_bridge.c \
  native/out/libstory_engine.a \
  -llog -ldl -lm -lc \
  -o app/src/main/jniLibs/arm64-v8a/libstory_jni.so

"$STRIP" --strip-unneeded app/src/main/jniLibs/arm64-v8a/libstory_jni.so

ls -lh app/src/main/jniLibs/arm64-v8a/libstory_jni.so
file app/src/main/jniLibs/arm64-v8a/libstory_jni.so || true
