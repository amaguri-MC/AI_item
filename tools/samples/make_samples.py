#!/usr/bin/env python3
"""ランク見本（D〜S）の剣ドット絵を作る。  python3 make_samples.py

出力（このファイルと同じフォルダ）:
  D.png C.png B.png A.png S.png S_free.png  … 各 32x32
  compare.png                              … 1px=10px に拡大して横に並べ、日本語の説明付き

S の絵（MASTER）を 1 マスずつ手で置き、A・B・C はそこから描き込みを減らして作る（同じ剣で比べるため）。
D〜A と S は染料16色（src/core/.../Palette.java の RGB）だけ。S_free は自由な色。
光は左上から。

MASTER の文字:
  刃   O=縁(光側) X=縁(影側) w=光の点 1=明 2=中 3=暗 4=さらに暗 c=映り込み(空の色)
  金具 K=縁(光側) Q=縁(影側) W=光の点 y=明 Y=中 G=暗 H=さらに暗
  握り L=縁(光側) M=縁(影側) r=明 R=中 q=暗 Z=さらに暗
  宝石 e=光の点 b=明 B=中 n=暗
"""
import os
from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
N = 32


def hx(v):
    return ((v >> 16) & 255, (v >> 8) & 255, v & 255, 255)


# Palette.java の RGB（バニラ染料）
DYE = {
    "white": hx(0xF9FFFE), "orange": hx(0xF9801D), "magenta": hx(0xC74EBD), "light_blue": hx(0x3AB3DA),
    "yellow": hx(0xFED83D), "lime": hx(0x80C71F), "pink": hx(0xF38BAA), "gray": hx(0x474F52),
    "light_gray": hx(0x9D9D97), "cyan": hx(0x169C9C), "purple": hx(0x8932B8), "blue": hx(0x3C44AA),
    "brown": hx(0x835432), "green": hx(0x5E7C16), "red": hx(0xB02E26), "black": hx(0x1D1D21),
}
DYE_SET = set(DYE.values())

# ---------------------------------------------------------------- S の絵（手で置いた 32x32）
MASTER = [
    "................................",
    ".............................OX.",
    "..........................OO2wX.",
    ".........................O1122X.",
    "........................O11w23X.",
    ".......................O11223X..",
    "......................Ocw223X...",
    ".....................O23w13X....",
    "....................O11332X.....",
    "...................O11223X......",
    "..................O11223X.......",
    ".........KKK.....O11223X........",
    "........KyWYQ...O11223X.........",
    "........KyyyK..O11223X..........",
    "........KYGYyKO11223X...........",
    ".........QGYYy12223X............",
    "..........QGYYy233X.............",
    "...........QGYebQX..............",
    "...........LrGBnyQ..............",
    "..........LyRqGYYyQK............",
    ".........LrRGMQGYyWYQ...........",
    "........LyRqM..QGYYGQ...........",
    "......KKrRGM....QGGHQ...........",
    ".....KyyYqM......QQQ............",
    "....KyebYQ......................",
    "....KYBnGQ......................",
    ".....QGGQ.......................",
    "......QQ........................",
    "................................",
    "................................",
    "................................",
    "................................",
]
BLADE, GOLD, GRIP, GEM = set("OXw1234c"), set("KQWyYGH"), set("LMrRqZ"), set("ebBn")
OUTL = set("OXKQLM")


def grid(rows):
    return [list(r) for r in rows]


def blade_rows(g, pattern):
    """刃の 4〜15 行目（縁の内側 5 マス）を pattern で塗り直す。"""
    for y in range(4, 16):
        x0 = 28 - y
        for i, c in enumerate(pattern):
            g[y][x0 + 1 + i] = c


def level_A():
    """S から: 樋・映り込み・宝石・巻き革の段差を外す（光の向き・ハイライト・つばの飾り・色の縁は残す）。"""
    g = grid(MASTER)
    blade_rows(g, "11123")
    g[2][28:30] = list("11")
    g[3][26:30] = list("1112")
    g[16][15:18] = list("223")
    g[4][27] = "w"
    # 宝石 → 金の鋲（つば中央・柄頭）
    for y in range(N):
        for x in range(N):
            g[y][x] = {"e": "W", "b": "y", "B": "Y", "n": "G", "Z": "q"}.get(g[y][x], g[y][x])
    # 握りは素直な 3 段（明・中・暗）。金の紐は外す
    for (x, y), c in {(11, 19): "r", (12, 20): "q", (9, 21): "r", (10, 22): "q"}.items():
        g[y][x] = c
    return g


