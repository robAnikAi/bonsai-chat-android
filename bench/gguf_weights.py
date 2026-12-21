#!/usr/bin/env python3
"""Разбор GGUF и оценка сжимаемости потока весов (идея Robanik №16).

Скрипт читает заголовок GGUF, перечисляет тензоры и типы, затем для каждого типа
берёт выборку байтов весов и измеряет:
  - энтропию байт (Шеннона) и энтропию по 2-битным символам;
  - сжатие zlib (уровень 9), zstd -19 и xz -9e;
  - сжатие с перепаковкой «по столбикам» и дельта-кодированием соседних байт.
Ничего не меняет в модели; только читает.
"""
import argparse
import math
import mmap
import os
import struct
import subprocess
import zlib

GGUF_MAGIC = b"GGUF"


class Reader:
    def __init__(self, data):
        self.d = data
        self.p = 0

    def u32(self):
        v = struct.unpack_from("<I", self.d, self.p)[0]
        self.p += 4
        return v

    def u64(self):
        v = struct.unpack_from("<Q", self.d, self.p)[0]
        self.p += 8
        return v

    def string(self):
        n = self.u64()
        s = self.d[self.p:self.p + n]
        self.p += n
        return s.decode("utf-8", "replace")

    def skip_value(self, t):
        if t in (0, 1, 7):
            self.p += 1
        elif t in (2, 3):
            self.p += 2
        elif t in (4, 5, 6):
            self.p += 4
        elif t in (10, 11, 12):
            self.p += 8
        elif t == 8:
            n = self.u64()
            self.p += n
        elif t == 9:
            et = self.u32()
            n = self.u64()
            if et == 8:
                for _ in range(n):
                    l = self.u64()
                    self.p += l
            else:
                size = {0: 1, 1: 1, 2: 2, 3: 2, 4: 4, 5: 4, 6: 4, 7: 1, 10: 8, 11: 8, 12: 8}[et]
                self.p += size * n
        else:
            raise ValueError("value type %d" % t)


def parse(path):
    with open(path, "rb") as f:
        data = mmap.mmap(f.fileno(), 0, access=mmap.ACCESS_READ)
        if data[:4] != GGUF_MAGIC:
            raise SystemExit("не GGUF: %s" % path)
        r = Reader(data)
        r.p = 4
        version = r.u32()
        n_tensors = r.u64()
        n_kv = r.u64()
        meta = {}
        for _ in range(n_kv):
            key = r.string()
            t = r.u32()
            if t == 8:
                meta[key] = r.string()
            else:
                r.skip_value(t)
        tensors = []
        for _ in range(n_tensors):
            name = r.string()
            nd = r.u32()
            dims = [r.u64() for _ in range(nd)]
            tt = r.u32()
            off = r.u64()
            tensors.append({"name": name, "dims": dims, "type": tt, "off": off})
        align = int(meta.get("general.alignment", 32)) if isinstance(meta.get("general.alignment"), int) else 32
        data_start = (r.p + align - 1) // align * align
    return data, version, meta, tensors, data_start


def entropy_bytes(b):
    if not b:
        return 0.0
    cnt = [0] * 256
    for x in b:
        cnt[x] += 1
    n = len(b)
    return -sum((c / n) * math.log2(c / n) for c in cnt if c)


def entropy_symbols(b, bits):
    mask = (1 << bits) - 1
    nb = (8 + bits - 1) // bits
    cnt = [0] * (mask + 1)
    total = 0
    for x in b:
        for k in range(nb):
            cnt[(x >> (k * bits)) & mask] += 1
        total += nb
    return -sum((c / total) * math.log2(c / total) for c in cnt if c)


def compress_sizes(b):
    out = {"zlib-9": len(zlib.compress(b, 9))}
    for name, cmd in (("zstd-19", ["zstd", "-19", "-q", "-c"]), ("xz-9e", ["xz", "-9e", "-c"])):
        try:
            out[name] = len(subprocess.run(cmd, input=b, capture_output=True, check=True).stdout)
        except Exception:
            out[name] = None
    return out


def deinterleave(b, rows, cols):
    """Транспонирование байтовой матрицы rows x cols (перепаковка «по столбикам»)."""
    if rows * cols != len(b):
        return b
    out = bytearray(len(b))
    k = 0
    for c in range(cols):
        out[k:k + rows] = b[c::cols]
        k += rows
    return bytes(out)


