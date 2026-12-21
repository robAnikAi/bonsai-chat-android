# BonsaiChat — Ternary Bonsai 2.5 на Android (Snapdragon 695)

Android-приложение (Kotlin + Jetpack Compose) для запуска моделей **Ternary Bonsai 2.5 / Bonsai 2**
(PrismML, 27B / 9B / 4B / 2B, GGUF) через `llama-server` из форка
[PrismML-Eng/llama.cpp](https://github.com/PrismML-Eng/llama.cpp) (ветка `prism`, коммит `751851b`).

Целевое устройство: **Redmi Note 11 Pro 5G** — Snapdragon 695 (Kryo 660, Cortex-A78 + A55,
Armv8.2-A, dotprod + fp16, без i8mm), Adreno 619, 8 ГБ ОЗУ, Android 13, arm64, без рута.

## Скачать APK

Готовый подписанный APK лежит в GitHub Releases:

**https://github.com/robAnikAi/bonsai-chat-android/releases/download/v1.0.0/BonsaiChat-1.0.0-arm64.apk**

- Package: `com.robanik.bonsaichat`, version 1.0.0, minSdk 28, targetSdk 34, ABI arm64-v8a.
- Подпись: `CN=BonsaiChat, OU=Robanik, O=Robanik, C=RU` (v2), keystore в `app/keystore/bonsaichat.jks`
  (пароль/alias `bonsaichat`), чтобы локальная и CI-сборка имели одну подпись.
- Размер ~54 МБ: приложение + 15 обрезанных arm64 библиотек движка.

## Что умеет приложение

- Список моделей Bonsai 2.5 (27B), 9B, 4B, 2B с Hugging Face: размер, упаковка, MTP, пометки «рекомендуется».
- Скачивание модели прямо в приложении (с прогрессом) и импорт локального `.gguf`.
- Экран чата (стриминг ответа, reasoning-блок, статистика ток/с по ответу).
- Настройки: потоки, батч, контекст, KV-кеш, flash-attn, mmap, MTP/спекулятивное декодирование,
  cache-reuse, сэмплинг (thinking/instruct пресеты PrismML), авто-подбор под устройство.
- Кнопка «Замерить скорость» — запускает сервер и меряет ток/с выбранной модели на телефоне.
- Авто-подбор (DeviceTuner): определяет Snapdragon 695 по SoC/ядры/ОЗУ и выставляет
  потоки=4, KV q8_0, ctx 2048 (27B) / 4096 (9B) / 8192 (4B, 2B), MTP n-max 1 для моделей < 5.5 ГБ.

Подробно про настройки, MTP, Vulkan и оценки: [docs/TUNING.md](docs/TUNING.md).

## Результаты замеров

ПК-сборщик (x86_64, 4 vCPU), форк PrismML `751851b`, `llama-server`, ctx 2048, thinking off:

| Модель | Упаковка | Генерация, ток/с | Промпт, ток/с |
| --- | --- | ---: | ---: |
| 4B | PTQ1_0 | 7.84 | 11.55 |
| 4B | PQ2_0 | 9.01 | 27.84 |
| 4B | Q2_0 | 9.52 | 16.27 |
| 4B | PQ2_0 + MTP (n-max 1) | **10.53** | 21.3 |
| 27B | PTQ1_0 + MTP | 1.43 | 1.8 |
| 27B | PQ2_0 | 1.78 | 3.8 |
| 27B | Q2_0 | 1.84 | 2.3 |

- MTP на 4B даёт +28% (8.22 → 10.53) при глубине черновика 1; на 27B на слабом CPU MTP
  медленнее baseline (1.43 → 1.28), поэтому для 27B он по умолчанию выключен.
- Для 8 ГБ ОЗУ из 27B помещаются только PTQ1_0 (5.99 ГБ) и PTQ1_0+MTP (6.23 ГБ);
  PQ2_0 (7.25 ГБ) и Q2_0 (7.67 ГБ) — нет.
- Оценка для Snapdragon 695 (не замер): 27B ~1.5–2.5 ток/с, 9B ~4–7, 4B ~8–14, 2B ~15–25.
- Полные таблицы и сырые данные: [bench/RESULTS.md](bench/RESULTS.md).

## Что сделано по движку

- Движок в APK — официальные Android arm64 бинарники PrismML (`prism-b12368-cefef7c`): `llama-server`
  + `libllama*` + `libggml*` + ядра `libggml-cpu-android_armv8.0 / 8.2 / 8.6 / 9.0 / 9.2`.
  На SD695 `libggml.so` выбирает `libggml-cpu-android_armv8.2_2.so` (DOTPROD + FP16).
  Все библиотеки обрезаны `llvm-strip --strip-unneeded`.
- `scripts/build-engine.sh` собирает движок сам: `variants` (все ядра), `native`
  (`-march=armv8.2-a+dotprod+fp16`, `GGML_OPENMP=OFF`, `GGML_LLAMAFILE=OFF`, `GGML_NATIVE=OFF`),
  `vulkan` (CPU + `libggml-vulkan.so`, экспериментально).
- Vulkan-сборка проверена: `libggml-vulkan.so` собирается (22 МБ stripped, зависимость `libvulkan.so`),
  но в release APK не входит — в официальной сборке PrismML его нет, а запуск на Adreno 619 не проверялся.
  Ожидаемый выигрыш на Adreno 619 нулевой/отрицательный: GPU делит память и шину с CPU.
- Переупаковка 27B: PTQ1_0 (1.75 бит/вес) уже самый компактный формат, влезающий в 8 ГБ;
  PQ2_0/Q2_0 больше по размеру, для 8 ГБ не подходят. Дообучение не делалось.

## Структура репозитория

| Путь | Назначение |
| --- | --- |
| `app/` | Android-проект (Kotlin, Compose, Material 3), `app/app/src/main/jniLibs` — библиотеки движка (не в git) |
| `scripts/` | `fetch-prebuilt.sh`, `build-engine.sh`, `build-apk.sh`, `build-host.sh`, `bench-pc.sh`, `bench-android.sh`, `fetch-models.sh`, `cleanup.sh` |
| `bench/` | `bench_server.py`, `RESULTS.md`, сырые JSONL и таблицы замеров |
| `docs/` | `BUILD.md`, `MODELS.md`, `TUNING.md` |
| `release/` | APK (в git не коммитится, публикуется в Releases) |
| `.github/workflows/release.yml` | CI: сборка APK, проверка подписи, публикация Release `v1.0.0` |

## Сборка

```bash
export JAVA_HOME=$PWD/tools/jdk        # JDK 17
export ANDROID_HOME=$PWD/tools/sdk     # Android SDK 34 + NDK r27c + cmake 3.22.1
./scripts/fetch-prebuilt.sh            # бинарники движка в jniLibs (обрезаются llvm-strip)
./scripts/build-apk.sh                 # → release/BonsaiChat-1.0.0-arm64.apk
```

Подробнее: [docs/BUILD.md](docs/BUILD.md), [docs/MODELS.md](docs/MODELS.md).

## Что не проверено

- Запуск приложения и `llama-server` на реальном Redmi Note 11 Pro 5G не выполнялся
  (в среде сборки нет устройства/эмулятора): проверены только подпись, состав APK и ELF-зависимости.
- Ток/с на телефоне — только оценка; точные числа даст кнопка «Замерить скорость».
- Vulkan на Adreno 619 не замерялся; OpenCL в форке отсутствует.
- 9B и 2B на ПК не замерялись.

## Лицензия

MIT (код приложения). Модели — Apache 2.0 (PrismML). llama.cpp — MIT.
