package de.videoschnitt;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Findet starke Erschuetterungen in den Lagedaten: Stoesse, Aufpraller und heftiges Ruetteln, aber keine zuegigen Schwenks oder Flips.
 * Dafuer zaehlt nur, was sich an der Drehgeschwindigkeit innerhalb weniger Hundertstelsekunden aendert. Reines Java mit Tests.
 */
final class Shock {
    /** Raster in ms; verglichen wird jeder Wert mit denen SIDE Schritte davor und danach. */
    private static final int STEP = 5, SIDE = 3, BIN = 50;
    /** Ab so viel Grad je Sekunde (Effektivwert) gilt es als stark, falls es auch TIMES-mal heftiger ist als sonst in der Aufnahme. */
    static final double STRONG = 90, FIERCE = 260;
    private static final double TIMES = 4;
    /** So nah beieinander zaehlt es als eine Erschuetterung. */
    private static final int JOIN = 400;

    private Shock() {}

    /** Bereiche {von, bis, Staerke in Grad je Sekunde} in ms des Originals, der Reihe nach. */
    static List<int[]> find(double[] times, double[] quats) {
        List<int[]> out = new ArrayList<>();
        float[] level = levels(times, quats);
        if (level.length == 0) return out;
        float[] sorted = level.clone();
        Arrays.sort(sorted);
        double least = Math.max(STRONG, TIMES * sorted[sorted.length / 2]);
        int start = (int) Math.round(times[0]);
        int[] last = null;
        for (int i = 0; i < level.length; i++) {
            if (level[i] < least) continue;
            int from = start + i * BIN, to = from + BIN, peak = Math.round(level[i]);
            if (last != null && from - last[1] < JOIN) { last[1] = to; last[2] = Math.max(last[2], peak); }
            else out.add(last = new int[] {from, to, peak});
        }
        return out;
    }

    /** Effektivwert der schnellen Aenderungen je BIN ms. */
    static float[] levels(double[] times, double[] quats) {
        int n = times.length;
        if (n < 3 || times[n - 1] - times[0] < 200) return new float[0];
        int steps = (int) ((times[n - 1] - times[0]) / STEP);
        float[][] rate = new float[3][steps];
        boolean[] gap = new boolean[steps];
        double[] before = at(quats, 0);
        int k = 0;
        for (int i = 0; i < steps; i++) {
            double t = times[0] + (i + 1) * (double) STEP;
            while (k + 2 < n && times[k + 1] < t) k++;
            double wide = times[k + 1] - times[k];
            gap[i] = wide > 30;
            double[] now = Quat.slerp(at(quats, k), at(quats, k + 1), Math.max(0, Math.min(1, (t - times[k]) / Math.max(1e-6, wide))));
            double[] d = Quat.times(Quat.inverse(before), now);
            double scale = (d[0] < 0 ? -2 : 2) * 180 / Math.PI / (STEP / 1000.0); // kleine Drehung: Vektorteil mal zwei ist der Winkel
            for (int a = 0; a < 3; a++) rate[a][i] = (float) (d[a + 1] * scale);
            before = now;
        }
        double[] sum = new double[steps * STEP / BIN + 1];
        int[] count = new int[sum.length];
        for (int i = SIDE; i + SIDE < steps; i++) {
            boolean whole = true;
            for (int j = i - SIDE; j <= i + SIDE; j++) whole &= !gap[j];
            if (!whole) continue;
            double v = 0;
            for (int a = 0; a < 3; a++) { double x = rate[a][i] - (rate[a][i - SIDE] + rate[a][i + SIDE]) / 2; v += x * x; }
            sum[i * STEP / BIN] += v;
            count[i * STEP / BIN]++;
        }
        float[] out = new float[sum.length];
        for (int i = 0; i < out.length; i++) out[i] = count[i] == 0 ? 0 : (float) Math.sqrt(sum[i] / count[i]);
        return out;
    }

    private static double[] at(double[] q, int i) { return new double[] {q[4 * i], q[4 * i + 1], q[4 * i + 2], q[4 * i + 3]}; }
}