def level_B():
    """A から: 光の点・飾りを外し、刃もつばも中央が明るい“まくら塗り”（光の向きがそろっていない）。"""
    g = level_A()
    blade_rows(g, "32123")
    g[3][26:30] = list("2123")
    g[2][28:30] = list("11")
    g[16][15:18] = list("123")
    for y in range(N):
        for x in range(N):
            g[y][x] = {"w": "1", "W": "y", "H": "G"}.get(g[y][x], g[y][x])
    for (x, y), c in {(12, 14): "Y", (13, 15): "Y", (14, 16): "Y", (16, 18): "Y", (17, 19): "Y",
                      (11, 15): "y", (12, 16): "y", (14, 18): "y", (15, 19): "y", (16, 20): "y",
                      (13, 17): "y", (14, 17): "y", (15, 17): "Y", (13, 18): "Y", (15, 18): "y"}.items():
        g[y][x] = c
    return g


def paint(g, colors):
    img = [[None] * N for _ in range(N)]
    for y in range(N):
        for x in range(N):
            c = g[y][x]
            if c != "." and colors.get(c) is not None:
                img[y][x] = colors[c]
    return img


def to_png(img, name):
    im = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    for y in range(N):
        for x in range(N):
            if img[y][x] is not None:
                im.putpixel((x, y), img[y][x])
    im.save(os.path.join(HERE, name))
    return im


# ---------------------------------------------------------------- D: 1色の雑な線
def rank_D():
    img = [[None] * N for _ in range(N)]
    c = DYE["gray"]
    pts = []

    def line(x0, y0, x1, y1):
        dx, dy = abs(x1 - x0), -abs(y1 - y0)
        sx, sy = (1 if x0 < x1 else -1), (1 if y0 < y1 else -1)
        err = dx + dy
        while True:
            pts.append((x0, y0))
            if x0 == x1 and y0 == y1:
                break
            e2 = 2 * err
            if e2 >= dy:
                err += dy
                x0 += sx
            if e2 <= dx:
                err += dx
                y0 += sy

    # 刃（左右の線の角度がそろっていない）
    line(14, 14, 27, 2)
    line(27, 2, 30, 1)
    line(30, 1, 29, 5)
    line(29, 5, 17, 17)
    # つば（ゆがんだ棒）
    line(9, 12, 19, 21)
    line(9, 12, 10, 11)
    line(11, 15, 18, 23)
    line(19, 21, 18, 23)
    # 握り
    line(12, 18, 7, 23)
    line(13, 20, 9, 24)
    # 柄頭（丸のつもり）
    line(7, 23, 4, 24)
    line(4, 24, 5, 27)
    line(5, 27, 9, 25)
    # 余計な点・はみ出し
    pts += [(21, 11), (24, 4), (16, 13), (8, 15), (21, 19), (3, 22), (26, 8), (11, 22)]
    for x, y in pts:
        if 0 <= x < N and 0 <= y < N:
            img[y][x] = c
    return img


# ---------------------------------------------------------------- C: 形は分かる・2色ベタ（縁なし）
def rank_C():
    cols = {k: DYE["light_gray"] for k in BLADE - OUTL}
    cols.update({k: DYE["brown"] for k in (GOLD | GRIP | GEM) - OUTL})
    return paint(level_A(), cols)


# ---------------------------------------------------------------- B: 3段の陰影・黒い縁
def rank_B():
    D = DYE
    cols = {"1": D["white"], "2": D["light_gray"], "3": D["gray"], "4": D["gray"],
            "y": D["yellow"], "Y": D["orange"], "G": D["brown"],
            "r": D["orange"], "R": D["brown"], "q": D["brown"]}
    cols.update({k: D["black"] for k in OUTL})
    return paint(level_B(), cols)


# ---------------------------------------------------------------- A: 光の向きをそろえる・ハイライト・つばの飾り・縁は隣の色の暗い色
def rank_A():
    D = DYE
    cols = {"w": D["white"], "1": D["white"], "2": D["light_gray"], "3": D["gray"], "4": D["gray"],
            "W": D["white"], "y": D["yellow"], "Y": D["orange"], "G": D["brown"], "H": D["brown"],
            "r": D["orange"], "R": D["brown"], "q": D["black"],
            "O": D["gray"], "X": D["gray"], "K": D["brown"], "Q": D["brown"], "L": D["black"], "M": D["black"]}
    return paint(level_A(), cols)


