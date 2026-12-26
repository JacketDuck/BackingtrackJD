package com.backgroundjd.app;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Porte fiel do nucleo C++ (core/) para o app Android standalone.
 *  Mesmas regras: modos, estilos por camada, seed, registros, bass boost. */
public class Generator {
    public static final int PPQ = 480;

    public static class Note {
        public int start, dur, pitch, vel, channel, bend;
        Note(int s, int d, int p, int v, int c) { start=s; dur=d; pitch=p; vel=v; channel=c; }
    }
    public static class Track {
        public String name; public int layer; public List<Note> notes = new ArrayList<>();
        Track(String n, int l) { name=n; layer=l; }
    }
    public static class Params {
        public long seed; public int rootNote = 4, scale = 1, bpm = 152;
        public int beatsPerBar = 4, beatUnit = 4, bars = 4;
        public double complexity = 0.35, humanize = 0.08, bassBoost = 1.0;
        public int mode = 0;              // 0 Backing, 1 Full
        public int drumStyle = 0, bassStyle = 0, chordStyle = 0, melodyStyle = 0;
        public int bassOctave = -1, chordOctave = -1, melodyOctave = -1;
        public boolean[] layers = {true, true, true, true};
    }
    public static class Loop {
        public Params params; public List<Track> tracks = new ArrayList<>(); public int totalTicks;
    }
    static class Chord { int root; int[] tones; }

    /** RNG deterministico proprio (splitmix64), espelhado bit a bit no
     *  core C++: mesma seed gera as mesmas notas no Android e no plugin. */
    static class Rng {
        long state;
        Rng(long seed) { state = seed; }
        long next() {
            long z = (state += 0x9E3779B97F4A7C15L);
            z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
            z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
            return z ^ (z >>> 31);
        }
        int below(int n) { return (int) Long.remainderUnsigned(next(), n); }
        double uniform() { return (next() >>> 11) * 0x1.0p-53; }
    }

    // Padroes de bumbo por estilo (semicolcheias, -1 = vazio): a seed
    // escolhe 1 dos 5 e ele repete em todos os compassos. O baixo dos
    // grooves novos (drumStyle >= 3) segue exatamente estes hits.
    static final int[][][] KICK = {
        {{0,10,-1,-1,-1},{0,8,10,-1,-1},{0,10,14,-1,-1},{0,6,10,-1,-1},{0,7,10,-1,-1}}, // Trap
        {{0,10,-1,-1,-1},{0,10,-1,-1,-1},{0,10,-1,-1,-1},{0,10,-1,-1,-1},{0,10,-1,-1,-1}}, // Rock
        {{0,10,-1,-1,-1},{0,8,10,-1,-1},{0,10,14,-1,-1},{0,6,8,10,-1},{0,7,10,-1,-1}}, // MathRock
        {{0,6,10,-1,-1},{0,7,10,-1,-1},{0,6,10,14,-1},{0,3,6,10,-1},{0,6,11,-1,-1}}, // BossaMath
        {{0,7,10,-1,-1},{0,6,10,-1,-1},{0,7,10,14,-1},{0,3,7,10,-1},{0,10,13,-1,-1}}, // Funk
        {{0,11,-1,-1,-1},{0,7,11,-1,-1},{0,11,14,-1,-1},{0,6,11,-1,-1},{0,3,11,-1,-1}}, // Drill
        {{0,10,-1,-1,-1},{0,10,-1,-1,-1},{0,10,-1,-1,-1},{0,10,-1,-1,-1},{0,10,-1,-1,-1}}, // Lofi
    };

