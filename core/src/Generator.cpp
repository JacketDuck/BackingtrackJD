#include "backgroundjd/Generator.h"
#include <algorithm>
#include <cmath>
#include <fstream>
#include <random>

namespace backgroundjd {
namespace {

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
std::vector<int> progressionDegrees(Scale s, std::mt19937_64& rng) {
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
    return pool[rng() % pool.size()];
}

struct ChordInfo {
    int rootPitch;              // fundamental grave (baixo)
    std::vector<int> tones;     // notas do acorde (regiao media) com extensoes
};

ChordInfo chordForDegree(int rootNote, const std::vector<int>& scale, int degree) {
    auto noteAt = [&](int deg, int baseOctave) {
        int oct = deg / 7;
        int idx = ((deg % 7) + 7) % 7;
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

void humanizeNotes(std::vector<Note>& notes, double amount, std::mt19937_64& rng) {
    if (amount <= 0.0) return;
    std::uniform_int_distribution<int> dt(-60, 60), dv(-30, 30);
    for (auto& n : notes) {
        n.startTick = std::max(0, n.startTick + (int)std::lround(dt(rng) * amount));
        n.velocity = std::clamp(n.velocity + (int)std::lround(dv(rng) * amount), 1, 127);
    }
}

std::vector<Note> genMelody(const Parameters& p, const std::vector<ChordInfo>& chords,
                            std::mt19937_64& rng) {
    std::vector<Note> notes;
    if (p.melodyStyle == MelodyStyle::Sparse || p.mode == Mode::Backing) {
        // Base nao compete com a guitarra: poucas notas longas do acorde,
        // com pausas grandes entre elas.
        const int barTicks = ticksPerBar(p);
        std::uniform_real_distribution<double> uni(0.0, 1.0);
        for (int bar = 0; bar < p.bars; ++bar) {
            const auto& tones = chords[bar % (int)chords.size()].tones;
            int hits = uni(rng) < 0.4 + p.complexity * 0.4 ? 2 : 1;
            for (int h = 0; h < hits; ++h) {
                Note n;
                n.startTick = bar * barTicks + h * (barTicks / 2) +
                              (h && uni(rng) < 0.5 ? kPpq / 2 : 0);
                n.durationTicks = barTicks / 2 - 40;
                n.pitch = tones[2 + (rng() % 3)] + 12 * p.melodyOctave;
                n.velocity = 55 + (int)(rng() % 20);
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
    std::uniform_real_distribution<double> uni(0.0, 1.0);
    // Agrupamentos sincopados (soma 16 semicolcheias): deslocam os acentos
    // para fora dos tempos fortes, assinatura ritmica do math rock.
    static const int kGroupings[][6] = {
        {3,3,2,3,3,2}, {3,2,3,3,2,3}, {2,3,3,2,3,3},
        {5,3,5,3,0,0}, {3,5,3,5,0,0}, {4,3,2,3,4,0},
    };
    for (int bar = 0; bar < p.bars; ++bar) {
        const int* groups = kGroupings[rng() % 6];
        const auto& tones = chords[bar % (int)chords.size()].tones;
        std::vector<int> pool = tones;
        for (int i = 0; i < 3 && i < (int)tones.size(); ++i) pool.push_back(tones[i] + 12);
        int pos = bar * barTicks;
        const int end = pos + barTicks;
        int gi = 0;
        int idx = (int)(rng() % pool.size());
        while (pos < end) {
            int g = groups[gi++ % 6];
            if (g == 0) continue;
            if (uni(rng) < 0.18) { pos += g * step; continue; }  // respiro
            for (int i = 0; i < g && pos < end; ++i) {
                double r = uni(rng);
                if (r < 0.35) {
                    idx = (int)(rng() % 3) + (uni(rng) < p.complexity ? 5 : 0);
                    idx = std::min(idx, (int)pool.size() - 1);
                } else {
                    int delta = std::vector<int>{-2, -1, 1, 2}[rng() % 4];
                    idx = std::clamp(idx + delta, 0, (int)pool.size() - 1);
                }
                Note n;
                n.startTick = pos;
                n.durationTicks = (uni(rng) < 0.8 ? step : step * 2);
                n.pitch = pool[idx];
                n.velocity = (i == 0) ? 78 + (int)(rng() % 35) : 58 + (int)(rng() % 35);
                n.channel = 0;
                notes.push_back(n);
                pos += step;
            }
        }
    }
    return notes;
}

std::vector<Note> genChords(const Parameters& p, const std::vector<ChordInfo>& chords,
                            std::mt19937_64& rng) {
    std::vector<Note> notes;
    const int barTicks = ticksPerBar(p);
    std::uniform_real_distribution<double> uni(0.0, 1.0);
    for (int bar = 0; bar < p.bars; ++bar) {
        const auto& tones = chords[bar % (int)chords.size()].tones;
        if (p.chordStyle == ChordStyle::Arpeggio) {
            // Guitarra limpa espacada: arpejo lento com pausas, notas
            // longas, sem encher o compasso.
            static const int kArp[][6] = {
                {0,4,8,12,-1,-1}, {0,6,10,-1,-1,-1}, {0,4,10,12,-1,-1},
                {0,8,11,14,-1,-1}, {2,6,10,14,-1,-1},
            };
            const int* arp = kArp[rng() % 5];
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
                n.velocity = 62 + (int)(rng() % 16);
                n.channel = 1;
                notes.push_back(n);
            }
            continue;
        }
        if (p.chordStyle == ChordStyle::Sustained) {
            // Acorde de fundo sustentado: nota longa ocupando o compasso,
            // com um segundo ataque suave as vezes. Pausa entre compassos.
            int attacks = uni(rng) < 0.35 ? 2 : 1;
            for (int a = 0; a < attacks; ++a) {
                int start = bar * barTicks + a * (barTicks / 2);
                int dur = (attacks == 1 ? barTicks : barTicks / 2) - 60;
                for (int i = 0; i < 4 && i < (int)tones.size(); ++i) {
                    Note n;
                    n.startTick = start + i * 12;  // leve arpejo de entrada
                    n.durationTicks = dur;
                    n.pitch = tones[i];
                    n.velocity = 58 + (int)(rng() % 14);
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
        const int* stab = kStabs[rng() % 6];
        std::vector<int> hits;
        for (int i = 0; i < 5; ++i) if (stab[i] >= 0) hits.push_back(stab[i] * (kPpq / 4));
        if (uni(rng) < p.complexity) hits.push_back(2 * kPpq + kPpq / 2);
        for (int h : hits) {
            if (h >= barTicks) continue;
            int voices = p.mode == Mode::Backing ? 3 : 4;
            for (int i = 0; i < voices && i < (int)tones.size(); ++i) {
                Note n;
                n.startTick = bar * barTicks + h;
                n.durationTicks = kPpq / 2;
                n.pitch = tones[i];
                n.velocity = 52 + (int)(rng() % 19);
                n.channel = 1;
                notes.push_back(n);
            }
        }
    }
    return notes;
}

std::vector<Note> genBass(const Parameters& p, const std::vector<ChordInfo>& chords,
                          std::mt19937_64& rng) {
    std::vector<Note> notes;
    const int step = kPpq / 2;
    const int barTicks = ticksPerBar(p);
    static const int kPatterns[][8] = {
        {0,-1,0,12,-1,0,7,10}, {0,-1,12,-1,0,-1,10,7},
        {0,0,-1,7,-1,12,-1,10}, {0,-1,-1,12,0,-1,7,-1},
    };
    std::uniform_real_distribution<double> uni(0.0, 1.0);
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
            if (uni(rng) < 0.35 + p.complexity * 0.4) {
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
            if (uni(rng) < 0.45) {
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
            if (uni(rng) < 0.5) {
                Note m = n;
                m.startTick = bar * barTicks + barTicks / 2 + (uni(rng) < 0.5 ? kPpq / 2 : 0);
                m.durationTicks = barTicks / 4;
                m.pitch = root + (uni(rng) < 0.5 ? 7 : 12);
                m.velocity = 82;
                notes.push_back(m);
            }
            continue;
        }
        const int* pattern = kPatterns[rng() % 4];
        int steps = barTicks / step;
        for (int i = 0; i < steps; ++i) {
            int off = pattern[i % 8];
            if (off < 0 || uni(rng) < 0.15) continue;
            Note n;
            n.startTick = bar * barTicks + i * step;
            n.durationTicks = step - 20;
            n.pitch = root + off;
            n.velocity = 88 + (int)(rng() % 21);
            n.channel = 2;
            notes.push_back(n);
        }
    }
    return notes;
}

std::vector<Note> genDrums(const Parameters& p, std::mt19937_64& rng) {
    std::vector<Note> notes;
    const int step = kPpq / 4;
    const int barTicks = ticksPerBar(p);
    const int steps = barTicks / step;
    std::uniform_real_distribution<double> uni(0.0, 1.0);
    auto hit = [&](int tick, int pitch, int vel) {
        Note n; n.startTick = tick; n.durationTicks = 60;
        n.pitch = pitch; n.velocity = vel; n.channel = 9;
        notes.push_back(n);
    };
    for (int bar = 0; bar < p.bars; ++bar) {
        int base = bar * barTicks;
        for (int i = 0; i < steps; ++i) {
            int t = base + i * step;
            if (p.drumStyle == DrumStyle::Trap) {
                // Trap half-time: caixa so no tempo 3 (i=8), chimbal em
                // semicolcheias com acentos e rolls de fusa, bumbo sincopado.
                bool spaced = p.mode == Mode::Backing && p.complexity < 0.6;
                bool breathe = (bar == 2 && p.bars >= 4);  // arranjo respira
                if (breathe && i % 4 != 0 && i != 8) continue;
                if (!spaced || i % 2 == 0) {
                    int accent = (i % 4 == 0) ? 72 : (i % 2 == 0 ? 52 : 38);
                    hit(t, 42, accent + (int)(rng() % 8));
                }
                if ((i == 14 || i == 15) && uni(rng) < 0.15 + p.complexity * 0.5) {
                    hit(t + step / 2, 42, 52);  // roll
                    if (uni(rng) < p.complexity) hit(t + step / 4, 42, 46);
                }
                if (i == 8) hit(t, 38, 112);
                if (i == 14) hit(t, 46, 70);  // chimbal aberto pre-virada
                if ((i == 7 || i == 15) && uni(rng) < 0.12 + p.complexity * 0.4)
                    hit(t, 38, 34);  // ghost snare
                static const int kTrapKick[][5] = {
                    {0,10,-1,-1,-1}, {0,7,10,-1,-1}, {0,11,14,-1,-1},
                    {0,6,10,-1,-1}, {0,10,11,-1,-1},
                };
                const int* tk = kTrapKick[bar % 5];
                for (int k = 0; k < 5; ++k) if (tk[k] == i) hit(t, 36, 114);
                if (i == 15 && bar == p.bars - 1) hit(t, 46, 76);
                continue;
            }
            if (p.drumStyle == DrumStyle::Rock) {
                // Groove espacado: chimbal em colcheias, caixa nos tempos
                // 2 e 4, bumbo enxuto. Espaco para a guitarra respirar.
                if (i % 2 == 0) hit(t, 42, 48 + (int)(rng() % 18));
                if (i == 4 || i == 12) hit(t, 38, 104);
                if (i == 0 || i == 10 || (i == 7 && uni(rng) < p.complexity))
                    hit(t, 36, 108);
                continue;
            }
            if (i % 2 == 0) hit(t, 42, 55 + (int)(rng() % 26));       // chimbal
            if (i == 4 || i == 12) hit(t, 38, 112);                    // caixa
            // Bumbo sincopado: padroes variam por compasso (ghost notes leves).
            static const int kKick[][6] = {
                {0,7,10,-1,-1,-1}, {0,6,11,-1,-1,-1}, {0,3,10,14,-1,-1},
                {0,7,8,11,-1,-1}, {0,10,13,-1,-1,-1},
            };
            const int* kick = kKick[bar % 5];
            for (int k = 0; k < 6; ++k) if (kick[k] == i) hit(t, 36, 115);
            if ((i == 3 || i == 14) && uni(rng) < p.complexity) hit(t, 38, 45);  // ghost
            if (i == 14 && uni(rng) < p.complexity) hit(t, 46, 80);    // chimbal aberto
        }
        if (bar == p.bars - 1 && steps >= 16)  // fill final
            for (int i = 12; i < 16; ++i) hit(base + i * step, 38, 70 + i * 6);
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
    auto scale = scaleIntervals(p.scale);
    std::mt19937_64 rng(p.seed);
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
        std::mt19937_64 layerRng(p.seed ^ (0x9E3779B97F4A7C15ULL * (std::uint64_t)((int)def.layer + 1)));
        switch (def.layer) {
            case Layer::Melody: t.notes = genMelody(p, chords, layerRng); break;
            case Layer::Chords: t.notes = genChords(p, chords, layerRng); break;
            case Layer::Bass:   t.notes = genBass(p, chords, layerRng);   break;
            case Layer::Drums:  t.notes = genDrums(p, layerRng);          break;
        }
        humanizeNotes(t.notes, p.humanize, layerRng);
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
