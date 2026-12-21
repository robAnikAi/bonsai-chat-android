#!/usr/bin/env bash
# Скачивает официальные PrismML Android arm64 бинарники llama.cpp (ветка prism)
# и кладёт обрезанные (stripped) библиотеки в app/app/src/main/jniLibs/arm64-v8a.
#
# Требуется: curl, tar, Android NDK (llvm-strip). Путь к NDK: $ANDROID_NDK или $ANDROID_HOME/ndk/*.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TAG="${PRISM_TAG:-prism-b12368-cefef7c}"
URL="https://github.com/PrismML-Eng/llama.cpp/releases/download/${TAG}/llama-${TAG}-bin-android-arm64.tar.gz"
TMP="$ROOT/tools/prebuilt"
JNI="$ROOT/app/app/src/main/jniLibs/arm64-v8a"

NDK="${ANDROID_NDK:-}"
if [ -z "$NDK" ]; then
  NDK="$(ls -d "$ROOT"/tools/sdk/ndk/* 2>/dev/null | sort -V | tail -1 || true)"
fi
if [ -z "$NDK" ] && [ -n "${ANDROID_HOME:-}" ]; then
  NDK="$(ls -d "$ANDROID_HOME"/ndk/* 2>/dev/null | sort -V | tail -1 || true)"
fi
STRIP=""
if [ -n "$NDK" ]; then
  STRIP="$(find "$NDK/toolchains/llvm/prebuilt" -name llvm-strip -type f 2>/dev/null | head -1 || true)"
fi

mkdir -p "$TMP" "$JNI"
if [ ! -f "$TMP/llama-server" ]; then
  echo "Скачиваю $URL"
  curl -sSL -o "$ROOT/tools/prism-android.tar.gz" "$URL"
  rm -rf "$TMP" && mkdir -p "$TMP"
  tar -xzf "$ROOT/tools/prism-android.tar.gz" -C "$TMP" --strip-components=1
  rm -f "$ROOT/tools/prism-android.tar.gz"
fi

# Имена файлов в APK: все библиотеки должны называться lib*.so.
cp "$TMP/llama-server" "$JNI/libllama-server.so"
for f in libllama-server-impl.so libllama-common.so libmtmd.so libllama.so libggml.so libggml-base.so \
         libggml-cpu-android_armv8.0_1.so libggml-cpu-android_armv8.2_1.so libggml-cpu-android_armv8.2_2.so \
         libggml-cpu-android_armv8.6_1.so libggml-cpu-android_armv9.0_1.so libggml-cpu-android_armv9.2_1.so \
         libggml-cpu-android_armv9.2_2.so; do
  cp "$TMP/$f" "$JNI/$f"
done

if [ -n "$STRIP" ]; then
  for f in "$JNI"/lib*.so; do "$STRIP" --strip-unneeded "$f" 2>/dev/null || true; done
  echo "Обрезано через $STRIP"
else
  echo "llvm-strip не найден — библиотеки останутся с отладочной информацией (APK будет больше)."
fi

# Проверка, что движок на месте.
test -f "$JNI/libllama-server.so"
du -sh "$JNI"
ls -1 "$JNI"
