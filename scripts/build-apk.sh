#!/usr/bin/env bash
# Сборка подписанного release APK BonsaiChat.
# Требуется JDK 17, Android SDK (platform 34, build-tools 34), Gradle 8.7.
# Пути по умолчанию: tools/jdk, tools/sdk, tools/gradle-8.7.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
export JAVA_HOME="${JAVA_HOME:-$ROOT/tools/jdk}"
export ANDROID_HOME="${ANDROID_HOME:-$ROOT/tools/sdk}"
GRADLE="$ROOT/tools/gradle-8.7/bin/gradle"
[ -x "$GRADLE" ] || GRADLE="$(command -v gradle || true)"
[ -x "$GRADLE" ] || { echo "Gradle не найден"; exit 1; }

if [ ! -f "$ROOT/app/keystore/bonsaichat.jks" ]; then
  mkdir -p "$ROOT/app/keystore"
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$ROOT/app/keystore/bonsaichat.jks" \
    -alias bonsaichat -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass bonsaichat -keypass bonsaichat \
    -dname "CN=BonsaiChat, OU=Robanik, O=Robanik, C=RU"
fi

# Движок должен быть в jniLibs (fetch-prebuilt.sh или build-engine.sh).
if [ ! -f "$ROOT/app/app/src/main/jniLibs/arm64-v8a/libllama-server.so" ]; then
  echo "Нет движка в jniLibs — запускаю scripts/fetch-prebuilt.sh"
  "$ROOT/scripts/fetch-prebuilt.sh"
fi

( cd "$ROOT/app" && "$GRADLE" --no-daemon assembleRelease "$@" )
APK="$ROOT/app/app/build/outputs/apk/release/app-release.apk"
[ -f "$APK" ] || { echo "APK не найден: $APK"; exit 1; }
mkdir -p "$ROOT/release"
OUT="$ROOT/release/BonsaiChat-1.0.0-arm64.apk"
cp "$APK" "$OUT"
echo
echo "APK: $OUT"
ls -lh "$OUT"
sha256sum "$OUT"
APKSIGNER="$(ls "$ANDROID_HOME"/build-tools/*/apksigner 2>/dev/null | sort -V | tail -1 || true)"
if [ -n "$APKSIGNER" ]; then
  "$APKSIGNER" verify --verbose --print-certs "$OUT" | head -20
fi
echo "Содержимое (native libs):"
unzip -l "$OUT" | grep -E 'lib/arm64-v8a/' || true
