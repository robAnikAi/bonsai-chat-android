#!/usr/bin/env python3
"""Прототип идеи Robanik: «декомпилятор весов» + перепаковка столбиками + сжатие потока весов.

Что делает:
  1. Достаёт из GGUF поток весов главного типа (PQ2_0 = type 142, PTQ1_0 = type 143).
  2. Перепаковывает его «по столбикам» (транспонирование байтовой матрицы) с сохранением
     порядка элементов внутри столбика и проверяет обратимость (байт-в-байт).
  3. Сжимает поток: zlib-9, zstd-19, xz-6, словарь/повторы (zstd --long), дельта.
  4. Считает теоретический предел (энтропия) и скорость распаковки zstd.
"""
import argparse
import lzma
import os
import subprocess
import sys
import time
import zlib

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from gguf_weights import parse  # noqa: E402


def repack_columns(b, rows):
    """Раскладка «по столбикам»: rows строк, cols = len/rows. Порядок внутри столбика сохранён."""
    cols = len(b) // rows
    b = b[:rows * cols]
    out = bytearray(len(b))
    k = 0
    for c in range(cols):
        out[k:k + rows] = b[c::cols]
        k += rows
    return bytes(out), rows, cols


def unrepack_columns(b, rows, cols):
    out = bytearray(len(b))
    k = 0
    for c in range(cols):
        out[c::cols] = b[k:k + rows]
        k += rows
    return bytes(out)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("model")
    ap.add_argument("--type", type=int, default=0, help="ggml type id (0 = авто: самый большой)")
    ap.add_argument("--limit-mb", type=float, default=32, help="0 = все тензоры этого типа")
    ap.add_argument("--rows", type=int, default=64)
    ap.add_argument("--out-dir", default="")
    args = ap.parse_args()

    data, version, meta, tensors, data_start = parse(args.model)
    size = len(data)
    tensors_sorted = sorted(tensors, key=lambda t: t["off"])
    for i, t in enumerate(tensors_sorted):
        nxt = tensors_sorted[i + 1]["off"] if i + 1 < len(tensors_sorted) else size - data_start
        t["nbytes"] = nxt - t["off"]

    by_type = {}
    for t in tensors_sorted:
        by_type.setdefault(t["type"], []).append(t)
    tt = args.type or max(by_type, key=lambda k: sum(x["nbytes"] for x in by_type[k]))
    ts = [t for t in by_type[tt] if t["nbytes"] >= 1000]
    total = sum(t["nbytes"] for t in ts)
    cap = int(args.limit_mb * 1e6) if args.limit_mb else total
    print("model=%s type=%d tensors=%d bytes=%.3f GB (берём %.3f GB)" % (
        os.path.basename(args.model), tt, len(ts), total / 1e9, min(total, cap) / 1e9))

    stream = bytearray()
    for t in ts:
        s = data_start + t["off"]
        stream += data[s:s + t["nbytes"]]
        if len(stream) >= cap:
            break
    stream = bytes(stream[:cap])
    n = len(stream)

    import math
    cnt = [0] * 256
    for x in stream[:min(n, 8_000_000)]:
        cnt[x] += 1
    s8 = sum(cnt)
    hb = -sum((c / s8) * math.log2(c / s8) for c in cnt if c)
    print("энтропия байт: %.3f бит (предел lossless ~%.1f%% размера)" % (hb, 100 * hb / 8))

    def sz(b, name, fn):
        t0 = time.time()
        c = fn(b)
        print("  %-22s %10d байт  %6.2f%%  (%.1f с)" % (name, len(c), 100 * len(c) / len(b), time.time() - t0))
        return c

    orig_zlib = sz(stream, "zlib-9 (исходный)", lambda b: zlib.compress(b, 9))
    orig_zstd = sz(stream, "zstd-19 (исходный)", lambda b: subprocess.run(
        ["zstd", "-19", "-T4", "-q", "-c"], input=b, capture_output=True, check=True).stdout)
    orig_xz = sz(stream, "xz-6 (исходный)", lambda b: lzma.compress(b, preset=6))

    rp, rows, cols = repack_columns(stream, args.rows)
    back = unrepack_columns(rp, rows, cols)
    ok = back == stream[:rows * cols]
    print("перепаковка по столбикам (rows=%d, cols=%d): обратима=%s" % (rows, cols, ok))
    sz(rp, "zlib-9 (столбики)", lambda b: zlib.compress(b, 9))
    rp_zstd = sz(rp, "zstd-19 (столбики)", lambda b: subprocess.run(
        ["zstd", "-19", "-T4", "-q", "-c"], input=b, capture_output=True, check=True).stdout)
    rp_xz = sz(rp, "xz-6 (столбики)", lambda b: lzma.compress(b, preset=6))

    sz(stream, "zstd-19 --long=27", lambda b: subprocess.run(
        ["zstd", "-19", "--long=27", "-T4", "-q", "-c"], input=b, capture_output=True, check=True).stdout)

    m = min(n, 8_000_000)
    d = bytearray(m)
    prev = 0
    for i, x in enumerate(stream[:m]):
        d[i] = (x - prev) & 0xFF
        prev = x
    dd = bytes(d)
    sz(dd, "zlib-9 (дельта, 8МБ)", lambda b: zlib.compress(b, 9))

    if args.out_dir:
        os.makedirs(args.out_dir, exist_ok=True)
        p = os.path.join(args.out_dir, "stream.bin")
        with open(p, "wb") as f:
            f.write(stream)
        t0 = time.time()
        subprocess.run(["zstd", "-19", "-T4", "-q", "-f", p, "-o", p + ".zst"], check=True)
        enc = time.time() - t0
        csize = os.path.getsize(p + ".zst")
        t0 = time.time()
        subprocess.run(["zstd", "-d", "-q", "-f", p + ".zst", "-o", "/dev/null"], check=True)
        dec = time.time() - t0
        print("файл: %s  исходно %.1f МБ, zstd %.1f МБ (%.1f%%), сжатие %.1f с, распаковка %.1f с = %.2f ГБ/с" % (
            p, n / 1e6, csize / 1e6, 100 * csize / n, enc, dec, n / 1e9 / dec))

    print("итог: лучший lossless: исходный %.2f%% / столбики %.2f%% (zstd-19), xz столбики %.2f%%" % (
        100 * len(orig_zstd) / n, 100 * len(rp_zstd) / n, 100 * len(rp_xz) / n))


if __name__ == "__main__":
    main()
