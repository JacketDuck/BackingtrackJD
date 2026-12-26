#pragma once
// Deteccao de tom a partir de audio mono: estima raiz (0=C..11=B) e
// escala (ordem do enum Scale) por autocorrelacao por frame +
// histograma de classes de altura. Espelhado em KeyDetect.java.
#include "backgroundjd/Generator.h"
#include <cstddef>

namespace backgroundjd {

struct KeyEstimate {
    int rootNote = 0;                 // 0=C .. 11=B
    Scale scale = Scale::NaturalMinor;
    double confidence = 0.0;          // 0..1
    bool valid = false;               // false: silencio/sinal fraco
};

// samples: PCM mono float (tipicamente -1..1). Nao aloca estado global.
KeyEstimate estimateKey(const float* samples, std::size_t count, double sampleRate);

} // namespace backgroundjd
