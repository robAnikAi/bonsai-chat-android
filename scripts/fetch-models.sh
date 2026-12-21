#!/usr/bin/env bash
# Скачивание моделей Ternary Bonsai для замеров на ПК.
# Модели НЕ коммитятся (см. .gitignore). После замеров удалите их: scripts/cleanup.sh
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DIR="$ROOT/tools/models"
mkdir -p "$DIR"
cd "$DIR"

HF="https://huggingface.co/prism-ml"
GET() { # $1 = url, $2 = local name
  if [ ! -s "$2" ]; then
    echo "Скачиваю $2 …"
    curl -sSL -o "$2.part" "$1" && mv "$2.part" "$2"
  else
    echo "Уже есть: $2"
  fi
}

case "${1:-small}" in
  small) # 4B: все три упаковки + MTP-файл (~4.5 ГБ)
    GET "$HF/Ternary-Bonsai-2-4B-gguf/resolve/main/Ternary-Bonsai-2-4B-PTQ1_0.gguf" 4B-PTQ1_0.gguf
    GET "$HF/Ternary-Bonsai-2-4B-gguf/resolve/main/Ternary-Bonsai-2-4B-PQ2_0.gguf" 4B-PQ2_0.gguf
    GET "$HF/Ternary-Bonsai-2-4B-gguf/resolve/main/Ternary-Bonsai-2-4B-Q2_0.gguf" 4B-Q2_0.gguf
    GET "$HF/Ternary-Bonsai-2-4B-gguf/resolve/main/Ternary-Bonsai-2-4B-PQ2_0-MTP-Q8_0.gguf" 4B-PQ2_0-MTP.gguf
    ;;
  9b) # 9B: PTQ1_0 + PQ2_0 (~4.4 ГБ)
    GET "$HF/Ternary-Bonsai-2-9B-gguf/resolve/main/Ternary-Bonsai-2-9B-PTQ1_0.gguf" 9B-PTQ1_0.gguf
    GET "$HF/Ternary-Bonsai-2-9B-gguf/resolve/main/Ternary-Bonsai-2-9B-PQ2_0.gguf" 9B-PQ2_0.gguf
    ;;
  27b-ptq1) # 27B PTQ1_0 с MTP-головой (6.23 ГБ) — целевая модель для 8 ГБ
    GET "$HF/Ternary-Bonsai-2.5-27B-GGUF/resolve/main/Ternary-Bonsai-2.5-27B-PTQ1_0-mtp.gguf" 27B-PTQ1_0-mtp.gguf
    ;;
  27b-pq2) # 27B PQ2_0 (7.25 ГБ) — для сравнения упаковок на ПК
    GET "$HF/Ternary-Bonsai-2.5-27B-GGUF/resolve/main/Ternary-Bonsai-2.5-27B-PQ2_0.gguf" 27B-PQ2_0.gguf
    ;;
  27b-q2) # 27B Q2_0 (7.67 ГБ) — для сравнения упаковок на ПК
    GET "$HF/Ternary-Bonsai-2.5-27B-GGUF/resolve/main/Ternary-Bonsai-2.5-27B-Q2_0.gguf" 27B-Q2_0.gguf
    ;;
  *) echo "Использование: $0 small|9b|27b-ptq1|27b-pq2|27b-q2"; exit 1 ;;
esac
ls -lh
df -h "$ROOT" | tail -1
