# Сборка

## Что нужно

- JDK 17 (`tools/jdk` или `JAVA_HOME`)
- Android SDK: `platforms;android-34`, `build-tools;34.0.0`, `platform-tools`, `ndk;27.2.12479018`, `cmake;3.22.1`
- Gradle 8.7 (`tools/gradle-8.7`)
- Linux x86_64, ~6 ГБ свободно на диске (без моделей)

Все инструменты лежат в `tools/` и в git не попадают (`.gitignore`).

## Быстрый старт

```bash
# 1. Движок: официальные PrismML Android arm64 бинарники (обрезаются llvm-strip)
./scripts/fetch-prebuilt.sh

# 2. APK
./scripts/build-apk.sh
# → release/BonsaiChat-1.0.0-arm64.apk (подписан ключом app/keystore/bonsaichat.jks)
```

`scripts/build-apk.sh` сам создаёт keystore, если его нет. Пароль/alias по умолчанию:
`bonsaichat` (меняется через переменные `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`).

## CI

`.github/workflows/release.yml` собирает APK на GitHub Actions (ubuntu-latest), проверяет
подпись и состав и публикует в GitHub Releases (`v1.0.0`).

## Своя сборка движка

```bash
./scripts/build-engine.sh variants   # все варианты ядер (armv8.0 … armv9.2), как в официальной сборке
./scripts/build-engine.sh native     # одна сборка -march=armv8.2-a+dotprod+fp16 (строго под Snapdragon 695)
./scripts/build-engine.sh vulkan     # CPU + Vulkan (Adreno 619), экспериментально
```

Ключевые флаги CMake для Android:

```
-DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28
-DGGML_OPENMP=OFF          # OpenMP на Android требует отдельной libomp, обычно не нужен
-DGGML_LLAMAFILE=OFF       # llamafile не поддерживает Android
-DGGML_NATIVE=OFF
-DGGML_BACKEND_DL=ON
-DGGML_CPU_ALL_VARIANTS=ON # либо -march=armv8.2-a+dotprod+fp16 для режима native
-DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_EXAMPLES=OFF -DLLAMA_CURL=OFF
```

На Snapdragon 695 `libggml.so` сам выбирает `libggml-cpu-android_armv8.2_2.so`
(DOTPROD + FP16_VECTOR_ARITHMETIC). Ядра с i8mm (`armv8.6+`) и SME/SVE (`armv9.x`)
в APK лежат для совместимости с другими телефонами, но на SD695 не загружаются.

## Замеры на ПК

```bash
./scripts/build-host.sh              # x86_64 сборка форка (llama-cli, llama-bench, llama-server)
./scripts/fetch-models.sh small      # 4B: три упаковки + MTP (~4.5 ГБ)
./scripts/bench-pc.sh                # результаты в bench/pc-results.md
./scripts/cleanup.sh                 # удалить модели и промежуточные сборки
```

## Установка APK на телефон

```bash
adb install -r release/BonsaiChat-1.0.0-arm64.apk
```

Без ADB: перекинуть APK на телефон, разрешить установку из неизвестных источников, открыть файл.
