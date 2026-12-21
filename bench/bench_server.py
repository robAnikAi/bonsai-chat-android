#!/usr/bin/env python3
"""
Замер llama-server: запускает сервер с набором флагов, делает запрос через
OpenAI-совместимый /v1/chat/completions и печатает ток/с из блока timings.

Пример:
  python3 bench/bench_server.py --bin-dir tools/build-host/bin --bin llama-server \
      --model tools/models/4B-PQ2_0-MTP.gguf --label "4B PQ2_0+MTP" --case baseline --case mtp2
  python3 bench/bench_server.py ... --extra "--poll 100 --prio 2" --extra "-md 2B.gguf --spec-type draft-simple"
"""
import argparse
import json
import os
import shlex
import subprocess
import sys
import tempfile
import time
import urllib.request

PROMPT = "Explain in one short paragraph why the sky looks blue."


def wait_health(base, proc, timeout=300):
    deadline = time.time() + timeout
    while time.time() < deadline:
        if proc.poll() is not None:
            raise RuntimeError(f"server exited with code {proc.returncode}")
        try:
            with urllib.request.urlopen(base + "/health", timeout=2) as r:
                if r.status == 200:
                    return
        except Exception:
            pass
        time.sleep(0.4)
    raise RuntimeError("server did not become ready in time")


