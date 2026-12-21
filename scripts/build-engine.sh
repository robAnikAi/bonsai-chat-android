#!/usr/bin/env bash
# Сборка llama-server из форка PrismML-Eng/llama.cpp (ветка prism) под Android arm64
# для Snapdragon 695: Armv8.2-A + dotprod + fp16 (без i8mm).
#
# Использование:
#   scripts/build-engine.sh variants   # все варианты ядер (armv8.0..armv9.2), как в официальной сборке
#   scripts/build-engine.sh native     # одна сборка -march=armv8.2-a+dotprod+fp16 (максимум под SD695)
#   scripts/build-engine.sh vulkan     # CPU + Vulkan (Adreno 619), экспериментально
#
# Требуется Android NDK r27+ и CMake 3.22+. Пути берутся из tools/ или окружения.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
MODE="${1:-variants}"
FORK="$ROOT/tools/llama.cpp"
SRC="$ROOT/tools/engine-src"
BUILD="$ROOT/tools/build-android-$MODE"
JNI="$ROOT/app/app/src/main/jniLibs/arm64-v8a"

NDK="${ANDROID_NDK:-}"
[ -z "$NDK" ] && NDK="$(ls -d "$ROOT"/tools/sdk/ndk/* 2>/dev/null | sort -V | tail -1 || true)"
[ -z "$NDK" ] && NDK="$(ls -d "${ANDROID_HOME:-/nonexistent}"/ndk/* 2>/dev/null | sort -V | tail -1 || true)"
CMAKE="$(ls "$ROOT"/tools/sdk/cmake/*/bin/cmake 2>/dev/null | sort -V | tail -1 || true)"
NINJA="$(ls "$ROOT"/tools/sdk/cmake/*/bin/ninja 2>/dev/null | sort -V | tail -1 || true)"
[ -z "$CMAKE" ] && CMAKE="$(command -v cmake || true)"
[ -z "$NINJA" ] && NINJA="$(command -v ninja || true)"
[ -z "$NDK" ] && { echo "Android NDK не найден"; exit 1; }
[ -x "$CMAKE" ] || { echo "cmake не найден"; exit 1; }

if [ ! -d "$FORK/.git" ]; then
  echo "Клонирую PrismML-Eng/llama.cpp (ветка prism, shallow)…"
  git clone --depth 1 --branch prism https://github.com/PrismML-Eng/llama.cpp.git "$FORK"
fi
COMMIT="$(git -C "$FORK" rev-parse --short HEAD)"
echo "llama.cpp fork commit: $COMMIT"
if [ -n "${FORK_COMMIT:-}" ] && [ "$(git -C "$FORK" rev-parse --short HEAD)" != "${FORK_COMMIT}" ]; then
  git -C "$FORK" fetch --depth 1 origin "$FORK_COMMIT" && git -C "$FORK" checkout -q "$FORK_COMMIT"
fi

# Небольшой патч не нужен: форк уже содержит PQ2_0/PTQ1_0 и draft-mtp.
# Исходники копируем без .git, чтобы сборка не тянула историю.
rm -rf "$SRC" && mkdir -p "$SRC"
( cd "$FORK" && tar --exclude=.git -cf - . ) | tar -xf - -C "$SRC"

