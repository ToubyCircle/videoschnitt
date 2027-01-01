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
            List<AutoCut.Piece> p = AutoCut.cut(b, b.firstDownbeat, 30000, pace, 0, 1, src).pieces;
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
        assertTrue(AutoCut.cut(b, 0, 30000, 2, 0, 1, src).pieces.size() > AutoCut.cut(b, 0, 30000, 8, 0, 1, src).pieces.size());
    }

    /** Auch laute und schnelle Lieder bleiben ruhig: keine Einstellung wird zum Schnipsel. */
    @Test public void bleibtRuhig() {
        for (double bpm : new double[] {90, 128, 174}) for (boolean ramps : new boolean[] {false, true}) for (int pace : new int[] {8, 16, 32, 64, 128}) {
            Beats b = song(bpm, 0.2, 100, 44100, 40);
            List<AutoCut.Source> src = new ArrayList<>();
            for (int len : new int[] {90, 25, 60, 9, 120}) src.add(new AutoCut.Source(0, len * 1000L, scenes(len, len / 3, len)));
            AutoCut.Result r = AutoCut.cut(b, b.firstDownbeat, 60000, pace, 0, ramps ? 4 : 1, src);
            double beat = 60000 / b.bpm;
            // Beschleunigte Teile haengen am Stueck davor und zaehlen nicht als Schnitt
            List<Long> shots = new ArrayList<>();
            long end = -1;
            int source = -1;
            for (AutoCut.Piece p : r.pieces) {
                if (p.source == source && p.startMs == end) shots.set(shots.size() - 1, shots.get(shots.size() - 1) + p.durationMs); else shots.add(p.durationMs);
                source = p.source; end = p.startMs + p.sourceMs();
            }
            double mean = r.durationMs / beat / shots.size();
            System.out.printf("%.0f Schlaege/min, %d je Einstellung%s: %d Einstellungen, im Mittel %.1f s, kuerzeste %.1f s, Film %.1f s%n", bpm, pace, ramps ? ", mit Anlauf" : "", shots.size(), mean * beat / 1000, Collections.min(shots) / 1000.0, r.durationMs / 1000.0);
            assertTrue(Collections.min(shots) >= 3.9 * beat);
            assertTrue(mean > (pace > 32 ? 0.3 : 0.6) * Math.min(pace, 60000 / beat));
            assertTrue(r.durationMs > 40000 && r.durationMs <= 60040);
        }
    }

    /** Kuerzer als die Mindestlaenge ist nur, was schon vorher kuerzer war, und davon wird alles gezeigt, was auf Schlaege passt. */
    @Test public void haeltMindestlaenge() {
        for (double bpm : new double[] {90, 128, 174}) for (int pace : new int[] {2, 4, 8, 32}) for (int least : new int[] {1000, 3000, 5500, 12000}) for (boolean ramps : new boolean[] {false, true}) {
            Beats b = song(bpm, 0.2, 100, 44100, 40);
            long beat = Math.round(60000 / b.bpm) + 30;
            int[] lengths = {40, 4, 90, 9, 2, 60};
            List<AutoCut.Source> src = new ArrayList<>();
            for (int len : lengths) src.add(new AutoCut.Source(0, len * 1000L, scenes(len, len / 3, len)));
            src.get(0).banned.add(new long[] {3000, 5000}); // davor bleibt ein kurzer Teil
            AutoCut.Result r = AutoCut.cut(b, b.firstDownbeat, 60000, pace, least, ramps ? 4 : 1, src);
            List<long[]> shots = new ArrayList<>();
            long end = -1;
            int speed = 1;
            for (AutoCut.Piece p : r.pieces) {
                // Nur ein Tempowechsel haelt Stuecke zusammen, sonst zaehlt jedes einzeln
                if (p.speed != speed && !shots.isEmpty() && p.source == shots.get(shots.size() - 1)[0] && p.startMs == end) shots.get(shots.size() - 1)[2] += p.durationMs; else shots.add(new long[] {p.source, p.startMs, p.durationMs});
                end = p.startMs + p.sourceMs();
                speed = p.speed;
            }
            String what = bpm + "/" + pace + "/" + least + "/" + ramps;
            for (long[] x : shots) {
                long part = x[0] == 0 ? x[1] < 3000 ? 3000 : 35000 : lengths[(int) x[0]] * 1000L;
                if (x[2] < least) assertTrue(what + ": " + x[2] + " aus " + part, part < least + beat && x[2] >= part - 4 * beat);
            }
            System.out.println(what + ": " + shots.size() + " Einstellungen, " + r.durationMs);
            assertTrue(what + ": Film " + r.durationMs, r.durationMs > 60000 - Math.max(20000, least) && r.durationMs <= 60040);
        }
        // Mindestlaenge laenger als der Film: ein einziges Stueck
        Beats b = song(120, 0.2, 60, 44100, 0);
        assertEquals(1, AutoCut.cut(b, 0, 10000, 4, 20000, 1, Collections.singletonList(new AutoCut.Source(0, 60000, scenes(60, 0, 60)))).pieces.size());
    }

    /** Kurze gewuenschte Bereiche wachsen nach vorn und hinten, aber nie in eine Sperre oder ueber das Video hinaus. */
    @Test public void verlaengertGewuenschtes() {
        Beats b = song(120, 0.2, 90, 44100, 0);
        for (int pace : new int[] {2, 4, 16}) for (int least : new int[] {3000, 5000}) {
            // Mitte, Anfang und Ende des Videos, dazu einer mit nur 2,5 Sekunden zwischen zwei Sperren
            long[][] wanted = {{20000, 21000}, {0, 800}, {39000, 40000}, {20000, 21000}};
            List<AutoCut.Source> src = new ArrayList<>();
            for (long[] w : wanted) { AutoCut.Source x = new AutoCut.Source(0, 40000, scenes(40, 0, 40)); x.wanted.add(w); src.add(x); }
            src.get(3).banned.add(new long[] {0, 19000});
            src.get(3).banned.add(new long[] {21500, 40000});
            AutoCut.Result r = AutoCut.cut(b, 0, 60000, pace, least, 1, src);
            assertEquals(0, r.missed);
            assertTrue("Film " + r.durationMs, r.durationMs > 45000 && r.durationMs <= 61000);
            boolean[] seen = new boolean[4];
            for (AutoCut.Piece p : r.pieces) {
                if (p.source < 3) assertTrue(p.durationMs + " < " + least, p.durationMs >= least);
                else { assertTrue(p.durationMs >= 1900 && p.startMs >= 19000 && p.startMs + p.durationMs <= 21500); }
                if (p.startMs <= wanted[p.source][0] + 30 && p.startMs + p.durationMs >= wanted[p.source][1] - 30) seen[p.source] = true;
            }
            for (int i = 0; i < 4; i++) assertTrue("Video " + i + " bei " + least, seen[i]);
        }
    }

    /** Reicht das Material, liegt jeder Bildwechsel auf der Eins, auch mit Mindestlaenge und gewuenschten Bereichen. */
    @Test public void wechseltAufDerEins() {
        for (double bpm : new double[] {90, 120, 174}) for (int pace : new int[] {2, 4, 8, 32}) for (int least : new int[] {0, 500, 1000, 1700, 3000, 7000}) for (boolean wish : new boolean[] {false, true}) {
            Beats b = song(bpm, 0.2, 80, 44100, 0);
            List<AutoCut.Source> src = new ArrayList<>();
            for (int i = 0; i < 3; i++) { AutoCut.Source x = new AutoCut.Source(0, 100_000, scenes(100, 20, 60)); if (wish) x.wanted.add(new long[] {30_000, 31_300 + 700 * i}); src.add(x); }
            int beat = b.firstDownbeat, one = 0, three = 0, other = 0;
            List<AutoCut.Piece> all = AutoCut.cut(b, beat, 50000, pace, least, 1, src).pieces;
            for (AutoCut.Piece p : all.subList(0, all.size() - 1)) { // das Ende des Films ist kein Bildwechsel
                beat = Arrays.binarySearch(b.times, b.times[beat] + p.durationMs);
                int at = (beat - b.firstDownbeat) % 4;
                if (at == 0) one++; else if (at == 2) three++; else other++;
            }
            String what = bpm + "/" + pace + "/" + least + (wish ? " mit Wunsch" : "") + ": Eins " + one + ", Drei " + three + ", sonst " + other;
            System.out.println("  " + what);
            // Nur der schnellste Schnitt ohne Mindestlaenge wechselt in lauten Teilen auf jedem Schlag
            if (pace > 2 || least >= 500 * 120 / bpm) assertEquals(what, 0, other);
            if (pace >= 8 || least >= 1700) assertEquals(what, 0, three);
        }
    }

    @Test public void bevorzugtBewegteStellen() {
        Beats b = song(120, 0.2, 60, 44100, 0);
        List<AutoCut.Piece> p = AutoCut.cut(b, 0, 10000, 4, 0, 1, Collections.singletonList(new AutoCut.Source(0, 100000, scenes(100, 20, 80)))).pieces;
        int good = 0;
        for (AutoCut.Piece x : p) if (x.startMs >= 20000 && x.startMs + x.durationMs <= 80000) good++;
        assertTrue(good + " von " + p.size(), good >= p.size() - 1);
    }

    @Test public void beschleunigtAufSchlaegen() {
        Beats b = song(120, 0, 60, 44100, 20); // wird nach 20 Sekunden laut
        for (int most : new int[] {2, 3, 4, 6, 8}) for (int seconds : new int[] {300, 42}) {
            List<AutoCut.Source> src = Collections.singletonList(new AutoCut.Source(0, seconds * 1000L, scenes(seconds, 0, seconds)));
            List<AutoCut.Piece> p = AutoCut.cut(b, 0, 40000, 4, 0, most, src).pieces;
            long at = b.times[0], end = 0;
            int fast = 0, top = 0;
            for (AutoCut.Piece x : p) {
                at += x.durationMs;
                assertTrue(Arrays.binarySearch(b.times, at) >= 0);
                assertTrue(x.startMs >= end);
                end = x.startMs + x.sourceMs();
                if (x.speed > 1) fast++;
                top = Math.max(top, x.speed);
            }
            assertTrue(end <= seconds * 1000L);
            assertTrue("Filmlaenge", at - b.times[0] > 35000);
            System.out.println(seconds + " s Material: " + p.size() + " Teile, davon schnell " + fast);
            assertTrue(seconds < 100 || fast >= 2);
            assertTrue(top <= most && (seconds < 100 || top == most));
        }
    }

    @Test public void achtetAufMarkierungen() {
        Beats b = song(120, 0.2, 90, 44100, 0);
        Random r = new Random(5);
        for (int round = 0; round < 200; round++) {
            List<AutoCut.Source> src = new ArrayList<>();
            long wanted = 0;
            for (int i = 0; i < 1 + r.nextInt(3); i++) {
                int len = 10 + r.nextInt(80);
                AutoCut.Source s = new AutoCut.Source(0, len * 1000L, scenes(len, 0, len));
                for (int k = r.nextInt(4); k > 0; k--) { long a = r.nextInt(len * 1000 - 500); s.banned.add(new long[] {a, Math.min(len * 1000L, a + 200 + r.nextInt(6000))}); }
                for (int k = r.nextInt(3); k > 0; k--) {
                    long a = r.nextInt(len * 1000 - 3000), e = a + 500 + r.nextInt(2500);
                    for (long[] free : AutoCut.without(a, e, AutoCut.merge(s.banned))) if (free[1] - free[0] > 1200) { s.wanted.add(free); wanted += free[1] - free[0]; }
                }
                src.add(s);
            }
            long goal = 10000 + r.nextInt(30000);
            AutoCut.Result out = AutoCut.cut(b, 0, goal, 1 << 1 + r.nextInt(7), r.nextInt(3) * 2500, new int[] {1, 2, 3, 4, 6, 8}[r.nextInt(6)], src);
            long at = b.times[0];
            long[] end = new long[3];
            int prev = 0;
            for (AutoCut.Piece p : out.pieces) {
                at += p.durationMs;
                assertTrue("auf dem Schlag", Arrays.binarySearch(b.times, at) >= 0);
                assertTrue("Reihenfolge", p.source >= prev && p.startMs >= end[p.source]);
                prev = p.source;
                end[p.source] = p.startMs + p.sourceMs();
                AutoCut.Source s = src.get(p.source);
                assertTrue(p.startMs >= 0 && end[p.source] <= s.toMs);
                for (long[] x : s.banned) assertTrue("gesperrt", end[p.source] <= x[0] || p.startMs >= x[1]);
            }
            int missing = 0;
            for (int i = 0; i < src.size(); i++) for (long[] w : AutoCut.merge(src.get(i).wanted)) {
                long shown = 0;
                for (AutoCut.Piece p : out.pieces) if (p.source == i) shown += Math.max(0, Math.min(w[1], p.startMs + p.sourceMs()) - Math.max(w[0], p.startMs));
                if (shown < w[1] - w[0] - 80) missing++;
            }
            assertTrue("fehlt " + missing + ", gemeldet " + out.missed, missing <= out.missed);
            tooFew += out.missed;
            all += wanted > 0 ? 1 : 0;
        }
        System.out.println("Runden mit Wuenschen " + all + ", nicht ganz gezeigte Bereiche " + tooFew);
        assertTrue(tooFew < 20);
    }
    private int tooFew, all;

    @Test public void grosseSperre() {
        Beats b = song(120, 0, 60, 44100, 0);
        AutoCut.Source s = new AutoCut.Source(0, 100000, scenes(100, 0, 100));
        s.banned.add(new long[] {20000, 99000});
        AutoCut.Result r = AutoCut.cut(b, 0, 15000, 4, 0, 1, Collections.singletonList(s));
        assertTrue("Laenge " + r.durationMs, r.durationMs >= 13000);
        s.banned.add(new long[] {0, 100000});
        assertTrue(AutoCut.cut(b, 0, 15000, 4, 0, 1, Collections.singletonList(s)).pieces.isEmpty());
    }

    @Test public void abstandsfeld() {
        int w = 60, h = 40;
        byte[] cover = new byte[w * h];
        for (int y = 10; y < 30; y++) for (int x = 5; x < 45; x++) cover[y * w + x] = (byte) 255;
        float[] d = Shape.distance(cover, w, h);
        assertEquals(10, d[20 * w + 25], 0.01);
        assertEquals(1, d[10 * w + 25], 0.01);
        assertEquals(-1, d[9 * w + 25], 0.01);
        assertEquals(-5, d[20 * w + 0], 0.01);
        // Eine schraege Kante wird durch das Glaetten gleichmaessig
        byte[] slope = new byte[200 * 200];
        for (int y = 0; y < 200; y++) for (int x = 0; x < 200; x++) if (x > 60 + y * 0.3) slope[y * 200 + x] = (byte) 255;
        float[] e = Shape.smooth(Shape.distance(slope, 200, 200), 200, 200);
        for (int y = 40; y < 160; y++) { int x = Math.round(60 + y * 0.3f); double want = (x - 60 - y * 0.3) / Math.sqrt(1.09); assertEquals(want, e[y * 200 + x], 0.45); }
        float[] c = Shape.deepest(d, w, h, 0, 0, w, h);
        assertEquals(10, c[2], 0.01);
        assertEquals(20, c[1], 1);
    }

    @Test public void festesRaster() {
        Beats b = song(174, 0, 40, 44100, 0).onGrid(174);
        assertEquals(0, b.times[0]);
        assertEquals(Math.round(100 * 60000 / 174.0), b.times[100]);
        assertTrue(b.isDownbeat(100));
    }

    @Test public void wenigMaterial() {
        Beats b = song(120, 0.2, 30, 44100, 0);
        List<AutoCut.Piece> p = AutoCut.cut(b, 0, 60000, 4, 0, 1, Collections.singletonList(new AutoCut.Source(0, 5000, scenes(5, 0, 5)))).pieces;
        assertFalse(p.isEmpty());
        for (AutoCut.Piece x : p) assertTrue(x.startMs + x.durationMs <= 5000);
        assertTrue(AutoCut.cut(b, 0, 60000, 4, 0, 1, Collections.singletonList(new AutoCut.Source(0, 300, scenes(1, 0, 1)))).pieces.isEmpty());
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

    private static String places(AutoCut.Result r) { StringBuilder s = new StringBuilder(); for (AutoCut.Piece p : r.pieces) s.append(p.source).append('@').append(p.startMs).append(' '); return s.toString(); }

    @Test public void vorspannStartszeneUndMischung() {
        Beats song = song(120, 0.2, 120, 44100, 0);
        Random r = new Random(9);
        int moved = 0, films = 0, onsets = 0, leads = 0;
        for (int round = 0; round < 600; round++) {
            List<AutoCut.Source> src = new ArrayList<>();
            int count = 1 + r.nextInt(4);
            for (int i = 0; i < count; i++) { int len = 40 + r.nextInt(80); AutoCut.Source s = new AutoCut.Source(0, len * 1000L, scenes(len, 0, len)); if (r.nextInt(3) == 0) s.banned.add(new long[] {10000, 14000}); if (r.nextInt(3) == 0) s.wanted.add(new long[] {20000, 22500}); src.add(s); }
            long lead = r.nextInt(3) == 0 ? 0 : 500L * (1 + r.nextInt(20)), goal = 25000 + r.nextInt(30000);
            int first = song.firstDownbeat + 4 * r.nextInt(5), onset = song.lead(lead), pace = 1 << 1 + r.nextInt(6);
            Beats b = song.after(first, lead);
            assertEquals(0, b.times[0]);
            assertEquals(lead, b.times[onset]);
            for (int i = onset; i < b.times.length; i++) assertEquals(song.times[first + i - onset] - song.times[first] + lead, b.times[i]);
            boolean scene = r.nextBoolean(), mixed = r.nextBoolean();
            int which = r.nextInt(count);
            long open = 24000 + r.nextInt(8000), stop = open + 800 + r.nextInt(5000);
            long least = r.nextInt(2) * 2000;
            AutoCut.Result out = AutoCut.cut(b, 0, goal, pace, least, new int[] {1, 4}[r.nextInt(2)], src, onset > 0 ? onset : -1, which, scene ? new long[] {open, stop} : null, mixed ? new Random(round) : null);
            assertTrue(out.pieces.size() > 0);
            if (scene) {
                assertEquals(which, out.pieces.get(0).source);
                assertEquals(open, out.pieces.get(0).startMs);
                assertTrue(out.pieces.get(0).durationMs >= stop - open - 60);
            }
            long at = 0;
            boolean there = false;
            long near = mixed ? 34 : 1; // gleich viele Schlaege sind nicht immer auf die Millisekunde gleich lang; hoechstens ein Bild
            List<long[]> shown = new ArrayList<>();
            for (AutoCut.Piece p : out.pieces) {
                there |= Math.abs(at - lead) < 2;
                at += p.durationMs;
                assertTrue("auf dem Schlag", Arrays.binarySearch(b.times, at) >= 0);
                assertTrue(p.startMs >= 0 && p.startMs + p.sourceMs() <= src.get(p.source).toMs);
                for (long[] x : src.get(p.source).banned) assertTrue("gesperrt", p.startMs + p.sourceMs() <= x[0] + near || p.startMs >= x[1] - near);
                for (long[] x : shown) assertTrue("doppelt, Runde " + round + (scene ? " Szene " + which + " " + open + "-" + stop : "") + (mixed ? " gemischt" : "") + " Vorlauf " + lead + " Tempo " + pace + " mindest " + least + " " + p.source + "@" + p.startMs + "-" + (p.startMs + p.sourceMs()) + " und " + x[1] + "-" + x[2] + " alles " + places(out), x[0] != p.source || p.startMs + p.sourceMs() <= x[1] + near || p.startMs >= x[2] - near);
                shown.add(new long[] {p.source, p.startMs, p.startMs + p.sourceMs()});
            }
            assertEquals(out.durationMs, at);
            assertTrue(at <= goal + 8000);
            if (lead > 0) { leads++; if (there) onsets++; }
            if (mixed && out.pieces.size() > 5) {
                films++;
                boolean sorted = true;
                for (int i = scene ? 2 : 1; i < out.pieces.size(); i++) { AutoCut.Piece x = out.pieces.get(i - 1), y = out.pieces.get(i); if (y.source < x.source || y.source == x.source && y.startMs < x.startMs) sorted = false; }
                if (!sorted) moved++;
            }
        }
        System.out.println("Schnitt beim Einsatz " + onsets + " von " + leads + ", gemischt " + moved + " von " + films);
        assertTrue(onsets > leads * 0.6);
        assertTrue(moved > films * 0.9);
    }

    @Test public void kurzesLiedWiederholtSichImTakt() {
        Beats b = song(120, 0.35, 40, 44100, 6);
        int start = b.strongestStart(300_000);
        int[] l = b.loop(start);
        assertEquals(0, (l[1] - l[0]) % 4);
        assertTrue(b.isDownbeat(l[0]) && b.isDownbeat(l[1]) && b.energy[l[0]] >= 0.6f);
        Beats r = b.repeated(l[0], l[1], 900_000);
        assertTrue(r.times[r.times.length - 1] >= 900_000);
        for (int i = 1; i < r.times.length; i++) assertEquals("Schlag " + i, 500, r.times[i] - r.times[i - 1], 30);
        for (int i = l[1]; i < r.times.length; i++) assertEquals(r.energy[l[0] + (i - l[0]) % (l[1] - l[0])], r.energy[i], 0);
        assertNull(b.loop(b.times.length - 1));

        // Eine Stunde Material, 15 Minuten Film
        List<AutoCut.Source> src = new ArrayList<>();
        for (int i = 0; i < 12; i++) src.add(new AutoCut.Source(0, 300_000, scenes(300, 100, 200)));
        Beats grid = r.after(start, 10_000);
        for (int pace : new int[] {2, 8, 32}) {
            long began = System.nanoTime();
            AutoCut.Result out = AutoCut.cut(grid, 0, 900_000, pace, 0, 2, src, b.lead(10_000), -1, null, null);
            assertTrue("Laenge " + out.durationMs, out.durationMs > 800_000 && out.durationMs <= 900_050);
            assertTrue("zu langsam", System.nanoTime() - began < 10_000_000_000L);
            long at = 0;
            for (AutoCut.Piece p : out.pieces) { at += p.durationMs; assertEquals(at, grid.times[grid.nearest(at)], 1); }
        }
    }
}
