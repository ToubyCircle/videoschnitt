package de.videoschnitt;

import java.util.Arrays;

/** Findet Tempo, Schlaege und Taktanfaenge eines Musikstuecks. Reines Java, deshalb ohne Handy testbar. */
final class Beats {
    /** Zeitpunkte der Schlaege in Millisekunden ab Anfang des Stuecks. */
    final long[] times;
    /** Lautstaerke rund um jeden Schlag, 1 ist der Durchschnitt des Stuecks. */
    final float[] energy;
    /** Der erste Schlag, der auf einer Eins liegt; danach jeder vierte. */
    final int firstDownbeat;
    final double bpm;

    Beats(long[] times, float[] energy, int firstDownbeat, double bpm) {
        this.times = times; this.energy = energy; this.firstDownbeat = firstDownbeat; this.bpm = bpm;
    }

    boolean found() { return times.length >= 8; }

    boolean isDownbeat(int i) { return i >= firstDownbeat && (i - firstDownbeat) % 4 == 0; }

    int nearest(long ms) {
        int i = Arrays.binarySearch(times, ms);
        if (i >= 0) return i;
        i = -i - 1;
        if (i == 0) return 0;
        if (i == times.length) return i - 1;
        return times[i] - ms < ms - times[i - 1] ? i : i - 1;
    }

    /** Taktanfang, ab dem das Stueck fuer die gewuenschte Laenge am kraeftigsten ist. */
    int strongestStart(long lengthMs) {
        int best = Math.min(firstDownbeat, times.length - 1);
        double bestSum = -1;
        for (int i = firstDownbeat; i < times.length; i += 4) {
            double sum = 0;
            int n = 0;
            int k = i;
            for (; k < times.length && times[k] < times[i] + lengthMs; k++) { sum += energy[k]; n++; }
            if (i > firstDownbeat && k == times.length) break; // reicht nicht mehr bis zum Ende
            // Ein Einsatz, der sich vom Vorherigen abhebt, wirkt als Anfang besser
            double jump = i >= 4 ? energy[i] - energy[i - 4] : 0;
            double value = sum / n + 0.15 * jump;
            if (value > bestSum + 1e-6) { bestSum = value; best = i; }
        }
        return best;
    }

    /** Nimmt den Ton stueckweise entgegen, damit auch lange Lieder wenig Speicher brauchen. */
    static final class Analyzer {
        private static final int SIZE = 512, HOP = 128, BANDS = 24;
        private final int step;
        private final double rate;
        private final float[] window = new float[SIZE], ring = new float[SIZE], re = new float[SIZE], im = new float[SIZE];
        private final float[] cos = new float[SIZE / 2], sin = new float[SIZE / 2];
        private final int[] bandOf = new int[SIZE / 2];
        private float[] previous = new float[BANDS], current = new float[BANDS];
        private float[] flux = new float[8192], bass = new float[8192], loud = new float[8192];
        private int frames, filled, sinceHop, stepCount;
        private float stepSum;

        Analyzer(int sampleRate) {
            step = Math.max(1, Math.round(sampleRate / 11025f));
            rate = sampleRate / (double) step;
            for (int i = 0; i < SIZE; i++) window[i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * i / SIZE));
            for (int i = 0; i < SIZE / 2; i++) {
                cos[i] = (float) Math.cos(2 * Math.PI * i / SIZE);
                sin[i] = (float) -Math.sin(2 * Math.PI * i / SIZE);
                double hz = i * rate / SIZE;
                bandOf[i] = i == 0 ? -1 : Math.min(BANDS - 1, (int) (BANDS * mel(hz) / mel(rate / 2)));
            }
        }

        private static double mel(double hz) { return Math.log(1 + hz / 300); }

        /** Ein Abtastwert, bereits zu Mono gemischt, von -1 bis 1. */
        void add(float sample) {
            stepSum += sample;
            if (++stepCount < step) return;
            ring[filled % SIZE] = stepSum / step;
            stepSum = 0; stepCount = 0;
            filled++;
            if (filled >= SIZE && ++sinceHop >= HOP) { sinceHop = 0; frame(); }
            if (filled >= SIZE * 1024) filled -= SIZE * 512;
        }

        private void frame() {
            double power = 0;
            for (int i = 0; i < SIZE; i++) {
                float v = ring[(filled + i) % SIZE];
                power += v * v;
                re[Integer.reverse(i) >>> 23] = v * window[i]; // 9 Bit fuer 512 Werte
            }
            Arrays.fill(im, 0);
            fft();
            Arrays.fill(current, 0);
            for (int i = 1; i < SIZE / 2; i++) current[bandOf[i]] += re[i] * re[i] + im[i] * im[i];
            float rise = 0, low = 0;
            for (int b = 0; b < BANDS; b++) {
                current[b] = (float) Math.log1p(100 * current[b]);
                float d = Math.max(0, current[b] - previous[b]);
                rise += d;
                if (b < 5) low += d;
            }
            float[] t = previous; previous = current; current = t;
            if (frames == flux.length) {
                flux = Arrays.copyOf(flux, frames * 2); bass = Arrays.copyOf(bass, frames * 2); loud = Arrays.copyOf(loud, frames * 2);
            }
            flux[frames] = frames == 0 ? 0 : rise;
            bass[frames] = frames == 0 ? 0 : low;
            loud[frames++] = (float) Math.sqrt(power / SIZE);
        }

