#!/usr/bin/env python3
"""Prototipo: escreve .gp5 (Guitar Pro) a partir dos eventos de tablatura.
Usa PyGuitarPro (LGPL) so no prototipo; o produto final tera escritor
proprio no nucleo C++ ou dependencia compativel com GPLv3.
"""
import csv, sys
sys.path.insert(0, '/tmp/pylibs')
import guitarpro
from guitarpro import models as gp

PPQ = 480
BPM = 145
BARS = 4

def duration_from_ticks(ticks):
    # ticks -> (value, dotted): 1920=1, 960=2, 480=4, 240=8, 120=16, 60=32
    for value, t in [(1,1920),(2,960),(4,480),(8,240),(16,120),(32,60)]:
        if ticks >= t:
            return gp.Duration(value=value)
    return gp.Duration(value=32)

events = []
with open('/tmp/tab.csv') as f:
    for row in csv.reader(f):
        start, dur, pitch, string, fret, tech = row
        events.append((int(start), int(dur), int(pitch), int(string), int(fret), tech))

song = gp.Song()
song.title = 'Background JD - guitarra (seed 7906983232543112562)'
song.artist = 'Background JD'
song.tempo = BPM
track = song.tracks[0]
track.name = 'Guitarra'
track.channel.instrument = 29  # overdriven guitar
# afinação padrão (PyGuitarPro: corda 1 = mais aguda)
track.strings = [gp.GuitarString(number=i+1, value=v)
                 for i, v in enumerate([64, 59, 55, 50, 45, 40])]

# monta compassos com beats/restos na grade de semicolcheias
step = PPQ // 4
song.measureHeaders = []
track.measures = []
for bar in range(BARS):
    header = gp.MeasureHeader(number=bar+1, start=bar*4*PPQ + 960)
    header.timeSignature.numerator = 4
    header.timeSignature.denominator.value = 4
    song.measureHeaders.append(header)
    measure = gp.Measure(track, header)
    voice = measure.voices[0]
    bar_events = [e for e in events if bar*4*PPQ <= e[0] < (bar+1)*4*PPQ]
    pos = bar*4*PPQ
    for start, dur, pitch, string, fret, tech in bar_events:
        while pos < start:  # pausa
            rest_ticks = min(start - pos, PPQ)
            beat = gp.Beat(voice, duration=duration_from_ticks(rest_ticks),
                           status=gp.BeatStatus.rest)
            voice.beats.append(beat)
            pos += rest_ticks
        beat = gp.Beat(voice, duration=duration_from_ticks(dur))
        note = gp.Note(beat, value=fret, string=string+1, velocity=95)
        if tech == 'h' or tech == 'p':
            note.effect.hammer = True
        elif tech == '/':
            note.effect.slides = [gp.SlideType.shiftSlideTo]
        beat.notes.append(note)
        voice.beats.append(beat)
        pos = start + dur
    while pos < (bar+1)*4*PPQ:
        rest_ticks = min((bar+1)*4*PPQ - pos, PPQ)
        beat = gp.Beat(voice, duration=duration_from_ticks(rest_ticks),
                       status=gp.BeatStatus.rest)
        voice.beats.append(beat)
        pos += rest_ticks
    track.measures.append(measure)

out = 'prototype/exemplos/background-jd-guitarra.gp5'
guitarpro.write(song, out)
print('OK ->', out)

# rele e confere nota a nota contra o CSV
back = guitarpro.parse(out)
read = []
for measure in back.tracks[0].measures:
    for voice in measure.voices:
        for beat in voice.beats:
            for note in beat.notes:
                read.append((note.string - 1, note.value))
expected = [(e[3], e[4]) for e in events]
print('notas no arquivo:', len(read), '| esperadas:', len(expected),
      '| identicas:', read == expected)
