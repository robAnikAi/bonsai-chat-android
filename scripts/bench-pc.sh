#!/usr/bin/env bash
# Замеры на ПК-сборщике (x86_64): llama-bench + llama-server (MTP, KV q8_0).
# Требует: собранный хост-llama.cpp в tools/build-host (scripts/build-host.sh).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
B="$ROOT/tools/build-host/bin"
M="$ROOT/tools/models"
export LD_LIBRARY_PATH="$B${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
OUT="${OUT:-$ROOT/bench/pc-results.md}"
: > "$OUT"

bench() { # $1 = model file, $2 = threads
  "$B/llama-bench" -m "$M/$1" -t "$2" -p 128 -n 32 -r "${REPS:-1}" 2>/dev/null | grep -E '^\| (qwen|model| -)' || true
}

if [ -f "$M/4B-PTQ1_0.gguf" ] && [ -f "$M/4B-PQ2_0.gguf" ] && [ -f "$M/4B-Q2_0.gguf" ]; then
  { echo "## 4B: упаковки (4 потока, llama-bench pp128 / tg32)"; echo
    for f in 4B-PTQ1_0 4B-PQ2_0 4B-Q2_0; do bench "$f.gguf" 4; done; echo; } | tee -a "$OUT"
fi

if [ -f "$M/27B-PTQ1_0-mtp.gguf" ]; then
  { echo "## 27B PTQ1_0+MTP: llama-bench (4 потока)"; echo; bench "27B-PTQ1_0-mtp.gguf" 4; echo; } | tee -a "$OUT"
  if [ -f "$M/27B-PQ2_0.gguf" ]; then { echo "## 27B PQ2_0: llama-bench (4 потока)"; echo; bench "27B-PQ2_0.gguf" 4; echo; } | tee -a "$OUT"; fi
  if [ -f "$M/27B-Q2_0.gguf" ]; then { echo "## 27B Q2_0: llama-bench (4 потока)"; echo; bench "27B-Q2_0.gguf" 4; echo; } | tee -a "$OUT"; fi
fi

# llama-server: MTP выкл/вкл + KV q8_0
if [ -f "$M/4B-PQ2_0-MTP.gguf" ]; then
  { echo "## 4B PQ2_0+MTP: llama-server (4 потока, ctx 2048, 64 токена, thinking off)"; echo
    python3 "$ROOT/bench/bench_server.py" --bin-dir "$B" --model "$M/4B-PQ2_0-MTP.gguf" \
      --label "4B PQ2_0+MTP" --threads 4 --ctx 2048 --case baseline --case kv_q8 --case mtp1 --case mtp2 --case mtp3
    echo; } | tee -a "$OUT"
fi
if [ -f "$M/27B-PTQ1_0-mtp.gguf" ]; then
  { echo "## 27B PTQ1_0+MTP: llama-server (4 потока, ctx 2048, 48 токенов, thinking off)"; echo
    python3 "$ROOT/bench/bench_server.py" --bin-dir "$B" --model "$M/27B-PTQ1_0-mtp.gguf" \
      --label "27B PTQ1_0+MTP" --threads 4 --ctx 2048 --max-tokens 48 --case baseline --case kv_q8 --case mtp2
    echo; } | tee -a "$OUT"
fi
echo "Результаты: $OUT"
