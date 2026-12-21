## 27B (Bonsai 2.5): упаковки, 4 потока, ПК-сборщик (4 vCPU, x86_64)

llama-bench (pp64 / tg16, r=1):

| model                          |       size |     params | backend    | threads |            test |                  t/s |
| ------------------------------ | ---------: | ---------: | ---------- | ------: | --------------: | -------------------: |
| qwen35 27B PTQ1_0 - 1.75 bpw ternary (group 128) |   5.79 GiB |    27.32 B | CPU        |       4 |            pp64 |          1.91 ± 0.00 |
| qwen35 27B PTQ1_0 - 1.75 bpw ternary (group 128) |   5.79 GiB |    27.32 B | CPU        |       4 |            tg16 |          1.42 ± 0.00 |
| qwen35 27B PQ2_0 - 2.13 bpw (group 128) |   6.74 GiB |    26.90 B | CPU        |       4 |            pp64 |          4.29 ± 0.00 |
| qwen35 27B PQ2_0 - 2.13 bpw (group 128) |   6.74 GiB |    26.90 B | CPU        |       4 |            tg16 |          1.75 ± 0.00 |
| qwen35 27B Q2_0                |   7.14 GiB |    26.90 B | CPU        |       4 |            pp64 |          2.45 ± 0.00 |
| qwen35 27B Q2_0                |   7.14 GiB |    26.90 B | CPU        |       4 |            tg16 |          1.80 ± 0.00 |

llama-server (ctx 2048, 32 токена, thinking off):

| label | tg_tps | pp_tps | load_s |
| --- | ---: | ---: | ---: |
| 27B PTQ1_0+MTP baseline | 1.43 | 1.80 | 4.52 |
| 27B PTQ1_0+MTP kv_q8 | 1.41 | 1.70 | 4.50 |
| 27B PTQ1_0+MTP mtp1 | 1.28 | 1.60 | 4.87 |
| 27B PTQ1_0+MTP mtp2 | 1.22 | 1.70 | 4.85 |
| 27B PQ2_0 baseline | 1.78 | 3.80 | 3.67 |
| 27B Q2_0 baseline | 1.84 | 2.30 | 4.09 |

Примечание: первый прогон PQ2_0 шёл параллельно со сборкой Vulkan и дал заниженные
числа (0.55 tg / 1.4 pp); в таблице — повторный чистый прогон. Для 8 ГБ ОЗУ подходят
только PTQ1_0 (5.99 ГБ) и PTQ1_0+MTP (6.23 ГБ).
