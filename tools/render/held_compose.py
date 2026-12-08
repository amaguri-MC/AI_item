#!/usr/bin/env python3
"""HeldDemo.java の出力を横に並べて tools/render/held_preview.png にする。"""
import os, sys
from PIL import Image, ImageDraw
d = sys.argv[1] if len(sys.argv) > 1 else "out"
labels = ["default", "rot 45", "flip", "scale 1.5", "dx 6 dy 6"]
tiles = [Image.open(os.path.join(d, f"held_{i}.png")) for i in range(5)]
w, h = tiles[0].size
img = Image.new("RGBA", (w * 5 + 4 * 4, h + 18), (40, 40, 48, 255))
dr = ImageDraw.Draw(img)
for i, t in enumerate(tiles):
    img.alpha_composite(t, (i * (w + 4), 18))
    dr.text((i * (w + 4) + 4, 3), labels[i], fill=(255, 255, 255, 255))
out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "held_preview.png")
img.save(out); print("wrote", out)
