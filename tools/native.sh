#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../native"
: "${ANDROID_NDK_HOME:?Indica la ruta del NDK con ANDROID_NDK_HOME}"
toolchain="$(find "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt" -mindepth 1 -maxdepth 1 -type d | head -1)/bin"
export PATH="$toolchain:$PATH"
cargo test --locked --release --lib
cargo run --locked --release --bin pack -- ../filters ../app/src/main/assets
python3 ../tools/versions.py
build() {
  local abi=$1 target=$2 clang=$3
  local key; key="$(printf %s "$target" | tr '[:lower:]-' '[:upper:]_')"
  env "CARGO_TARGET_${key}_LINKER=${clang}26-clang" \
    RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384" \
    cargo build --locked --release --lib --target "$target"
  local dir="../app/src/main/jniLibs/$abi"
  mkdir -p "$dir"
  cp "target/$target/release/libbruma.so" "$dir/"
}
build arm64-v8a aarch64-linux-android aarch64-linux-android
build armeabi-v7a armv7-linux-androideabi armv7a-linux-androideabi
build x86_64 x86_64-linux-android x86_64-linux-android
