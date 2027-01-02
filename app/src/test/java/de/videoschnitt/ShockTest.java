package de.videoschnitt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;

public class ShockTest {
    private interface Angle { double at(double s); }

    /** 10 Sekunden mit 600 Messungen je Sekunde; roll in Grad um die Blickachse, dazu leichtes Wackeln. */
    private static List<int[]> find(Angle roll) {
        int n = 6000;
        double[] t = new double[n], q = new double[4 * n];
        for (int i = 0; i < n; i++) {
            double s = i / 600.0;
            t[i] = s * 1000;
            double[] x = Quat.times(Quat.rotation(Math.toRadians(3 * Math.sin(s * 9)), Math.toRadians(5 * Math.sin(s * 4)), 0), Quat.rotation(0, 0, Math.toRadians(roll.at(s))));
            System.arraycopy(x, 0, q, 4 * i, 4);
        }
        return Shock.find(t, q);
    }

    @Test public void ruhigerFlugUndSchnellerFlip() {
        assertEquals(0, find(s -> 0).size());
        // Ganze Rolle: in 80 ms auf 900 Grad je Sekunde, ebenso gebremst
        double top = 900, ramp = 0.08, hold = 0.32;
        assertEquals(0, find(s -> {
            double a = s - 4;
            if (a <= 0) return 0;
            if (a < ramp) return top * (a / 2 - ramp / (2 * Math.PI) * Math.sin(Math.PI * a / ramp));
            if (a < ramp + hold) return top * (ramp / 2 + a - ramp);
            double b = Math.min(ramp, a - ramp - hold);
            return top * (ramp / 2 + hold + b / 2 + ramp / (2 * Math.PI) * Math.sin(Math.PI * b / ramp));
        }).size());
    }

    @Test public void stossUndRuetteln() {
        List<int[]> got = find(s -> s > 3 && s < 3.3 ? 2 * Math.sin((s - 3) * 2 * Math.PI * 25) : s > 7 ? 6 * Math.exp(-(s - 7) * 8) * Math.sin((s - 7) * 2 * Math.PI * 15) : 0);
        assertEquals(2, got.size());
        assertTrue(Math.abs(got.get(0)[0] - 3000) <= 60 && Math.abs(got.get(0)[1] - 3300) <= 60);
        assertTrue(Math.abs(got.get(1)[0] - 7000) <= 60);
        assertTrue(got.get(0)[2] > Shock.STRONG);
    }

    @Test public void luecken() {
        assertEquals(0, Shock.find(new double[] {0, 1, 2}, new double[] {1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0}).size());
        assertEquals(0, Shock.find(new double[0], new double[0]).size());
    }
}
