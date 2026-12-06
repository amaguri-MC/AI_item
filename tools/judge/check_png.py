#!/usr/bin/env python3
"""JudgeTest が書いた PNG を PIL で読み、256x256・色一致を確かめる。"""
import sys
from PIL import Image
d = sys.argv[1]
RGB = [0xF9FFFE,0xF9801D,0xC74EBD,0x3AB3DA,0xFED83D,0x80C71F,0xF38BAA,0x474F52,0x9D9D97,0x169C9C,0x8932B8,0x3C44AA,0x835432,0x5E7C16,0xB02E26,0x1D1D21]
im = Image.open(f"{d}/test.png"); im.load()
assert im.size == (256, 256), im.size
assert im.mode == "RGB", im.mode
raw = open(f"{d}/test.raw", "rb").read()
bad = 0
for y in range(256):
    for x in range(256):
        v = raw[(y // 8) * 32 + x // 8]
        v = v - 256 if v > 127 else v
        r, g, b = im.getpixel((x, y))
        c = (r << 16) | (g << 8) | b
        if v >= 0:
            if c != RGB[v]: bad += 1
        elif c not in (0xD8D8D8, 0xC8C8C8): bad += 1
print("PNG 256x256 OK, mismatches:", bad)
if bad: sys.exit(1)

# ARGB 版
im = Image.open(f"{d}/test_argb.png"); im.load()
assert im.size == (256, 256) and im.mode == "RGB"
vals = [int(x) for x in open(f"{d}/test_argb.txt").read().split()]
bad = 0
for y in range(256):
    for x in range(256):
        v = vals[(y // 8) * 32 + x // 8]
        c = (lambda p: (p[0] << 16) | (p[1] << 8) | p[2])(im.getpixel((x, y)))
        if (v >> 24) >= 128:
            if c != v & 0xFFFFFF: bad += 1
        elif c not in (0xD8D8D8, 0xC8C8C8): bad += 1
print("ARGB PNG OK, mismatches:", bad)
if bad: sys.exit(1)

# 防具の展開図: 面の位置は ArmorSlot と同じ式で再現して、色一致を確かめる
import re
def faces(slot):
    out = []
    def box(part, u, v, w, h, dd):
        u, v, w, h, dd = u*2, v*2, w*2, h*2, dd*2
        out.extend([(u+dd, v, w, dd), (u+dd+w, v, w, dd), (u, v+dd, dd, h), (u+dd, v+dd, w, h), (u+dd+w, v+dd, dd, h), (u+dd+w+dd, v+dd, w, h)])
    if slot == "HEAD": box("頭", 0, 0, 8, 8, 8)
    elif slot == "CHEST": box("体", 16, 16, 8, 12, 4); box("腕", 40, 16, 4, 12, 4)
    elif slot == "LEGS": box("腰", 16, 16, 8, 12, 4); box("脚", 0, 16, 4, 12, 4)
    else: box("足", 0, 16, 4, 12, 4)
    return out
GAP, S = 16, 4
for slot in ("HEAD", "CHEST", "LEGS", "FEET"):
    im = Image.open(f"{d}/armor_{slot}.png"); im.load()
    argb = [int(x) & 0xFFFFFFFF for x in open(f"{d}/armor_{slot}.txt").read().strip("[]\n ").split(",")]
    fs = faces(slot)
    xs = sorted({f[0] for f in fs}); ys = sorted({f[1] for f in fs})
    minx, miny = min(xs), min(ys)
    bad = 0
    for (fx, fy, fw, fh) in fs:
        ox = (fx - minx) * S + xs.index(fx) * GAP + GAP
        oy = (fy - miny) * S + ys.index(fy) * GAP + GAP
        for y in range(fh * S):
            for x in range(fw * S):
                v = argb[(fy + y // S) * 128 + fx + x // S]
                r, g, b = im.getpixel((ox + x, oy + y)); c = (r << 16) | (g << 8) | b
                if (v >> 24) >= 128:
                    if c != v & 0xFFFFFF: bad += 1
                elif c not in (0xD8D8D8, 0xC8C8C8): bad += 1
    # 隙間（左上の角）は暗いグレー
    if im.getpixel((0, 0)) != (0x30, 0x30, 0x30): bad += 1
    print(f"armor {slot} {im.size} OK, mismatches:", bad)
    if bad: sys.exit(1)
