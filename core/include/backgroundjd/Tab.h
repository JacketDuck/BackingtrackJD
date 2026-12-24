#pragma once
// Tablatura da parte de guitarra gerada sobre a mesma seed.
// Mapeia notas MIDI para corda/casa tocavel (programacao dinamica:
// minimiza deslocamento de mao e saltos entre cordas).
#include "backgroundjd/Generator.h"
#include <string>
#include <vector>

namespace backgroundjd {

struct TabEvent {
    int startTick = 0;
    int durationTicks = 0;
    int pitch = 0;
    int stringIndex = 0;  // 0 = corda mais aguda (mi), 5 = mais grave (Mi)
    int fret = 0;
    char technique = 0;   // 0 normal, 'h' hammer-on, 'p' pull-off, 't' tapping, '/' slide
};

struct Tuning {
    // Afinacao padrao, da corda aguda para a grave (MIDI): E4 B3 G3 D3 A2 E2
    int openNotes[6] = {64, 59, 55, 50, 45, 40};
    int maxFret = 24;
};

// Converte notas (ordenadas por tempo) em tablatura tocavel.
std::vector<TabEvent> toTab(const std::vector<Note>& notes, const Tuning& tuning = {});

// Renderiza tablatura ASCII (6 linhas), compassos separados por '|'.
std::string renderAsciiTab(const std::vector<TabEvent>& events, int ticksPerBar);

} // namespace backgroundjd
