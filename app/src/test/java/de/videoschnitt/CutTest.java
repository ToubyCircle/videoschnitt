package de.videoschnitt;

import static org.junit.Assert.*;

import java.util.*;
import org.junit.Test;

public class CutTest {
    /** Kick auf jedem Schlag, auf der Eins kraeftiger, dazu Hi-Hat auf den Achteln und etwas Rauschen. */
    static Beats song(double bpm, double offset, int seconds, int rate, double loudFrom) {
        Beats.Analyzer a = new Beats.Analyzer(rate);
        Random r = new Random(1);
        double beat = 60 / bpm;
        for (int i = 0; i < seconds * rate; i++) {
            double t = i / (double) rate, p = t - offset, v = 0.01 * r.nextGaussian();
            if (p >= 0) {
                int n = (int) (p / beat);
                double x = p - n * beat, y = p % (beat / 2);
                v += (n % 4 == 0 ? 0.7 : 0.35) * Math.exp(-x * 18) * Math.sin(2 * Math.PI * 60 * x + 1);
                v += 0.08 * Math.exp(-y * 60) * r.nextGaussian();
                v += 0.05 * Math.sin(2 * Math.PI * (n % 8 < 4 ? 220 : 262) * t);
            }
            a.add((float) (v * (t >= loudFrom ? 1 : 0.3)));
        }
        return a.finish();
    }

    @Test public void findetTempoUndSchlaege() {
        for (double bpm : new double[] {80, 100, 120, 128, 140, 174}) for (int rate : new int[] {44100, 48000}) {
            Beats b = song(bpm, 0.35, 40, rate, 0);
            assertTrue(bpm + " gefunden", b.found());
            double ratio = b.bpm / bpm;
            System.out.printf("%.0f -> %.2f, Eins %d, erster %d%n", bpm, b.bpm, b.firstDownbeat, b.times[0]);
            assertTrue(bpm + " -> " + b.bpm, Math.abs(ratio - 1) < 0.01 || Math.abs(ratio - 0.5) < 0.005 || Math.abs(ratio - 2) < 0.02);
            double sum = 0, worst = 0;
            for (int i = 4; i < b.times.length - 2; i++) {
                double beat = 60000 / bpm, e = (b.times[i] - 350) / beat;
                if (ratio > 1.5) e *= 2;
                double err = (e - Math.rint(e)) * beat;
                sum += err; worst = Math.max(worst, Math.abs(err));
            }
            System.out.printf("   mittlerer Fehler %.1f ms, groesster %.1f ms%n", sum / (b.times.length - 6), worst);
            assertTrue(bpm + ": groesster Fehler " + worst, worst < 40);
            if (Math.abs(ratio - 1) < 0.01) {
                long one = b.times[b.firstDownbeat + 4];
                double bar = (one - 350) / (240000 / bpm);
                assertEquals(bpm + ": Eins", Math.rint(bar), bar, 0.05);
            }
        }
    }

    @Test public void stilleHatKeinenTakt() {
        Beats.Analyzer a = new Beats.Analyzer(44100);
        for (int i = 0; i < 44100 * 10; i++) a.add(0);
        assertFalse(a.finish().found());
        assertFalse(new Beats.Analyzer(44100).finish().found());
    }

    @Test public void findetKraeftigsteStelle() {
        Beats b = song(120, 0, 60, 44100, 30);
        long start = b.times[b.strongestStart(15000)];
        assertTrue("Start " + start, start > 28500 && start < 45000);
    }

    static Scenes scenes(int seconds, int activeFrom, int activeTo) {
        float[] action = new float[seconds];
        for (int i = activeFrom; i < activeTo; i++) action[i] = 1;
        return new Scenes(1000, action, new boolean[seconds]);
    }

    @Test public void schneidetAufSchlaege() {
        Beats b = song(120, 0.2, 60, 44100, 0);
        List<AutoCut.Source> src = Arrays.asList(new AutoCut.Source(0, 120000, scenes(120, 60, 100)), new AutoCut.Source(5000, 40000, scenes(40, 10, 20)));
        for (int pace : new int[] {2, 4, 8}) {
            List<AutoCut.Piece> p = AutoCut.cut(b, b.firstDownbeat, 30000, pace, false, src);
            long at = b.times[b.firstDownbeat], from = at;
            long[] last = {0, 5000};
            int prev = 0;
            for (AutoCut.Piece x : p) {
                at += x.durationMs;
                assertTrue("auf dem Schlag", Arrays.binarySearch(b.times, at) >= 0);
                assertTrue("Reihenfolge", x.source >= prev && x.startMs >= last[x.source]);
                last[x.source] = x.startMs + x.durationMs;
                prev = x.source;
                assertTrue(last[x.source] <= src.get(x.source).toMs);
            }
            assertEquals(1, prev);
            assertTrue("Laenge " + (at - from), at - from > 25000 && at - from <= 30040);
        }
        assertTrue(AutoCut.cut(b, 0, 30000, 2, false, src).size() > AutoCut.cut(b, 0, 30000, 8, false, src).size());
    }

