package com.backgroundjd.app;

/** Deteccao de tom a partir de audio mono: estima raiz (0=C..11=B) e
 *  escala (mesma ordem do core: Major0 NaturalMinor1 HarmonicMinor2
 *  Dorian3 Phrygian4 Lydian5 Mixolydian6) por autocorrelacao por frame
 *  + histograma de classes de altura. Espelho do KeyDetect.cpp. */
public class KeyDetect {
    public static class Result {
        public int root;          // 0=C .. 11=B
        public int scaleIndex;    // 0..6, ordem acima
        public double confidence; // 0..1
        public boolean valid;     // false: silencio/sinal fraco
    }

    private static final int[][] SCALE_INTERVALS = {
        {0,2,4,5,7,9,11},   // Major
        {0,2,3,5,7,8,10},   // NaturalMinor
        {0,2,3,5,7,8,11},   // HarmonicMinor
        {0,2,3,5,7,9,10},   // Dorian
        {0,1,3,5,7,8,10},   // Phrygian
        {0,2,4,6,7,9,11},   // Lydian
        {0,2,4,5,7,9,10},   // Mixolydian
    };

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    public static Result estimate(float[] samples, double sampleRate) {
        Result out = new Result();
        out.root = 0;
        out.scaleIndex = 1;
        out.confidence = 0.0;
        out.valid = false;
        if (samples == null || samples.length < 1024 || sampleRate < 4000.0)
            return out;
        int count = samples.length;

        double peak = 0.0, sumSq = 0.0;
        for (float s : samples) {
            peak = Math.max(peak, Math.abs(s));
            sumSq += (double) s * s;
        }
        double globalRms = Math.sqrt(sumSq / count);
        if (peak < 0.02 || globalRms < 0.005) return out; // silencio/fraco

        // Decima para ~11 kHz (media por bloco).
        int factor = Math.max(1, (int) Math.round(sampleRate / 11025.0));
        double dsr = sampleRate / factor;
        int n = count / factor;
        double[] x = new double[n];
        for (int i = 0; i < n; i++) {
            double acc = 0.0;
            for (int k = 0; k < factor; k++) acc += samples[i * factor + k];
            x[i] = acc / factor;
        }

        int frame = 1024;
        while (frame > 256 && frame > n) frame /= 2;
        if (frame > n) return out;
        int hop = frame / 2;
        int minLag = Math.max(2, (int) Math.ceil(dsr / 1000.0));
        int maxLag = Math.min(frame - 2, (int) Math.floor(dsr / 50.0));
        if (maxLag <= minLag + 1) return out;

        double[] hist = new double[12];
        double totalWeight = 0.0;
        int voiced = 0, frames = 0;
        double[] a = new double[frame];
        double[] r = new double[maxLag + 2];
        for (int start = 0; start + frame <= n; start += hop) {
            frames++;
            double mean = 0.0;
            for (int i = 0; i < frame; i++) mean += x[start + i];
            mean /= frame;
            double e = 0.0;
            for (int i = 0; i < frame; i++) {
                a[i] = x[start + i] - mean;
                e += a[i] * a[i];
            }
            double rms = Math.sqrt(e / frame);
            if (rms < Math.max(0.008, 0.15 * globalRms)) continue;

            for (int lag = minLag - 1; lag <= maxLag + 1; lag++) {
                double num = 0.0, e1 = 0.0, e2 = 0.0;
                for (int i = 0; i + lag < frame; i++) {
                    num += a[i] * a[i + lag];
                    e1 += a[i] * a[i];
                    e2 += a[i + lag] * a[i + lag];
                }
                double den = Math.sqrt(e1 * e2);
                r[lag] = den > 0.0 ? num / den : 0.0;
            }
            int bestLag = minLag;
            for (int lag = minLag + 1; lag <= maxLag; lag++)
                if (r[lag] > r[bestLag]) bestLag = lag;
            double clarity = r[bestLag];
            if (clarity < 0.55) continue;

            int lag = bestLag;
            for (int cand = minLag; cand < bestLag; cand++) {
                if (r[cand] >= 0.9 * clarity && r[cand] >= r[cand - 1]
                        && r[cand] >= r[cand + 1]) {
                    lag = cand;
                    break;
                }
            }
            double shift = 0.0;
            double denom = r[lag - 1] - 2.0 * r[lag] + r[lag + 1];
            if (denom != 0.0)
                shift = clamp(0.5 * (r[lag - 1] - r[lag + 1]) / denom, -1.0, 1.0);
            double freq = dsr / (lag + shift);
            if (freq < 45.0 || freq > 1100.0) continue;
            double midi = 69.0 + 12.0 * (Math.log(freq / 440.0) / Math.log(2.0));
            long nearest = Math.round(midi);
            double dev = Math.abs(midi - nearest);
            if (dev > 0.45) continue;
            int pc = (int) ((nearest % 12 + 12) % 12);
            double weight = clarity * clarity * rms * (1.0 - dev);
            hist[pc] += weight;
            totalWeight += weight;
            voiced++;
        }
        if (voiced < 3 || totalWeight <= 0.0 || voiced * 10 < frames) return out;

        double best = -1e9, second = -1e9;
        int bestRoot = 0, bestScale = 1;
        for (int root = 0; root < 12; root++) {
            for (int s = 0; s < 7; s++) {
                boolean[] inScale = new boolean[12];
                for (int k = 0; k < 7; k++)
                    inScale[(root + SCALE_INTERVALS[s][k]) % 12] = true;
                double score = 0.0;
                for (int pc = 0; pc < 12; pc++) {
                    if (hist[pc] == 0.0) continue;
                    double w = inScale[pc] ? (pc == root ? 1.7 : 1.0) : -0.8;
                    score += hist[pc] * w;
                }
                score /= totalWeight;
                if (s == 0 || s == 1) score += 0.02;
                if (score > best) {
                    second = best; best = score; bestRoot = root; bestScale = s;
                } else if (score > second) {
                    second = score;
                }
            }
        }
        double base = clamp((best + 0.8) / 2.5, 0.0, 1.0);
        double margin = clamp((best - second) * 3.0, 0.0, 1.0);
        out.root = bestRoot;
        out.scaleIndex = bestScale;
        out.confidence = clamp(base * (0.65 + 0.35 * margin), 0.05, 0.98);
        out.valid = true;
        return out;
    }
}
