#!/usr/bin/env bash
# Замер на реальном телефоне через приложение (самый простой путь):
#   1. Установить release/BonsaiChat-1.0.0-arm64.apk
#   2. В приложении скачать модель, открыть её в чате
#   3. Настройки → «Замерить скорость» — приложение покажет ток/с и запишет строку
#      в files/logs/bench.log
#
# Этот скрипт только помогает забрать результат с подключённого по ADB телефона
# (работает, если сборка debug; для release APK просто перепишите число с экрана).
set -euo pipefail
ADB="${ADB:-adb}"
PKG="${PKG:-com.robanik.bonsaichat}"
echo "Устройство:"
$ADB shell getprop ro.product.model || true
$ADB shell getprop ro.board.platform || true
$ADB shell getprop ro.build.version.release || true
echo "Память (МБ):"
$ADB shell cat /proc/meminfo | head -3 || true
echo "CPU (макс. частоты, кГц):"
$ADB shell 'for f in /sys/devices/system/cpu/cpu*/cpufreq/cpuinfo_max_freq; do echo -n "$f="; cat $f; done' || true
echo "Результаты замеров из приложения (если доступны):"
$ADB shell run-as "$PKG" cat files/logs/bench.log 2>/dev/null || \
  echo "release-сборка не даёт run-as — перепишите результат с экрана «Замерить скорость»."
echo
echo "Лог движка последнего запуска:"
$ADB shell run-as "$PKG" ls -t files/logs/ 2>/dev/null | head -3 || true
