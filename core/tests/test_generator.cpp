#include "backgroundjd/Generator.h"
#include <cassert>
#include <cstdio>
#include <set>
using namespace backgroundjd;

int main() {
    Parameters p;
    Loop a = generate(p);
    Loop b = generate(p);
    // determinismo por seed
    assert(a.tracks.size() == 4);
    for (size_t i = 0; i < a.tracks.size(); ++i) {
        assert(a.tracks[i].notes.size() == b.tracks[i].notes.size());
        for (size_t j = 0; j < a.tracks[i].notes.size(); ++j)
            assert(a.tracks[i].notes[j].pitch == b.tracks[i].notes[j].pitch);
    }
    // seed diferente gera loop diferente
    Parameters p2 = p; p2.seed = 7;
    Loop c = generate(p2);
    bool diff = false;
    for (size_t j = 0; j < a.tracks[0].notes.size() && j < c.tracks[0].notes.size(); ++j)
        if (a.tracks[0].notes[j].pitch != c.tracks[0].notes[j].pitch) diff = true;
    assert(diff);
    // notas dentro do loop e velocities validas
    for (auto& t : a.tracks)
        for (auto& n : t.notes) {
            assert(n.startTick >= 0 && n.startTick < a.totalTicks);
            assert(n.pitch >= 0 && n.pitch <= 127);
            assert(n.velocity >= 1 && n.velocity <= 127);
        }
    // camadas desligaveis
    Parameters p3 = p; p3.layers[0] = false; p3.layers[3] = false;
    assert(generate(p3).tracks.size() == 2);
    // compasso quebrado 7/8
    Parameters p4 = p; p4.beatsPerBar = 7; p4.beatUnit = 8;
    Loop d = generate(p4);
    assert(d.totalTicks == kPpq * 4 * 7 / 8 * p4.bars);
    // MIDI com cabecalho valido
    auto bytes = midiBytes(a);
    assert(bytes.size() > 14);
    assert(bytes[0] == 'M' && bytes[1] == 'T' && bytes[2] == 'h' && bytes[3] == 'd');
    std::printf("todos os testes passaram\n");
    return 0;
}