    static int[] scaleIntervals(int s) {
        switch (s) {
            case 0: return new int[]{0,2,4,5,7,9,11};
            case 2: return new int[]{0,2,3,5,7,8,11};
            case 3: return new int[]{0,2,3,5,7,9,10};
            case 4: return new int[]{0,1,3,5,7,8,10};
            case 5: return new int[]{0,2,4,6,7,9,11};
            case 6: return new int[]{0,2,4,5,7,9,10};
            default: return new int[]{0,2,3,5,7,8,10};
        }
    }
    static int[] progression(int scale, Rng rng) {
        int[][] pool;
        if (scale == 0 || scale == 5 || scale == 6)
            pool = new int[][]{{0,5,3,4},{0,3,5,4},{5,3,0,4},{0,4,5,3},{3,4,0,5}};
        else if (scale == 3)
            pool = new int[][]{{0,3,0,6},{0,6,3,0},{0,3,6,5},{0,4,3,6}};
        else
            pool = new int[][]{{0,5,2,6},{0,6,5,3},{0,3,5,6},{0,2,5,6},{0,5,3,6},{0,6,2,5},{0,3,6,5}};
        return pool[rng.below(pool.length)];
    }
    static Chord chordFor(int rootNote, int[] scale, int degree) {
        Chord c = new Chord();
        c.root = noteAt(rootNote, scale, degree, 36);
        c.tones = new int[5];
        int[] steps = {0,2,4,6,8};
        for (int i = 0; i < 5; i++) c.tones[i] = noteAt(rootNote, scale, degree + steps[i], 48);
        return c;
    }
    static int noteAt(int rootNote, int[] scale, int deg, int base) {
        int oct = Math.floorDiv(deg, 7), idx = Math.floorMod(deg, 7);
        return base + rootNote + scale[idx] + 12 * oct;
    }
    static int barTicks(Params p) { return PPQ * 4 * p.beatsPerBar / p.beatUnit; }

