#ifndef M_PI
#define M_PI 3.14159265358979323846
#endif
#include "backgroundjd/KeyDetect.h"
#include <cassert>
#include <cmath>
#include <cstdio>
#include <vector>
using namespace backgroundjd;

namespace {

// Sequencia de senoides (com 2o harmonico fraco), 0.3 s por nota.
std::vector<float> toneSequence(const std::vector<int>& midiNotes, double sr) {
    std::vector<float> out;
    const int per = (int)(0.3 * sr);
    for (int m : midiNotes) {
        double f = 440.0 * std::pow(2.0, (m - 69) / 12.0);
        for (int i = 0; i < per; ++i) {
            double t = i / sr;
            double env = std::min(1.0, std::min(i, per - i) / (0.01 * sr));
            out.push_back((float)(0.45 * env *
                (std::sin(2 * M_PI * f * t) + 0.3 * std::sin(4 * M_PI * f * t))));
        }
    }
    return out;
}

} // namespace

int main() {
    const double sr = 44100.0;

    // La menor natural: A B C D E F G A (raiz 9, NaturalMinor)
    auto am = toneSequence({57, 59, 60, 62, 64, 65, 67, 69}, sr);
    KeyEstimate a = estimateKey(am.data(), am.size(), sr);
    std::printf("La menor -> root=%d scale=%d conf=%.2f valid=%d\n",
                a.rootNote, (int)a.scale, a.confidence, (int)a.valid);
    assert(a.valid && a.rootNote == 9 && a.scale == Scale::NaturalMinor);
    assert(a.confidence > 0.3 && a.confidence <= 1.0);

    // Do maior: C D E F G A B C (raiz 0, Major)
    auto cmaj = toneSequence({60, 62, 64, 65, 67, 69, 71, 72}, sr);
    KeyEstimate c = estimateKey(cmaj.data(), cmaj.size(), sr);
    std::printf("Do maior -> root=%d scale=%d conf=%.2f valid=%d\n",
                c.rootNote, (int)c.scale, c.confidence, (int)c.valid);
    assert(c.valid && c.rootNote == 0 && c.scale == Scale::Major);

    // Acorde de La menor sustentado (A+C+E somados)
    std::vector<float> chord((size_t)(2.0 * sr), 0.0f);
    for (int m : {57, 60, 64}) {
        double f = 440.0 * std::pow(2.0, (m - 69) / 12.0);
        for (size_t i = 0; i < chord.size(); ++i)
            chord[i] += (float)(0.25 * std::sin(2 * M_PI * f * i / sr));
    }
    KeyEstimate ch = estimateKey(chord.data(), chord.size(), sr);
    std::printf("Acorde Am -> root=%d scale=%d conf=%.2f valid=%d\n",
                ch.rootNote, (int)ch.scale, ch.confidence, (int)ch.valid);
    assert(ch.valid && ch.rootNote == 9);

    // Silencio e sinal fraco: invalidos
    std::vector<float> silence((size_t)sr, 0.0f);
    assert(!estimateKey(silence.data(), silence.size(), sr).valid);
    std::vector<float> weak = toneSequence({69, 69, 69}, sr);
    for (auto& s : weak) s *= 0.01f;
    assert(!estimateKey(weak.data(), weak.size(), sr).valid);
    assert(!estimateKey(nullptr, 0, sr).valid);

    std::printf("todos os testes de deteccao passaram\n");
    return 0;
}
