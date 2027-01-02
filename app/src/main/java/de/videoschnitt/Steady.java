package de.videoschnitt;

/** Berechnet den ruhigen Kameraweg und dazu, wie jedes Bild gedreht und vergroessert werden muss. Reines Java mit Tests. */
final class Steady {
    static final int ROWS = 17;
    static final int DYNAMIC = 0, FIXED = 1, NONE = 2;
    private static final double STEP = 5, FOCAL_STEP = 40; // ms

    /** Alles, was die Berechnung beeinflusst. */
    static final class Settings {
        /** 0 bis 100. */
        int smooth = 50, horizon = 0, straight = 100;
        int zoom = DYNAMIC;
        /** Staerkster Zoom in Prozent; darueber folgt das Bild der Kamera. */
        int most = 190;
        /** Auslesedauer in Millisekunden oder negativ fuer die Angabe der Kamera. */
        double readoutMs = -1;
        /** So viel spaeter wurden die Bewegungsdaten aufgezeichnet. */
        double offsetMs;
        /** Wege der Punkte, die das Bild festhalten soll, nach Beginn geordnet. */
        java.util.List<Tracker.Path> aims = new java.util.ArrayList<>();
        /** So viele Millisekunden dauert der Schwenk zum jeweiligen Punkt; fehlt der Eintrag, gilt RAMP. */
        java.util.List<Double> ramps = new java.util.ArrayList<>(), releases = new java.util.ArrayList<>(); // releases: dasselbe beim Loslassen
        /** Punkte in die Bildmitte holen statt sie dort zu halten, wo sie sind. */
        boolean centre;
        double seconds() { return smooth <= 0 ? 0 : 0.08 * Math.pow(2.5 / 0.08, smooth / 100.0); }
    }

    private final Telemetry data;
    final Lens lens;
    /** 1: gerade Linien bleiben gerade; gegen 0: Fischaugen-Blick bleibt erhalten. */
    final double straight;
    private final double readoutMs, offsetMs, aspect;
    private final double[] smooth; // Quaternionen im Raster STEP
    private final java.util.List<Tracker.Path> aims;
    private final double start, focalStart;
    private final float[] focal; // Brennweite der Ausgabe im Raster FOCAL_STEP, in halben Bildhoehen
    /** Brennweite ganz ohne Stabilisierung, Massstab fuer die Zoomanzeige. */
    final float rest;

    /** aspect: Breite durch Hoehe des Films; berechnet wird nur der Bereich fromMs bis toMs des Originals. */
    Steady(Telemetry data, Lens lens, Settings set, double aspect, double fromMs, double toMs) {
        this.data = data;
        this.lens = lens;
        this.aspect = aspect;
        straight = Math.max(0.01, set.straight / 100.0);
        offsetMs = set.offsetMs;
        aims = set.aims;
        boolean level = set.horizon > 0 && data != null && data.upright;
        boolean moving = data != null && data.hasMotion() && (set.smooth > 0 || level) || !aims.isEmpty();
        readoutMs = !moving || data == null ? 0 : set.readoutMs >= 0 ? Math.copySign(set.readoutMs, data.readoutMs) : data.readoutMs != 0 ? data.readoutMs : lens.readoutMs;
        start = focalStart = Math.max(0, fromMs);
        double none = needed(0, null);
        rest = (float) none;
        if (!moving) {
            smooth = null;
            focal = new float[] {rest};
            return;
        }
        int n = Math.max(2, (int) ((toMs - start) / STEP) + 2);
        double[][] raw = new double[n][];
        for (int i = 0; i < n; i++) raw[i] = attitude(start + i * STEP);
        double[][] calm = set.smooth > 0 && data != null ? calm(raw, set.seconds()) : raw.clone();
        if (level) for (int i = 0; i < n; i++) calm[i] = upright(calm[i], set.horizon / 100.0);
        double held = -1e9;
        for (int k = 0; k < aims.size(); k++) {
            Tracker.Path a = aims.get(k);
            // In die Mitte geht es schon vor dem Punkt; loest er einen anderen ab, laufen beide kurz nebeneinander her
            aim(calm, a, k < set.ramps.size() ? Math.max(1, set.ramps.get(k)) : RAMP, k < set.releases.size() ? Math.max(1, set.releases.get(k)) : RAMP, set.centre, set.centre && a.start() > held, level ? set.horizon / 100.0 : 0);
            held = a.end();
        }
        int frames = Math.max(2, (int) ((toMs - start) / FOCAL_STEP) + 2);
        double[] need = new double[frames], blend = new double[frames];
        double cap = none * Math.max(1.05, set.most / 100.0);
        boolean strained = false;
        for (int f = 0; f < frames; f++) {
            double t = start + f * FOCAL_STEP;
            blend[f] = 1;
            if (set.zoom == NONE) { need[f] = none; continue; }
            need[f] = needed(t, at(calm, t));
            if (need[f] > cap) {
                // Bei Rollen und harten Kurven der Bewegung folgen, statt immer weiter hineinzuzoomen
                double lo = 0, hi = 1;
                double[] q = attitude(t), s = at(calm, t);
                for (int k = 0; k < 7; k++) { double mid = (lo + hi) / 2; if (needed(t, Quat.slerp(q, s, mid)) > cap) hi = mid; else lo = mid; }
                blend[f] = lo;
                strained = true;
            }
        }
        if (strained) {
            blend = soften(blend, 10, false);
            for (int i = 0; i < n; i++) {
                double x = Math.max(0, Math.min(frames - 1.001, i * STEP / FOCAL_STEP));
                double b = blend[(int) x] + (x - (int) x) * (blend[(int) x + 1] - blend[(int) x]);
                if (b < 0.999) calm[i] = Quat.slerp(raw[i], calm[i], b);
            }
            for (int f = 0; f < frames; f++) { double t = start + f * FOCAL_STEP; need[f] = needed(t, at(calm, t)); }
        }
        smooth = new double[4 * n];
        for (int i = 0; i < n; i++) System.arraycopy(calm[i], 0, smooth, 4 * i, 4);
        if (set.zoom == DYNAMIC) need = soften(need, 40, true);
        if (set.zoom == FIXED) { double most = 0; for (double v : need) most = Math.max(most, v); java.util.Arrays.fill(need, most); }
        focal = new float[frames];
        for (int f = 0; f < frames; f++) focal[f] = (float) need[f];
    }

