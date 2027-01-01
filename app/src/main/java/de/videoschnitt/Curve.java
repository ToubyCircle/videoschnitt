package de.videoschnitt;

import java.util.ArrayList;
import java.util.List;

/** Lautstaerkeverlauf eines Tons: Punkte {ms ab seinem Beginn im Film, Prozent}, dazwischen gerade Linien, aussen gleichbleibend. Reines Java. */
final class Curve {
    /** Mindestabstand zweier Punkte in ms. */
    static final int GAP = 20;

    private Curve() {}

    static double at(double[][] points, double t) {
        int n = points.length;
        if (n == 0) return 100;
        if (t <= points[0][0]) return points[0][1];
        int low = 0, high = n - 1;
        if (t >= points[high][0]) return points[high][1];
        while (high - low > 1) { int mid = (low + high) >>> 1; if (points[mid][0] <= t) low = mid; else high = mid; }
        double[] a = points[low], b = points[high];
        return a[1] + (b[1] - a[1]) * (t - a[0]) / Math.max(1e-9, b[0] - a[0]);
    }

    static double at(List<double[]> points, double t) { return at(points.toArray(new double[0][]), t); }

    /** Setzt einen Punkt auf die Linie; zu hoeren ist dadurch nichts. Gibt seine Nummer zurueck, auch wenn dort schon einer liegt. */
    static int add(List<double[]> points, double t) {
        int i = 0;
        while (i < points.size() && points.get(i)[0] < t) i++;
        if (i < points.size() && points.get(i)[0] - t < GAP) return i;
        if (i > 0 && t - points.get(i - 1)[0] < GAP) return i - 1;
        points.add(i, new double[] {t, at(points, t)});
        return i;
    }

    /** Verschiebt einen Punkt, aber nie ueber seine Nachbarn hinweg. */
    static void move(List<double[]> points, int i, double t, double level, double length, double most) {
        double low = i > 0 ? points.get(i - 1)[0] + GAP : 0, high = i + 1 < points.size() ? points.get(i + 1)[0] - GAP : length;
        points.set(i, new double[] {Math.max(low, Math.min(Math.max(low, high), t)), Math.max(0, Math.min(most, level))});
    }

    /** Senkt den Ton rund um t fuer drei Sekunden auf ein Drittel ab, mit weichem Anfang und Ende. */
    static void duck(List<double[]> points, double t, double length) {
        double a = Math.max(0, Math.min(t, length - 400)), b = Math.min(length, a + 3000), soft = Math.min(400, (b - a) / 3);
        double before = at(points, a), after = at(points, b);
        points.removeIf(p -> p[0] > a - GAP && p[0] < b + GAP);
        points.add(new double[] {a, before});
        points.add(new double[] {a + soft, before * 0.3});
        points.add(new double[] {b - soft, after * 0.3});
        points.add(new double[] {b, after});
        points.sort((x, y) -> Double.compare(x[0], y[0]));
    }

    static List<double[]> shifted(List<double[]> points, double by) {
        List<double[]> out = new ArrayList<>();
        for (double[] p : points) out.add(new double[] {p[0] + by, p[1]});
        return out;
    }
}
