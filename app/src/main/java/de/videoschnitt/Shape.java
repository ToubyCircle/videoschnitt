package de.videoschnitt;

/** Abstandsfeld einer Schriftform: damit bleiben Buchstaben auch bei starker Vergroesserung scharf. Reines Java mit Tests. */
final class Shape {
    /** So viele Bildpunkte um die Kante herum wird der Abstand gespeichert. */
    static final float SPREAD = 32;

    private Shape() {}

    /** Quadrat des Abstands jedes Punkts zum naechsten Punkt, der solid entspricht. */
    private static float[] squares(byte[] cover, int w, int h, boolean solid) {
        float[] f = new float[w * h];
        for (int i = 0; i < f.length; i++) f[i] = (cover[i] & 255) >= 128 == solid ? 0 : 1e12f;
        int n = Math.max(w, h);
        float[] in = new float[n], out = new float[n], z = new float[n + 1];
        int[] v = new int[n];
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) in[y] = f[y * w + x];
            line(in, out, v, z, h);
            for (int y = 0; y < h; y++) f[y * w + x] = out[y];
        }
        for (int y = 0; y < h; y++) {
            System.arraycopy(f, y * w, in, 0, w);
            line(in, out, v, z, w);
            System.arraycopy(out, 0, f, y * w, w);
        }
        return f;
    }

    /** Untere Huelle von Parabeln (Felzenszwalb und Huttenlocher). */
    private static void line(float[] f, float[] d, int[] v, float[] z, int n) {
        int k = 0;
        v[0] = 0; z[0] = -1e20f; z[1] = 1e20f;
        for (int q = 1; q < n; q++) {
            float s;
            while (true) {
                int p = v[k];
                s = (float) (((double) f[q] + (double) q * q - f[p] - (double) p * p) / (2.0 * (q - p)));
                if (s > z[k] || k == 0) break;
                k--;
            }
            if (s <= z[k]) { v[k] = q; z[k + 1] = 1e20f; continue; }
            v[++k] = q; z[k] = s; z[k + 1] = 1e20f;
        }
        k = 0;
        for (int q = 0; q < n; q++) {
            while (z[k + 1] < q) k++;
            d[q] = (q - v[k]) * (float) (q - v[k]) + f[v[k]];
        }
    }

    /** Abstand zur Kante in Bildpunkten, innen positiv. */
    static float[] distance(byte[] cover, int w, int h) {
        float[] in = squares(cover, w, h, false), out = squares(cover, w, h, true);
        for (int i = 0; i < in.length; i++) in[i] = (float) (Math.sqrt(in[i]) - Math.sqrt(out[i]));
        return in;
    }

    /** Mittelt ueber fuenf mal fuenf Punkte, zweimal: aus den Treppen schraeger Kanten werden Geraden. */
    static float[] smooth(float[] in, int w, int h) {
        float[] a = in;
        for (int pass = 0; pass < 4; pass++) {
            float[] b = new float[a.length];
            boolean across = pass % 2 == 0;
            int step = across ? 1 : w, length = across ? w : h, lines = across ? h : w, jump = across ? w : 1;
            for (int l = 0; l < lines; l++) for (int i = 0; i < length; i++) {
                float sum = 0;
                for (int k = -2; k <= 2; k++) sum += a[l * jump + Math.max(0, Math.min(length - 1, i + k)) * step];
                b[l * jump + i * step] = sum / 5;
            }
            a = b;
        }
        return a;
    }

    /** Punkt im Rechteck, der am tiefsten in der Form liegt: x, y und Abstand zur Kante. */
    static float[] deepest(float[] distance, int w, int h, int left, int top, int right, int bottom) {
        float[] best = {(left + right) / 2f, (top + bottom) / 2f, 0};
        for (int y = Math.max(0, top); y < Math.min(h, bottom); y++) for (int x = Math.max(0, left); x < Math.min(w, right); x++)
            if (distance[y * w + x] > best[2]) { best[0] = x + 0.5f; best[1] = y + 0.5f; best[2] = distance[y * w + x]; }
        return best;
    }
}
