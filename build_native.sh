#!/usr/bin/env bash
# Compila a libptts_ffi (Phonon, Gradium) para Android e copia o ptts.h.
# Requisitos: Git, Rust (rustup), cargo-ndk e o NDK do Android (pelo Android Studio).
#   cargo install cargo-ndk
#   export ANDROID_NDK_HOME=/caminho/para/o/ndk   (o build.bat descobre sozinho no Windows)
set -euo pipefail
cd "$(dirname "$0")"
ROOT="$PWD"
WORK="$ROOT/build_native/xn-ptts"
JNI="$ROOT/app/src/main/jniLibs"
REPO="https://github.com/gradium-ai/xn-ptts.git"

[ -n "${ANDROID_NDK_HOME:-}" ] || { echo "ERRO: defina ANDROID_NDK_HOME (pasta do NDK)"; exit 1; }
# Rust instalado agora (winget/rustup) pode não estar no PATH desta janela ainda
for d in "$HOME/.cargo/bin" "${USERPROFILE:+$(cygpath -u "$USERPROFILE" 2>/dev/null)/.cargo/bin}" "${CARGO_HOME:+$(cygpath -u "$CARGO_HOME" 2>/dev/null || echo "$CARGO_HOME")/bin}"; do
  [ -n "$d" ] && [ -d "$d" ] && PATH="$d:$PATH"
done
export PATH
command -v cargo >/dev/null || { echo "ERRO: Rust não encontrado. Instale o rustup: winget install Rustlang.Rustup"; exit 1; }
command -v rustup >/dev/null || { echo "ERRO: o Rust foi instalado sem o rustup, que é necessário para compilar para Android."; echo "Instale com: winget install Rustlang.Rustup"; exit 1; }
# rustup instalado sem toolchain padrão: instala a estável
rustup show active-toolchain >/dev/null 2>&1 || rustup default stable
cargo ndk --version >/dev/null 2>&1 || cargo install cargo-ndk

if [ -d "$WORK/.git" ]; then git -C "$WORK" pull --ff-only || true
else git clone --depth 1 "$REPO" "$WORK"; fi

cp "$WORK/ptts-ffi/include/ptts.h" "$ROOT/app/src/main/cpp/ptts.h"
mkdir -p "$JNI/arm64-v8a" "$JNI/x86_64" "$JNI/armeabi-v7a" "$JNI/x86"

rustup target add aarch64-linux-android x86_64-linux-android armv7-linux-androideabi i686-linux-android

# 1) arm64 rápido (dotprod + fp16) e x86_64, com o script oficial
echo "== arm64 rápido + x86_64 =="
(cd "$WORK" && ./android/build.sh)
cp "$WORK/android/jniLibs/arm64-v8a/libptts_ffi.so" "$JNI/arm64-v8a/libptts_ffi_fast.so"
cp "$WORK/android/jniLibs/x86_64/libptts_ffi.so" "$JNI/x86_64/libptts_ffi.so"

# 2) arm64 compatível (qualquer celular de 64 bits)
echo "== arm64 compatível =="
(cd "$WORK" && ARM64_FEATURES= ./android/build.sh)
cp "$WORK/android/jniLibs/arm64-v8a/libptts_ffi.so" "$JNI/arm64-v8a/libptts_ffi.so"

# 3) 32 bits: a Gradium não publica, então é uma TENTATIVA.
#    Se falhar, o APK continua funcionando em 64 bits; em 32 bits o app
#    abre e avisa no diagnóstico que a voz não está disponível.
echo "== 32 bits (tentativa) =="
OK32=0
for pair in "armeabi-v7a" "x86"; do
  if (cd "$WORK" && RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384" \
       cargo ndk -t "$pair" --platform 24 -o "$WORK/out32" build --release --manifest-path ptts-ffi/Cargo.toml); then
    cp "$WORK/out32/$pair/libptts_ffi.so" "$JNI/$pair/libptts_ffi.so" && OK32=$((OK32+1))
  else
    echo "AVISO: não foi possível compilar a libptts_ffi para $pair."
  fi
done

echo
echo "Pronto. Bibliotecas em $JNI:"
find "$JNI" -name "*.so" -exec ls -la {} \;
[ "$OK32" = 2 ] || echo "Obs.: 32 bits incompleto ($OK32 de 2). O app funciona normalmente nos aparelhos de 64 bits."
