#!/usr/bin/env python3
"""HeldDemo.java の出力（96x96 と 160x90 の 2 段 × 5 通り）を 2 倍に拡大して並べ、tools/render/held_preview.png にする。"""
import os, sys
from PIL import Image, ImageDraw
d = sys.argv[1] if len(sys.argv) > 1 else "out"
labels = ["default", "rot 45", "flip", "scale 1.5", "dx 6 dy 6"]
rows = [(96, 96), (160, 90)]
S = 2; gap = 6; head = 16
W = max(w for w, h in rows) * S
img = Image.new("RGBA", ((W + gap) * 5, sum(h * S + head + gap for w, h in rows)), (60, 60, 70, 255))
dr = ImageDraw.Draw(img)
y = 0
for (w, h) in rows:
    for i in range(5):
        t = Image.open(os.path.join(d, f"held_{w}x{h}_{i}.png")).resize((w * S, h * S), Image.NEAREST)
        x = i * (W + gap)
        dr.text((x + 2, y + 2), f"{labels[i]} ({w}x{h})", fill=(255, 255, 255, 255))
        img.alpha_composite(t, (x, y + head))
    y += h * S + head + gap
out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "held_preview.png")
img.save(out); print("wrote", out)
