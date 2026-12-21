#!/usr/bin/env bash
# Сборка llama.cpp (форк PrismML, ветка prism) под ПК-сборщик — для замеров и проверки флагов.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
FORK="$ROOT/tools/llama.cpp"
BUILD="$ROOT/tools/build-host"
CMAKE="$(ls "$ROOT"/tools/sdk/cmake/*/bin/cmake 2>/dev/null | sort -V | tail -1 || true)"
[ -z "$CMAKE" ] && CMAKE="$(command -v cmake)"
[ -d "$FORK/.git" ] || git clone --depth 1 --branch prism https://github.com/PrismML-Eng/llama.cpp.git "$FORK"
"$CMAKE" -S "$FORK" -B "$BUILD" -G Ninja -DCMAKE_BUILD_TYPE=Release \
  -DGGML_NATIVE=ON -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_EXAMPLES=OFF \
  -DLLAMA_BUILD_TOOLS=ON -DLLAMA_CURL=OFF
NINJA="$(command -v ninja || echo "$ROOT/tools/sdk/cmake/3.22.1/bin/ninja")"
"$NINJA" -C "$BUILD" -j "${JOBS:-$(nproc)}" llama-cli llama-bench llama-server
ls -lh "$BUILD/bin/llama-server" "$BUILD/bin/llama-bench"
