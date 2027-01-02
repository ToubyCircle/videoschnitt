package de.videoschnitt;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Aufbewahrte Lagedaten und Kamerawege muessen dasselbe Bild ergeben wie frisch berechnete. */
public class KeepTest {
    private static Telemetry shaky() {
        int n = 6000;
        Telemetry t = new Telemetry();
        t.camera = "DJI O4 Prö"; t.width = 1920; t.height = 1080; t.readoutMs = -12.5; t.upright = true; t.stabilised = false; t.flat = true;
        t.lens = new Lens("Laut Kamera", 0.5, 0.9, 0.5, 0.5, new double[] {0.1, -0.02, 0.003, 0}, 11);
        t.times = new double[n];
        t.quats = new double[4 * n];
        for (int i = 0; i < n; i++) {
            double s = i / 600.0;
            t.times[i] = s * 1000 + 0.125;
            System.arraycopy(Quat.rotation(0.05 * Math.sin(s * 20), 0.3 * Math.sin(s), 0.04 * Math.cos(s * 13)), 0, t.quats, 4 * i, 4);
        }
        return t;
    }

    @Test public void hinUndZurueck() {
        Telemetry a = shaky(), b = Telemetry.unpack(a.pack());
        assertEquals(a.camera, b.camera);
        assertEquals(a.readoutMs, b.readoutMs, 0);
        assertTrue(b.upright && b.flat && !b.stabilised && b.width == 1920 && b.height == 1080);
        assertArrayEquals(a.lens.k, b.lens.k, 0);
        assertArrayEquals(a.times, b.times, 0);
        assertArrayEquals(a.quats, b.quats, 1e-6);
        for (int zoom : new int[] {Steady.DYNAMIC, Steady.FIXED, Steady.NONE}) {
            Steady.Settings set = new Steady.Settings();
            set.zoom = zoom;
            set.horizon = 40;
            Steady x = new Steady(a, a.lens, set, 16 / 9.0, 0, 10_000), y = new Steady(b, b.lens, set, 16 / 9.0, 0, x.pack());
            for (double ms = 0; ms <= 10_000; ms += 333) {
                assertEquals(x.focal(ms), y.focal(ms), 1e-6);
                assertArrayEquals(x.matrices(ms), y.matrices(ms), 2e-5f);
            }
            assertEquals(x.rest, y.rest, 0);
        }
    }

    @Test(expected = RuntimeException.class) public void abgeschnittenes() {
        java.nio.ByteBuffer b = shaky().pack();
        b.limit(b.limit() - 5);
        Telemetry.unpack(b);
    }
}
