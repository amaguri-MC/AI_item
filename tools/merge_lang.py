#!/usr/bin/env python3
"""agent/lang/*.json を全部まとめて ja_jp と en_us（中身は日本語）に書く。キー重複はエラー。"""
import json, glob, sys, os
root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
out = {}
for f in sorted(glob.glob(f"{root}/agent/lang/*.json")):
    for k, v in json.load(open(f, encoding="utf-8")).items():
        if k in out and out[k] != v: sys.exit(f"重複キー {k} ({f})")
        out[k] = v
d = f"{root}/src/core/resources/assets/oekaki/lang"; os.makedirs(d, exist_ok=True)
for n in ("ja_jp", "en_us"):
    json.dump(out, open(f"{d}/{n}.json", "w", encoding="utf-8"), ensure_ascii=False, indent=2, sort_keys=True)
print(len(out), "keys")
