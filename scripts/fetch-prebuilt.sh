#!/usr/bin/env bash
# Скачивает официальные PrismML Android arm64 бинарники llama.cpp (ветка prism)
# и кладёт обрезанные (stripped) библиотеки в app/app/src/main/jniLibs/arm64-v8a.
#
# Требуется: curl, tar, Android NDK (llvm-strip). Путь к llvm-strip можно задать
# через LLVM_STRIP; иначе ищется в tools/sdk/ndk, $ANDROID_HOME/ndk,
# $ANDROID_SDK_ROOT/ndk, /usr/local/lib/android/sdk/ndk, $ANDROID_NDK* и др.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TAG="${PRISM_TAG:-prism-b12368-cefef7c}"
URL="https://github.com/PrismML-Eng/llama.cpp/releases/download/${TAG}/llama-${TAG}-bin-android-arm64.tar.gz"
TMP="$ROOT/tools/prebuilt"
JNI="$ROOT/app/app/src/main/jniLibs/arm64-v8a"

STRIP="${LLVM_STRIP:-}"
for base in "$ROOT/tools/sdk/ndk" "${ANDROID_HOME:-}/ndk" "${ANDROID_SDK_ROOT:-}/ndk" /usr/local/lib/android/sdk/ndk; do
  [ -n "$STRIP" ] && break
  [ -d "$base" ] || continue
  NDK="$(ls -d "$base"/* 2>/dev/null | sort -V | tail -1 || true)"
  if [ -n "$NDK" ]; then
    STRIP="$(find "$NDK/toolchains/llvm/prebuilt" -name llvm-strip -type f 2>/dev/null | head -1 || true)"
  fi
done
if [ -z "$STRIP" ]; then
  for v in "${ANDROID_NDK_HOME:-}" "${ANDROID_NDK_ROOT:-}" "${ANDROID_NDK:-}"; do
    [ -n "$v" ] && [ -d "$v" ] || continue
    STRIP="$(find "$v/toolchains/llvm/prebuilt" -name llvm-strip -type f 2>/dev/null | head -1 || true)"
    [ -n "$STRIP" ] && break
  done
fi
if [ -z "$STRIP" ]; then
  # запасной вариант: широкий поиск там, где обычно лежит Android SDK/NDK
  for v in /usr/local/lib/android /usr/lib/android-sdk /opt "$HOME" "${RUNNER_TOOL_CACHE:-}"; do
    [ -n "$v" ] && [ -d "$v" ] || continue
    STRIP="$(find "$v" -maxdepth 7 -name llvm-strip -type f 2>/dev/null | head -1 || true)"
    [ -n "$STRIP" ] && break
  done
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
  echo "llvm-strip не найден — библиотеки останутся с отладочной информацией (APK будет больше). Задайте LLVM_STRIP=/путь/к/llvm-strip."
fi

test -f "$JNI/libllama-server.so"
du -sh "$JNI"
ls -1 "$JNI"