        private void fft() {
            for (int len = 2; len <= SIZE; len <<= 1) {
                int half = len / 2, stride = SIZE / len;
                for (int i = 0; i < SIZE; i += len) for (int k = 0; k < half; k++) {
                    float c = cos[k * stride], s = sin[k * stride];
                    int a = i + k, b = a + half;
                    float x = re[b] * c - im[b] * s, y = re[b] * s + im[b] * c;
                    re[b] = re[a] - x; im[b] = im[a] - y;
                    re[a] += x; im[a] += y;
                }
            }
        }

        private long time(double frame) { return Math.max(0, Math.round((frame * HOP + SIZE * 0.75) * 1000 / rate)); }

        Beats finish() {
            double fps = rate / HOP;
            Beats none = new Beats(new long[0], new float[0], 0, 0);
            if (frames < fps * 4) return none;
            float[] onset = normalise(flux, (int) fps);
            if (onset == null) return none;
            double period = period(onset, fps);
            int[] beats = track(onset, period);
            if (beats.length < 8) return none;

            double mean = 0;
            for (int i = 0; i < frames; i++) mean += loud[i];
            mean = Math.max(1e-6, mean / frames);
            float[] energy = new float[beats.length];
            long[] times = new long[beats.length];
            for (int i = 0; i < beats.length; i++) {
                // Lautstaerke ueber den folgenden Takt
                int from = beats[i], to = Math.min(frames, (int) (from + 4 * period));
                double sum = 0;
                for (int k = from; k < to; k++) sum += loud[k];
                energy[i] = (float) (sum / Math.max(1, to - from) / mean);
                times[i] = time(beats[i]);
            }
            // Die Eins traegt meist den kraeftigsten Bass
            double[] phase = new double[4];
            for (int i = 0; i < beats.length; i++) {
                float peak = 0;
                for (int k = Math.max(0, beats[i] - 2); k <= Math.min(frames - 1, beats[i] + 2); k++) peak = Math.max(peak, bass[k]);
                phase[i % 4] += peak;
            }
            int first = 0;
            for (int p = 1; p < 4; p++) if (phase[p] > phase[first] * 1.02) first = p;
            double bpm = 60000.0 * (beats.length - 1) / Math.max(1, times[times.length - 1] - times[0]);
            return new Beats(times, energy, first, bpm);
        }

        /** Zieht den gleitenden Durchschnitt ab, damit leise und laute Teile gleich zaehlen. */
        private float[] normalise(float[] in, int radius) {
            float[] out = new float[frames];
            double[] sum = new double[frames + 1];
            for (int i = 0; i < frames; i++) sum[i + 1] = sum[i] + in[i];
            double var = 0;
            for (int i = 0; i < frames; i++) {
                int a = Math.max(0, i - radius), b = Math.min(frames, i + radius + 1);
                out[i] = (float) Math.max(0, in[i] - (sum[b] - sum[a]) / (b - a));
                var += out[i] * out[i];
            }
            float dev = (float) Math.sqrt(var / frames);
            if (dev < 1e-4) return null; // Stille
            for (int i = 0; i < frames; i++) out[i] = Math.min(8, out[i] / dev);
            return out;
        }

        private double period(float[] onset, double fps) {
            int min = (int) (fps * 60 / 200), max = (int) (fps * 60 / 55);
            double[] corr = new double[2 * max + 3];
            for (int lag = min - 1; lag < corr.length; lag++) {
                double sum = 0;
                for (int i = lag; i < frames; i++) sum += onset[i] * onset[i - lag];
                corr[lag] = sum / Math.max(1, frames - lag);
            }
            int best = min;
            double bestValue = -1;
            for (int lag = min; lag <= max; lag++) {
                double octave = Math.log(lag * 125 / (60 * fps)) / Math.log(2); // Tempi um 125 bevorzugt
                double twice = Math.max(corr[2 * lag], Math.max(corr[2 * lag - 1], corr[2 * lag + 1]));
                double value = (corr[lag] + 0.5 * twice) * Math.exp(-0.5 * octave * octave / 0.6);
                if (value > bestValue) { bestValue = value; best = lag; }
            }
            double l = corr[best - 1], m = corr[best], r = corr[best + 1], d = l - 2 * m + r;
            return best + (d < 0 ? Math.max(-0.5, Math.min(0.5, 0.5 * (l - r) / d)) : 0);
        }

        /** Dynamische Programmierung: jeder Schlag soll laut sein und im Abstand einer Periode zum vorigen liegen. */
        private int[] track(float[] onset, double period) {
            double[] score = new double[frames];
            int[] back = new int[frames];
            int near = (int) Math.round(period / 2), far = (int) Math.round(period * 2);
            double[] penalty = new double[far + 1];
            for (int d = Math.max(1, near); d <= far; d++) { double x = Math.log(d / period); penalty[d] = -300 * x * x; }
            for (int i = 0; i < frames; i++) {
                double best = 0;
                back[i] = -1;
                for (int d = Math.max(1, near); d <= far && d <= i; d++) {
                    double v = score[i - d] + penalty[d];
                    if (v > best) { best = v; back[i] = i - d; }
                }
                score[i] = onset[i] + best;
            }
            int end = frames - 1;
            for (int i = Math.max(0, frames - (int) (2 * period)); i < frames; i++) if (score[i] > score[end]) end = i;
            int count = 0;
            for (int i = end; i >= 0; i = back[i]) count++;
            int[] beats = new int[count];
            for (int i = end; i >= 0; i = back[i]) beats[--count] = i;
            return beats;
        }
    }
}