def delta(b):
    out = bytearray(len(b))
    prev = 0
    for i, x in enumerate(b):
        out[i] = (x - prev) & 0xFF
        prev = x
    return bytes(out)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("model")
    ap.add_argument("--sample-mb", type=float, default=64.0)
    ap.add_argument("--json", default="")
    args = ap.parse_args()

    data, version, meta, tensors, data_start = parse(args.model)
    size = len(data)
    tensors_sorted = sorted(tensors, key=lambda t: t["off"])
    for i, t in enumerate(tensors_sorted):
        nxt = tensors_sorted[i + 1]["off"] if i + 1 < len(tensors_sorted) else size - data_start
        t["nbytes"] = nxt - t["off"]

    by_type = {}
    for t in tensors_sorted:
        if t["nbytes"] > 0:
            by_type.setdefault(t["type"], []).append(t)

    arch = meta.get("general.architecture")
    print("model: %s  size=%.3f GB  gguf v%d  tensors=%d" % (
        os.path.basename(args.model), size / 1e9, version, len(tensors)))
    print("metadata: arch=%s layers=%s embd=%s" % (
        arch, meta.get("%s.block_count" % arch), meta.get("%s.embedding_length" % arch)))
    print()
    print("%-8s %6s %12s %8s %10s %9s %9s %9s %8s" % (
        "type", "count", "bytes", "share", "H(byte)", "zlib-9", "zstd-19", "xz-9e", "H(2bit)"))

    report = {"model": os.path.basename(args.model), "size": size, "types": {}}
    for tt in sorted(by_type):
        ts = by_type[tt]
        total = sum(t["nbytes"] for t in ts)
        sample = bytearray()
        limit = int(args.sample_mb * 1e6)
        big = [t for t in ts if t["nbytes"] >= 1_000_000]
        src = big if big else ts
        per = max(1, limit // max(1, len(src)))
        for t in src:
            start = data_start + t["off"]
            take = min(per, t["nbytes"])
            sample += data[start:start + take]
            if len(sample) >= limit:
                break
        sample = bytes(sample[:limit])
        hb = entropy_bytes(sample)
        comp = compress_sizes(sample)
        report["types"][str(tt)] = {"count": len(ts), "bytes": total, "sample": len(sample), "H_byte": hb}
        row = [str(tt), str(len(ts)), "%.3f GB" % (total / 1e9), "%.1f%%" % (100 * total / size),
               "%.3f" % hb]
        for k in ("zlib-9", "zstd-19", "xz-9e"):
            v = comp[k]
            row.append("%.1f%%" % (100 * v / len(sample)) if v is not None else "n/a")
            report["types"][str(tt)][k] = (v / len(sample)) if v is not None else None
        row.append("%.3f" % entropy_symbols(sample[:min(len(sample), 200000)], 2))
        print("%-8s %6s %12s %8s %10s %9s %9s %9s %8s" % tuple(row))

    main_type = max(by_type, key=lambda k: sum(t["nbytes"] for t in by_type[k]))
    ts = [t for t in by_type[main_type] if t["nbytes"] >= 1_000_000]
    print()
    print("Перепаковка/дельта на типе %d:" % main_type)
    chunk = bytearray()
    for t in ts[:8]:
        start = data_start + t["off"] + t["nbytes"] // 2
        chunk += data[start:start + 1_000_000]
    chunk = bytes(chunk)
    print("  исходно:           zlib %.1f%%" % (100 * len(zlib.compress(chunk, 9)) / len(chunk)))
    for rows in (32, 64, 128, 256):
        cols = len(chunk) // rows
        b = chunk[:rows * cols]
        di = deinterleave(b, rows, cols)
        print("  транспонирование %3d строк: zlib %.1f%%" % (
            rows, 100 * len(zlib.compress(di, 9)) / len(di)))
    d = delta(chunk)
    print("  дельта-кодирование: zlib %.1f%%" % (100 * len(zlib.compress(d, 9)) / len(d)))
    b2 = deinterleave(chunk[:64 * (len(chunk) // 64)], 64, len(chunk) // 64)
    d2 = delta(b2)
    print("  транспонирование 64 + дельта: zlib %.1f%%" % (100 * len(zlib.compress(d2, 9)) / len(d2)))

    cnt = [0] * 256
    for x in chunk[:1_000_000]:
        cnt[x] += 1
    top = sorted(range(256), key=lambda i: -cnt[i])[:8]
    print("  топ-8 байт (тип %d): %s" % (main_type, ", ".join("0x%02X:%.1f%%" % (i, 100 * cnt[i] / 1_000_000) for i in top)))

    report["main_type"] = main_type
    report["repack"] = {"zlib_orig": len(zlib.compress(chunk, 9)) / len(chunk),
                        "delta_zlib": len(zlib.compress(d, 9)) / len(chunk)}
    if args.json:
        import json
        with open(args.json, "w") as f:
            json.dump(report, f, indent=1)


if __name__ == "__main__":
    main()
