#!/usr/bin/env python3
"""Preview fiel da interface do plugin (mesmas cores/layout do LookAndFeel)."""
from PIL import Image, ImageDraw, ImageFont
import math

W, H = 980, 680
BG, PANEL, EDGE = (11,13,18), (21,25,35), (35,42,58)
ACCENT, ACCENT2 = (34,211,238), (167,139,250)
TEXT, MUTED = (232,236,244), (139,148,167)

def font(size, bold=False):
    path = "/usr/share/fonts/truetype/dejavu/DejaVuSans%s.ttf" % ("-Bold" if bold else "")
    return ImageFont.truetype(path, size)

img = Image.new("RGB", (W, H), BG)
d = ImageDraw.Draw(img, "RGBA")
# brilho superior
for i in range(220):
    a = int(46 * (1 - i/220))
    d.line([(0, i), (W, i)], fill=ACCENT + (a//3,))

d.text((14, 12), "Background JD", font=font(30, True), fill=TEXT)
d.text((14, 52), "Seed: 7906983232543112562  (cada clique em GERAR NOVO sorteia outra)",
       font=font(12), fill=MUTED)

def button(x, y, w, label, primary=False):
    if primary:
        for i in range(w):
            t = i / w
            col = tuple(int(ACCENT[c] + (ACCENT2[c]-ACCENT[c]) * t) for c in range(3))
            d.line([(x+i, y+2), (x+i, y+34)], fill=col)
        d.rounded_rectangle([x, y, x+w, y+36], 10, outline=ACCENT2)
        d.text((x+w/2, y+18), label, font=font(14, True), fill=BG, anchor="mm")
    else:
        d.rounded_rectangle([x, y, x+w, y+36], 10, fill=PANEL, outline=EDGE)
        d.text((x+w/2, y+18), label, font=font(13), fill=TEXT, anchor="mm")

button(14, 78, 170, "GERAR NOVO", primary=True)
button(192, 78, 190, "Aplicar na mesma seed")
button(390, 78, 120, "Travar seed")
button(518, 78, 140, "Exportar MIDI")
button(666, 78, 160, "Exportar tab (.txt)")

layers = ["Melodia", "Acordes", "Baixo", "Bateria", "Preview sonoro"]
for i, name in enumerate(layers):
    x = 14 + i * 150
    d.rounded_rectangle([x, 122, x+142, 150], 8, fill=(20,42,52), outline=ACCENT)
    d.text((x+71, 136), name, font=font(12), fill=TEXT, anchor="mm")

controls = [
    ("Modo", "Backing (so a base)"), ("Bateria", "Trap"), ("Baixo", "808 trap"),
    ("Acordes", "Arpejo"), ("Melodia", "Espacada"), ("Tom", "Mi"),
    ("Escala", "Menor natural"), ("Compasso", "4/4"), ("Oitava baixo", "-1"),
    ("Oitava acordes", "-1"), ("Oitava melodia", "-1"),
]
col_w = (W - 28) // 3
for i, (label, value) in enumerate(controls):
    x = 14 + (i % 3) * col_w
    y = 162 + (i // 3) * 56
    d.text((x+6, y), label, font=font(12), fill=MUTED)
    d.rounded_rectangle([x+6, y+18, x+col_w-12, y+46], 8, fill=PANEL, outline=EDGE)
    d.text((x+14, y+32), value, font=font(13), fill=TEXT, anchor="lm")
    ax = x + col_w - 30
    d.polygon([(ax, y+29), (ax+8, y+29), (ax+4, y+35)], fill=ACCENT)

knobs = [("Complexidade", 0.35, "0.35"), ("Bass boost", 1.0, "1.00"), ("Humanizacao", 0.15, "0.15")]
for i, (label, val, txt) in enumerate(knobs):
    cx = 14 + i * col_w + col_w // 2
    cy = 162 + 4 * 56 + 44
    d.text((cx, cy-52), label, font=font(12), fill=MUTED, anchor="mm")
    r = 34
    d.ellipse([cx-r, cy-r, cx+r, cy+r], fill=PANEL, outline=EDGE, width=2)
    start, end = 135, 135 + val * 270
    for a in range(int(start), int(end)):
        t = (a - start) / 270
        col = tuple(int(ACCENT[c] + (ACCENT2[c]-ACCENT[c]) * t) for c in range(3))
        rad = math.radians(a)
        d.ellipse([cx + (r-4)*math.cos(rad)-2, cy + (r-4)*math.sin(rad)-2,
                   cx + (r-4)*math.cos(rad)+2, cy + (r-4)*math.sin(rad)+2], fill=col)
    rad = math.radians(end)
    px, py = cx + (r-12)*math.cos(rad), cy + (r-12)*math.sin(rad)
    d.ellipse([px-3, py-3, px+3, py+3], fill=TEXT)
    d.text((cx, cy+r+12), txt, font=font(11), fill=MUTED, anchor="mm")

tab_y = 162 + 4 * 56 + 112
d.rounded_rectangle([14, tab_y, W-14, H-14], 10, fill=PANEL, outline=EDGE)
tab = [
    "e|------------2-----2-----------------------------|---t3-h5-h7-p5----------p3----5-----10----------|",
    "B|3--------0-----0-----0--------5--p3-p0-0--0-----|---------------------------3-----7--------------|",
    "G|---4-----------------------------------------0--|0--------------------------------------------7--|",
    "D|------2-----------------2--h5-------------------|---------------------------------------t9-9-----|",
    "A|------------------------------------------------|------------------------------------------------|",
    "E|------------------------------------------------|------------------------------------------------|",
]
mono = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf", 11)
for i, line in enumerate(tab):
    d.text((24, tab_y + 10 + i * 15), line, font=mono, fill=TEXT)

img.save("prototype/exemplos/interface-preview.png")
print("OK")
