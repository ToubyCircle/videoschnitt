package de.videoschnitt;

/** Berechnet den ruhigen Kameraweg und dazu, wie jedes Bild gedreht und vergroessert werden muss. Reines Java mit Tests. */
final class Steady {
    static final int ROWS = 17;
    /** Schaerfentiefe der Glaettung in Sekunden je Stufe: aus, leicht, mittel, stark. */
    private static final double[] SECONDS = {0, 0.25, 0.6, 1.4};
    private static final double STEP = 5; // ms
    private static final double MOST_ZOOM = 1.9;

    private final Telemetry data;
    final Lens lens;
    /** 1: gerade Linien bleiben gerade; gegen 0: Fischaugen-Blick bleibt erhalten. */
    final double straight;
    private final double readoutMs, aspect;
    private final double[] smooth; // Quaternionen im Raster STEP
    private final double start;
    private final float[] focal; // Brennweite der Ausgabe im Raster FOCAL_STEP, in halben Bildhoehen
    private static final double FOCAL_STEP = 40;

    /** aspect: Breite durch Hoehe des Films. */
    Steady(Telemetry data, Lens lens, int level, double straight, double aspect, long durationMs) {
        this.data = data;
        this.lens = lens;
        this.straight = straight;
        this.aspect = aspect;
        boolean moving = level > 0 && data != null && data.hasMotion();
        readoutMs = !moving ? 0 : data.readoutMs != 0 ? data.readoutMs : lens.readoutMs;
        start = moving ? data.times[0] : 0;
        if (!moving) {
            smooth = null;
            focal = new float[] {(float) needed(0, null)};
            return;
        }
        int n = (int) ((data.times[data.times.length - 1] - start) / STEP) + 1;
        double[][] raw = new double[n][];
        for (int i = 0; i < n; i++) raw[i] = attitude(start + i * STEP);
        double[][] calm = calm(raw, SECONDS[level]);
        int frames = (int) (durationMs / FOCAL_STEP) + 2;
        double rest = needed(0, null);
        double[] need = new double[frames], blend = new double[frames];
        boolean strained = false;
        for (int f = 0; f < frames; f++) {
            double t = f * FOCAL_STEP;
            need[f] = needed(t, at(calm, t));
            blend[f] = 1;
            if (need[f] > rest * MOST_ZOOM) {
                // Bei Rollen und harten Kurven der Bewegung folgen, statt immer weiter hineinzuzoomen
                double lo = 0, hi = 1;
                double[] q = attitude(t), s = at(calm, t);
                for (int k = 0; k < 7; k++) { double mid = (lo + hi) / 2; if (needed(t, Quat.slerp(q, s, mid)) > rest * MOST_ZOOM) hi = mid; else lo = mid; }
                blend[f] = lo;
                strained = true;
            }
        }
        if (strained) {
            blend = soften(blend, 10, false);
            for (int i = 0; i < n; i++) {
                double x = Math.max(0, Math.min(frames - 1.001, (start + i * STEP) / FOCAL_STEP));
                double b = blend[(int) x] + (x - (int) x) * (blend[(int) x + 1] - blend[(int) x]);
                if (b < 0.999) calm[i] = Quat.slerp(raw[i], calm[i], b);
            }
            for (int f = 0; f < frames; f++) need[f] = needed(f * FOCAL_STEP, at(calm, f * FOCAL_STEP));
        }
        smooth = new double[4 * n];
        for (int i = 0; i < n; i++) System.arraycopy(calm[i], 0, smooth, 4 * i, 4);
        need = soften(need, 40, true);
        focal = new float[frames];
        for (int f = 0; f < frames; f++) focal[f] = (float) need[f];
    }

