package de.videoschnitt;

/** Rechnen mit Drehungen als Quaternion w, x, y, z. */
final class Quat {
    private Quat() {}

    static double[] times(double[] a, double[] b) {
        return new double[] {
            a[0] * b[0] - a[1] * b[1] - a[2] * b[2] - a[3] * b[3], a[0] * b[1] + a[1] * b[0] + a[2] * b[3] - a[3] * b[2],
            a[0] * b[2] - a[1] * b[3] + a[2] * b[0] + a[3] * b[1], a[0] * b[3] + a[1] * b[2] - a[2] * b[1] + a[3] * b[0]};
    }

    static double[] unit(double[] q) {
        double n = Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]);
        return new double[] {q[0] / n, q[1] / n, q[2] / n, q[3] / n};
    }

    /** Quaternion zu einer Drehmatrix, zeilenweise. */
    static double[] of(double a, double b, double c, double d, double e, double f, double g, double h, double i) {
        double t = a + e + i;
        if (t > 0) { double s = 2 * Math.sqrt(t + 1); return unit(new double[] {s / 4, (h - f) / s, (c - g) / s, (d - b) / s}); }
        if (a > e && a > i) { double s = 2 * Math.sqrt(1 + a - e - i); return unit(new double[] {(h - f) / s, s / 4, (b + d) / s, (c + g) / s}); }
        if (e > i) { double s = 2 * Math.sqrt(1 + e - a - i); return unit(new double[] {(c - g) / s, (b + d) / s, s / 4, (f + h) / s}); }
        double s = 2 * Math.sqrt(1 + i - a - e);
        return unit(new double[] {(d - b) / s, (c + g) / s, (f + h) / s, s / 4});
    }

    static double[] inverse(double[] q) { return new double[] {q[0], -q[1], -q[2], -q[3]}; }

    /** Drehung um den Vektor, dessen Laenge der Winkel ist. */
    static double[] rotation(double x, double y, double z) {
        double a = Math.sqrt(x * x + y * y + z * z), s = a < 1e-12 ? 0.5 : Math.sin(a / 2) / a;
        return new double[] {Math.cos(a / 2), x * s, y * s, z * s};
    }

    static double angle(double[] a, double[] b) {
        double d = Math.abs(a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3]);
        return 2 * Math.acos(Math.min(1, d));
    }

    static double[] slerp(double[] a, double[] b, double t) {
        double d = a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3], sign = d < 0 ? -1 : 1;
        d = Math.min(1, Math.abs(d));
        double u = 1 - t, v = t;
        if (d < 0.9999) {
            double w = Math.acos(d), s = Math.sin(w);
            u = Math.sin((1 - t) * w) / s;
            v = Math.sin(t * w) / s;
        }
        v *= sign;
        return unit(new double[] {u * a[0] + v * b[0], u * a[1] + v * b[1], u * a[2] + v * b[2], u * a[3] + v * b[3]});
    }

    /** Drehmatrix, zeilenweise. */
    static double[] matrix(double[] q) {
        double w = q[0], x = q[1], y = q[2], z = q[3];
        return new double[] {
            1 - 2 * (y * y + z * z), 2 * (x * y - w * z), 2 * (x * z + w * y),
            2 * (x * y + w * z), 1 - 2 * (x * x + z * z), 2 * (y * z - w * x),
            2 * (x * z - w * y), 2 * (y * z + w * x), 1 - 2 * (x * x + y * y)};
    }

    /** Kuerzeste Drehung von Richtung a nach b, beide Laenge 1. */
    static double[] between(double[] a, double[] b) {
        double d = a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
        if (d < -0.9999) return new double[] {1, 0, 0, 0};
        return unit(new double[] {1 + d, a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]});
    }

    static double[] turn(double[] q, double[] v) {
        double[] m = matrix(q);
        return new double[] {m[0] * v[0] + m[1] * v[1] + m[2] * v[2], m[3] * v[0] + m[4] * v[1] + m[5] * v[2], m[6] * v[0] + m[7] * v[1] + m[8] * v[2]};
    }
}