    @Test public void bevorzugtBewegteStellen() {
        Beats b = song(120, 0.2, 60, 44100, 0);
        List<AutoCut.Piece> p = AutoCut.cut(b, 0, 10000, 4, false, Collections.singletonList(new AutoCut.Source(0, 100000, scenes(100, 20, 80))));
        int good = 0;
        for (AutoCut.Piece x : p) if (x.startMs >= 20000 && x.startMs + x.durationMs <= 80000) good++;
        assertTrue(good + " von " + p.size(), good >= p.size() - 1);
    }

    @Test public void beschleunigtAufSchlaegen() {
        Beats b = song(120, 0, 60, 44100, 20); // wird nach 20 Sekunden laut
        for (int seconds : new int[] {200, 42}) {
            List<AutoCut.Source> src = Collections.singletonList(new AutoCut.Source(0, seconds * 1000L, scenes(seconds, 0, seconds)));
            List<AutoCut.Piece> p = AutoCut.cut(b, 0, 40000, 4, true, src);
            long at = b.times[0], end = 0;
            int fast = 0;
            for (AutoCut.Piece x : p) {
                at += x.durationMs;
                assertTrue(Arrays.binarySearch(b.times, at) >= 0);
                assertTrue(x.startMs >= end);
                end = x.startMs + x.sourceMs();
                if (x.speed > 1) fast++;
            }
            assertTrue(end <= seconds * 1000L);
            assertTrue("Filmlaenge", at - b.times[0] > 35000);
            System.out.println(seconds + " s Material: " + p.size() + " Teile, davon schnell " + fast);
            assertTrue(seconds < 100 || fast >= 3);
        }
    }

    @Test public void festesRaster() {
        Beats b = song(174, 0, 40, 44100, 0).onGrid(174);
        assertEquals(0, b.times[0]);
        assertEquals(Math.round(100 * 60000 / 174.0), b.times[100]);
        assertTrue(b.isDownbeat(100));
    }

    @Test public void wenigMaterial() {
        Beats b = song(120, 0.2, 30, 44100, 0);
        List<AutoCut.Piece> p = AutoCut.cut(b, 0, 60000, 4, false, Collections.singletonList(new AutoCut.Source(0, 5000, scenes(5, 0, 5))));
        assertFalse(p.isEmpty());
        for (AutoCut.Piece x : p) assertTrue(x.startMs + x.durationMs <= 5000);
        assertTrue(AutoCut.cut(b, 0, 60000, 4, false, Collections.singletonList(new AutoCut.Source(0, 300, scenes(1, 0, 1)))).isEmpty());
    }

    @Test public void richtetSchnitteAus() {
        Beats b = song(120, 0, 30, 44100, 0);
        long start = b.times[0];
        long[] d = AutoCut.align(b, start, new long[] {3100, 1900, 700}, new long[] {9000, 1950, 9000});
        long at = start;
        for (long x : d) { at += x; assertTrue(Arrays.binarySearch(b.times, at) >= 0); }
        assertTrue(d[1] <= 1950);
    }

    @Test public void bewertetSzenen() {
        float[][] luma = new float[20][Scenes.W * Scenes.H];
        Random r = new Random(2);
        for (int i = 0; i < 20; i++) for (int k = 0; k < luma[i].length; k++)
            luma[i][k] = (i >= 14 ? 200 : 60) + (k % 7) * 8 + (i >= 5 && i < 10 ? r.nextInt(40) : 0);
        Scenes s = Scenes.rate(luma, 1000);
        assertTrue(s.score(5000, 9000) > s.score(0, 4000) + 0.3);
        assertTrue(s.change[13]);
        assertFalse(s.change[6]);
        assertTrue(s.score(12500, 14500) < 0);
        Scenes.rate(new float[1][], 1000).score(0, 5000);
    }
}