    /** Glaettet vor und zurueck; bei schnellen Drehungen weniger, damit das Bild der Kamera folgt. */
    private static double[][] calm(double[][] raw, double seconds) {
        int n = raw.length;
        double[] speed = new double[n];
        for (int i = 1; i < n; i++) speed[i] = Quat.angle(raw[i - 1], raw[i]) / (STEP / 1000);
        // Nur anhaltende Drehungen zaehlen, kein Zittern: Weg ueber eine Drittelsekunde
        int w = (int) (170 / STEP);
        double[] tau = new double[n];
        for (int i = 0; i < n; i++) {
            int a = Math.max(0, i - w), b = Math.min(n - 1, i + w);
            double turn = b > a ? Quat.angle(raw[a], raw[b]) / ((b - a) * STEP / 1000) : 0;
            tau[i] = seconds / (1 + turn * turn / 4);
        }
        tau = soften(tau, 40, false);
        double[][] q = raw.clone();
        for (int pass = 0; pass < 2; pass++) {
            double[][] f = new double[n][], b = new double[n][];
            f[0] = q[0];
            for (int i = 1; i < n; i++) f[i] = Quat.slerp(f[i - 1], q[i], 1 - Math.exp(-STEP / 1000 / (tau[i] / 2 + 1e-3)));
            b[n - 1] = q[n - 1];
            for (int i = n - 2; i >= 0; i--) b[i] = Quat.slerp(b[i + 1], q[i], 1 - Math.exp(-STEP / 1000 / (tau[i] / 2 + 1e-3)));
            double[][] mix = new double[n][];
            for (int i = 0; i < n; i++) mix[i] = Quat.slerp(f[i], b[i], 0.5); // Mittel beider Richtungen hebt die Verzoegerung auf
            q = mix;
        }
        return q;
    }

    /** Gleitendes Maximum (oder Minimum) und danach Mittelwert: glatt, aber nie auf der falschen Seite. */
    private static double[] soften(double[] in, int radius, boolean max) {
        int n = in.length;
        double[] ext = new double[n], out = new double[n];
        java.util.ArrayDeque<Integer> d = new java.util.ArrayDeque<>();
        for (int i = 0; i < n + radius; i++) {
            if (i < n) {
                while (!d.isEmpty() && (max ? in[d.peekLast()] <= in[i] : in[d.peekLast()] >= in[i])) d.pollLast();
                d.addLast(i);
            }
            int c = i - radius;
            if (c < 0) continue;
            while (d.peekFirst() < c - radius) d.pollFirst();
            ext[c] = in[d.peekFirst()];
        }
        double[] work = ext;
        int half = radius / 2;
        for (int pass = 0; pass < 2; pass++) {
            double[] sum = new double[n + 1];
            for (int i = 0; i < n; i++) sum[i + 1] = sum[i] + work[i];
            out = new double[n];
            for (int i = 0; i < n; i++) { int a = Math.max(0, i - half), b = Math.min(n, i + half + 1); out[i] = (sum[b] - sum[a]) / (b - a); }
            work = out;
        }
        return out;
    }

    private double[] at(double[][] grid, double ms) {
        double x = Math.max(0, Math.min(grid.length - 1, (ms - start) / STEP));
        int i = (int) Math.min(grid.length - 2, x);
        return i < 0 ? grid[0] : Quat.slerp(grid[i], grid[i + 1], x - i);
    }

    private double[] smoothAt(double ms) {
        int n = smooth.length / 4;
        double x = Math.max(0, Math.min(n - 1, (ms - start) / STEP));
        int i = (int) Math.max(0, Math.min(n - 2, x));
        if (n < 2) return new double[] {smooth[0], smooth[1], smooth[2], smooth[3]};
        return Quat.slerp(four(smooth, i), four(smooth, i + 1), x - i);
    }

    private static double[] four(double[] a, int i) { return new double[] {a[4 * i], a[4 * i + 1], a[4 * i + 2], a[4 * i + 3]}; }

    /** Gemessene Lage der Kamera. */
    private double[] attitude(double ms) {
        double[] t = data.times;
        int lo = 0, hi = t.length - 1;
        if (ms <= t[0]) return four(data.quats, 0);
        if (ms >= t[hi]) return four(data.quats, hi);
        while (hi - lo > 1) { int mid = (lo + hi) >>> 1; if (t[mid] <= ms) lo = mid; else hi = mid; }
        return Quat.slerp(four(data.quats, lo), four(data.quats, hi), (ms - t[lo]) / (t[hi] - t[lo]));
    }

    /** Dreht eine Richtung des ruhigen Bildes in die der Aufnahme; Bildachsen x rechts, y unten, z vorn, zeilenweise. */
    private double[] turn(double ms, double[] calm) {
        double[] m = Quat.matrix(Quat.times(Quat.inverse(attitude(ms)), calm));
        for (int i : new int[] {1, 2, 3, 6}) m[i] = -m[i]; // Kreiselachsen: y oben, z hinten
        return m;
    }

