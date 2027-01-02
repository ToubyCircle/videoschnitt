package de.videoschnitt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.Test;

public class OnwardTest {
    /** Egal wie wenig Video uebrig ist: Das alte Bild bewegt sich durchgehend und zeigt nie etwas jenseits des Erlaubten. */
    @Test public void stehtNie() {
        for (long spare : new long[] {0, 20_000, 100_000, 250_000, 400_000, 600_000, 3_000_000}) for (double speed : new double[] {0.5, 1, 2, 4}) {
            Onward o = new Onward(spare, 2_000_000, speed, 600_000);
            for (long t = 0; t + 50_000 <= 600_000; t += 50_000) {
                long a = o.at(t), b = o.at(t + 50_000);
                assertTrue(a <= spare && b <= spare && a >= -2_000_000 && b >= -2_000_000);
                long turn = (long) (o.forwardUs / o.rate);
                if (turn <= t || turn >= t + 50_000) assertTrue(spare + " " + speed + " bei " + t, Math.abs(b - a) >= 0.59 * speed * 50_000);
            }
            if (spare >= 600_000 * speed) { assertEquals(speed, o.rate, 1e-9); assertEquals(0, o.backUs); }
        }
    }

    /** Der automatische Schnitt laesst nach jeder Einstellung genug Video fuer den Uebergang, wenn davor noch etwas frei ist. */
    @Test public void schnittLaesstPlatz() {
        int all = 0, tight = 0;
        for (int seed = 0; seed < 200; seed++) {
            Random r = new Random(seed);
            long[] t = new long[200];
            float[] e = new float[200];
            for (int i = 0; i < 200; i++) { t[i] = i * 480L; e[i] = i % 32 < 16 ? 0.9f : 1.3f; }
            List<AutoCut.Source> sources = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                int ms = 15_000 + r.nextInt(20_000), n = ms / 1000 + 1;
                float[] action = new float[n];
                for (int k = 0; k < n; k++) action[k] = r.nextFloat() + k * 0.1f; // das Beste kommt am Schluss
                AutoCut.Source s = new AutoCut.Source(0, ms, new Scenes(1000, action, new boolean[n]));
                for (int k = 0; k < r.nextInt(4); k++) { long a = r.nextInt(ms - 1500); s.banned.add(new long[] {a, a + 900}); }
                if (r.nextInt(3) == 0) { long a = r.nextInt(ms - 1500); s.wanted.add(new long[] {a, a + 1200}); }
                sources.add(s);
            }
            AutoCut.Result got = AutoCut.cut(new Beats(t, e, 0, 125), 0, 25_000, 4, 0, 1 + r.nextInt(3), sources, -1, -1, null, r.nextBoolean() ? r : null);
            for (int i = 0; i < got.pieces.size(); i++) {
                AutoCut.Piece p = got.pieces.get(i);
                AutoCut.Source s = sources.get(p.source);
                long end = p.startMs + p.sourceMs(), until = s.toMs;
                assertTrue(seed + "", p.startMs >= 0 && end <= s.toMs + 2);
                for (long[] b : s.banned) { assertTrue(seed + ": gesperrt", end <= b[0] + 2 || p.startMs >= b[1] - 25); if (b[1] > end) until = Math.min(until, Math.max(end, b[0])); }
                for (int k = 0; k < i; k++) { AutoCut.Piece q = got.pieces.get(k); assertTrue(seed + ": doppelt", q.source != p.source || q.startMs + q.sourceMs() <= p.startMs + 25 || end <= q.startMs + 25); }
                all++;
                if (until - end < 300) tight++;
            }
        }
        System.out.println("Knapp vor einem Ende: " + tight + " von " + all);
        assertTrue(tight + " von " + all, tight < 0.08 * all);
    }
}
