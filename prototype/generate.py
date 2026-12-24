#!/usr/bin/env python3
"""Background JD - Fase 0: prototipo do nucleo gerador (Python, descartavel).
Gera loop MIDI procedural estilo math rock/Polyphia + preview WAV simples.
O nucleo final sera C++ compartilhado; este prototipo valida a vibe musical.
"""
import random, struct, math, os
import numpy as np

PPQ = 480
BPM = 112
BARS = 4
BEATS_PER_BAR = 4

# Progressao em Mi menor: Em9 - Cmaj7 - Gadd9 - Dadd9 (i-VI-III-VII)
# (fundamental midi, notas do acorde, escala do acorde)
CHORDS = [
    (40, [52, 55, 59, 62, 66]),   # Em9:  E G B D F#
    (36, [48, 52, 55, 59, 62]),   # Cmaj9: C E G B D
    (43, [50, 55, 59, 62, 57]),   # Gadd9: G B D A
    (38, [50, 54, 57, 61, 64]),   # Dadd9: D F# A C# E
]
SCALE = [0, 2, 3, 5, 7, 8, 10]  # menor natural (relativo a Mi)
ROOT = 52  # Mi4

def scale_note(degree, octave=0):
    return ROOT + SCALE[degree % 7] + 12 * (degree // 7 + octave)

class Note:
    def __init__(self, start, dur, pitch, vel, ch):
        self.start, self.dur, self.pitch, self.vel, self.ch = start, dur, pitch, vel, ch

def gen_melody(rng, complexity):
    """Frases de tapping/arpejo em semicolcheias com respiros."""
    notes = []
    step = PPQ // 4  # semicolcheia
    for bar in range(BARS):
        chord = CHORDS[bar][1]
        # pool: notas do acorde + extensoes uma oitava acima (tapping)
        pool = chord + [n + 12 for n in chord[:3]]
        pos = bar * BEATS_PER_BAR * PPQ
        end = pos + BEATS_PER_BAR * PPQ
        # padrao ritmico: grupos de 3+3+2 semicolcheias (sincopado)
        groups = [3, 3, 2, 3, 3, 2]
        gi = 0
        idx = rng.randrange(len(pool))
        while pos < end:
            g = groups[gi % len(groups)]; gi += 1
            if rng.random() < 0.18:  # respiro
                pos += g * step
                continue
            for i in range(g):
                if pos >= end: break
                # movimento: salto de tapping ou passo no arpejo
                r = rng.random()
                if r < 0.35:
                    idx = rng.choice([0, 1, 2]) + (5 if rng.random() < complexity else 0)
                else:
                    idx = max(0, min(len(pool) - 1, idx + rng.choice([-2, -1, 1, 2])))
                pitch = pool[idx]
                vel = rng.randint(78, 112) if i == 0 else rng.randint(58, 92)
                dur = step if rng.random() < 0.8 else step * 2
                notes.append(Note(pos, dur, pitch, vel, 0))
                pos += step
    return notes

def gen_chords(rng, complexity):
    notes = []
    for bar in range(BARS):
        chord = CHORDS[bar][1][:4]
        base = bar * BEATS_PER_BAR * PPQ
        # stabs sincopados: tempo 1, contratempo do 2, tempo 4 (e variacao)
        hits = [0, PPQ + PPQ // 2, 3 * PPQ]
        if rng.random() < complexity:
            hits.append(2 * PPQ + PPQ // 2)
        for h in hits:
            for n in chord:
                notes.append(Note(base + h, PPQ // 2, n, rng.randint(52, 70), 1))
    return notes

def gen_bass(rng, complexity):
    notes = []
    step = PPQ // 2  # colcheia
    for bar in range(BARS):
        root = CHORDS[bar][0]
        base = bar * BEATS_PER_BAR * PPQ
        pattern = [0, None, 0, 12, None, 0, 7, 10]  # groove com oitava/quinta
        for i, off in enumerate(pattern):
            if off is None: continue
            if rng.random() < 0.15: continue
            notes.append(Note(base + i * step, step - 20, root + off, rng.randint(88, 108), 2))
    return notes

def gen_drums(rng, complexity):
    notes = []  # canal 9: 36 bumbo, 38 caixa, 42 chimbal fechado, 46 aberto
    step = PPQ // 4
    for bar in range(BARS):
        base = bar * BEATS_PER_BAR * PPQ
        for i in range(16):
            t = base + i * step
            if i % 2 == 0:
                notes.append(Note(t, 60, 42, rng.randint(55, 80), 9))
            if i in (4, 12):
                notes.append(Note(t, 60, 38, 112, 9))
            if i in (0, 7, 10) or (bar == BARS - 1 and i == 14):
                notes.append(Note(t, 60, 36, 115, 9))
            if i == 14 and rng.random() < complexity:
                notes.append(Note(t, 60, 46, 80, 9))
        if bar == BARS - 1:  # fill final
            for i in range(12, 16):
                notes.append(Note(base + i * step, 60, 38, 70 + i * 6, 9))
    return notes

def generate(seed, complexity=0.35):
    rng = random.Random(seed)
    return {
        "Melodia": gen_melody(rng, complexity),
        "Acordes": gen_chords(rng, complexity),
        "Baixo": gen_bass(rng, complexity),
        "Bateria": gen_drums(rng, complexity),
    }

# ---------- escrita MIDI (formato 1) ----------
def varlen(n):
    out = [n & 0x7F]; n >>= 7
    while n:
        out.append((n & 0x7F) | 0x80); n >>= 7
    return bytes(reversed(out))

def track_bytes(events):
    data = b""; last = 0
    for tick, payload in sorted(events):
        data += varlen(tick - last) + payload; last = tick
    data += varlen(0) + b"\xff\x2f\x00"
    return b"MTrk" + struct.pack(">I", len(data)) + data

def write_midi(tracks, path):
    chunks = []
    tempo = int(60_000_000 / BPM)
    meta = [(0, b"\xff\x51\x03" + tempo.to_bytes(3, "big")),
            (0, b"\xff\x58\x04\x04\x02\x18\x08")]
    chunks.append(track_bytes(meta))
    for name, notes in tracks.items():
        ev = [(0, b"\xff\x03" + varlen(len(name)) + name.encode())]
        for n in notes:
            ev.append((n.start, bytes([0x90 | n.ch, n.pitch, n.vel])))
            ev.append((n.start + n.dur, bytes([0x80 | n.ch, n.pitch, 0])))
        chunks.append(track_bytes(ev))
    header = b"MThd" + struct.pack(">IHHH", 6, 1, len(chunks), PPQ)
    with open(path, "wb") as f:
        f.write(header + b"".join(chunks))

# ---------- preview WAV (sintese simples) ----------
SR = 44100
def render_wav(tracks, path, loops=2):
    sec_per_tick = 60.0 / BPM / PPQ
    total_ticks = BARS * BEATS_PER_BAR * PPQ * loops
    buf = np.zeros(int(total_ticks * sec_per_tick * SR) + SR, dtype=np.float64)
    rng = np.random.default_rng(7)
    for name, notes in tracks.items():
        for rep in range(loops):
            offset = rep * BARS * BEATS_PER_BAR * PPQ
            for n in notes:
                t0 = int((n.start + offset) * sec_per_tick * SR)
                dur = max(0.05, n.dur * sec_per_tick)
                length = int(dur * SR * (2.2 if name != "Bateria" else 1.0))
                t = np.arange(length) / SR
                amp = n.vel / 127.0
                if name == "Bateria":
                    if n.pitch == 36:
                        sig = np.sin(2 * np.pi * (120 * np.exp(-t * 30) + 45) * t) * np.exp(-t * 18) * 0.9
                    elif n.pitch == 38:
                        sig = (rng.standard_normal(length) * 0.6 +
                               np.sin(2 * np.pi * 190 * t) * 0.4) * np.exp(-t * 28) * 0.55
                    else:
                        sig = np.diff(rng.standard_normal(length + 1)) * np.exp(-t * (60 if n.pitch == 42 else 14)) * 0.22
                    sig *= amp
                else:
                    freq = 440.0 * 2 ** ((n.pitch - 69) / 12)
                    if name == "Baixo":
                        sig = (np.sin(2 * np.pi * freq * t) * 1.15 +
                               np.sin(np.pi * freq * t) * 0.55 +
                               np.sin(4 * np.pi * freq * t) * 0.45) * np.exp(-t * min(6.0, 0.8/max(dur,0.1))) * 0.85
                    elif name == "Acordes":
                        sig = (np.sin(2 * np.pi * freq * t) +
                               np.sin(4 * np.pi * freq * t) * 0.3) * np.exp(-t * min(5.0, 1.0/max(dur,0.1))) * 0.16
                    else:  # melodia: pluck
                        sig = (np.sin(2 * np.pi * freq * t) +
                               np.sin(4 * np.pi * freq * t) * 0.45 +
                               np.sin(6 * np.pi * freq * t) * 0.18) * np.exp(-t * min(9.0, 1.5/max(dur,0.1))) * 0.34
                    sig *= amp
                end = min(len(buf), t0 + length)
                buf[t0:end] += sig[:end - t0]
    buf = np.tanh(buf * 0.9)
    pcm = (buf * 32767).astype(np.int16)
    with open(path, "wb") as f:
        f.write(b"RIFF" + struct.pack("<I", 36 + len(pcm) * 2) + b"WAVEfmt " +
                struct.pack("<IHHIIHH", 16, 1, 1, SR, SR * 2, 2, 16) +
                b"data" + struct.pack("<I", len(pcm) * 2) + pcm.tobytes())

if __name__ == "__main__":
    out = os.path.join(os.path.dirname(__file__), "exemplos")
    os.makedirs(out, exist_ok=True)
    for seed, label, comp in [(42, "simples", 0.30), (7, "medio", 0.55), (2026, "quebrado", 0.85)]:
        tracks = generate(seed, comp)
        write_midi(tracks, os.path.join(out, f"background-jd-{label}.mid"))
        render_wav(tracks, os.path.join(out, f"background-jd-{label}.wav"))
        counts = {k: len(v) for k, v in tracks.items()}
        print(label, "seed", seed, counts)
    print("OK ->", out)