    /** Matrizen fuer ROWS Bildzeilen von oben nach unten, je 9 Werte spaltenweise wie in OpenGL. */
    float[] matrices(double ms) {
        float[] out = new float[9 * ROWS];
        double[] calm = smooth == null ? null : smoothAt(ms);
        for (int r = 0; r < ROWS; r++) {
            double[] m = calm == null ? new double[] {1, 0, 0, 0, 1, 0, 0, 0, 1} : turn(ms + readoutMs * (r / (ROWS - 1.0) - 0.5), calm);
            for (int i = 0; i < 9; i++) out[9 * r + i % 3 * 3 + i / 3] = (float) m[i];
        }
        return out;
    }

    float focal(double ms) {
        double x = Math.max(0, Math.min(focal.length - 1, ms / FOCAL_STEP));
        int i = (int) x;
        return i >= focal.length - 1 ? focal[focal.length - 1] : (float) (focal[i] + (x - i) * (focal[i + 1] - focal[i]));
    }

    /** Punkt der Ausgabe (x und y in halben Bildhoehen, y nach unten) in der Aufnahme, 0 bis 1. Gleiche Rechnung wie im Shader. */
    double[] map(double x, double y, double f, float[] rows) {
        x /= f; y /= f;
        double r = Math.sqrt(x * x + y * y), a = Math.atan(straight * r) / straight, s = r < 1e-9 ? 1 : Math.sin(a) / r;
        double dx = x * s, dy = y * s, dz = Math.cos(a), row = 0.5;
        double[] p = null;
        for (int k = 0; k < 3; k++) {
            double at = Math.max(0, Math.min(1, row)) * (ROWS - 1);
            int i = (int) Math.min(ROWS - 2, at);
            double t = at - i;
            double[] v = new double[3];
            for (int c = 0; c < 3; c++)
                v[c] = (1 - t) * (rows[9 * i + c] * dx + rows[9 * i + 3 + c] * dy + rows[9 * i + 6 + c] * dz)
                        + t * (rows[9 * i + 9 + c] * dx + rows[9 * i + 12 + c] * dy + rows[9 * i + 15 + c] * dz);
            p = lens.project(v[0], v[1], v[2]);
            if (p == null) return null;
            row = p[1];
        }
        return p;
    }

    /** Kleinste Brennweite, bei der kein schwarzer Rand zu sehen ist. */
    private double needed(double ms, double[] calm) {
        float[] rows = new float[9 * ROWS];
        for (int r = 0; r < ROWS; r++) {
            if (calm == null) { rows[9 * r] = rows[9 * r + 4] = rows[9 * r + 8] = 1; continue; }
            // Fuer den Rand genuegen drei Stuetzstellen
            if (r % 8 == 0) {
                double[] m = turn(ms + readoutMs * (r / (ROWS - 1.0) - 0.5), calm);
                for (int i = 0; i < 9; i++) rows[9 * r + i % 3 * 3 + i / 3] = (float) m[i];
            }
        }
        if (calm != null) for (int r = 0; r < ROWS; r++) if (r % 8 != 0) for (int i = 0; i < 9; i++) {
            int a = r / 8 * 8;
            rows[9 * r + i] = rows[9 * a + i] + (r - a) / 8f * (rows[9 * (a + 8) + i] - rows[9 * a + i]);
        }
        double lo = 0.05, hi = 40;
        for (int k = 0; k < 14; k++) {
            double mid = Math.sqrt(lo * hi);
            if (covered(mid, rows)) hi = mid; else lo = mid;
        }
        return hi;
    }

    private boolean covered(double f, float[] rows) {
        for (int i = 0; i < 28; i++) {
            double t = (i % 7) / 3.5 - 1, x, y;
            switch (i / 7) { case 0: x = t; y = -1; break; case 1: x = 1; y = t; break; case 2: x = -t; y = 1; break; default: x = -1; y = -t; }
            double[] p = map(x * aspect, y, f, rows);
            if (p == null || p[0] < 0.001 || p[0] > 0.999 || p[1] < 0.001 || p[1] > 0.999) return false;
        }
        return true;
    }
}
