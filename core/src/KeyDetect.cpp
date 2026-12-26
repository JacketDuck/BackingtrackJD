#include "backgroundjd/KeyDetect.h"
#include <algorithm>
#include <cmath>
#include <vector>

namespace backgroundjd {
namespace {

constexpr int kScaleIntervals[7][7] = {
    {0,2,4,5,7,9,11},   // Major
    {0,2,3,5,7,8,10},   // NaturalMinor
    {0,2,3,5,7,8,11},   // HarmonicMinor
    {0,2,3,5,7,9,10},   // Dorian
    {0,1,3,5,7,8,10},   // Phrygian
    {0,2,4,6,7,9,11},   // Lydian
    {0,2,4,5,7,9,10},   // Mixolydian
};

double clampd(double v, double lo, double hi) {
    return std::max(lo, std::min(hi, v));
}

} // namespace

KeyEstimate estimateKey(const float* samples, std::size_t count, double sampleRate) {
    KeyEstimate out;
    if (!samples || count < 1024 || sampleRate < 4000.0) return out;

    double peak = 0.0, sumSq = 0.0;
    for (std::size_t i = 0; i < count; ++i) {
        peak = std::max(peak, (double)std::fabs(samples[i]));
        sumSq += (double)samples[i] * samples[i];
    }
    double globalRms = std::sqrt(sumSq / (double)count);
    if (peak < 0.02 || globalRms < 0.005) return out;  // silencio/fraco

    // Decima para ~11 kHz (media por bloco): autocorrelacao barata e
    // pitch de 50..1000 Hz cai em lags curtos.
    int factor = std::max(1, (int)std::lround(sampleRate / 11025.0));
    double dsr = sampleRate / factor;
    std::size_t n = count / (std::size_t)factor;
    std::vector<double> x(n, 0.0);
    for (std::size_t i = 0; i < n; ++i) {
        double acc = 0.0;
        for (int k = 0; k < factor; ++k) acc += samples[i * factor + k];
        x[i] = acc / factor;
    }

    int frame = 1024;
    while (frame > 256 && (std::size_t)frame > n) frame /= 2;
    if ((std::size_t)frame > n) return out;
    const int hop = frame / 2;
    const int minLag = std::max(2, (int)std::ceil(dsr / 1000.0));
    const int maxLag = std::min(frame - 2, (int)std::floor(dsr / 50.0));
    if (maxLag <= minLag + 1) return out;

    double hist[12] = {0};
    double totalWeight = 0.0;
    int voiced = 0, frames = 0;
    std::vector<double> a(frame), r(maxLag + 2, 0.0);
    for (std::size_t start = 0; start + (std::size_t)frame <= n; start += hop) {
        ++frames;
        double mean = 0.0;
        for (int i = 0; i < frame; ++i) mean += x[start + i];
        mean /= frame;
        double e = 0.0;
        for (int i = 0; i < frame; ++i) {
            a[i] = x[start + i] - mean;
            e += a[i] * a[i];
        }
        double rms = std::sqrt(e / frame);
        if (rms < std::max(0.008, 0.15 * globalRms)) continue;

        // Autocorrelacao normalizada por lag.
        for (int lag = minLag - 1; lag <= maxLag + 1; ++lag) {
            double num = 0.0, e1 = 0.0, e2 = 0.0;
            for (int i = 0; i + lag < frame; ++i) {
                num += a[i] * a[i + lag];
                e1 += a[i] * a[i];
                e2 += a[i + lag] * a[i + lag];
            }
            double den = std::sqrt(e1 * e2);
            r[lag] = den > 0.0 ? num / den : 0.0;
        }
        int bestLag = minLag;
        for (int lag = minLag + 1; lag <= maxLag; ++lag)
            if (r[lag] > r[bestLag]) bestLag = lag;
        double clarity = r[bestLag];
        if (clarity < 0.55) continue;  // sem pitch claro (ruido/percussao)

        // Primeiro pico local quase tao alto quanto o melhor: evita
        // escolher o dobro do periodo (oitava abaixo).
        int lag = bestLag;
        for (int cand = minLag; cand < bestLag; ++cand) {
            if (r[cand] >= 0.9 * clarity && r[cand] >= r[cand - 1] &&
                r[cand] >= r[cand + 1]) {
                lag = cand;
                break;
            }
        }
        // Interpolacao parabolica para precisao sub-amostra.
        double shift = 0.0;
        double denom = r[lag - 1] - 2.0 * r[lag] + r[lag + 1];
        if (denom != 0.0)
            shift = clampd(0.5 * (r[lag - 1] - r[lag + 1]) / denom, -1.0, 1.0);
        double freq = dsr / (lag + shift);
        if (freq < 45.0 || freq > 1100.0) continue;
        double midi = 69.0 + 12.0 * std::log2(freq / 440.0);
        long nearest = std::lround(midi);
        double dev = std::fabs(midi - (double)nearest);
        if (dev > 0.45) continue;
        int pc = (int)((nearest % 12 + 12) % 12);
        double weight = clarity * clarity * rms * (1.0 - dev);
        hist[pc] += weight;
        totalWeight += weight;
        ++voiced;
    }
    if (voiced < 3 || totalWeight <= 0.0 || voiced * 10 < frames) return out;

    // Casa o histograma com as 12 raizes x 7 escalas: nota na escala
    // soma (tonica pesa mais), nota fora penaliza.
    double best = -1e9, second = -1e9;
    int bestRoot = 0, bestScale = 1;
    for (int root = 0; root < 12; ++root) {
        for (int s = 0; s < 7; ++s) {
            bool inScale[12] = {false};
            for (int k = 0; k < 7; ++k) inScale[(root + kScaleIntervals[s][k]) % 12] = true;
            double score = 0.0;
            for (int pc = 0; pc < 12; ++pc) {
                if (hist[pc] == 0.0) continue;
                double w = inScale[pc] ? (pc == root ? 1.7 : 1.0) : -0.8;
                score += hist[pc] * w;
            }
            score /= totalWeight;
            if (s == 0 || s == 1) score += 0.02;  // desempate: maior/menor natural
            if (score > best) {
                second = best; best = score; bestRoot = root; bestScale = s;
            } else if (score > second) {
                second = score;
            }
        }
    }
    double base = clampd((best + 0.8) / 2.5, 0.0, 1.0);
    double margin = clampd((best - second) * 3.0, 0.0, 1.0);
    out.rootNote = bestRoot;
    out.scale = (Scale)bestScale;
    out.confidence = clampd(base * (0.65 + 0.35 * margin), 0.05, 0.98);
    out.valid = true;
    return out;
}

} // namespace backgroundjd