    public static Loop generate(Params p) {
        p.complexity = Math.max(0.0, Math.min(1.0, p.complexity));
        p.bars = Math.max(1, Math.min(16, p.bars));
        p.drumStyle = Math.max(0, Math.min(6, p.drumStyle));
        int[] scale = scaleIntervals(p.scale);
        Rng rng = new Rng(p.seed);
        int[] degrees = progression(p.scale, rng);
        Chord[] chords = new Chord[degrees.length];
        for (int i = 0; i < degrees.length; i++) chords[i] = chordFor(p.rootNote, scale, degrees[i]);
        Loop loop = new Loop(); loop.params = p; loop.totalTicks = barTicks(p) * p.bars;
        String[] names = {"Melodia", "Acordes", "Baixo", "Bateria"};
        for (int layer = 0; layer < 4; layer++) {
            if (!p.layers[layer]) continue;
            Track t = new Track(names[layer], layer);
            if (!(layer == 0 && p.melodyStyle == 2)) {
                Rng lr = new Rng(p.seed ^ (0x9E3779B97F4A7C15L * (layer + 1)));
                switch (layer) {
                    case 0: t.notes = genMelody(p, chords, lr); break;
                    case 1: t.notes = genChords(p, chords, lr); break;
                    case 2: t.notes = genBass(p, chords, lr); break;
                    case 3: t.notes = genDrums(p, lr); break;
                }
                humanize(t.notes, p.humanize, lr, layer == 3);
            }
            loop.tracks.add(t);
        }
        return loop;
    }
    static void humanize(List<Note> notes, double amount, Rng rng, boolean drums) {
        if (amount <= 0) return;
        int range = drums ? 6 : 60; // bateria fica na grade: so velocity
        for (Note n : notes) {
            n.start = Math.max(0, n.start + (int) Math.round((rng.below(2 * range + 1) - range) * amount));
            n.vel = Math.max(1, Math.min(127, n.vel + (int) Math.round((rng.below(61) - 30) * amount)));
        }
    }
    static List<Note> genMelody(Params p, Chord[] chords, Rng rng) {
        List<Note> notes = new ArrayList<>();
        int bt = barTicks(p);
        if (p.melodyStyle == 0 || p.mode == 0) {
            for (int bar = 0; bar < p.bars; bar++) {
                int[] tones = chords[bar % chords.length].tones;
                int hits = rng.uniform() < 0.4 + p.complexity * 0.4 ? 2 : 1;
                for (int h = 0; h < hits; h++) {
                    notes.add(new Note(bar * bt + h * (bt / 2) + (h > 0 && rng.uniform() < 0.5 ? PPQ / 2 : 0),
                            bt / 2 - 40, tones[2 + rng.below(3)] + 12 * p.melodyOctave,
                            55 + rng.below(20), 0));
                }
            }
            if (p.melodyStyle == 1 && p.bars > 0) {
                int[] tones = chords[(p.bars - 1) % chords.length].tones;
                int base = (p.bars - 1) * bt + bt - PPQ;
                for (int i = 0; i < 6; i++)
                    notes.add(new Note(base + i * (PPQ / 6), PPQ / 6,
                            tones[i % tones.length] + (i % 2 == 1 ? 12 : 0), 66 + i * 5, 0));
            }
            return notes;
        }
        int step = PPQ / 4;
        int[][] groups = {{3,3,2,3,3,2},{3,2,3,3,2,3},{2,3,3,2,3,3},{5,3,5,3,0,0},{3,5,3,5,0,0},{4,3,2,3,4,0}};
        for (int bar = 0; bar < p.bars; bar++) {
            int[] g = groups[rng.below(6)];
            int[] tones = chords[bar % chords.length].tones;
            List<Integer> pool = new ArrayList<>();
            for (int t : tones) pool.add(t);
            for (int i = 0; i < 3; i++) pool.add(tones[i] + 12);
            int pos = bar * bt, end = pos + bt, gi = 0, idx = rng.below(pool.size());
            while (pos < end) {
                int len = g[gi++ % 6];
                if (len == 0) continue;
                if (rng.uniform() < 0.18) { pos += len * step; continue; }
                for (int i = 0; i < len && pos < end; i++) {
                    if (rng.uniform() < 0.35) {
                        idx = rng.below(3) + (rng.uniform() < p.complexity ? 5 : 0);
                        idx = Math.min(idx, pool.size() - 1);
                    } else {
                        int[] deltas = {-2, -1, 1, 2};
                        idx = Math.max(0, Math.min(pool.size() - 1, idx + deltas[rng.below(4)]));
                    }
                    notes.add(new Note(pos, rng.uniform() < 0.8 ? step : step * 2, pool.get(idx),
                            i == 0 ? 78 + rng.below(35) : 58 + rng.below(35), 0));
                    pos += step;
                }
            }
        }
        return notes;
    }
    static List<Note> genChords(Params p, Chord[] chords, Rng rng) {
        List<Note> notes = new ArrayList<>();
        int bt = barTicks(p);
        for (int bar = 0; bar < p.bars; bar++) {
            int[] tones = chords[bar % chords.length].tones;
            if (p.chordStyle == 0) {
                int[][] arps = {{0,4,8,12,-1,-1},{0,6,10,-1,-1,-1},{0,4,10,12,-1,-1},{0,8,11,14,-1,-1},{2,6,10,14,-1,-1}};
                int[] arp = arps[rng.below(5)];
                for (int i = 0; i < 3; i++)
                    notes.add(new Note(bar * bt, bt - 60, tones[i] + 12 * p.chordOctave, 40, 1));
                int[] order = {0, 2, 1, 3, 2};
                for (int k = 0; k < 6; k++) {
                    if (arp[k] < 0) continue;
                    notes.add(new Note(bar * bt + arp[k] * (PPQ / 4), PPQ * 3 / 2,
                            tones[order[k % 5] % tones.length] + 12 * p.chordOctave, 62 + rng.below(16), 1));
                }
            } else if (p.chordStyle == 1) {
                int attacks = rng.uniform() < 0.35 ? 2 : 1;
                for (int a = 0; a < attacks; a++) {
                    int start = bar * bt + a * (bt / 2);
                    int dur = (attacks == 1 ? bt : bt / 2) - 60;
                    for (int i = 0; i < 4; i++)
                        notes.add(new Note(start + i * 12, dur, tones[i], 58 + rng.below(14), 1));
                }
            } else {
                int[][] stabs = {{0,6,12,-1,-1},{0,7,10,-1,-1},{3,6,11,14,-1},{0,3,8,11,-1},{6,10,14,-1,-1},{0,10,13,-1,-1}};
                int[] stab = stabs[rng.below(6)];
                List<Integer> hits = new ArrayList<>();
                for (int s : stab) if (s >= 0) hits.add(s * (PPQ / 4));
                if (rng.uniform() < p.complexity) hits.add(2 * PPQ + PPQ / 2);
                int voices = p.mode == 0 ? 3 : 4;
                for (int h : hits) {
                    if (h >= bt) continue;
                    for (int i = 0; i < voices; i++)
                        notes.add(new Note(bar * bt + h, PPQ / 2, tones[i], 52 + rng.below(19), 1));
                }
            }
        }
        return notes;
    }
    // Baixo dos grooves novos: ritmo = hits do bumbo do groove (mesmo
    // padrao da seed que a bateria usa), sempre na fundamental.
    static List<Note> genBassGroove(Params p, Chord[] chords) {
        List<Note> notes = new ArrayList<>();
        int bt = barTicks(p), step = PPQ / 4, steps = bt / step;
        // Mesmo sorteio da camada de bateria: primeiro below(5) do RNG dela.
        int[] hits = KICK[p.drumStyle][new Rng(p.seed ^ (0x9E3779B97F4A7C15L * 4)).below(5)];
        List<Integer> pattern = new ArrayList<>();
        for (int h : hits) if (h >= 0 && h < steps) pattern.add(h);
        for (int bar = 0; bar < p.bars; bar++) {
            int root = chords[bar % chords.length].root;
            for (int k = 0; k < pattern.size(); k++) {
                int gap = ((k + 1 < pattern.size() ? pattern.get(k + 1) : steps)
                        - pattern.get(k)) * step;
                Note n = new Note(bar * bt + pattern.get(k) * step, 0,
                        root + 12 * p.bassOctave, 0, 2);
                switch (p.drumStyle) {
                    case 3: // BossaMath: notas curtas e articuladas
                        n.dur = Math.min(gap, PPQ / 2) - 20;
                        n.vel = 86 + (int) (30 * p.bassBoost);
                        break;
                    case 4: // Funk: staccato
                        n.dur = Math.min(gap, PPQ / 2) - 40;
                        n.vel = 90 + (int) (30 * p.bassBoost);
                        break;
                    case 5: // Drill: grave longo, slide no ultimo hit
                        n.dur = gap - 20;
                        n.vel = 92 + (int) (35 * p.bassBoost);
                        if (k + 1 == pattern.size()) n.bend = 2;
                        break;
                    default: // Lofi: sustentado e suave
                        n.dur = gap - 40;
                        n.vel = 74 + (int) (24 * p.bassBoost);
                        break;
                }
                n.dur = Math.max(40, n.dur);
                n.vel = Math.max(1, Math.min(127, n.vel));
                notes.add(n);
            }
        }
        return notes;
    }
    static List<Note> genBass(Params p, Chord[] chords, Rng rng) {
        if (p.drumStyle >= 3) return genBassGroove(p, chords);
        List<Note> notes = new ArrayList<>();
        int bt = barTicks(p), step = PPQ / 2;
        for (int bar = 0; bar < p.bars; bar++) {
            int root = chords[bar % chords.length].root;
            if (p.bassStyle == 0) {
                int[][] hits808 = {{0,10,-1},{0,7,10},{0,11,-1},{0,6,10}};
                for (int h : hits808[bar % 4]) {
                    if (h < 0) continue;
                    notes.add(new Note(bar * bt + h * (PPQ / 4), bt * 3 / 4,
                            root + 12 * p.bassOctave, 90 + (int) (37 * p.bassBoost), 2));
                }
                if (rng.uniform() < 0.35 + p.complexity * 0.4) {
                    int nextRoot = chords[(bar + 1) % chords.length].root;
                    Note slide = new Note(bar * bt + 13 * (PPQ / 4), PPQ / 4,
                            nextRoot + 12 * p.bassOctave - 1, 88, 2);
                    slide.bend = 1;
                    notes.add(slide);
                    notes.add(new Note(bar * bt + 12 * (PPQ / 4), PPQ / 4,
                            root + 12 * p.bassOctave + 12, 84, 2));
                }
                if (rng.uniform() < 0.45)
                    notes.add(new Note(bar * bt + 14 * (PPQ / 4), PPQ / 2,
                            root + 12 * p.bassOctave + 7, 96, 2));
            } else if (p.bassStyle == 1) {
                notes.add(new Note(bar * bt, bt - 80, root, 96, 2));
                if (rng.uniform() < 0.5)
                    notes.add(new Note(bar * bt + bt / 2 + (rng.uniform() < 0.5 ? PPQ / 2 : 0),
                            bt / 4, root + (rng.uniform() < 0.5 ? 7 : 12), 82, 2));
            } else {
                int[][] patterns = {{0,-1,0,12,-1,0,7,10},{0,-1,12,-1,0,-1,10,7},
                        {0,0,-1,7,-1,12,-1,10},{0,-1,-1,12,0,-1,7,-1}};
                int[] pattern = patterns[rng.below(4)];
                int steps = bt / step;
                for (int i = 0; i < steps; i++) {
                    int off = pattern[i % 8];
                    if (off < 0 || rng.uniform() < 0.15) continue;
                    notes.add(new Note(bar * bt + i * step, step - 20, root + off, 88 + rng.below(21), 2));
                }
            }
        }
        return notes;
    }
    static List<Note> genDrums(Params p, Rng rng) {
        // Um padrao por loop, repetido: groove reconhecivel, nao aleatorio.
        List<Note> notes = new ArrayList<>();
        int bt = barTicks(p), step = PPQ / 4, steps = bt / step;
        int pat = rng.below(5);
        int[] kick = KICK[p.drumStyle][pat];
        boolean spaced = p.mode == 0 && p.complexity < 0.6;
        for (int bar = 0; bar < p.bars; bar++) {
            int base = bar * bt;
            boolean last = bar == p.bars - 1;
            boolean breathe = bar == 2 && p.bars >= 4;
            for (int i = 0; i < steps; i++) {
                int t = base + i * step;
                if (p.drumStyle == 0) {
                    if (breathe && i % 4 != 0 && i != 8) continue;
                    if (!spaced || i % 2 == 0) {
                        int accent = i % 4 == 0 ? 74 : (i % 2 == 0 ? 54 : 40);
                        notes.add(new Note(t, 60, 42, accent, 9));
                    }
                    if (i == 8) notes.add(new Note(t, 60, 38, 114, 9));
                    if (i == 14 && last) notes.add(new Note(t, 60, 46, 72, 9));
                    for (int k : kick) if (k == i) notes.add(new Note(t, 60, 36, 114, 9));
                    if (last && p.complexity > 0.6 && i == 15) {
                        notes.add(new Note(t + step / 2, 60, 42, 54, 9));
                        notes.add(new Note(t + step / 4, 60, 42, 46, 9));
                    }
                } else if (p.drumStyle == 1) {
                    if (i % 2 == 0) notes.add(new Note(t, 60, 42, i % 4 == 0 ? 62 : 50, 9));
                    if (i == 4 || i == 12) notes.add(new Note(t, 60, 38, 106, 9));
                    if (i == 0 || i == 10) notes.add(new Note(t, 60, 36, 110, 9));
                    if (i == 8 && pat % 2 == 0) notes.add(new Note(t, 60, 36, 104, 9));
                } else if (p.drumStyle == 2) {
                    if (i % 2 == 0) notes.add(new Note(t, 60, 42, i % 4 == 0 ? 66 : 52, 9));
                    if (i == 4 || i == 12) notes.add(new Note(t, 60, 38, 112, 9));
                    for (int k : kick) if (k == i) notes.add(new Note(t, 60, 36, 114, 9));
                    if (i == 14 && last) notes.add(new Note(t, 60, 46, 78, 9));
                    if (last && p.complexity > 0.6 && i == 15)
                        notes.add(new Note(t, 60, 38, 44, 9));
                } else if (p.drumStyle == 3) { // BossaMath
                    // side-stick sincopado fixo, chimbal leve em colcheias
                    if (i % 2 == 0) notes.add(new Note(t, 60, 42, i % 4 == 0 ? 38 : 30, 9));
                    if (i == 3 || i == 6 || i == 10 || i == 14)
                        notes.add(new Note(t, 60, 37, i == 6 ? 88 : 80, 9));
                    for (int k : kick) if (k == i) notes.add(new Note(t, 60, 36, 104, 9));
                    if (last && i == 14) notes.add(new Note(t, 60, 46, 56, 9));
                    if (last && i == 15) notes.add(new Note(t, 60, 37, 92, 9));
                } else if (p.drumStyle == 4) { // Funk
                    // chimbal em semicolcheias com acentos previsiveis,
                    // aberto no "e" do 4; caixa 2 e 4 + ghosts fixas
                    if (i == 14) notes.add(new Note(t, 60, 46, 64, 9));
                    else notes.add(new Note(t, 60, 42, i % 4 == 0 ? 74 : (i % 4 == 2 ? 56 : 42), 9));
                    if (i == 4 || i == 12) notes.add(new Note(t, 60, 38, 112, 9));
                    if (i == 3 || i == 7 || i == 11) notes.add(new Note(t, 60, 38, 36, 9));
                    if (i == 15 && !last) notes.add(new Note(t, 60, 38, 40, 9));
                    for (int k : kick) if (k == i) notes.add(new Note(t, 60, 36, 112, 9));
                    if (last && i == 14) notes.add(new Note(t, 60, 38, 84, 9));
                    if (last && i == 15) notes.add(new Note(t, 60, 38, 100, 9));
                } else if (p.drumStyle == 5) { // Drill
                    // esparso: caixa so no tempo 3, chimbal em colcheias;
                    // roll so no ultimo compasso e complexidade alta
                    if (i % 2 == 0) notes.add(new Note(t, 60, 42, i % 4 == 0 ? 46 : 36, 9));
                    if (i == 8) notes.add(new Note(t, 60, 38, 114, 9));
                    for (int k : kick) if (k == i) notes.add(new Note(t, 60, 36, 116, 9));
                    if (last && i == 14) notes.add(new Note(t, 60, 46, 60, 9));
                    if (last && p.complexity > 0.6 && i == 15) {
                        notes.add(new Note(t, 60, 42, 52, 9));
                        notes.add(new Note(t + step / 4, 60, 42, 50, 9));
                        notes.add(new Note(t + step / 2, 60, 42, 44, 9));
                        notes.add(new Note(t + 3 * step / 4, 60, 42, 38, 9));
                    }
                } else { // Lofi: velocities baixas, caixa 2 e 4
                    if (i % 2 == 0) notes.add(new Note(t, 60, 42, i % 4 == 0 ? 34 : 27, 9));
                    if (i == 4 || i == 12) notes.add(new Note(t, 60, 38, 82, 9));
                    for (int k : kick) if (k == i) notes.add(new Note(t, 60, 36, 88, 9));
                    if (last && i == 14) notes.add(new Note(t, 60, 46, 42, 9));
                    if (last && i == 15) notes.add(new Note(t, 60, 38, 38, 9));
                }
            }
            if (last && steps >= 16 && (p.drumStyle == 1 || p.drumStyle == 2))
                for (int i = 12; i < 16; i++)
                    notes.add(new Note(base + i * step, 60, 38, Math.min(127, 70 + i * 6), 9));
        }
        return notes;
    }

