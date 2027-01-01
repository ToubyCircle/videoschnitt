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

    /** Bei der mitgelieferten Musik ist das Tempo genau bekannt; sie beginnt immer mit einer Eins. */
    Beats onGrid(double exact) {
        if (times.length < 2) return this;
        int n = (int) (times[times.length - 1] * exact / 60000) + 1;
        long[] t = new long[n];
        float[] e = new float[n];
        for (int i = 0; i < n; i++) { t[i] = Math.round(i * 60000 / exact); e[i] = energy[nearest(t[i])]; }
        return new Beats(t, e, 0, exact);
    }

    /**
     * Das Stueck ab dem Schlag first, davor leadMs Stille mit gedachten Schlaegen. Gezaehlt wird ab dem Anfang des Films;
     * die Musik setzt mit Schlag lead(leadMs) ein.
     */
    Beats after(int first, long leadMs) {
        int n = lead(leadMs);
        long[] t = new long[n + times.length - first];
        float[] e = new float[t.length];
        for (int i = 0; i < t.length; i++) {
            t[i] = i < n ? Math.round(i * (double) leadMs / n) : times[first + i - n] - times[first] + leadMs;
            e[i] = i < n ? 0.9f : energy[first + i - n];
        }
        return new Beats(t, e, 0, bpm);
    }

    /** So viele gedachte Schlaege fuellen die Zeit vor der Musik; immer ganze Takte, damit sie auf einer Eins einsetzt. */
    int lead(long leadMs) { return leadMs <= 0 ? 0 : 4 * (int) Math.max(1, Math.round(leadMs * bpm / 240_000)); }

    /**
     * Bereich {von, bis} in Schlaegen, der sich nahtlos wiederholen laesst: ganze Takte, ohne leisen Anfang und ohne leises Ende.
     * Er endet nach dem Schlag start; null: dahinter ist kein ganzer Takt mehr.
     */
    int[] loop(int start) {
        int last = firstDownbeat + (times.length - 1 - firstDownbeat) / 4 * 4, from = firstDownbeat, to = last;
        while (to > from && energy[to - 4] < 0.6f) to -= 4;
        while (from < to && energy[from] < 0.6f) from += 4;
        if (to - from < 32) { from = firstDownbeat; to = last; }
        if (to <= start) to = last;
        return to <= start || to - from < 4 ? null : new int[] {from, to};
    }

    /** Die Schlaege, wie sie nacheinander zu hoeren sind, wenn das Lied bei to immer wieder nach from springt; bis mindestens untilMs. */
    Beats repeated(int from, int to, long untilMs) {
        long once = Math.round((times[to] - times[from]) / 10.0) * 10; // in Stuecken von 10 ms laesst sich der Ton genau wiederholen
        int rounds = (int) Math.max(1, (untilMs - times[to]) / Math.max(1, once) + 1), n = to - from;
        long[] t = Arrays.copyOf(times, to + rounds * n);
        float[] e = Arrays.copyOf(energy, t.length);
        for (int i = to; i < t.length; i++) { t[i] = t[i - n] + once; e[i] = e[i - n]; }
        return new Beats(t, e, firstDownbeat, bpm);
    }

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
        private static final int SIZE = 512, HOP = 128, BANDS = 24, TONES = 64;
        private final int step;
        private final double rate;
        private final float[] window = new float[SIZE], ring = new float[SIZE], re = new float[SIZE], im = new float[SIZE];
        private final float[] cos = new float[SIZE / 2], sin = new float[SIZE / 2];
        private final int[] bandOf = new int[SIZE / 2];
        private float[] previous = new float[BANDS], current = new float[BANDS];
        private float[] flux = new float[8192], bass = new float[8192], loud = new float[8192], tones = new float[8192 * TONES];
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

        private static final double THIRD = 0.5;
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
                tones = Arrays.copyOf(tones, frames * 2 * TONES);
            }
            for (int i = 0; i < TONES; i++) tones[frames * TONES + i] = (float) Math.sqrt(re[i + 4] * re[i + 4] + im[i + 4] * im[i + 4]);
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
            int first = downbeat(beats);
            double bpm = 60000.0 * (beats.length - 1) / Math.max(1, times[times.length - 1] - times[0]);
            return new Beats(times, energy, first, bpm);
        }

        /** Die Eins traegt meist den kraeftigsten Bass, und dort wechseln die Harmonien. */
        private int downbeat(int[] beats) {
            int n = beats.length;
            double[] low = new double[4], change = new double[4], count = new double[4];
            float[][] chord = new float[n][];
            for (int i = 0; i < n; i++) {
                chord[i] = new float[TONES];
                int to = i + 1 < n ? beats[i + 1] : frames;
                for (int k = beats[i]; k < to; k++) for (int t = 0; t < TONES; t++) chord[i][t] += tones[k * TONES + t];
                double norm = 1e-6;
                for (float v : chord[i]) norm += v * v;
                for (int t = 0; t < TONES; t++) chord[i][t] /= (float) Math.sqrt(norm);
            }
            for (int i = 2; i + 1 < n; i++) {
                float peak = 0;
                for (int k = Math.max(0, beats[i] - 2); k <= Math.min(frames - 1, beats[i] + 2); k++) peak = Math.max(peak, bass[k]);
                double same = 0, na = 0, nb = 0;
                for (int t = 0; t < TONES; t++) {
                    double a = chord[i - 2][t] + chord[i - 1][t], b = chord[i][t] + chord[i + 1][t];
                    same += a * b; na += a * a; nb += b * b;
                }
                low[i % 4] += peak;
                change[i % 4] += 1 - same / Math.sqrt(na * nb + 1e-9);
                count[i % 4]++;
            }
            int first = 0;
            double best = -1, lowSum = 1e-9, changeSum = 1e-9;
            for (int p = 0; p < 4; p++) { low[p] /= Math.max(1, count[p]); change[p] /= Math.max(1, count[p]); lowSum += low[p]; changeSum += change[p]; }
            for (int p = 0; p < 4; p++) {
                double v = low[p] / lowSum + 1.5 * change[p] / changeSum;
                if (v > best * 1.01) { best = v; first = p; }
            }
            return first;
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
            double[] corr = new double[4 * max + 4];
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
                // Der ganze Takt zaehlt mit, damit punktierte Rhythmen nicht als Tempo durchgehen
                double bar = 0;
                for (int k = 4 * lag - 2; k <= 4 * lag + 2; k++) bar = Math.max(bar, corr[k]);
                double value = (corr[lag] + 0.5 * twice + 0.3 * bar) * Math.exp(-0.5 * octave * octave / 0.6);
                if (value > bestValue) { bestValue = value; best = lag; }
            }
            // Zwei Drittel der Periode passen genauso gut: dann war es das eineinhalbfache des wahren Abstands
            int third = Math.round(best * 2 / 3f), peak = third;
            if (third > min) {
                for (int lag = third - 1; lag <= third + 1; lag++) if (corr[lag] > corr[peak]) peak = lag;
                if (corr[peak] > THIRD * corr[best]) best = peak;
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
