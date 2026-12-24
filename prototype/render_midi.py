#!/usr/bin/env python3
"""Renderiza .mid gerado pelo nucleo C++ para WAV de preview."""
import struct, sys
import numpy as np
sys.path.insert(0, __file__.rsplit('/', 1)[0])
from generate import render_wav, Note

def read_varlen(data, i):
    v = 0
    while True:
        b = data[i]; i += 1
        v = (v << 7) | (b & 0x7F)
        if not b & 0x80: return v, i

def parse(path):
    data = open(path, 'rb').read()
    assert data[:4] == b'MThd'
    ntrks = struct.unpack('>H', data[10:12])[0]
    i = 14; tracks = {}; bpm = 112
    names = {0: 'Melodia', 1: 'Acordes', 2: 'Baixo', 9: 'Bateria'}
    for _ in range(ntrks):
        assert data[i:i+4] == b'MTrk'
        size = struct.unpack('>I', data[i+4:i+8])[0]
        chunk = data[i+8:i+8+size]; i += 8 + size
        tick = 0; j = 0; running = None; open_notes = {}
        while j < len(chunk):
            delta, j = read_varlen(chunk, j); tick += delta
            b = chunk[j]
            if b & 0x80:
                status = b; j += 1; running = status
            else:
                status = running
            if status == 0xFF:
                meta = chunk[j]; j += 1
                ln, j = read_varlen(chunk, j)
                payload = chunk[j:j+ln]; j += ln
                if meta == 0x51:
                    bpm = round(60_000_000 / int.from_bytes(payload, 'big'))
            elif status in (0xF0, 0xF7):
                ln, j = read_varlen(chunk, j); j += ln
            else:
                hi, ch = status & 0xF0, status & 0x0F
                if hi in (0x90, 0x80):
                    pitch, vel = chunk[j], chunk[j+1]; j += 2
                    if hi == 0x90 and vel > 0:
                        open_notes[(ch, pitch)] = (tick, vel)
                    elif (ch, pitch) in open_notes:
                        start, v = open_notes.pop((ch, pitch))
                        tracks.setdefault(names.get(ch, str(ch)), []).append(
                            Note(start, tick - start, pitch, v, ch))
                elif hi in (0xC0, 0xD0):
                    j += 1
                else:
                    j += 2
    return tracks, bpm

if __name__ == '__main__':
    import generate as g
    for mid in sys.argv[1:]:
        tracks, bpm = parse(mid)
        g.BPM = bpm
        out = mid.rsplit('.', 1)[0] + '.wav'
        render_wav(tracks, out)
        print(out, bpm, 'BPM', {k: len(v) for k, v in tracks.items()})
