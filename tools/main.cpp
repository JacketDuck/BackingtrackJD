// CLI de desenvolvimento: gera um .mid de exemplo a partir do nucleo C++.
#include "backgroundjd/Generator.h"
#include <cstdio>
#include <cstdlib>
using namespace backgroundjd;

int main(int argc, char** argv) {
    Parameters p;
    if (argc > 1) p.seed = std::strtoull(argv[1], nullptr, 10);
    if (argc > 2) p.complexity = std::atof(argv[2]);
    const char* out = argc > 3 ? argv[3] : "background-jd.mid";
    if (argc > 4) p.bpm = std::atoi(argv[4]);
    if (argc > 5) p.rootNote = std::atoi(argv[5]);
    // estilos: drums bass chords melody (indices dos enums)
    if (argc > 6) p.drumStyle = (DrumStyle)std::atoi(argv[6]);
    if (argc > 7) p.bassStyle = (BassStyle)std::atoi(argv[7]);
    if (argc > 8) p.chordStyle = (ChordStyle)std::atoi(argv[8]);
    if (argc > 9) p.melodyStyle = (MelodyStyle)std::atoi(argv[9]);
    Loop loop = generate(p);
    if (!writeMidiFile(loop, out)) { std::printf("erro ao escrever %s\n", out); return 1; }
    for (auto& t : loop.tracks)
        std::printf("%s: %zu notas\n", t.name.c_str(), t.notes.size());
    std::printf("OK -> %s (seed %llu, complexidade %.2f)\n", out, (unsigned long long)p.seed, p.complexity);
    return 0;
}
