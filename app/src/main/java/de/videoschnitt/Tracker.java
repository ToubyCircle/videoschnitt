package de.videoschnitt;

import java.util.Arrays;

/** Verfolgt einen angetippten Punkt durch das Video. Die Drehung der Kamera ist bekannt, gesucht wird nur noch der Rest. Reines Java mit Tests. */
final class Tracker {
    /** Weg eines Punkts in der Aufnahme, 0 bis 1 je Achse. */
    static final class Path {
        final double[] ms;
        final float[] u, v;
        /** Bis hierhin wurde gesucht; lost: der Punkt ging vorher verloren. */
        final double searched;
        final boolean lost;
        Path(double[] ms, float[] u, float[] v, double searched, boolean lost) { this.ms = ms; this.u = u; this.v = v; this.searched = searched; this.lost = lost; }
        double start() { return ms[0]; }
        /** Derselbe Weg, aber nicht laenger als bis t. */
        Path until(double t) {
            int n = ms.length;
            while (n > 1 && ms[n - 1] > t) n--;
            return n == ms.length ? this : new Path(Arrays.copyOf(ms, n), Arrays.copyOf(u, n), Arrays.copyOf(v, n), searched, lost);
        }
        double end() { return ms[ms.length - 1]; }
        double[] at(double t) {
            int hi = ms.length - 1, lo = 0;
            if (t <= ms[0]) return new double[] {u[0], v[0]};
            if (t >= ms[hi]) return new double[] {u[hi], v[hi]};
            while (hi - lo > 1) { int mid = (lo + hi) >>> 1; if (ms[mid] <= t) lo = mid; else hi = mid; }
            double x = (t - ms[lo]) / (ms[hi] - ms[lo]);
            return new double[] {u[lo] + x * (u[hi] - u[lo]), v[lo] + x * (v[hi] - v[lo])};
        }
    }

    private static final int R = 10, N = 2 * R + 1;
    private static final double GOOD = 0.6, GIVE_UP = 700; // ms

    private final Telemetry data;
    private final Lens lens;
    private final double offsetMs, readoutMs;
    private final int w, h;
    private final boolean gyro;
    private final double grain; // Abstand der Musterpunkte in Bogenmass
    private float[] first, now;
    private double[] dir, ex, ey; // Blickrichtung zum Punkt und Achsen des Musters, in der Welt
    private double scale = 1, speedX, speedY, lastMs, goodMs, searched;
    private boolean lost;
    private double[] times = new double[256];
    private float[] us = new float[256], vs = new float[256];
    private int count;

    Tracker(Telemetry data, Lens lens, double offsetMs, double readoutMs, int w, int h) {
        this.data = data; this.lens = lens; this.offsetMs = offsetMs; this.readoutMs = readoutMs; this.w = w; this.h = h;
        gyro = data != null && data.hasMotion();
        grain = 1.6 / (lens.fx * w);
    }

    /** Merkt sich das Muster um den Punkt; false, wenn dort nichts Wiedererkennbares ist. */
    boolean begin(byte[] luma, double ms, double u, double v) {
        double[] q = Steady.attitude(data, ms + offsetMs + readoutMs * (v - 0.5));
        dir = Steady.world(q, lens.ray(u, v));
        double e = 2.0 / w;
        ex = tangent(minus(Steady.world(q, lens.ray(u + e, v)), dir));
        ey = tangent(minus(Steady.world(q, lens.ray(u, v + e * w / h)), dir));
        double[] m = shape(ms, u * w, v * h);
        first = m == null ? null : patch(luma, u * w, v * h, m, 1);
        if (first == null || contrast(first) < 4 || !corner(luma, u * w, v * h, m)) return false;
        normalise(first);
        now = first.clone();
        lastMs = goodMs = searched = ms;
        add(ms, u, v);
        return true;
    }

    /** Wiedererkennbar in beide Richtungen: das Muster darf sich selbst verschoben nicht gleichen. */
    private boolean corner(byte[] luma, double x, double y, double[] m) {
        float[] a = first.clone();
        normalise(a);
        for (int i = 0; i < 8; i++) {
            double t = i * Math.PI / 4;
            float[] p = patch(luma, x + 5 * Math.cos(t), y + 5 * Math.sin(t), m, 1);
            if (p != null && contrast(p) >= 4) { normalise(p); if (match(a, p) > 0.985) return false; }
        }
        return true;
    }