    /** Der fertige Kameraweg in einem Block; Eingaben wie Lagedaten, Objektiv und Punkte gehoeren nicht dazu. */
    java.nio.ByteBuffer pack() {
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(12 + 4 * focal.length + (smooth == null ? 0 : 4 * smooth.length)).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.putFloat(rest).putInt(focal.length).putInt(smooth == null ? -1 : smooth.length);
        for (float f : focal) b.putFloat(f);
        if (smooth != null) for (double s : smooth) b.putFloat((float) s);
        b.flip();
        return b;
    }

    /** Setzt einen aufbewahrten Kameraweg wieder ein; die uebrigen Angaben muessen dieselben sein wie beim Berechnen. */
    Steady(Telemetry data, Lens lens, Settings set, double aspect, double fromMs, java.nio.ByteBuffer kept) {
        this.data = data;
        this.lens = lens;
        this.aspect = aspect;
        straight = Math.max(0.01, set.straight / 100.0);
        offsetMs = set.offsetMs;
        aims = set.aims;
        start = focalStart = Math.max(0, fromMs);
        kept.order(java.nio.ByteOrder.LITTLE_ENDIAN);
        rest = kept.getFloat();
        int f = kept.getInt(), n = kept.getInt();
        if (f < 1 || n == 0 || kept.remaining() != 4L * f + 4L * Math.max(0, n)) throw new IllegalArgumentException("Laenge");
        focal = new float[f];
        for (int i = 0; i < f; i++) focal[i] = kept.getFloat();
        smooth = n < 0 ? null : new double[n];
        for (int i = 0; i < n; i++) smooth[i] = kept.getFloat();
        readoutMs = smooth == null || data == null ? 0 : set.readoutMs >= 0 ? Math.copySign(set.readoutMs, data.readoutMs) : data.readoutMs != 0 ? data.readoutMs : lens.readoutMs;
    }

    /** Uebliche Dauer eines Schwenks in ms. */
    static final double RAMP = 700;

    /** Dreht den ruhigen Kameraweg so, dass der Punkt an seinem Platz im Bild bleibt; davor und danach geht es weich ueber. */
    private void aim(double[][] calm, Tracker.Path a, double ramp, double release, boolean centre, boolean early, double horizon) {
        int n = calm.length, from = (int) Math.floor((a.start() - ramp - start) / STEP), to = (int) Math.ceil((a.end() + release - start) / STEP), size = to - from + 1;
        double[][] dirs = new double[size][];
        for (int i = 0; i < size; i++) {
            double t = Math.max(a.start(), Math.min(a.end(), start + (from + i) * STEP));
            double[] p = a.at(t);
            dirs[i] = world(attitude(t + readoutMs * (p[1] - 0.5)), lens.ray(p[0], p[1]));
        }
        // Mit Kreisel ist die Richtung in der Welt fast ruhig, was bleibt, ist Messrauschen; ohne steckt das Wackeln noch darin
        int radius = (int) ((data != null && data.hasMotion() ? 90 : 10) / STEP);
        for (int pass = 0; pass < 2; pass++) dirs = average(dirs, radius);
        double[] ahead = {0, 0, -1}, first = dirs[(int) Math.round((a.start() - start) / STEP) - from];
        double[] place = centre ? ahead : Quat.turn(Quat.inverse(at(calm, a.start())), first);
        for (int i = Math.max(0, from); i <= Math.min(n - 1, to); i++) {
            double t = start + i * STEP, x = Math.min(1, Math.min((t - a.start()) / ramp + (early ? 1 : 0), (a.end() - t) / release + 1));
            if (x <= 0) continue;
            double[] q = calm[i], w = dirs[i - from];
            for (int k = 0; k < (horizon > 0 ? 3 : 1); k++) {
                if (k > 0) q = upright(q, horizon);
                q = Quat.unit(Quat.times(Quat.between(Quat.turn(q, place), w), q));
            }
            calm[i] = Quat.slerp(calm[i], q, x * x * (3 - 2 * x));
        }
    }

