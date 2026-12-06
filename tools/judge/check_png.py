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
sys.exit(1 if bad else 0)
