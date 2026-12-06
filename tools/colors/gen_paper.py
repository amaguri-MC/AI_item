#!/usr/bin/env python3
"""お絵かき用紙のテクスチャ 16x16。羊皮紙に虹色の筆跡。縁は黒一色にせず、隣の色を暗くした色相にする。"""
import os, zlib, struct
root = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
out = f"{root}/src/colors/main/resources/assets/oekaki/textures/item/magic_paper.png"
W = H = 16
img = [[(0, 0, 0, 0)] * W for _ in range(H)]
def dark(c, k=0.62): return (int(c[0]*k), int(c[1]*k*0.97), int(c[2]*k*0.9), 255)
PAPER = (0xF1, 0xE2, 0xB8, 255); PAPER2 = (0xE6, 0xD3, 0xA0, 255); SHADE = (0xD2, 0xBB, 0x84, 255)
# 紙本体（右上の角を折る）
x0, x1, y0, y1 = 3, 12, 1, 14
for y in range(y0, y1 + 1):
    for x in range(x0, x1 + 1):
        if x - x1 + (y0 - y) > -3 and x > x1 - 3 and y < y0 + 3 and (x - (x1 - 3)) > (y - y0): continue  # 切り欠き
        img[y][x] = PAPER if (x + y) % 5 else PAPER2
for y in range(y0 + 1, y1): img[y][x0 + 1] = PAPER2
# 折り返し
for i in range(3):
    for j in range(3 - i):
        pass
fold = [(x1 - 2, y0), (x1 - 2, y0 + 1), (x1 - 1, y0 + 1), (x1 - 2, y0 + 2), (x1 - 1, y0 + 2), (x1, y0 + 2)]
for x, y in fold: img[y][x] = SHADE
# 虹色の筆跡
rain = [(0xE0, 0x3C, 0x3C), (0xF2, 0x8C, 0x28), (0xF2, 0xD8, 0x30), (0x4C, 0xB8, 0x3C), (0x38, 0x9C, 0xE0), (0x8A, 0x4C, 0xC8)]
pts = []
for i, c in enumerate(rain):
    y = 4 + i
    for x in range(5, 11):
        yy = y + (1 if (x + i) % 4 in (2, 3) else 0)
        if 0 <= yy <= y1 - 1 and img[yy][x][3]: img[yy][x] = c + (255,)
# 縁取り: 紙の外周を、隣の紙色を暗くした色（黒にしない）で
base = [[img[y][x] for x in range(W)] for y in range(H)]
for y in range(H):
    for x in range(W):
        if base[y][x][3]: continue
        for dx, dy in ((1,0),(-1,0),(0,1),(0,-1)):
            nx, ny = x + dx, y + dy
            if 0 <= nx < W and 0 <= ny < H and base[ny][nx][3]:
                img[y][x] = dark(base[ny][nx], 0.55 if dy >= 0 and dx >= 0 else 0.7); break
# 筆跡の端に近い縁は紙色由来のまま。四隅の補間
def png(path):
    raw = b"".join(b"\x00" + bytes(v for p in row for v in p) for row in img)
    def ch(t, d): return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    open(path, "wb").write(b"\x89PNG\r\n\x1a\n" + ch(b"IHDR", struct.pack(">IIBBBBB", W, H, 8, 6, 0, 0, 0)) + ch(b"IDAT", zlib.compress(raw, 9)) + ch(b"IEND", b""))
png(out); print(out)
