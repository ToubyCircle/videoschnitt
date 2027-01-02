package de.videoschnitt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.Test;

/** Vom Nutzer markierte Schnittstellen im Lied. */
public class MarksTest {
    private static Beats beats(int n) {
        long[] t = new long[n];
        float[] e = new float[n];
        for (int i = 0; i < n; i++) { t[i] = i * 500L; e[i] = i % 32 < 16 ? 0.9f : 1.3f; }
        return new Beats(t, e, 0, 120);
    }

    private static AutoCut.Source source(long ms, Random r) {
        int n = (int) (ms / 1000) + 1;
        float[] action = new float[n];
        for (int i = 0; i < n; i++) action[i] = r.nextFloat();
        return new AutoCut.Source(0, ms, new Scenes(1000, action, new boolean[n]));
    }

    private static List<Long> ends(AutoCut.Result r) {
        List<Long> out = new ArrayList<>();
        long at = 0;
        AutoCut.Piece last = null;
        for (AutoCut.Piece p : r.pieces) {
            // Ein Tempowechsel mitten in der Aufnahme ist kein Schnitt
            if (last != null && !(last.source == p.source && Math.abs(last.startMs + last.sourceMs() - p.startMs) < 5)) out.add(at);
            at += p.durationMs;
            last = p;
        }
        return out;
    }

    @Test public void nurAnDenStellen() {
        Random r = new Random(4);
        List<Long> at = Arrays.asList(3130L, 7000L, 7600L, 15_220L, 21_000L);
        AutoCut.Marks m = new AutoCut.Marks(beats(200), at, true);
        assertEquals(5, m.count);
        AutoCut.Result got = AutoCut.cut(m.beats, 0, 30_000, 4, 2000, 1, Arrays.asList(source(60_000, r), source(50_000, r), source(70_000, r)), -1, -1, null, null, m);
        assertEquals(at, ends(got));
        assertEquals(30_000, got.durationMs, 600);
    }

    @Test public void dazwischenAuch() {
        Random r = new Random(5);
        List<Long> at = Arrays.asList(3130L, 9870L, 15_220L);
        for (int pace : new int[] {2, 4, 8, 16}) for (long least : new long[] {0, 1500}) {
            AutoCut.Marks m = new AutoCut.Marks(beats(200), at, false);
            List<Long> cuts = ends(AutoCut.cut(m.beats, 0, 30_000, pace, least, 3, Arrays.asList(source(60_000, r), source(50_000, r), source(70_000, r)), -1, -1, null, null, m));
            int hit = 0;
            for (long a : at) if (cuts.contains(a)) hit++;
            assertTrue(pace + " " + least + cuts, hit >= 2); // wo eine Aufnahme gerade endet, kann eine fehlen
            assertTrue(cuts.size() > at.size());
        }
    }

    /** Kurze Aufnahmen, Sperren und Pflichtstellen: nichts Gesperrtes, und lieber ein Schnitt mehr als ein viel zu kurzer Film. */
    @Test public void zuKurzeAufnahmen() {
        for (int seed = 0; seed < 300; seed++) {
            Random r = new Random(seed);
            List<AutoCut.Source> sources = new ArrayList<>();
            long all = 0;
            for (int i = 0; i < 4 + r.nextInt(5); i++) {
                long ms = 6000 + r.nextInt(12_000);
                AutoCut.Source s = source(ms, r);
                if (r.nextInt(3) == 0) { long a = r.nextInt((int) ms - 2000); s.banned.add(new long[] {a, a + 1500}); all -= 1500; }
                if (r.nextInt(4) == 0) { long a = r.nextInt((int) ms - 2000); s.wanted.add(new long[] {a, a + 1200}); }
                all += ms;
                sources.add(s);
            }
            List<Long> at = new ArrayList<>();
            for (int i = 0; i < 1 + r.nextInt(6); i++) at.add(500L + r.nextInt(25_000));
            long want = Math.min(25_000, all / 2);
            AutoCut.Marks m = new AutoCut.Marks(beats(200), at, r.nextInt(3) > 0);
            AutoCut.Result got = AutoCut.cut(m.beats, 0, want, 4, 0, 1 + r.nextInt(3), sources, -1, -1, null, r.nextBoolean() ? r : null, m);
            assertFalse(got.pieces.isEmpty());
            assertTrue(seed + ": " + got.durationMs + " von " + want, got.durationMs > want * 0.6);
            long film = 0;
            for (AutoCut.Piece p : got.pieces) {
                film += p.durationMs;
                AutoCut.Source s = sources.get(p.source);
                assertTrue(seed + "", p.startMs >= 0 && p.startMs + p.sourceMs() <= s.toMs + 2);
                for (long[] b : s.banned) assertTrue(seed + ": gesperrt", p.startMs + p.sourceMs() <= b[0] + 2 || p.startMs >= b[1] - 25);
            }
            assertEquals(got.durationMs, film);
        }
    }

    @Test public void wiederholungUndDichteStellen() {
        Project.Sound s = new Project.Sound();
        s.cuts.addAll(Arrays.asList(1000L, 4000L, 9000L, 30_000L));
        assertEquals(Arrays.asList(1000L, 4000L, 9000L, 12_000L, 17_000L, 20_000L, 25_000L), s.cutsHeard(3000, 11_000, 26_000));
        assertEquals(Arrays.asList(1000L, 4000L, 9000L), s.cutsHeard(0, 0, 26_000));
        assertEquals(2, new AutoCut.Marks(beats(40), Arrays.asList(5000L, 5030L, 5200L), true).count);
    }
}
