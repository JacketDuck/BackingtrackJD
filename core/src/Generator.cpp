#include "backgroundjd/Generator.h"
#include <algorithm>
#include <cmath>
#include <fstream>

namespace backgroundjd {
namespace {

// RNG deterministico proprio (splitmix64), espelhado bit a bit no
// Generator.java: mesma seed gera as mesmas notas no plugin e no Android.
struct Rng {
    std::uint64_t state;
    explicit Rng(std::uint64_t seed) : state(seed) {}
    std::uint64_t next() {
        std::uint64_t z = (state += 0x9E3779B97F4A7C15ULL);
        z = (z ^ (z >> 30)) * 0xBF58476D1CE4E5B9ULL;
        z = (z ^ (z >> 27)) * 0x94D049BB133111EBULL;
        return z ^ (z >> 31);
    }
    int below(int n) { return (int)(next() % (std::uint64_t)n); }
    double uniform() { return (double)(next() >> 11) * (1.0 / 9007199254740992.0); }
};

// Padroes de bumbo por estilo (semicolcheias do compasso, -1 = vazio):
// a seed escolhe 1 dos 5 e ele repete em todos os compassos. O baixo dos
// grooves novos (drumStyle >= 3) segue exatamente estes hits.
constexpr int kKickPatterns[7][5][5] = {
    // Trap
    {{0,10,-1,-1,-1}, {0,8,10,-1,-1}, {0,10,14,-1,-1},
     {0,6,10,-1,-1}, {0,7,10,-1,-1}},
    // Rock (fixo; hit extra no passo 8 quando pat e par)
    {{0,10,-1,-1,-1}, {0,10,-1,-1,-1}, {0,10,-1,-1,-1},
     {0,10,-1,-1,-1}, {0,10,-1,-1,-1}},
    // MathRock
    {{0,10,-1,-1,-1}, {0,8,10,-1,-1}, {0,10,14,-1,-1},
     {0,6,8,10,-1}, {0,7,10,-1,-1}},
    // BossaMath: bumbo sincopado ancorado no 1 e no "e" do 3
    {{0,6,10,-1,-1}, {0,7,10,-1,-1}, {0,6,10,14,-1},
     {0,3,6,10,-1}, {0,6,11,-1,-1}},
    // Funk: sincope curta em volta da caixa 2 e 4
    {{0,7,10,-1,-1}, {0,6,10,-1,-1}, {0,7,10,14,-1},
     {0,3,7,10,-1}, {0,10,13,-1,-1}},
    // Drill: esparso e deslocado (hit principal fora do tempo forte)
    {{0,11,-1,-1,-1}, {0,7,11,-1,-1}, {0,11,14,-1,-1},
     {0,6,11,-1,-1}, {0,3,11,-1,-1}},
    // Lofi: simples, sempre {0,10}
    {{0,10,-1,-1,-1}, {0,10,-1,-1,-1}, {0,10,-1,-1,-1},
     {0,10,-1,-1,-1}, {0,10,-1,-1,-1}},
};

const int* kickHits(DrumStyle style, int pat) {
    return kKickPatterns[(int)style][pat];
}

std::vector<int> scaleIntervals(Scale s) {
    switch (s) {
        case Scale::Major:         return {0,2,4,5,7,9,11};
        case Scale::NaturalMinor:  return {0,2,3,5,7,8,10};
        case Scale::HarmonicMinor: return {0,2,3,5,7,8,11};
        case Scale::Dorian:        return {0,2,3,5,7,9,10};
        case Scale::Phrygian:      return {0,1,3,5,7,8,10};
        case Scale::Lydian:        return {0,2,4,6,7,9,11};
        case Scale::Mixolydian:    return {0,2,4,5,7,9,10};
    }
    return {0,2,3,5,7,8,10};
}

// Pool de progressoes por grau da escala; a seed escolhe uma, para loops
// diferentes nao compartilharem sempre os mesmos acordes de fundo.
std::vector<int> progressionDegrees(Scale s, Rng& rng) {
    std::vector<std::vector<int>> pool;
    switch (s) {
        case Scale::Major: case Scale::Lydian: case Scale::Mixolydian:
            pool = {{0,5,3,4}, {0,3,5,4}, {5,3,0,4}, {0,4,5,3}, {3,4,0,5}};
            break;
        case Scale::Dorian:
            pool = {{0,3,0,6}, {0,6,3,0}, {0,3,6,5}, {0,4,3,6}};
            break;
        default:  // menor natural/harmonica, frigio
            pool = {{0,5,2,6}, {0,6,5,3}, {0,3,5,6}, {0,2,5,6},
                    {0,5,3,6}, {0,6,2,5}, {0,3,6,5}};
            break;
    }
    return pool[rng.below((int)pool.size())];
}

struct ChordInfo {
    int rootPitch;              // fundamental grave (baixo)
    std::vector<int> tones;     // notas do acorde (regiao media) com extensoes
};

ChordInfo chordForDegree(int rootNote, const std::vector<int>& scale, int degree) {
    auto noteAt = [&](int deg, int baseOctave) {
        // divisao com piso (igual ao Math.floorDiv/floorMod do Java)
        int oct = deg >= 0 ? deg / 7 : -((-deg + 6) / 7);
        int idx = deg - oct * 7;
        return baseOctave + rootNote + scale[idx] + 12 * oct;
    };
    ChordInfo c;
    c.rootPitch = noteAt(degree, 36);              // regiao do baixo
    // 1 3 5 7 9 do acorde na regiao media
    for (int step : {0, 2, 4, 6, 8})
        c.tones.push_back(noteAt(degree + step, 48));
    return c;
}

int ticksPerBar(const Parameters& p) {
    return kPpq * 4 * p.beatsPerBar / p.beatUnit;
}

void humanizeNotes(std::vector<Note>& notes, double amount, Rng& rng,
                   bool drums = false) {
    if (amount <= 0.0) return;
    // Bateria: groove nao pode sair da grade (max +-6 ticks); humaniza
    // praticamente so a velocity. Melodico: +-60 ticks.
    // Arredondamento floor(x+0.5), igual ao Math.round do Java.
    const int range = drums ? 6 : 60;
    for (auto& n : notes) {
        int dt = rng.below(2 * range + 1) - range;
        n.startTick = std::max(0, n.startTick + (int)std::floor(dt * amount + 0.5));
        int dv = rng.below(61) - 30;
        n.velocity = std::clamp(n.velocity + (int)std::floor(dv * amount + 0.5), 1, 127);
    }
}

std::vector<Note> genMelody(const Parameters& p, const std::vector<ChordInfo>& chords,
                            Rng& rng) {
    std::vector<Note> notes;
    if (p.melodyStyle == MelodyStyle::Sparse || p.mode == Mode::Backing) {
        // Base nao compete com a guitarra: poucas notas longas do acorde,
        // com pausas grandes entre elas.
        const int barTicks = ticksPerBar(p);
            for (int bar = 0; bar < p.bars; ++bar) {
            const auto& tones = chords[bar % (int)chords.size()].tones;
            int hits = rng.uniform() < 0.4 + p.complexity * 0.4 ? 2 : 1;
            for (int h = 0; h < hits; ++h) {
                Note n;
                n.startTick = bar * barTicks + h * (barTicks / 2) +
                              (h && rng.uniform() < 0.5 ? kPpq / 2 : 0);
                n.durationTicks = barTicks / 2 - 40;
                n.pitch = tones[2 + (rng.below(3))] + 12 * p.melodyOctave;
                n.velocity = 55 + (int)(rng.below(20));
                n.channel = 0;
                notes.push_back(n);
            }
        }
        if (p.melodyStyle == MelodyStyle::Tapping && p.bars > 0) {
            // Fill curto de tapping so no ultimo compasso, sem virar lead.
            const auto& tones = chords[(p.bars - 1) % (int)chords.size()].tones;
            int base = (p.bars - 1) * barTicks + barTicks - kPpq;
            for (int i = 0; i < 6; ++i) {
                Note n;
                n.startTick = base + i * (kPpq / 6);
                n.durationTicks = kPpq / 6;
                n.pitch = tones[i % (int)tones.size()] + (i % 2 ? 12 : 0);
                n.velocity = 66 + i * 5;
                n.channel = 0;
                notes.push_back(n);
            }
        }
        return notes;
    }
    const int step = kPpq / 4;  // semicolcheia
    const int barTicks = ticksPerBar(p);
    // Agrupamentos sincopados (soma 16 semicolcheias): deslocam os acentos
    // para fora dos tempos fortes, assinatura ritmica do math rock.
    static const int kGroupings[][6] = {
        {3,3,2,3,3,2}, {3,2,3,3,2,3}, {2,3,3,2,3,3},
        {5,3,5,3,0,0}, {3,5,3,5,0,0}, {4,3,2,3,4,0},
    };
    for (int bar = 0; bar < p.bars; ++bar) {
        const int* groups = kGroupings[rng.below(6)];
        const auto& tones = chords[bar % (int)chords.size()].tones;
        std::vector<int> pool = tones;
        for (int i = 0; i < 3 && i < (int)tones.size(); ++i) pool.push_back(tones[i] + 12);
        int pos = bar * barTicks;
        const int end = pos + barTicks;
        int gi = 0;
        int idx = (int)(rng.below((int)pool.size()));
        while (pos < end) {
            int g = groups[gi++ % 6];
            if (g == 0) continue;
            if (rng.uniform() < 0.18) { pos += g * step; continue; }  // respiro
            for (int i = 0; i < g && pos < end; ++i) {
                double r = rng.uniform();
                if (r < 0.35) {
                    idx = (int)(rng.below(3)) + (rng.uniform() < p.complexity ? 5 : 0);
                    idx = std::min(idx, (int)pool.size() - 1);
                } else {
                    int delta = std::vector<int>{-2, -1, 1, 2}[rng.below(4)];
                    idx = std::clamp(idx + delta, 0, (int)pool.size() - 1);
                }
                Note n;
                n.startTick = pos;
                n.durationTicks = (rng.uniform() < 0.8 ? step : step * 2);
                n.pitch = pool[idx];
                n.velocity = (i == 0) ? 78 + (int)(rng.below(35)) : 58 + (int)(rng.below(35));
                n.channel = 0;
                notes.push_back(n);
                pos += step;
            }
        }
    }
    return notes;
}

std::vector<Note> genChords(const Parameters& p, const std::vector<ChordInfo>& chords,
                            Rng& rng) {
    std::vector<Note> notes;
    const int barTicks = ticksPerBar(p);
    for (int bar = 0; bar < p.bars; ++bar) {
        const auto& tones = chords[bar % (int)chords.size()].tones;
        if (p.chordStyle == ChordStyle::Arpeggio) {
            // Guitarra limpa espacada: arpejo lento com pausas, notas
            // longas, sem encher o compasso.
            static const int kArp[][6] = {
                {0,4,8,12,-1,-1}, {0,6,10,-1,-1,-1}, {0,4,10,12,-1,-1},
                {0,8,11,14,-1,-1}, {2,6,10,14,-1,-1},
            };
            const int* arp = kArp[rng.below(5)];
            // Pad sustentado por baixo (synth/keys).
            for (int i = 0; i < 3 && i < (int)tones.size(); ++i) {
                Note pad;
                pad.startTick = bar * barTicks;
                pad.durationTicks = barTicks - 60;
                pad.pitch = tones[i] + 12 * p.chordOctave;
                pad.velocity = 40;
                pad.channel = 1;
                notes.push_back(pad);
            }
            int order[] = {0, 2, 1, 3, 2};
            for (int k = 0; k < 6; ++k) {
                if (arp[k] < 0) continue;
                Note n;
                n.startTick = bar * barTicks + arp[k] * (kPpq / 4);
                n.durationTicks = kPpq * 3 / 2;
                n.pitch = tones[order[k % 5] % (int)tones.size()] + 12 * p.chordOctave;
                n.velocity = 62 + (int)(rng.below(16));
                n.channel = 1;
                notes.push_back(n);
            }
            continue;
        }
        if (p.chordStyle == ChordStyle::Sustained) {
            // Acorde de fundo sustentado: nota longa ocupando o compasso,
            // com um segundo ataque suave as vezes. Pausa entre compassos.
            int attacks = rng.uniform() < 0.35 ? 2 : 1;
            for (int a = 0; a < attacks; ++a) {
                int start = bar * barTicks + a * (barTicks / 2);
                int dur = (attacks == 1 ? barTicks : barTicks / 2) - 60;
                for (int i = 0; i < 4 && i < (int)tones.size(); ++i) {
                    Note n;
                    n.startTick = start + i * 12;  // leve arpejo de entrada
                    n.durationTicks = dur;
                    n.pitch = tones[i];
                    n.velocity = 58 + (int)(rng.below(14));
                    n.channel = 1;
                    notes.push_back(n);
                }
            }
            continue;
        }
        // Padroes de stab sincopados (em semicolcheias), variando por compasso.
        static const int kStabs[][5] = {
            {0, 6, 12, -1, -1}, {0, 7, 10, -1, -1}, {3, 6, 11, 14, -1},
            {0, 3, 8, 11, -1}, {6, 10, 14, -1, -1}, {0, 10, 13, -1, -1},
        };
        const int* stab = kStabs[rng.below(6)];
        std::vector<int> hits;
        for (int i = 0; i < 5; ++i) if (stab[i] >= 0) hits.push_back(stab[i] * (kPpq / 4));
        if (rng.uniform() < p.complexity) hits.push_back(2 * kPpq + kPpq / 2);
        for (int h : hits) {
            if (h >= barTicks) continue;
            int voices = p.mode == Mode::Backing ? 3 : 4;
            for (int i = 0; i < voices && i < (int)tones.size(); ++i) {
                Note n;
                n.startTick = bar * barTicks + h;
                n.durationTicks = kPpq / 2;
                n.pitch = tones[i];
                n.velocity = 52 + (int)(rng.below(19));
                n.channel = 1;
                notes.push_back(n);
            }
        }
    }
    return notes;
}

// Baixo dos grooves novos: ritmo = hits do bumbo do groove (mesmo padrao
// da seed que a bateria usa), sempre na fundamental do acorde do compasso.
std::vector<Note> genBassGroove(const Parameters& p,
                                const std::vector<ChordInfo>& chords) {
    std::vector<Note> notes;
    const int step = kPpq / 4;
    const int barTicks = ticksPerBar(p);
    const int steps = barTicks / step;
    // Mesmo sorteio da camada de bateria: primeiro below(5) do RNG dela.
    Rng drumRng(p.seed ^ (0x9E3779B97F4A7C15ULL * 4ULL));
    const int* hits = kickHits(p.drumStyle, drumRng.below(5));
    std::vector<int> pattern;
    for (int k = 0; k < 5; ++k)
        if (hits[k] >= 0 && hits[k] < steps) pattern.push_back(hits[k]);
    for (int bar = 0; bar < p.bars; ++bar) {
        int root = chords[bar % (int)chords.size()].rootPitch;
        for (size_t k = 0; k < pattern.size(); ++k) {
            int gap = ((k + 1 < pattern.size() ? pattern[k + 1] : steps) - pattern[k]) * step;
            Note n;
            n.startTick = bar * barTicks + pattern[k] * step;
            n.pitch = root + 12 * p.bassOctave;
            n.channel = 2;
            switch (p.drumStyle) {
                case DrumStyle::BossaMath:  // notas curtas e articuladas
                    n.durationTicks = std::min(gap, kPpq / 2) - 20;
                    n.velocity = 86 + (int)(30 * p.bassBoost);
                    break;
                case DrumStyle::Funk:       // staccato
                    n.durationTicks = std::min(gap, kPpq / 2) - 40;
                    n.velocity = 90 + (int)(30 * p.bassBoost);
                    break;
                case DrumStyle::Drill:      // grave longo, slide no ultimo hit
                    n.durationTicks = gap - 20;
                    n.velocity = 92 + (int)(35 * p.bassBoost);
                    if (k + 1 == pattern.size()) n.bendSemitones = 2;
                    break;
                default:                    // Lofi: sustentado e suave
                    n.durationTicks = gap - 40;
                    n.velocity = 74 + (int)(24 * p.bassBoost);
                    break;
            }
            n.durationTicks = std::max(40, n.durationTicks);
            n.velocity = std::clamp(n.velocity, 1, 127);
            notes.push_back(n);
        }
    }
    return notes;
}

std::vector<Note> genBass(const Parameters& p, const std::vector<ChordInfo>& chords,
                          Rng& rng) {
    if ((int)p.drumStyle >= (int)DrumStyle::BossaMath)
        return genBassGroove(p, chords);
    std::vector<Note> notes;
    const int step = kPpq / 2;
    const int barTicks = ticksPerBar(p);
    static const int kPatterns[][8] = {
        {0,-1,0,12,-1,0,7,10}, {0,-1,12,-1,0,-1,10,7},
        {0,0,-1,7,-1,12,-1,10}, {0,-1,-1,12,0,-1,7,-1},
    };
    for (int bar = 0; bar < p.bars; ++bar) {
        int root = chords[bar % (int)chords.size()].rootPitch;
        if (p.bassStyle == BassStyle::Trap808) {
            // 808: fundamental grave e longa, hits travados com o bumbo,
            // slide ocasional para a quinta no fim do compasso.
            static const int k808[][3] = {{0,10,-1},{0,7,10},{0,11,-1},{0,6,10}};
            const int* hits = k808[bar % 4];
            for (int k = 0; k < 3; ++k) {
                if (hits[k] < 0) continue;
                Note n;
                n.startTick = bar * barTicks + hits[k] * (kPpq / 4);
                n.durationTicks = barTicks * 3 / 4;
                n.pitch = root + 12 * p.bassOctave;
                n.velocity = 90 + (int)(37 * p.bassBoost);
                n.channel = 2;
                notes.push_back(n);
            }
            if (rng.uniform() < 0.35 + p.complexity * 0.4) {
                // aproximacao melodica no fim do compasso (baixo tocado,
                // nao so fundamental)
                int nextRoot = chords[(bar + 1) % (int)chords.size()].rootPitch;
                Note ap;
                ap.startTick = bar * barTicks + 13 * (kPpq / 4);
                ap.durationTicks = kPpq / 4;
                ap.pitch = nextRoot + 12 * p.bassOctave - 1;
                ap.bendSemitones = 1;  // desliza ate a fundamental seguinte
                ap.velocity = 88;
                ap.channel = 2;
                notes.push_back(ap);
                Note oc;
                oc.startTick = bar * barTicks + 12 * (kPpq / 4);
                oc.durationTicks = kPpq / 4;
                oc.pitch = root + 12 * p.bassOctave + 12;
                oc.velocity = 84;
                oc.channel = 2;
                notes.push_back(oc);
            }
            if (rng.uniform() < 0.45) {
                Note n;
                n.startTick = bar * barTicks + 14 * (kPpq / 4);
                n.durationTicks = kPpq / 2;
                n.pitch = root + 12 * p.bassOctave + 7;
                n.velocity = 96;
                n.channel = 2;
                notes.push_back(n);
            }
            continue;
        }
        if (p.bassStyle == BassStyle::Sustained) {
            // Baixo sustentado: fundamental longa + quinta/octava ocasional.
            Note n;
            n.startTick = bar * barTicks;
            n.durationTicks = barTicks - 80;
            n.pitch = root;
            n.velocity = 96;
            n.channel = 2;
            notes.push_back(n);
            if (rng.uniform() < 0.5) {
                Note m = n;
                m.startTick = bar * barTicks + barTicks / 2 + (rng.uniform() < 0.5 ? kPpq / 2 : 0);
                m.durationTicks = barTicks / 4;
                m.pitch = root + (rng.uniform() < 0.5 ? 7 : 12);
                m.velocity = 82;
                notes.push_back(m);
            }
            continue;
        }
        const int* pattern = kPatterns[rng.below(4)];
        int steps = barTicks / step;
        for (int i = 0; i < steps; ++i) {
            int off = pattern[i % 8];
            if (off < 0 || rng.uniform() < 0.15) continue;
            Note n;
            n.startTick = bar * barTicks + i * step;
            n.durationTicks = step - 20;
            n.pitch = root + off;
            n.velocity = 88 + (int)(rng.below(21));
            n.channel = 2;
            notes.push_back(n);
        }
    }
    return notes;
}

std::vector<Note> genDrums(const Parameters& p, Rng& rng) {
    // Groove de verdade: UM padrao escolhido pela seed e repetido em
    // todos os compassos (o ouvido reconhece repeticao como groove;
    // padrao novo a cada compasso soa aleatorio). Variacao so no
    // ultimo compasso (fill) e no compasso de respiro.
    std::vector<Note> notes;
    const int step = kPpq / 4;
    const int barTicks = ticksPerBar(p);
    const int steps = barTicks / step;
    auto hit = [&](int tick, int pitch, int vel) {
        Note n; n.startTick = tick; n.durationTicks = 60;
        n.pitch = pitch; n.velocity = vel; n.channel = 9;
        notes.push_back(n);
    };
    const int pat = rng.below(5);
    const int* kick = kickHits(p.drumStyle, pat);
    const bool spaced = p.mode == Mode::Backing && p.complexity < 0.6;
    for (int bar = 0; bar < p.bars; ++bar) {
        int base = bar * barTicks;
        bool last = bar == p.bars - 1;
        bool breathe = (bar == 2 && p.bars >= 4);
        for (int i = 0; i < steps; ++i) {
            int t = base + i * step;
            if (p.drumStyle == DrumStyle::Trap) {
                if (breathe && i % 4 != 0 && i != 8) continue;
                if (!spaced || i % 2 == 0) {
                    int accent = (i % 4 == 0) ? 74 : (i % 2 == 0 ? 54 : 40);
                    hit(t, 42, accent);
                }
                if (i == 8) hit(t, 38, 114);              // caixa firme, tempo 3
                if (i == 14 && last) hit(t, 46, 72);      // aberto so na virada
                for (int k = 0; k < 5; ++k)
                    if (kick[k] == i) hit(t, 36, 114);
                // roll/ghost: raros, so complexidade alta e ultimo compasso
                if (last && p.complexity > 0.6 && i == 15) {
                    hit(t + step / 2, 42, 54);
                    hit(t + step / 4, 42, 46);
                }
                continue;
            }
            if (p.drumStyle == DrumStyle::Rock) {
                if (i % 2 == 0) hit(t, 42, i % 4 == 0 ? 62 : 50);
                if (i == 4 || i == 12) hit(t, 38, 106);
                if (i == 0 || i == 10) hit(t, 36, 110);
                if (i == 8 && pat % 2 == 0) hit(t, 36, 104);
                continue;
            }
            if (p.drumStyle == DrumStyle::MathRock) {
                // chimbal em colcheias, caixa 2 e 4, bumbo do padrao
                if (i % 2 == 0) hit(t, 42, i % 4 == 0 ? 66 : 52);
                if (i == 4 || i == 12) hit(t, 38, 112);
                for (int k = 0; k < 5; ++k)
                    if (kick[k] == i) hit(t, 36, 114);
                if (i == 14 && last) hit(t, 46, 78);
                if (last && p.complexity > 0.6 && i == 15) hit(t, 38, 44); // ghost final
                continue;
            }
            if (p.drumStyle == DrumStyle::BossaMath) {
                // side-stick sincopado fixo, chimbal leve em colcheias
                if (i % 2 == 0) hit(t, 42, i % 4 == 0 ? 38 : 30);
                if (i == 3 || i == 6 || i == 10 || i == 14)
                    hit(t, 37, i == 6 ? 88 : 80);
                for (int k = 0; k < 5; ++k)
                    if (kick[k] == i) hit(t, 36, 104);
                if (last && i == 14) hit(t, 46, 56);   // aberto na virada
                if (last && i == 15) hit(t, 37, 92);   // fill de side-stick
                continue;
            }
            if (p.drumStyle == DrumStyle::Funk) {
                // chimbal em semicolcheias com acentos previsiveis,
                // aberto no "e" do 4; caixa 2 e 4 + ghosts fixas
                if (i == 14) hit(t, 46, 64);
                else hit(t, 42, i % 4 == 0 ? 74 : (i % 4 == 2 ? 56 : 42));
                if (i == 4 || i == 12) hit(t, 38, 112);
                if (i == 3 || i == 7 || i == 11) hit(t, 38, 36);  // ghost
                if (i == 15 && !last) hit(t, 38, 40);             // ghost
                for (int k = 0; k < 5; ++k)
                    if (kick[k] == i) hit(t, 36, 112);
                if (last && i == 14) hit(t, 38, 84);   // fill final
                if (last && i == 15) hit(t, 38, 100);
                continue;
            }
            if (p.drumStyle == DrumStyle::Drill) {
                // esparso: caixa so no tempo 3, chimbal em colcheias;
                // roll so no ultimo compasso e complexidade alta
                if (i % 2 == 0) hit(t, 42, i % 4 == 0 ? 46 : 36);
                if (i == 8) hit(t, 38, 114);
                for (int k = 0; k < 5; ++k)
                    if (kick[k] == i) hit(t, 36, 116);
                if (last && i == 14) hit(t, 46, 60);
                if (last && p.complexity > 0.6 && i == 15) {
                    hit(t, 42, 52);
                    hit(t + step / 4, 42, 50);
                    hit(t + step / 2, 42, 44);
                    hit(t + 3 * step / 4, 42, 38);
                }
                continue;
            }
            // Lofi: velocities baixas, caixa 2 e 4, chimbal em colcheias
            if (i % 2 == 0) hit(t, 42, i % 4 == 0 ? 34 : 27);
            if (i == 4 || i == 12) hit(t, 38, 82);
            for (int k = 0; k < 5; ++k)
                if (kick[k] == i) hit(t, 36, 88);
            if (last && i == 14) hit(t, 46, 42);
            if (last && i == 15) hit(t, 38, 38);       // ghost final
        }
        if (last && steps >= 16 &&
            (p.drumStyle == DrumStyle::Rock || p.drumStyle == DrumStyle::MathRock))
            for (int i = 12; i < 16; ++i)
                hit(base + i * step, 38, std::min(127, 70 + i * 6));
    }
    return notes;
}

void appendVarLen(std::vector<std::uint8_t>& out, std::uint32_t v) {
    std::uint8_t buf[4]; int n = 0;
    buf[n++] = v & 0x7F; v >>= 7;
    while (v) { buf[n++] = (v & 0x7F) | 0x80; v >>= 7; }
    while (n) out.push_back(buf[--n]);
}

void appendU32(std::vector<std::uint8_t>& out, std::uint32_t v) {
    out.push_back((v >> 24) & 0xFF); out.push_back((v >> 16) & 0xFF);
    out.push_back((v >> 8) & 0xFF);  out.push_back(v & 0xFF);
}
void appendU16(std::vector<std::uint8_t>& out, std::uint16_t v) {
    out.push_back((v >> 8) & 0xFF); out.push_back(v & 0xFF);
}

std::vector<std::uint8_t> trackChunk(std::vector<std::pair<int, std::vector<std::uint8_t>>> events) {
    std::sort(events.begin(), events.end(),
              [](const auto& a, const auto& b) { return a.first < b.first; });
    std::vector<std::uint8_t> data;
    int last = 0;
    for (auto& [tick, payload] : events) {
        appendVarLen(data, (std::uint32_t)(tick - last));
        data.insert(data.end(), payload.begin(), payload.end());
        last = tick;
    }
    appendVarLen(data, 0);
    data.insert(data.end(), {0xFF, 0x2F, 0x00});
    std::vector<std::uint8_t> chunk = {'M', 'T', 'r', 'k'};
    appendU32(chunk, (std::uint32_t)data.size());
    chunk.insert(chunk.end(), data.begin(), data.end());
    return chunk;
}

} // namespace

Loop generate(const Parameters& params) {
    Parameters p = params;
    p.complexity = std::clamp(p.complexity, 0.0, 1.0);
    p.bars = std::clamp(p.bars, 1, 16);
    p.drumStyle = (DrumStyle)std::clamp((int)p.drumStyle, 0, 6);
    auto scale = scaleIntervals(p.scale);
    Rng rng(p.seed);
    auto degrees = progressionDegrees(p.scale, rng);
    std::vector<ChordInfo> chords;
    for (int d : degrees) chords.push_back(chordForDegree(p.rootNote, scale, d));
    Loop loop;
    loop.params = p;
    loop.totalTicks = ticksPerBar(p) * p.bars;

    struct Def { Layer layer; const char* name; };
    for (auto def : {Def{Layer::Melody, "Melodia"}, Def{Layer::Chords, "Acordes"},
                     Def{Layer::Bass, "Baixo"}, Def{Layer::Drums, "Bateria"}}) {
        if (!p.layers[(int)def.layer]) continue;
        Track t; t.name = def.name; t.layer = def.layer;
        if (def.layer == Layer::Melody && p.melodyStyle == MelodyStyle::Off) {
            loop.tracks.push_back(std::move(t));
            continue;
        }
        // RNG proprio por camada: trocar o estilo de uma camada nao
        // altera as notas das outras na mesma seed.
        Rng layerRng(p.seed ^ (0x9E3779B97F4A7C15ULL * (std::uint64_t)((int)def.layer + 1)));
        switch (def.layer) {
            case Layer::Melody: t.notes = genMelody(p, chords, layerRng); break;
            case Layer::Chords: t.notes = genChords(p, chords, layerRng); break;
            case Layer::Bass:   t.notes = genBass(p, chords, layerRng);   break;
            case Layer::Drums:  t.notes = genDrums(p, layerRng);          break;
        }
        humanizeNotes(t.notes, p.humanize, layerRng, def.layer == Layer::Drums);
        loop.tracks.push_back(std::move(t));
    }
    return loop;
}

std::vector<std::uint8_t> midiBytes(const Loop& loop) { return midiBytes(loop, -1); }
std::vector<std::uint8_t> midiBytes(const Loop& loop, int layer) {
    std::vector<std::vector<std::uint8_t>> chunks;
    int tempo = 60000000 / std::max(20, loop.params.bpm);
    int denomPow = loop.params.beatUnit == 8 ? 3 : 2;
    chunks.push_back(trackChunk({
        {0, {0xFF, 0x51, 0x03, (std::uint8_t)(tempo >> 16),
             (std::uint8_t)(tempo >> 8), (std::uint8_t)tempo}},
        {0, {0xFF, 0x58, 0x04, (std::uint8_t)loop.params.beatsPerBar,
             (std::uint8_t)denomPow, 0x18, 0x08}},
    }));
    for (const auto& t : loop.tracks) {
        if (layer >= 0 && (int)t.layer != layer) continue;
        std::vector<std::pair<int, std::vector<std::uint8_t>>> ev;
        std::vector<std::uint8_t> nameEv = {0xFF, 0x03};
        appendVarLen(nameEv, (std::uint32_t)t.name.size());
        nameEv.insert(nameEv.end(), t.name.begin(), t.name.end());
        ev.push_back({0, nameEv});
        for (const auto& n : t.notes) {
            ev.push_back({n.startTick,
                          {(std::uint8_t)(0x90 | n.channel), (std::uint8_t)n.pitch,
                           (std::uint8_t)n.velocity}});
            if (n.bendSemitones != 0) {
                // pitch bend: faixa padrao +-2 semitons, centro 8192
                int bend = 8192 + n.bendSemitones * 4096;
                bend = std::clamp(bend, 0, 16383);
                ev.push_back({n.startTick + n.durationTicks / 2,
                              {(std::uint8_t)(0xE0 | n.channel),
                               (std::uint8_t)(bend & 0x7F),
                               (std::uint8_t)((bend >> 7) & 0x7F)}});
                ev.push_back({n.startTick + n.durationTicks,
                              {(std::uint8_t)(0xE0 | n.channel), 0, 64}});
            }
            ev.push_back({n.startTick + n.durationTicks,
                          {(std::uint8_t)(0x80 | n.channel), (std::uint8_t)n.pitch, 0}});
        }
        chunks.push_back(trackChunk(std::move(ev)));
    }
    std::vector<std::uint8_t> out = {'M', 'T', 'h', 'd'};
    appendU32(out, 6);
    appendU16(out, 1);
    appendU16(out, (std::uint16_t)chunks.size());
    appendU16(out, kPpq);
    for (auto& c : chunks) out.insert(out.end(), c.begin(), c.end());
    return out;
}

bool writeMidiFile(const Loop& loop, const std::string& path) {
    auto bytes = midiBytes(loop);
    std::ofstream f(path, std::ios::binary);
    if (!f) return false;
    f.write(reinterpret_cast<const char*>(bytes.data()), (std::streamsize)bytes.size());
    return f.good();
}

} // namespace backgroundjd