ARMV82="-march=armv8.2-a+dotprod+fp16"
COMMON_ARGS=(
  -G Ninja
  -DCMAKE_BUILD_TYPE=Release
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake"
  -DANDROID_ABI=arm64-v8a
  -DANDROID_PLATFORM=android-28
  -DGGML_OPENMP=OFF
  -DGGML_LLAMAFILE=OFF
  -DGGML_NATIVE=OFF
  -DLLAMA_BUILD_TESTS=OFF
  -DLLAMA_BUILD_EXAMPLES=OFF
  -DLLAMA_CURL=OFF
  -DLLAMA_BUILD_SERVER=ON
  -DGGML_BACKEND_DL=ON
)
case "$MODE" in
  variants)
    # Как в официальной сборке PrismML: libggml.so сам выбирает лучшее ядро
    # (на Snapdragon 695 это android_armv8.2_2: DOTPROD + FP16).
    COMMON_ARGS+=(-DGGML_CPU_ALL_VARIANTS=ON)
    ;;
  native)
    # Одна сборка строго под Cortex-A78/A55 (dotprod + fp16, без i8mm).
    COMMON_ARGS+=(-DGGML_BACKEND_DL=OFF -DCMAKE_C_FLAGS="$ARMV82" -DCMAKE_CXX_FLAGS="$ARMV82")
    ;;
  vulkan)
    # CPU-варианты + Vulkan для Adreno 619.
    # Форку нужны glslc (лежит в NDK), Vulkan-Headers (vulkan.hpp) и SPIRV-Headers (spirv.hpp).
    # SPIRV-Headers качаем и ставим в tools/spirv, Vulkan-Headers — в tools/Vulkan-Headers;
    # в их include кладём ссылку на spirv, т.к. ggml-vulkan/CMakeLists.txt не линкует цель SPIRV-Headers.
    GLSLC="$NDK/shader-tools/linux-x86_64/glslc"
    [ -x "$GLSLC" ] || GLSLC="$(command -v glslc || true)"
    [ -x "$GLSLC" ] || { echo "glslc не найден (нужен NDK r27+)"; exit 1; }
    if [ ! -f "$ROOT/tools/spirv/share/cmake/SPIRV-Headers/SPIRV-HeadersConfig.cmake" ]; then
      [ -d "$ROOT/tools/SPIRV-Headers/.git" ] || git clone --depth 1 https://github.com/KhronosGroup/SPIRV-Headers.git "$ROOT/tools/SPIRV-Headers"
      "$CMAKE" -S "$ROOT/tools/SPIRV-Headers" -B "$ROOT/tools/build-spirv" -DCMAKE_INSTALL_PREFIX="$ROOT/tools/spirv"
      "$CMAKE" --install "$ROOT/tools/build-spirv"
    fi
    if [ ! -f "$ROOT/tools/Vulkan-Headers/include/vulkan/vulkan.hpp" ]; then
      git clone --depth 1 https://github.com/KhronosGroup/Vulkan-Headers.git "$ROOT/tools/Vulkan-Headers"
    fi
    ln -sfn "$ROOT/tools/SPIRV-Headers/include/spirv" "$ROOT/tools/Vulkan-Headers/include/spirv"
    COMMON_ARGS+=( -DGGML_CPU_ALL_VARIANTS=ON -DGGML_VULKAN=ON
      -DVulkan_GLSLC_EXECUTABLE="$GLSLC"
      -DSPIRV-Headers_DIR="$ROOT/tools/spirv/share/cmake/SPIRV-Headers"
      -DVulkan_INCLUDE_DIR="$ROOT/tools/Vulkan-Headers/include" )
    ;;
  *) echo "Неизвестный режим: $MODE (variants|native|vulkan)"; exit 1 ;;
esac

"$CMAKE" -S "$SRC" -B "$BUILD" "${COMMON_ARGS[@]}"
"$NINJA" -C "$BUILD" -j "${JOBS:-$(nproc)}" llama-server

LIBDIR="$BUILD/bin"
STRIP="$(find "$NDK/toolchains/llvm/prebuilt" -name llvm-strip -type f | head -1)"
mkdir -p "$JNI"
rm -f "$JNI"/libllama-server*.so "$JNI"/libllama-common.so "$JNI"/libmtmd.so "$JNI"/libllama.so "$JNI"/libggml*.so
cp "$LIBDIR/llama-server" "$JNI/libllama-server.so"
cp "$LIBDIR"/libllama-server-impl.so "$LIBDIR"/libllama-common.so "$LIBDIR"/libmtmd.so "$LIBDIR"/libllama.so "$LIBDIR"/libggml.so "$LIBDIR"/libggml-base.so "$JNI/"
cp "$LIBDIR"/libggml-cpu*.so "$JNI/" 2>/dev/null || true
if [ "$MODE" = "native" ]; then
  # libggml ищет backend по маске libggml-cpu-<variant>.so; даём имя варианта.
  if [ -f "$JNI/libggml-cpu.so" ]; then
    mv "$JNI/libggml-cpu.so" "$JNI/libggml-cpu-android_armv8.2_2.so"
  fi
fi
if [ "$MODE" = "vulkan" ] && [ -f "$LIBDIR/libggml-vulkan.so" ]; then
  cp "$LIBDIR/libggml-vulkan.so" "$JNI/libggml-vulkan.so"
fi
for f in "$JNI"/lib*.so; do "$STRIP" --strip-unneeded "$f" 2>/dev/null || true; done

echo "Готово: $MODE ($COMMIT). Библиотеки в $JNI:"
du -sh "$JNI"
ls -lh "$JNI"
