#!/usr/bin/env python3
"""Demo.java の出力（out/<部位>_<方向>.png）を 4x4 に並べて preview.png にする。"""
import os, sys
from PIL import Image, ImageDraw
d = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(os.path.abspath(__file__)), "out")
slots = ["head", "chest", "legs", "feet"]; views = ["front", "right", "back", "top"]
cell = 256; pad = 20
img = Image.new("RGBA", (cell * 4, (cell + pad) * 4), (60, 60, 70, 255))
dr = ImageDraw.Draw(img)
for r, s in enumerate(slots):
    for c, v in enumerate(views):
        tile = Image.open(os.path.join(d, f"{s}_{v}.png"))
        y = r * (cell + pad)
        img.alpha_composite(tile, (c * cell, y + pad))
        dr.text((c * cell + 4, y + 4), f"{s} / {v}", fill=(255, 255, 255, 255))
out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "preview.png")
img.save(out); print("wrote", out)