    /** Sucht den Punkt im naechsten Bild; false, sobald er endgueltig verloren ist. */
    boolean next(byte[] luma, double ms) {
        if (lost) return false;
        searched = ms;
        double[] p = project(dir, ms);
        double dt = ms - lastMs;
        lastMs = ms;
        if (p != null) {
            double x = p[0] * w + speedX * dt, y = p[1] * h + speedY * dt;
            double[] m = shape(ms, x, y);
            double[] best = m == null ? null : search(luma, x, y, m, ms - goodMs);
            if (best != null && best[2] > GOOD) {
                double u = best[0] / w, v = best[1] / h;
                double[] old = {p[0] * w, p[1] * h};
                double gap = Math.max(1, ms - goodMs);
                speedX = 0.5 * speedX + 0.5 * (best[0] - old[0]) / gap; speedY = 0.5 * speedY + 0.5 * (best[1] - old[1]) / gap;
                scale = best[3];
                double[] q = Steady.attitude(data, ms + offsetMs + readoutMs * (v - 0.5));
                dir = Steady.world(q, lens.ray(u, v));
                ex = tangent(ex); ey = tangent(ey);
                float[] seen = patch(luma, best[0], best[1], m, scale);
                if (seen != null && best[2] > 0.7 && contrast(seen) > 3) {
                    // Das Aussehen aendert sich beim Naeherkommen, das Muster geht langsam mit
                    normalise(seen);
                    for (int i = 0; i < now.length; i++) now[i] = 0.88f * now[i] + 0.12f * seen[i];
                    normalise(now);
                }
                goodMs = ms;
                add(ms, u, v);
                return true;
            }
        }
        if (ms - goodMs > GIVE_UP) lost = true;
        return !lost;
    }

    Path path() { return new Path(Arrays.copyOf(times, count), Arrays.copyOf(us, count), Arrays.copyOf(vs, count), searched, lost); }

    private void add(double ms, double u, double v) {
        if (count == times.length) { times = Arrays.copyOf(times, 2 * count); us = Arrays.copyOf(us, 2 * count); vs = Arrays.copyOf(vs, 2 * count); }
        times[count] = ms; us[count] = (float) u; vs[count++] = (float) v;
    }

    /** Liefert x, y, Uebereinstimmung und Groesse. */
    private double[] search(byte[] luma, double x, double y, double[] m, double missing) {
        int radius = (int) Math.min(40, (gyro ? 10 : 26) + missing / 25);
        double bx = x, by = y, best = -2, size = scale;
        for (int j = -radius; j <= radius; j += 2) for (int i = -radius; i <= radius; i += 2) {
            double s = score(luma, x + i, y + j, m, scale, 2, now) - 0.0015 * Math.hypot(i, j); // im Zweifel der naechste
            if (s > best) { best = s; bx = x + i; by = y + j; }
        }
        if (best < 0.35) return null;
        best = -2;
        for (double s : new double[] {scale, scale * 0.96, scale * 1.04}) {
            double cx = bx, cy = by, c = score(luma, cx, cy, m, s, 1, now);
            for (double d = 1; d > 0.2; d /= 2) for (int k = 0; k < 12; k++) {
                double tx = cx, ty = cy, tc = c;
                for (int i = 0; i < 4; i++) {
                    double ax = cx + (i == 0 ? d : i == 1 ? -d : 0), ay = cy + (i == 2 ? d : i == 3 ? -d : 0), v = score(luma, ax, ay, m, s, 1, now);
                    if (v > tc) { tc = v; tx = ax; ty = ay; }
                }
                if (tc <= c) break;
                c = tc; cx = tx; cy = ty;
            }
            if (c > best + (s == scale ? 0 : 0.002)) { best = c; size = s; x = cx; y = cy; }
        }
        // Solange das erste Bild des Punkts noch passt, entscheidet es: so wandert der Punkt nicht langsam davon
        double c = score(luma, x, y, m, size, 1, first), fx = x, fy = y;
        for (double d = 1; d > 0.1; d /= 2) for (int k = 0; k < 3; k++) {
            double tx = fx, ty = fy, tc = c;
            for (int i = 0; i < 4; i++) {
                double ax = fx + (i == 0 ? d : i == 1 ? -d : 0), ay = fy + (i == 2 ? d : i == 3 ? -d : 0), v = score(luma, ax, ay, m, size, 1, first);
                if (v > tc) { tc = v; tx = ax; ty = ay; }
            }
            if (tc <= c) break;
            c = tc; fx = tx; fy = ty;
        }
        if (c > 0.8) { x = fx; y = fy; }
        return new double[] {x, y, best, Math.max(0.3, Math.min(8, size))};
    }

