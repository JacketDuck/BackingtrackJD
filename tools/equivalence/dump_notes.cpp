// Dump canonico das notas geradas (lado C++), para o teste de
// equivalencia com o Generator.java. Argumentos (inteiros; os doubles
// vao em milesimos para nao depender de parsing de float):
//   seed root scale bpm beats beatUnit bars complexityMilli humanizeMilli
//   mode drum bass chord melody bassOct chordOct melodyOct bassBoostMilli
#include "backgroundjd/Generator.h"
#include <cstdio>
#include <cstdlib>
using namespace backgroundjd;

int main(int argc, char** argv) {
    if (argc != 19) {
        std::fprintf(stderr, "uso: dump_notes <18 argumentos>\n");
        return 2;
    }
    Parameters p;
    p.seed = std::strtoull(argv[1], nullptr, 10);
    p.rootNote = std::atoi(argv[2]);
    p.scale = (Scale)std::atoi(argv[3]);
    p.bpm = std::atoi(argv[4]);
    p.beatsPerBar = std::atoi(argv[5]);
    p.beatUnit = std::atoi(argv[6]);
    p.bars = std::atoi(argv[7]);
    p.complexity = std::atoi(argv[8]) / 1000.0;
    p.humanize = std::atoi(argv[9]) / 1000.0;
    p.mode = (Mode)std::atoi(argv[10]);
    p.drumStyle = (DrumStyle)std::atoi(argv[11]);
    p.bassStyle = (BassStyle)std::atoi(argv[12]);
    p.chordStyle = (ChordStyle)std::atoi(argv[13]);
    p.melodyStyle = (MelodyStyle)std::atoi(argv[14]);
    p.bassOctave = std::atoi(argv[15]);
    p.chordOctave = std::atoi(argv[16]);
    p.melodyOctave = std::atoi(argv[17]);
    p.bassBoost = std::atoi(argv[18]) / 1000.0;
    Loop loop = generate(p);
    std::printf("total %d\n", loop.totalTicks);
    for (const auto& t : loop.tracks) {
        std::printf("track %d %s %zu\n", (int)t.layer, t.name.c_str(), t.notes.size());
        for (const auto& n : t.notes)
            std::printf("%d %d %d %d %d %d\n", n.startTick, n.durationTicks,
                        n.pitch, n.velocity, n.channel, n.bendSemitones);
    }
    return 0;
}
