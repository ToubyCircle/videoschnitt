package de.videoschnitt;

/** Fischaugen-Modell wie bei OpenCV. Brennweite und Mitte sind Anteile von Bildbreite und Bildhoehe. */
final class Lens {
    final String name;
    final double fx, fy, cx, cy, readoutMs;
    final double[] k;
    /** Bis zu diesem Winkel ist das Modell eindeutig. */
    final double limit;

    Lens(String name, double fx, double fy, double cx, double cy, double[] k, double readoutMs) {
        this.name = name; this.fx = fx; this.fy = fy; this.cx = cx; this.cy = cy; this.k = k; this.readoutMs = readoutMs;
        double t = 0;
        while (t < 1.75) {
            double a = (t + 0.01) * (t + 0.01);
            if (1 + a * (3 * k[0] + a * (5 * k[1] + a * (7 * k[2] + a * 9 * k[3]))) <= 0.02) break;
            t += 0.01;
        }
        limit = t;
    }

    /** Zeile aus objektive.tsv: Name, Format, Seitenverhaeltnis, fx, fy, cx, cy, k1 bis k4, Auslesedauer. */
    static Lens parse(String line) {
        String[] c = line.split("\t");
        double[] v = new double[9];
        for (int i = 0; i < 9; i++) v[i] = Double.parseDouble(c[3 + i]);
        return new Lens(c[0] + ", " + c[1], v[0], v[1], v[2], v[3], new double[] {v[4], v[5], v[6], v[7]}, v[8]);
    }

    double bend(double angle) {
        double a = angle * angle;
        return angle * (1 + a * (k[0] + a * (k[1] + a * (k[2] + a * k[3]))));
    }

    /** Bildet eine Richtung (x rechts, y unten, z vorn) auf das Bild ab, 0 bis 1; null ausserhalb des Modells. */
    double[] project(double x, double y, double z) {
        double r = Math.sqrt(x * x + y * y), angle = Math.atan2(r, z);
        if (angle > limit) return null;
        double s = r < 1e-9 ? 1 : bend(angle) / r;
        return new double[] {x * s * fx + cx, y * s * fy + cy};
    }

    /** Umkehrung von project(): Blickrichtung zu einem Bildpunkt, Laenge 1. */
    double[] ray(double u, double v) {
        double x = (u - cx) / fx, y = (v - cy) / fy, r = Math.hypot(x, y), lo = 0, hi = limit;
        for (int i = 0; i < 40; i++) { double mid = (lo + hi) / 2; if (bend(mid) < r) lo = mid; else hi = mid; }
        double s = r < 1e-9 ? 1 : Math.sin(lo) / r;
        return new double[] {x * s, y * s, Math.cos(lo)};
    }

    /** Fuer Videos ohne Angaben: laesst das Bild unverzerrt, 80 Grad breit. */
    static Lens plain(double ratio) { return new Lens("ohne Entzerrung", 0.716, 0.716 * ratio, 0.5, 0.5, new double[4], 0); }
}
