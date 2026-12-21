#!/usr/bin/env bash
# Чистка диска: удаляет модели для замеров, промежуточные сборки, клоны и .git llama.cpp.
# Исходники приложения, скрипты, документация, финальный APK и keystore остаются.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
echo "До чистки:"; df -h "$ROOT" | tail -1
du -sh "$ROOT/tools"/* 2>/dev/null | sort -h || true

rm -rf "$ROOT/tools/models"
rm -rf "$ROOT/tools/build-host" "$ROOT/tools/build-android-"*
rm -rf "$ROOT/tools/engine-src"
rm -rf "$ROOT/tools/llama.cpp"
rm -rf "$ROOT/tools/prebuilt" "$ROOT/tools/striptest"
rm -rf "$ROOT/app/app/build" "$ROOT/app/.gradle" "$ROOT/app/build"
rm -f "$ROOT/tools/"*.log "$ROOT/tools/"*.tar.gz "$ROOT/tools/"*.zip
# Gradle-кэши (скачаются заново при сборке)
rm -rf "$HOME/.gradle/caches" "$HOME/.gradle/wrapper" 2>/dev/null || true

echo "После чистки:"; df -h "$ROOT" | tail -1
du -sh "$ROOT/tools"/* 2>/dev/null | sort -h || true
mkdir -p "$ROOT/tools" && touch "$ROOT/tools/.keep"