    // ---- MIDI ----
    public static byte[] midiBytes(Loop loop) { return midiBytes(loop, -1); }
    // layer: -1 completo; 0..3 so aquela camada
    public static byte[] midiBytes(Loop loop, int layer) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        List<byte[]> chunks = new ArrayList<>();
        int tempo = 60000000 / Math.max(20, loop.params.bpm);
        int denomPow = loop.params.beatUnit == 8 ? 3 : 2;
        List<int[]> meta = new ArrayList<>();
        List<byte[]> metaData = new ArrayList<>();
        meta.add(new int[]{0}); metaData.add(new byte[]{(byte)0xFF,0x51,0x03,
                (byte)(tempo>>16),(byte)(tempo>>8),(byte)tempo});
        meta.add(new int[]{0}); metaData.add(new byte[]{(byte)0xFF,0x58,0x04,
                (byte)loop.params.beatsPerBar,(byte)denomPow,0x18,0x08});
        chunks.add(trackChunk(meta, metaData));
        for (Track t : loop.tracks) {
            if (layer >= 0 && t.layer != layer) continue;
            List<int[]> ev = new ArrayList<>();
            List<byte[]> data = new ArrayList<>();
            ByteArrayOutputStream name = new ByteArrayOutputStream();
            name.write(0xFF); name.write(0x03);
            writeVarLen(name, t.name.length());
            for (char c : t.name.toCharArray()) name.write(c);
            ev.add(new int[]{0}); data.add(name.toByteArray());
            for (Note n : t.notes) {
                ev.add(new int[]{n.start});
                data.add(new byte[]{(byte)(0x90|n.channel),(byte)n.pitch,(byte)n.vel});
                if (n.bend != 0) {
                    int bend = Math.max(0, Math.min(16383, 8192 + n.bend * 4096));
                    ev.add(new int[]{n.start + n.dur / 2});
                    data.add(new byte[]{(byte)(0xE0|n.channel),(byte)(bend & 0x7F),(byte)((bend >> 7) & 0x7F)});
                    ev.add(new int[]{n.start + n.dur});
                    data.add(new byte[]{(byte)(0xE0|n.channel),0,64});
                }
                ev.add(new int[]{n.start + n.dur});
                data.add(new byte[]{(byte)(0x80|n.channel),(byte)n.pitch,0});
            }
            chunks.add(trackChunk(ev, data));
        }
        out.write('M'); out.write('T'); out.write('h'); out.write('d');
        writeU32(out, 6); writeU16(out, 1); writeU16(out, chunks.size()); writeU16(out, PPQ);
        for (byte[] c : chunks) out.write(c, 0, c.length);
        return out.toByteArray();
    }
    static byte[] trackChunk(List<int[]> ticks, List<byte[]> payloads) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < ticks.size(); i++) order.add(i);
        Collections.sort(order, (a, b) -> Integer.compare(ticks.get(a)[0], ticks.get(b)[0]));
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        int last = 0;
        for (int i : order) {
            writeVarLen(data, ticks.get(i)[0] - last);
            data.write(payloads.get(i), 0, payloads.get(i).length);
            last = ticks.get(i)[0];
        }
        writeVarLen(data, 0);
        data.write(0xFF); data.write(0x2F); data.write(0);
        ByteArrayOutputStream chunk = new ByteArrayOutputStream();
        chunk.write('M'); chunk.write('T'); chunk.write('r'); chunk.write('k');
        writeU32(chunk, data.size());
        byte[] d = data.toByteArray();
        chunk.write(d, 0, d.length);
        return chunk.toByteArray();
    }
    static void writeVarLen(ByteArrayOutputStream out, int v) {
        int[] buf = new int[4]; int n = 0;
        buf[n++] = v & 0x7F; v >>= 7;
        while (v > 0) { buf[n++] = (v & 0x7F) | 0x80; v >>= 7; }
        while (n > 0) out.write(buf[--n]);
    }
    static void writeU32(ByteArrayOutputStream out, int v) {
        out.write(v >> 24); out.write(v >> 16); out.write(v >> 8); out.write(v);
    }
    static void writeU16(ByteArrayOutputStream out, int v) { out.write(v >> 8); out.write(v); }

    // ---- Tablatura (digitação por programação dinâmica) ----
    public static String tabAscii(Loop loop) {
        int[] open = {64, 59, 55, 50, 45, 40};
        List<Note> notes = new ArrayList<>();
        for (Track t : loop.tracks) if (t.layer == 0 || t.layer == 1) notes.addAll(t.notes);
        if (notes.isEmpty()) return "(sem notas de guitarra neste loop)";
        Collections.sort(notes, (a, b) -> Integer.compare(a.start, b.start));
        int n = notes.size();
        List<List<int[]>> cands = new ArrayList<>();
        for (Note note : notes) {
            List<int[]> cs = new ArrayList<>();
            for (int s = 0; s < 6; s++) {
                int fret = note.pitch - open[s];
                if (fret >= 0 && fret <= 24) cs.add(new int[]{s, fret});
            }
            if (cs.isEmpty()) cs.add(new int[]{0, 0});
            cands.add(cs);
        }
        double[][] cost = new double[n][];
        int[][] parent = new int[n][];
        for (int i = 0; i < n; i++) {
            cost[i] = new double[cands.get(i).size()];
            parent[i] = new int[cands.get(i).size()];
            for (int j = 0; j < cands.get(i).size(); j++) {
                int[] c = cands.get(i).get(j);
                double own = c[1] * 0.05;
                if (i == 0) { cost[i][j] = own + Math.abs(c[1] - 7) * 0.2; parent[i][j] = -1; continue; }
                cost[i][j] = Double.POSITIVE_INFINITY;
                for (int k = 0; k < cands.get(i - 1).size(); k++) {
                    int[] prev = cands.get(i - 1).get(k);
                    double total = cost[i - 1][k] + Math.abs(c[1] - prev[1])
                            + Math.abs(c[0] - prev[0]) * 0.6 + own;
                    if (total < cost[i][j]) { cost[i][j] = total; parent[i][j] = k; }
                }
            }
        }
        int[] choice = new int[n];
        int best = 0;
        for (int j = 1; j < cost[n - 1].length; j++) if (cost[n - 1][j] < cost[n - 1][best]) best = j;
        choice[n - 1] = best;
        for (int i = n - 1; i > 0; i--) choice[i - 1] = parent[i][choice[i]];

        int bt = barTicks(loop.params);
        int bars = loop.params.bars;
        String[] names = {"e", "B", "G", "D", "A", "E"};
        StringBuilder sb = new StringBuilder();
        for (int s = 0; s < 6; s++) {
            sb.append(names[s]).append('|');
            for (int bar = 0; bar < bars; bar++) {
                int cols = bt / (PPQ / 4);
                String[] cells = new String[cols];
                for (int i = 0; i < cols; i++) cells[i] = "---";
                for (int i = 0; i < n; i++) {
                    int[] c = cands.get(i).get(choice[i]);
                    if (c[0] != s) continue;
                    int tick = notes.get(i).start - bar * bt;
                    if (tick < 0 || tick >= bt) continue;
                    char tech = 0;
                    if (i > 0) {
                        int dp = notes.get(i).pitch - notes.get(i - 1).pitch;
                        boolean same = c[0] == cands.get(i - 1).get(choice[i - 1])[0];
                        if (Math.abs(dp) >= 12) tech = 't';
                        else if (same && dp > 0 && dp <= 4) tech = 'h';
                        else if (same && dp < 0 && dp >= -4) tech = 'p';
                        else if (same && Math.abs(dp) > 4) tech = '/';
                    }
                    String cell = (tech != 0 ? String.valueOf(tech) : "") + c[1];
                    while (cell.length() < 3) cell += "-";
                    cells[tick / (PPQ / 4)] = cell.substring(0, 3);
                }
                for (String cell : cells) sb.append(cell);
                sb.append('|');
            }
            sb.append('\n');
        }
        return sb.toString();
    }
}
