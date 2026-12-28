package de.videoschnitt;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.Random;
import org.junit.Test;

/** Nachgebauter Flug ueber gemusterten Boden: Wo ein Punkt des Bodens im Bild steht, ist genau bekannt. */
public class TrackerTest {
    static final int W = 480, H = 270;
    static final double READ = 10;
    static final Lens LENS = new Lens("", 0.44, 0.78, 0.5, 0.5, new double[] {0.05, -0.01, 0.004, -0.002}, READ);
    static final float[][] NOISE = noise();

    static float[][] noise() {
        Random r = new Random(5);
        float[][] n = new float[256][256];
        for (float[] row : n) for (int i = 0; i < 256; i++) row[i] = r.nextFloat();
        return n;
    }

    static double soft(double x, double y) {
        int i = (int) Math.floor(x), j = (int) Math.floor(y);
        double a = x - i, b = y - j;
        a = a * a * (3 - 2 * a); b = b * b * (3 - 2 * b);
        return (1 - b) * ((1 - a) * NOISE[j & 255][i & 255] + a * NOISE[j & 255][i + 1 & 255]) + b * ((1 - a) * NOISE[j + 1 & 255][i & 255] + a * NOISE[j + 1 & 255][i + 1 & 255]);
    }

    /** Welt: x vorn, y rechts, z unten; der Boden liegt bei z = 0. */
    static double[] place(double ms) { double t = ms / 1000; return new double[] {7 * t, 1.5 * Math.sin(t), -14 + t}; }

    static double[] attitude(double ms) {
        double t = ms / 1000, yaw = 0.12 * t + 0.02 * Math.sin(37 * t), pitch = -0.45 + 0.02 * Math.sin(51 * t + 1), roll = 0.03 * Math.sin(43 * t) + 0.25 * Math.sin(1.3 * t);
        double[] body = Quat.times(Quat.times(Quat.rotation(0, 0, yaw), Quat.rotation(0, pitch, 0)), Quat.rotation(roll, 0, 0));
        return Quat.times(body, new double[] {0.5, -0.5, -0.5, 0.5});
    }

