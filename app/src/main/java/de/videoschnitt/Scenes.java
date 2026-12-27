package de.videoschnitt;

import java.util.Arrays;

/** Bewertet anhand kleiner Vorschaubilder, wo in einem Video etwas passiert. */
final class Scenes {
    static final int W = 32, H = 18;

    /** Abstand der Proben in Millisekunden. */
    final long stepMs;
    /** 0 (langweilig) bis 1 (viel los) je Abschnitt zwischen zwei Proben. */
    final float[] action;
    /** true: in diesem Abschnitt wechselt die Szene (harter Schnitt im Original). */
    final boolean[] change;

    Scenes(long stepMs, float[] action, boolean[] change) { this.stepMs = stepMs; this.action = action; this.change = change; }

    /** luma: je Probe W*H Helligkeiten von 0 bis 255; null, wenn die Probe nicht lesbar war. */
    static Scenes rate(float[][] luma, long stepMs) {
        int n = Math.max(1, luma.length - 1);
        float[] diff = new float[n], jump = new float[n], action = new float[n];
        boolean[] change = new boolean[n];
        Arrays.fill(diff, -1);
        int last = -1;
        for (int i = 0; i < luma.length; i++) {
            if (luma[i] == null) continue;
            if (last >= 0) {
                float d = difference(luma[last], luma[i]);
                // Zwei Proben koennen dasselbe Schluesselbild liefern, dann zaehlt erst das naechste neue
                if (d == 0 && i < luma.length - 1) continue;
                for (int k = last; k < i; k++) diff[k] = d / (i - last);
                jump[i - 1] = d;
            }
            last = i;
        }
        for (int i = 0; i < n; i++) if (diff[i] < 0) diff[i] = 0;
        float[] sorted = diff.clone();
        Arrays.sort(sorted);
        float median = sorted[n / 2];
        for (int i = 0; i < n; i++) {
            if (jump[i] <= 45 || jump[i] <= 3 * Math.max(4, median)) continue;
            // Ein harter Schnitt ist keine Bewegung und soll den Massstab nicht verzerren
            change[i] = true;
            float d = diff[i];
            for (int k = i; k >= 0 && diff[k] == d && (k == i || jump[k] == 0); k--) diff[k] = -1;
        }
        for (int i = 0; i < n; i++) if (diff[i] < 0) diff[i] = 0;
        sorted = diff.clone();
        Arrays.sort(sorted);
        float high = Math.max(6, sorted[(int) (0.9 * (n - 1))]);
        for (int i = 0; i < n; i++) {
            float value = Math.min(1, diff[i] / high);
            // Fast einfarbige Bilder: Signalverlust, Linse im Gras, Schwarzbild
            if (i < luma.length && luma[i] != null && spread(luma[i]) < 8) value *= 0.15f;
            action[i] = value;
        }
        return new Scenes(stepMs, action, change);
    }

    private static float difference(float[] a, float[] b) {
        float sum = 0;
        for (int i = 0; i < a.length; i++) sum += Math.abs(a[i] - b[i]);
        return sum / a.length;
    }

    private static float spread(float[] a) {
        double mean = 0, var = 0;
        for (float v : a) mean += v;
        mean /= a.length;
        for (float v : a) var += (v - mean) * (v - mean);
        return (float) Math.sqrt(var / a.length);
    }

    /** Durchschnittliche Bewertung; Ausschnitte ueber einen Szenenwechsel hinweg werden abgewertet. */
    double score(long fromMs, long toMs) {
        int a = clamp(fromMs / stepMs), b = clamp((toMs - 1) / stepMs);
        double sum = 0;
        for (int i = a; i <= b; i++) sum += change[i] ? -1 : action[i];
        return sum / (b - a + 1);
    }

    private int clamp(long i) { return (int) Math.max(0, Math.min(action.length - 1, i)); }
}