    private static double[][] average(double[][] in, int radius) {
        int n = in.length;
        double[][] sum = new double[n + 1][3], out = new double[n][];
        for (int i = 0; i < n; i++) for (int c = 0; c < 3; c++) sum[i + 1][c] = sum[i][c] + in[i][c];
        for (int i = 0; i < n; i++) {
            int r = Math.min(radius, Math.min(i, n - 1 - i)); // zu den Enden hin gleichmaessig enger, sonst zieht es sie zur Mitte
            double x = sum[i + r + 1][0] - sum[i - r][0], y = sum[i + r + 1][1] - sum[i - r][1], z = sum[i + r + 1][2] - sum[i - r][2], l = Math.sqrt(x * x + y * y + z * z);
            out[i] = new double[] {x / l, y / l, z / l};
        }
        return out;
    }

    /** Wo der Punkt, der zu dieser Zeit gilt, im fertigen Bild steht (halbe Bildhoehen, y nach unten); null, wenn keiner gilt. */
    double[] aimed(double ms, double f) {
        Tracker.Path a = null;
        for (Tracker.Path p : aims) if (ms >= p.start() - 1 && ms <= p.end() + 20) a = p;
        if (a == null || smooth == null) return null;
        double[] p = a.at(ms), d = lens.ray(p[0], p[1]), m = turn(ms + readoutMs * (p[1] - 0.5), smoothAt(ms));
        double x = m[0] * d[0] + m[3] * d[1] + m[6] * d[2], y = m[1] * d[0] + m[4] * d[1] + m[7] * d[2], z = m[2] * d[0] + m[5] * d[1] + m[8] * d[2];
        double r = Math.hypot(x, y), angle = Math.atan2(r, z) * straight;
        if (angle > 1.5) return null;
        double s = r < 1e-9 ? 0 : Math.tan(angle) / straight / r * f;
        return new double[] {x * s, y * s};
    }

    /** Bildrichtung (x rechts, y unten, z vorn) in der Welt und zurueck; Kreiselachsen: y oben, z hinten. */
    static double[] world(double[] q, double[] d) { return Quat.turn(q, new double[] {d[0], -d[1], -d[2]}); }

    static double[] camera(double[] q, double[] w) { double[] d = Quat.turn(Quat.inverse(q), w); return new double[] {d[0], -d[1], -d[2]}; }

    /** Richtet den Horizont waagrecht aus; beim Blick steil nach oben oder unten laesst die Wirkung nach. */
    static double[] upright(double[] q, double amount) {
        double[] m = Quat.matrix(q);
        double fx = -m[2], fy = -m[5], fz = -m[8], flat = Math.hypot(fx, fy); // Blickrichtung; Welt: z zeigt nach unten
        if (flat < 0.05) return q;
        double rx = -fy / flat, ry = fx / flat; // rechts
        // oben = hinten x rechts
        double ux = fz * ry, uy = -fz * rx, uz = -(fx * ry - fy * rx);
        double[] level = Quat.of(rx, ux, -fx, ry, uy, -fy, 0, uz, -fz);
        return Quat.slerp(q, level, amount * Math.min(1, Math.max(0, (flat - 0.05) / 0.35)));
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
    private double[] attitude(double ms) { return attitude(data, ms + offsetMs); }

    static double[] attitude(Telemetry data, double ms) {
        if (data == null || !data.hasMotion()) return new double[] {1, 0, 0, 0};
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

    /** Halbe Breite und Hoehe des ganzen Kamerabilds im fertigen Bild (halbe Bildhoehen), im Mittel ueber den Bereich. */
    double[] span(double fromMs, double toMs, double fov) {
        double f = 0;
        for (int i = 0; i < 20; i++) f += focal(fromMs + (toMs - fromMs) * (i + 0.5) / 20) / 20 / fov;
        double[] out = new double[2];
        for (int i = 0; i < 2; i++) {
            double[] d = i == 0 ? lens.ray(1, lens.cy) : lens.ray(lens.cx, 1);
            out[i] = f * Math.tan(Math.min(1.35, straight * Math.acos(d[2]))) / straight;
        }
        return out;
    }

    float focal(double ms) {
        double x = Math.max(0, Math.min(focal.length - 1, (ms - focalStart) / FOCAL_STEP));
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
