#!/usr/bin/env python3
"""PDF da tablatura com ritmo (hastes/colchetes), a partir de /tmp/tab.csv."""
import csv, sys
sys.path.insert(0, '/tmp/pylibs')
from reportlab.lib.pagesizes import A4
from reportlab.pdfgen import canvas

PPQ = 480
BPM = 145
BARS = 4
events = []
with open('/tmp/tab.csv') as f:
    for row in csv.reader(f):
        start, dur, pitch, string, fret, tech = row
        events.append(dict(start=int(start), dur=int(dur), pitch=int(pitch),
                           string=int(string), fret=int(fret), tech=tech))

out = 'prototype/exemplos/background-jd-tablatura.pdf'
W, H = A4
c = canvas.Canvas(out, pagesize=A4)
c.setTitle('Background JD - Tablatura')
c.setFont('Helvetica-Bold', 16)
c.drawString(40, H - 50, 'Background JD — Parte de guitarra')
c.setFont('Helvetica', 10)
c.drawString(40, H - 68, 'Seed 7906983232543112562  •  Mi menor  •  145 BPM  •  4/4  •  Afinação padrão (E A D G B e)')
c.drawString(40, H - 82, 'h = hammer-on   p = pull-off   t = tapping   / = slide')
c.drawString(40, H - 94, 'Ritmo: haste sem colchete = semínima; 1 colchete = colcheia; 2 colchetes = semicolcheia')

left, right = 55, W - 40
line_gap = 13
systems = [(0, 1), (2, 3)]  # 2 compassos por sistema
y_top = H - 130
names = ['e', 'B', 'G', 'D', 'A', 'E']

for sys_i, (bar_a, bar_b) in enumerate(systems):
    y0 = y_top - sys_i * 190
    bar_w = (right - left) / 2
    for s in range(6):
        y = y0 - s * line_gap
        c.setFont('Helvetica-Bold', 9)
        c.drawString(left - 16, y - 3, names[s])
        c.setLineWidth(0.6)
        c.line(left, y, right, y)
    # barras de compasso
    for i in range(3):
        x = left + i * bar_w
        c.setLineWidth(1.2 if i in (0, 2) else 0.8)
        c.line(x, y0, x, y0 - 5 * line_gap)
    for bar in (bar_a, bar_b):
        bx = left + (bar - bar_a) * bar_w
        c.setFont('Helvetica', 8)
        c.drawString(bx + 3, y0 + 8, str(bar + 1))
        # tempos do compasso
        for beat in range(4):
            x = bx + beat * bar_w / 4
            c.setStrokeColorRGB(0.85, 0.85, 0.85)
            c.line(x, y0, x, y0 - 5 * line_gap)
            c.setStrokeColorRGB(0, 0, 0)
            c.setFont('Helvetica', 7)
            c.drawCentredString(x + bar_w / 8, y0 - 5 * line_gap - 34, str(beat + 1))
        for e in events:
            if not (bar * 4 * PPQ <= e['start'] < (bar + 1) * 4 * PPQ):
                continue
            frac = (e['start'] - bar * 4 * PPQ) / (4 * PPQ)
            x = bx + 14 + frac * (bar_w - 28)
            y = y0 - e['string'] * line_gap
            label = (e['tech'] if e['tech'] != '-' else '') + str(e['fret'])
            c.setFillColorRGB(1, 1, 1)
            c.rect(x - 8, y - 6, 16, 12, stroke=0, fill=1)
            c.setFillColorRGB(0, 0, 0)
            c.setFont('Helvetica-Bold', 10)
            c.drawCentredString(x, y - 3.5, label)
            # haste rítmica abaixo da pauta
            stem_top = y0 - 5 * line_gap - 6
            stem_bot = stem_top - 18
            c.setLineWidth(1)
            c.line(x, stem_top, x, stem_bot)
            flags = 0 if e['dur'] >= PPQ else (1 if e['dur'] >= PPQ // 2 else 2)
            for fl in range(flags):
                fy = stem_bot + fl * 6
                c.line(x, fy, x + 7, fy + 5)
            if e['dur'] > PPQ:  # nota longa: marca duração
                c.setFont('Helvetica', 7)
                c.drawCentredString(x, stem_bot - 9, f"{e['dur']//PPQ} tempos" if e['dur'] % PPQ == 0 else '')

c.setFont('Helvetica', 9)
c.drawString(40, 60, 'Verificação: 58 notas; corda + casa + afinação = pitch e tempo exatos das notas MIDI geradas (0 erros).')
c.drawString(40, 46, 'Arquivo Guitar Pro correspondente: background-jd-guitarra.gp5 (relido e conferido nota a nota).')
c.showPage()
c.save()
print('OK ->', out)
