#!/usr/bin/env python3
"""render 担当のテクスチャ生成。FallbackDrawing.java と同じ「？」の紙（32x32）を
src/render/main/resources/assets/oekaki/textures/item/drawn_item.png に書く。
（動的テクスチャが使えないとき・モデル差し替え前の土台・壊れたときの見た目）"""
import os
from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
OUT = os.path.join(ROOT, "src/render/main/resources/assets/oekaki/textures/item/drawn_item.png")
# Palette.RGB（DyeColor 順）
RGB = [0xF9FFFE, 0xF9801D, 0xC74EBD, 0x3AB3DA, 0xFED83D, 0x80C71F, 0xF38BAA, 0x474F52,
       0x9D9D97, 0x169C9C, 0x8932B8, 0x3C44AA, 0x835432, 0x5E7C16, 0xB02E26, 0x1D1D21]
WHITE, LIGHT_GRAY, BLUE = 0, 8, 11
GLYPH = [".###.", "#...#", "....#", "...#.", "..#..", "..#..", ".....", "..#.."]

def build():
    px = [[-1] * 32 for _ in range(32)]
    for y in range(4, 28):
        for x in range(7, 25):
            edge = x in (7, 24) or y in (4, 27)
            px[y][x] = LIGHT_GRAY if edge else WHITE
    for dy in range(4):
        for dx in range(4):
            c = -1 if dx > dy else (LIGHT_GRAY if (dx == dy or dy == 3) else WHITE)
            px[4 + dy][21 + dx] = c
    for gy, row in enumerate(GLYPH):
        for gx, ch in enumerate(row):
            if ch != "#":
                continue
            for dy in range(2):
                for dx in range(2):
                    px[8 + gy * 2 + dy][11 + gx * 2 + dx] = BLUE
    return px

def main():
    img = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    for y, row in enumerate(build()):
        for x, c in enumerate(row):
            if c >= 0:
                v = RGB[c]
                img.putpixel((x, y), ((v >> 16) & 255, (v >> 8) & 255, v & 255, 255))
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    img.save(OUT)
    print("wrote", OUT)
    # 防具の層テクスチャ（透明 128x64）。着た姿は Mixin が動的テクスチャで描くので、これは Mixin が効かないときに
    # 紫黒の欠けテクスチャを出さないための保険。
    for layer in ("humanoid", "humanoid_leggings"):
        p = os.path.join(ROOT, f"src/render/main/resources/assets/oekaki/textures/entity/equipment/{layer}/drawn_armor.png")
        os.makedirs(os.path.dirname(p), exist_ok=True)
        Image.new("RGBA", (128, 64), (0, 0, 0, 0)).save(p)
        print("wrote", p)

if __name__ == "__main__":
    main()