# ---------------------------------------------------------------- S（染料）: 映り込み・樋・宝石・巻き革、青と金でまとめる
def rank_S():
    D = DYE
    cols = {"w": D["white"], "1": D["white"], "2": D["light_gray"], "3": D["gray"], "4": D["black"],
            "c": D["light_blue"],
            "W": D["white"], "y": D["yellow"], "Y": D["orange"], "G": D["brown"], "H": D["black"],
            "r": D["light_blue"], "R": D["blue"], "q": D["blue"], "Z": D["black"],
            "e": D["white"], "b": D["light_blue"], "B": D["light_blue"], "n": D["blue"],
            "O": D["gray"], "X": D["black"], "K": D["brown"], "Q": D["black"], "L": D["black"], "M": D["black"]}
    return paint(grid(MASTER), cols)


# ---------------------------------------------------------------- S（自由な色）: 色相をずらした陰影（明るい色は黄み、暗い色は青み）
def rank_S_free():
    cols = {"w": hx(0xFFFFFF), "1": hx(0xE6EFF5), "2": hx(0xACBBCD), "3": hx(0x74819C), "4": hx(0x4C5573),
            "c": hx(0x9AD6F5),
            "W": hx(0xFFF8D2), "y": hx(0xFFD45A), "Y": hx(0xE3952E), "G": hx(0xA8531F), "H": hx(0x6E2E1A),
            "r": hx(0x5F86D6), "R": hx(0x3A59A8), "q": hx(0x283C7A), "Z": hx(0x1A2650),
            "e": hx(0xFFFFFF), "b": hx(0x8FE3FF), "B": hx(0x2F88E2), "n": hx(0x1F3D8C),
            "O": hx(0x3D4A66), "X": hx(0x232838), "K": hx(0x6A3416), "Q": hx(0x3C1A10),
            "L": hx(0x1E2C5C), "M": hx(0x131A36)}
    return paint(grid(MASTER), cols)


# ---------------------------------------------------------------- 比較画像
NOTES = [
    ("D", "1色の線だけ。線がガタガタで余計な点もある。"),
    ("C", "形が一目で分かる。刃と柄を2色でベタ塗り。"),
    ("B", "明・中・暗の3段と黒い縁。光の向きはばらばら。"),
    ("A", "光を左上にそろえハイライト。つばに飾り。縁は暗い同系色。"),
    ("S", "刃の映り込み・宝石・金の巻き紐。金と青で色をまとめる。"),
    ("S_free", "自由な色。明るい色は黄み、暗い色は青みに寄せる。"),
]


def font(size):
    for p in ("/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc",
              "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc"):
        if os.path.exists(p):
            return ImageFont.truetype(p, size, index=0)  # index 0 = JP
    return ImageFont.load_default()


def wrap(draw, text, f, width):
    lines, cur = [], ""
    for ch in text:
        if draw.textlength(cur + ch, font=f) > width:
            lines.append(cur)
            cur = ch
        else:
            cur += ch
    if cur:
        lines.append(cur)
    return lines


def compare(ims):
    S = 10
    cell = N * S
    pad = 24
    W = len(ims) * cell + (len(ims) + 1) * pad
    H = cell + 2 * pad + 40 + 90
    out = Image.new("RGB", (W, H), (46, 48, 56))
    d = ImageDraw.Draw(out)
    fT, fB = font(28), font(19)
    for i, (key, note) in enumerate(NOTES):
        x0 = pad + i * (cell + pad)
        y0 = pad + 40
        # 背景のチェッカー（透明を分かりやすく）
        for cy in range(N):
            for cx in range(N):
                c = (200, 206, 214) if (cx + cy) % 2 == 0 else (190, 196, 205)
                d.rectangle([x0 + cx * S, y0 + cy * S, x0 + cx * S + S - 1, y0 + cy * S + S - 1], fill=c)
        big = ims[key].resize((cell, cell), Image.NEAREST)
        out.paste(big, (x0, y0), big)
        title = {"S_free": "S（自由な色）", "S": "S（染料16色）"}.get(key, key)
        d.text((x0, pad - 4), title, font=fT, fill=(255, 255, 255))
        for j, line in enumerate(wrap(d, note, fB, cell)):
            d.text((x0, y0 + cell + 12 + j * 26), line, font=fB, fill=(230, 230, 230))
    out.save(os.path.join(HERE, "compare.png"))


def check_dye(img, name):
    bad = {img[y][x] for y in range(N) for x in range(N) if img[y][x] is not None and img[y][x] not in DYE_SET}
    assert not bad, f"{name}: 染料以外の色 {bad}"


def main():
    makers = {"D": rank_D, "C": rank_C, "B": rank_B, "A": rank_A, "S": rank_S, "S_free": rank_S_free}
    ims = {}
    for k, f in makers.items():
        img = f()
        if k != "S_free":
            check_dye(img, k)
        ims[k] = to_png(img, k + ".png")
    compare(ims)


if __name__ == "__main__":
    main()
