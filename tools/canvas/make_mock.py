#!/usr/bin/env python3
"""お絵かき画面のモック（1280x720）を agent/tasks/T3/mock.png に描く。実装の見本。"""
import os
from PIL import Image, ImageDraw, ImageFont
root = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
F = "/usr/share/fonts/opentype/noto/NotoSansCJK-%s.ttc"
def font(sz, w="Regular"): return ImageFont.truetype(F % w, sz, index=0)
RGB = [0xF9FFFE,0xF9801D,0xC74EBD,0x3AB3DA,0xFED83D,0x80C71F,0xF38BAA,0x474F52,0x9D9D97,0x169C9C,0x8932B8,0x3C44AA,0x835432,0x5E7C16,0xB02E26,0x1D1D21]
def c(v): return ((v>>16)&255,(v>>8)&255,v&255)
W,H=1280,720
im=Image.new("RGB",(W,H),(255,248,225)); d=ImageDraw.Draw(im)
INK=(60,40,70); PINK=(255,90,150); BLUE=(40,140,255); YEL=(255,200,30); GREEN=(40,190,100)
# 背景: やさしい水玉
for y in range(0,H,48):
    for x in range((y//48%2)*24,W,48): d.ellipse((x,y,x+6,y+6),fill=(255,236,190))
# 上部タイトル（細い罫線）
d.text((40,18),"おえかき",font=font(34,"Black"),fill=PINK)
d.text((190,30),"32 x 32 のドット絵を描こう",font=font(18),fill=INK)
d.line((40,68,W-40,68),fill=INK,width=2)
# 鑑定ステータス（上部中央）
d.text((W//2-110,76),"鑑定中 . . .",font=font(22,"Bold"),fill=BLUE)
# キャンバス 32x32 @ cell 14 = 448
cs=14;S=32*cs;cx=(W-S)//2;cy=120
for y in range(32):
    for x in range(32):
        col=(255,255,255) if (x+y)%2==0 else (238,238,238)
        d.rectangle((cx+x*cs,cy+y*cs,cx+x*cs+cs-1,cy+y*cs+cs-1),fill=col)
# サンプル絵（剣）
sword={}
for i in range(14): sword[(8+i,22-i)]=8;sword[(9+i,22-i)]=0
for i in range(5): sword[(6+i,22-0+i-5)]=12
for k,v in sword.items():
    x,y=k
    if 0<=x<32 and 0<=y<32: d.rectangle((cx+x*cs,cy+y*cs,cx+x*cs+cs-1,cy+y*cs+cs-1),fill=c(RGB[v]))
for i in range(33):
    d.line((cx+i*cs,cy,cx+i*cs,cy+S),fill=(0,0,0,40) if i%8 else (120,100,140),width=1)
    d.line((cx,cy+i*cs,cx+S,cy+i*cs),fill=(215,215,215) if i%8 else (120,100,140),width=1)
d.rectangle((cx-2,cy-2,cx+S+2,cy+S+2),outline=INK,width=2)
# 左: 道具（文字中心・細い下線）
lx=cx-250
d.text((lx,cy),"どうぐ",font=font(16,"Bold"),fill=(140,110,160))
tools=[("ペン","P"),("消しゴム","E"),("塗りつぶし","F"),("スポイト","I"),("直線","L")]
for i,(n,k) in enumerate(tools):
    y=cy+30+i*44
    if i==0: d.rectangle((lx-8,y-4,lx+196,y+34),fill=(255,226,120))
    d.rectangle((lx-8,y-4,lx-3,y+34),fill=PINK if i==0 else (230,210,170))
    d.text((lx+10,y+2),n,font=font(22,"Bold" if i==0 else "Regular"),fill=INK)
    d.text((lx+170,y+8),k,font=font(16),fill=(150,130,150))
    d.line((lx-8,y+38,lx+196,y+38),fill=(220,200,170))
y0=cy+30+5*44+16
d.text((lx,y0),"へんしゅう",font=font(16,"Bold"),fill=(140,110,160))
for i,(n,k) in enumerate([("元に戻す","Ctrl+Z"),("やり直し","Ctrl+Y"),("全消し",""),("左右反転","")]):
    y=y0+28+i*34
    d.text((lx+10,y),n,font=font(20),fill=INK); d.text((lx+130,y+4),k,font=font(14),fill=(150,130,150))
    d.line((lx-8,y+30,lx+196,y+30),fill=(220,200,170))
# 右: パレット
rx=cx+S+40
d.text((rx,cy),"いろ",font=font(16,"Bold"),fill=(140,110,160))
for i in range(16):
    gx=rx+(i%4)*52; gy=cy+30+(i//4)*52
    d.rectangle((gx,gy,gx+44,gy+44),fill=c(RGB[i]))
    locked=i not in (0,15,7,8,4)
    if locked:
        d.rectangle((gx,gy,gx+44,gy+44),fill=tuple(v//4 for v in c(RGB[i])))
        d.rectangle((gx+14,gy+22,gx+30,gy+36),fill=(210,210,210)); d.arc((gx+16,gy+10,gx+28,gy+30),180,360,fill=(210,210,210),width=3)
    if i==4: d.rectangle((gx-3,gy-3,gx+47,gy+47),outline=PINK,width=3)
d.rounded_rectangle((rx+60,cy+30+3*52+10,rx+200,cy+30+3*52+34),radius=0,fill=(40,40,50)) if False else None
d.rectangle((rx+170,cy+250,rx+400,cy+282),fill=(40,40,50)); d.text((rx+176,cy+254),"染料を手に入れると使える",font=font(16),fill=(255,255,255))
# プレビュー（等倍）
py=cy+236
d.text((rx,py),"プレビュー（等倍）",font=font(16,"Bold"),fill=(140,110,160))
d.rectangle((rx,py+26,rx+63,py+89),fill=(235,235,235)); d.rectangle((rx,py+26,rx+63,py+89),outline=INK)
# 名前ヒント
hy=py+110
d.text((rx,hy),"名前のヒント（なくてもOK）",font=font(16,"Bold"),fill=(140,110,160))
d.line((rx,hy+58,rx+208,hy+58),fill=INK,width=2); d.text((rx+2,hy+28),"ほのおのつるぎ",font=font(20),fill=INK); d.text((rx+170,hy+62),"7/32",font=font(14),fill=(150,130,150))
# 完成ボタン
by=hy+96
d.rectangle((rx,by+4,rx+208,by+56),fill=(190,60,100)); d.rectangle((rx,by,rx+208,by+52),fill=PINK)
d.text((rx+104,by+26),"完成！",font=font(28,"Black"),fill=(255,255,255),anchor="mm")
d.text((rx,by+66),"お絵かき用紙を1枚使います",font=font(14),fill=(150,130,150))
# 下部ヒント
d.line((40,H-44,W-40,H-44),fill=INK,width=2)
d.text((40,H-34),"左クリック: 描く　右クリック: 消す　ドラッグで続けて描けるよ　Esc: とじる（絵は残る）",font=font(16),fill=INK)
os.makedirs(f"{root}/agent/tasks/T3",exist_ok=True)
im.save(f"{root}/agent/tasks/T3/mock.png"); print("ok")