    /** Wie sich ein Schritt auf dem Muster im Bild auswirkt, in Bildpunkten: dx/dex, dx/dey, dy/dex, dy/dey. */
    private double[] shape(double ms, double x, double y) {
        double e = 4 * grain;
        double[] c = project(dir, ms), a = project(plus(dir, ex, e), ms), b = project(plus(dir, ey, e), ms);
        if (a == null || b == null || c == null) return null;
        return new double[] {(a[0] - c[0]) * w / 4, (b[0] - c[0]) * w / 4, (a[1] - c[1]) * h / 4, (b[1] - c[1]) * h / 4};
    }

    /** Richtung in der Welt als Ort im Bild; die Zeile bestimmt den Zeitpunkt ihrer Aufnahme. */
    private double[] project(double[] world, double ms) {
        double v = 0.5;
        double[] p = null;
        for (int k = 0; k < (readoutMs == 0 ? 1 : 3); k++) {
            double[] c = Steady.camera(Steady.attitude(data, ms + offsetMs + readoutMs * (v - 0.5)), world);
            p = lens.project(c[0], c[1], c[2]);
            if (p == null) return null;
            v = Math.max(0, Math.min(1, p[1]));
        }
        return p;
    }

    private float[] patch(byte[] luma, double x, double y, double[] m, double scale) {
        float[] out = new float[N * N];
        double a = m[0] * scale, b = m[1] * scale, c = m[2] * scale, d = m[3] * scale;
        double ex = R * (Math.abs(a) + Math.abs(b)), ey = R * (Math.abs(c) + Math.abs(d));
        if (x < -ex / 2 || y < -ey / 2 || x > w + ex / 2 || y > h + ey / 2) return null;
        for (int j = -R, k = 0; j <= R; j++) for (int i = -R; i <= R; i++, k++) out[k] = sample(luma, x + a * i + b * j, y + c * i + d * j);
        return out;
    }

    private float sample(byte[] luma, double x, double y) {
        x = Math.max(0, Math.min(w - 1.001, x - 0.5)); y = Math.max(0, Math.min(h - 1.001, y - 0.5));
        int i = (int) x, j = (int) y, k = j * w + i;
        float fx = (float) (x - i), fy = (float) (y - j);
        return (1 - fy) * ((1 - fx) * (luma[k] & 255) + fx * (luma[k + 1] & 255)) + fy * ((1 - fx) * (luma[k + w] & 255) + fx * (luma[k + w + 1] & 255));
    }

    /** Aehnlichkeit zum Muster von -1 bis 1, unabhaengig von Helligkeit und Kontrast. */
    private double score(byte[] luma, double x, double y, double[] m, double scale, int step, float[] pattern) {
        if (x < 0 || y < 0 || x > w || y > h) return -2;
        double a = m[0] * scale, b = m[1] * scale, c = m[2] * scale, d = m[3] * scale;
        double s = 0, ss = 0, sp = 0, p = 0, pp = 0;
        int n = 0;
        for (int j = -R; j <= R; j += step) for (int i = -R; i <= R; i += step) {
            float v = sample(luma, x + a * i + b * j, y + c * i + d * j), t = pattern[(j + R) * N + i + R];
            s += v; ss += v * v; sp += v * t; p += t; pp += t * t; n++;
        }
        double vv = ss - s * s / n, tt = pp - p * p / n;
        return vv < 4 * n || tt < 1e-9 ? -1 : (sp - s * p / n) / Math.sqrt(vv * tt);
    }

    private static double match(float[] a, float[] b) { double s = 0; for (int i = 0; i < a.length; i++) s += a[i] * b[i]; return s; }

    private static double contrast(float[] a) {
        double s = 0, ss = 0;
        for (float v : a) { s += v; ss += v * v; }
        return Math.sqrt(Math.max(0, ss / a.length - s * s / a.length / a.length));
    }

    private static void normalise(float[] a) {
        double s = 0, ss = 0;
        for (float v : a) s += v;
        s /= a.length;
        for (float v : a) ss += (v - s) * (v - s);
        ss = Math.sqrt(Math.max(1e-9, ss));
        for (int i = 0; i < a.length; i++) a[i] = (float) ((a[i] - s) / ss);
    }

    private static double[] minus(double[] a, double[] b) { return new double[] {a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }
    private static double[] plus(double[] a, double[] b, double f) { return new double[] {a[0] + f * b[0], a[1] + f * b[1], a[2] + f * b[2]}; }

    /** Anteil quer zur Blickrichtung, auf Laenge 1. */
    private double[] tangent(double[] a) {
        double d = a[0] * dir[0] + a[1] * dir[1] + a[2] * dir[2];
        double[] t = plus(a, dir, -d);
        double n = Math.sqrt(t[0] * t[0] + t[1] * t[1] + t[2] * t[2]);
        return new double[] {t[0] / n, t[1] / n, t[2] / n};
    }
}