    static double[] unit(double... v) { double l = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); return new double[] {v[0] / l, v[1] / l, v[2] / l}; }

    static double[] seen(double[] ground, double ms) {
        double v = 0.5;
        double[] p = null;
        for (int k = 0; k < 5; k++) {
            double t = ms + READ * (v - 0.5);
            double[] at = place(t), c = Steady.camera(attitude(t), unit(ground[0] - at[0], ground[1] - at[1], -at[2]));
            p = LENS.project(c[0], c[1], c[2]);
            if (p == null) return null;
            v = p[1];
        }
        return p;
    }

    static double[] hit(double u, double v, double ms) {
        double t = ms + READ * (v - 0.5);
        double[] at = place(t), d = Steady.world(attitude(t), LENS.ray(u, v));
        return d[2] < 0.02 ? null : new double[] {at[0] - at[2] / d[2] * d[0], at[1] - at[2] / d[2] * d[1]};
    }

    static byte[] picture(double ms, Random r) {
        byte[] out = new byte[W * H];
        for (int j = 0; j < H; j++) {
            double v = (j + 0.5) / H, t = ms + READ * (v - 0.5);
            double[] at = place(t), m = Quat.matrix(attitude(t));
            for (int i = 0; i < W; i++) {
                double[] d = RAYS[j * W + i];
                double x = m[0] * d[0] - m[1] * d[1] - m[2] * d[2], y = m[3] * d[0] - m[4] * d[1] - m[5] * d[2], z = m[6] * d[0] - m[7] * d[1] - m[8] * d[2];
                double g = 200;
                if (z > 0.02) {
                    double far = -at[2] / z, gx = at[0] + far * x, gy = at[1] + far * y;
                    double fade = Math.min(1, 25 / far);
                    g = 30 + 90 * soft(gx / 2, gy / 2) + fade * 90 * soft(gx * 1.7 + 40, gy * 1.7 + 9) + (1 - fade) * 45;
                }
                out[j * W + i] = (byte) Math.max(0, Math.min(255, g + 2.5 * r.nextGaussian()));
            }
        }
        return out;
    }

    static final double[][] RAYS = new double[W * H][];
    static { for (int j = 0; j < H; j++) for (int i = 0; i < W; i++) RAYS[j * W + i] = LENS.ray((i + 0.5) / W, (j + 0.5) / H); }

    static Telemetry gyro() {
        Telemetry t = new Telemetry();
        t.width = 3840; t.height = 2160; t.upright = true; t.readoutMs = READ;
        t.times = new double[3000]; t.quats = new double[12000];
        for (int i = 0; i < 3000; i++) { t.times[i] = 2 * i; System.arraycopy(attitude(2 * i), 0, t.quats, 4 * i, 4); }
        return t;
    }

    static Tracker.Path follow(Telemetry data, double from, double to, double u, double v) {
        Tracker k = new Tracker(data, LENS, 0, data == null ? 0 : READ, W, H);
        Random r = new Random(1);
        boolean on = false;
        for (double ms = from; ms < to; ms += 1000 / 30.0) {
            byte[] p = picture(ms, r);
            if (!on) { assertTrue(k.begin(p, ms, u, v)); on = true; } else if (!k.next(p, ms)) break;
        }
        return k.path();
    }

    /** Groesster Abstand vom wahren Ort in Bildpunkten. */
    static double error(Tracker.Path p, double[] ground) {
        double worst = 0;
        for (int i = 0; i < p.ms.length; i++) { double[] s = seen(ground, p.ms[i]); worst = Math.max(worst, Math.hypot((s[0] - p.u[i]) * W, (s[1] - p.v[i]) * H)); }
        return worst;
    }

    @Test public void verfolgt() {
        for (Telemetry data : new Telemetry[] {gyro(), null}) for (double[] at : new double[][] {{0.5, 0.35}, {0.35, 0.5}, {0.62, 0.45}}) {
            Tracker.Path p = follow(data, 500, 3500, at[0], at[1]);
            double e = error(p, hit(at[0], at[1], 500));
            System.out.printf("Verfolgung %s, Start %.2f/%.2f: bis %.0f ms, groesster Fehler %.1f von %d Bildpunkten%n", data == null ? "ohne Kreisel" : "mit Kreisel", at[0], at[1], p.end(), e, W);
            assertTrue(p.end() > 1900);
            assertTrue("Fehler " + e, e < (data == null ? 8 : 4));
        }
    }

    @Test public void lehntHimmelAb() {
        assertFalse(new Tracker(gyro(), LENS, 0, READ, W, H).begin(new byte[W * H], 0, 0.5, 0.5));
        byte[] edge = new byte[W * H];
        for (int j = H / 2; j < H; j++) Arrays.fill(edge, j * W, j * W + W, (byte) 90); // nur eine lange Kante: seitlich nicht erkennbar
        assertFalse(new Tracker(gyro(), LENS, 0, READ, W, H).begin(edge, 0, 0.5, 0.5));
    }

    /** Ort eines wahren Bodenpunkts im fertigen Bild in halben Bildhoehen. */
    static double[] shown(Steady s, double[] ground, double ms, double f) {
        double[] want = seen(ground, ms), at = {0, 0};
        for (int k = 0; k < 40; k++) { // Umkehrung von map() durch Naehern
            double e = 1e-4;
            double[] p = s.map(at[0], at[1], f, s.matrices(ms)), px = s.map(at[0] + e, at[1], f, s.matrices(ms)), py = s.map(at[0], at[1] + e, f, s.matrices(ms));
            double a = (px[0] - p[0]) / e, b = (py[0] - p[0]) / e, c = (px[1] - p[1]) / e, d = (py[1] - p[1]) / e, q = a * d - b * c, x = want[0] - p[0], y = want[1] - p[1];
            at[0] += (d * x - b * y) / q; at[1] += (a * y - c * x) / q;
        }
        return at;
    }

    @Test public void haeltPunkteFest() {
        for (Telemetry data : new Telemetry[] {gyro(), null}) {
            double[] one = hit(0.45, 0.42, 500), two = hit(0.6, 0.5, 2400);
            for (boolean centre : new boolean[] {false, true}) {
                Steady.Settings set = new Steady.Settings();
                set.most = 400; set.centre = centre;
                Steady plain = new Steady(data, LENS, set, 16 / 9.0, 0, 5000);
                set = new Steady.Settings();
                set.most = 400; set.centre = centre;
                set.aims.add(follow(data, 500, 3200, 0.45, 0.42)); set.aims.add(follow(data, 2400, 4000, 0.6, 0.5));
                Steady s = new Steady(data, LENS, set, 16 / 9.0, 0, 5000);
                double most = 0, away = 0, jump = 0, before = 0, marked = 0;
                double[] ref = null, last = null, pf = shown(plain, one, 1210, 1);
                for (double ms = 1210; ms <= 2390; ms += 1000 / 30.0) {
                    double[] p = shown(s, one, ms, 1), q = shown(plain, one, ms, 1), m = s.aimed(ms, 1);
                    if (ref == null) ref = p;
                    most = Math.max(most, Math.hypot(p[0] - ref[0], p[1] - ref[1]));
                    before = Math.max(before, Math.hypot(q[0] - pf[0], q[1] - pf[1]));
                    marked = Math.max(marked, Math.hypot(p[0] - m[0], p[1] - m[1]));
                    if (centre) away = Math.max(away, Math.hypot(p[0], p[1]));
                }
                if (!centre) { double[] p = shown(plain, one, 500, 1); away = Math.hypot(ref[0] - p[0], ref[1] - p[1]); } // dort, wo er beim Antippen war
                ref = null;
                for (double ms = 3120; ms <= 3700; ms += 1000 / 30.0) { double[] p = shown(s, two, ms, 1); if (ref == null) ref = p; most = Math.max(most, Math.hypot(p[0] - ref[0], p[1] - ref[1])); }
                // Der Uebergang vom ersten zum zweiten Punkt laeuft ohne Ruck
                double[] a = null, b = null;
                for (double ms = 600; ms < 3400; ms += 1000 / 30.0) {
                    double[] uv = s.map(0, 0, 1, s.matrices(ms)), c = Steady.world(attitude(ms + READ * (uv[1] - 0.5)), LENS.ray(uv[0], uv[1]));
                    if (a != null) for (int i = 0; i < 3; i++) jump = Math.max(jump, Math.abs(a[i] - 2 * b[i] + c[i]));
                    a = b; b = c;
                }
                System.out.printf("%s, %s: Punkt wandert %.3f statt %.3f halbe Bildhoehen, Abstand zum Sollort %.3f, Ruck %.4f, Marke daneben %.3f, Zoom %.2f%n", data == null ? "ohne Kreisel" : "mit Kreisel", centre ? "Mitte" : "am Ort", most, before, away, jump, marked, s.focal(1500) / s.rest);
                assertTrue(most < 0.03);
                assertTrue(before > 5 * most);
                assertTrue(away < 0.03);
                assertTrue(marked < 0.03);
                if (data != null) assertTrue(jump < 0.01);
            }
        }
    }

    /** Jeder Punkt hat seine eigene Schwenkdauer; am Punkt selbst steht er immer schon in der Mitte. */
    @Test public void schwenktSanftOderAbrupt() {
        Telemetry data = gyro();
        double[] one = hit(0.6, 0.5, 3000);
        for (double ramp : new double[] {0, 200, 700, 2000}) {
            Steady.Settings set = new Steady.Settings();
            set.most = 400; set.centre = true;
            Steady plain = new Steady(data, LENS, set, 16 / 9.0, 0, 5000);
            set = new Steady.Settings();
            set.most = 400; set.centre = true;
            set.aims.add(follow(data, 3000, 4500, 0.6, 0.5)); set.ramps.add(ramp);
            Steady s = new Steady(data, LENS, set, 16 / 9.0, 0, 5000);
            double[] far = shown(plain, one, 3000 - ramp - 60, 1), before = shown(s, one, 3000 - ramp - 60, 1), half = shown(s, one, 3000 - ramp / 2, 1), at = shown(s, one, 3020, 1), free = shown(plain, one, 3000 - ramp / 2, 1);
            double share = Math.hypot(half[0], half[1]) / Math.hypot(free[0], free[1]);
            System.out.printf("Schwenk %.0f ms: davor %.4f vom freien Weg, auf halber Strecke %.2f, am Punkt %.3f%n", ramp, Math.hypot(far[0] - before[0], far[1] - before[1]), share, Math.hypot(at[0], at[1]));
            assertTrue(Math.hypot(far[0] - before[0], far[1] - before[1]) < 0.005);
            if (ramp > 0) assertEquals(0.45, share, 0.2);
            assertTrue(Math.hypot(at[0], at[1]) < 0.03);
        }
    }

    /** Nach dem Loslassen geht das Bild in der eingestellten Zeit zum freien Weg zurueck. */
    @Test public void laesstLos() {
        Telemetry data = gyro();
        double[] one = hit(0.6, 0.5, 1000);
        for (double release : new double[] {1, 300, 1500}) {
            Steady.Settings set = new Steady.Settings();
            set.most = 400; set.centre = true;
            Steady plain = new Steady(data, LENS, set, 16 / 9.0, 0, 5000);
            set = new Steady.Settings();
            set.most = 400; set.centre = true;
            Tracker.Path path = follow(data, 1000, 4000, 0.6, 0.5).until(2500);
            set.aims.add(path); set.ramps.add(200.0); set.releases.add(release);
            Steady s = new Steady(data, LENS, set, 16 / 9.0, 0, 5000);
            double[] held = shown(s, one, path.end() - 20, 1), back = shown(s, one, path.end() + release + 60, 1), free = shown(plain, one, path.end() + release + 60, 1);
            assertTrue(Math.hypot(held[0], held[1]) < 0.03);
            assertTrue(Math.hypot(back[0] - free[0], back[1] - free[1]) < 0.005);
        }
    }
}