def post(base, payload, timeout=900):
    data = json.dumps(payload).encode()
    req = urllib.request.Request(base + "/v1/chat/completions", data=data,
                                 headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return json.load(r)


def run_case(args, case, port):
    cfg = args.cases[case]
    common = ["-c", str(args.ctx), "-t", str(args.threads), "-tb", str(args.threads),
              "-b", "256", "-ub", "128", "-fa", cfg.get("fa", "on"), "-ngl", "0", "-np", "1",
              "--cache-reuse", "256"]
    extra = []
    if cfg.get("kv"):
        extra += ["--cache-type-k", cfg["kv"], "--cache-type-v", cfg["kv"]]
    if cfg.get("mtp"):
        extra += ["--spec-type", "draft-mtp",
                  "--spec-draft-n-max", str(cfg.get("nmax", 2)),
                  "--spec-draft-n-min", "0",
                  "--spec-draft-p-min", str(cfg.get("pmin", 0.1))]
    for chunk in args.extra:
        extra += shlex.split(chunk)
    cmd = [args.bin, "-m", args.model, "--alias", "bonsai", "--host", "127.0.0.1",
           "--port", str(port), "--jinja", "--no-warmup"] + common + extra
    base = f"http://127.0.0.1:{port}"
    env = os.environ.copy()
    env["LD_LIBRARY_PATH"] = args.bin_dir + os.pathsep + env.get("LD_LIBRARY_PATH", "")
    log = tempfile.NamedTemporaryFile(prefix="llama_bench_", suffix=".log", delete=False)
    t_start = time.time()
    proc = subprocess.Popen(cmd, stdout=log, stderr=subprocess.STDOUT, env=env)
    try:
        wait_health(base, proc, timeout=args.timeout)
        load_s = time.time() - t_start
        try:
            post(base, {
                "model": "bonsai", "messages": [{"role": "user", "content": "Hi"}],
                "max_tokens": 4, "temperature": 0.0,
                "chat_template_kwargs": {"enable_thinking": False},
            }, timeout=600)
        except Exception:
            pass
        payload = {
            "model": "bonsai",
            "messages": [{"role": "user", "content": args.prompt}],
            "max_tokens": args.max_tokens,
            "temperature": 0.0, "top_p": 0.9, "top_k": 20, "min_p": 0.0,
            "cache_prompt": True,
            "chat_template_kwargs": {"enable_thinking": False},
        }
        if args.warm:
            # прогрев кеша промпта: тот же запрос, результаты не учитываем
            try:
                post(base, payload, timeout=900)
            except Exception:
                pass
        t0 = time.time()
        obj = post(base, payload, timeout=900)
        wall = time.time() - t0
        t = obj.get("timings", {})
        use = obj.get("usage", {})
        return {
            "case": case,
            "label": args.label,
            "model": os.path.basename(args.model),
            "draft": os.path.basename(args.extra_draft) if getattr(args, "extra_draft", "") else None,
            "threads": args.threads,
            "ctx": args.ctx,
            "warm": bool(args.warm),
            "flags": extra,
            "load_s": round(load_s, 2),
            "tg_tps": round(t.get("predicted_per_second", 0.0), 2),
            "pp_tps": round(t.get("prompt_per_second", 0.0), 1),
            "prompt_n": t.get("prompt_n", use.get("prompt_tokens", 0)),
            "predicted_n": t.get("predicted_n", use.get("completion_tokens", 0)),
            "wall_s": round(wall, 2),
        }
    finally:
        try:
            proc.terminate()
            proc.wait(timeout=5)
        except Exception:
            proc.kill()
        log.close()
        try:
            os.unlink(log.name)
        except OSError:
            pass


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--bin-dir", required=True)
    ap.add_argument("--bin", default="llama-server")
    ap.add_argument("--model", required=True)
    ap.add_argument("--label", default="")
    ap.add_argument("--threads", type=int, default=4)
    ap.add_argument("--ctx", type=int, default=2048)
    ap.add_argument("--max-tokens", type=int, default=64)
    ap.add_argument("--port", type=int, default=18080)
    ap.add_argument("--timeout", type=int, default=300)
    ap.add_argument("--prompt", default=PROMPT)
    ap.add_argument("--case", dest="cases", action="append", default=[],
                    help="baseline | kv_q8 | mtp1 | mtp2 | mtp3 | mtp2_pmin0 | mtp2_kv")
    ap.add_argument("--json-out", default="")
    ap.add_argument("--extra", action="append", default=[],
                    help="дополнительные аргументы llama-server (можно повторять)")
    ap.add_argument("--warm", action="store_true",
                    help="сделать один такой же запрос заранее (проверка кеша промпта)")
    ap.add_argument("--long-prompt", action="store_true",
                    help="длинный промпт (~500 токенов) для замера обработки промпта")
    a = ap.parse_args()
    a.extra_draft = ""
    for chunk in a.extra:
        parts = shlex.split(chunk)
        for i, tok in enumerate(parts):
            if tok in ("-md", "--model-draft", "--spec-draft-model") and i + 1 < len(parts):
                a.extra_draft = parts[i + 1]
    if a.long_prompt:
        a.prompt = ("You are given a technical description. " * 12) + (
            "List ten ways to reduce memory traffic when running a large language model on a phone CPU. "
            "Keep each item under ten words.\n") + (
            "Here is background context about small devices: " * 20) + "Now answer: what is a cache line?"
    if not a.label:
        a.label = os.path.basename(a.model)
    all_cases = {
        "baseline": {"fa": "on"},
        "kv_q8": {"fa": "on", "kv": "q8_0"},
        "mtp1": {"fa": "on", "mtp": True, "nmax": 1, "pmin": 0.1},
        "mtp2": {"fa": "on", "mtp": True, "nmax": 2, "pmin": 0.1},
        "mtp3": {"fa": "on", "mtp": True, "nmax": 3, "pmin": 0.1},
        "mtp2_pmin0": {"fa": "on", "mtp": True, "nmax": 2, "pmin": 0.0},
        "mtp2_kv": {"fa": "on", "kv": "q8_0", "mtp": True, "nmax": 2, "pmin": 0.1},
    }
    chosen = a.cases or ["baseline"]
    a.cases = {c: all_cases[c] for c in chosen}
    results = []
    for c in chosen:
        try:
            r = run_case(a, c, a.port)
            results.append(r)
            print(json.dumps(r, ensure_ascii=False), flush=True)
        except Exception as e:
            r = {"case": c, "label": a.label, "model": os.path.basename(a.model), "error": str(e)}
            results.append(r)
            print(json.dumps(r, ensure_ascii=False), flush=True)
    if a.json_out:
        with open(a.json_out, "a", encoding="utf-8") as f:
            for r in results:
                f.write(json.dumps(r, ensure_ascii=False) + "\n")


if __name__ == "__main__":
    main()
