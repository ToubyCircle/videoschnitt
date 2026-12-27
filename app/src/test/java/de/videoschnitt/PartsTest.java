package de.videoschnitt;

import static org.junit.Assert.*;

import java.util.*;
import org.junit.Test;

public class PartsTest {
    static List<long[]> r(long... v) { List<long[]> o = new ArrayList<>(); for (int i = 0; i < v.length; i += 2) o.add(new long[] {v[i], v[i + 1]}); return o; }
    static String s(List<long[]> l) { StringBuilder b = new StringBuilder(); for (long[] x : l) b.append(x[0]).append('-').append(x[1]).append(' '); return b.toString().trim(); }
    static List<Parts.Part> cut(List<long[]> wanted, List<long[]> banned) { return Parts.split(0, 20000, wanted, banned); }

    @Test public void teilt() {
        StringBuilder b = new StringBuilder();
        for (Parts.Part p : cut(r(5000, 8000), r(0, 2000, 7000, 10000))) b.append(p.from).append('-').append(p.to).append(":").append(p.kind).append(' ');
        assertEquals("0-2000:2 2000-5000:0 5000-7000:1 7000-10000:2 10000-20000:0 ", b.toString());
        assertEquals(1, cut(r(), r()).size());
    }

    @Test public void ganzerTeilFolgtSeinerMarkierung() {
        List<Parts.Part> before = cut(r(5000, 8000), r());
        assertEquals("4000-9000", s(Parts.follow(5000, 8000, before, cut(r(4000, 9000), r()))));
        assertEquals("0-4000", s(Parts.follow(0, 5000, before, cut(r(4000, 9000), r()))));
        assertEquals("9000-20000", s(Parts.follow(8000, 20000, before, cut(r(4000, 9000), r()))));
    }

    @Test public void neueMarkierungTeiltDenClip() {
        List<Parts.Part> before = cut(r(), r());
        assertEquals("0-6000 6000-9000 9000-20000", s(Parts.follow(0, 20000, before, cut(r(6000, 9000), r()))));
        assertEquals("0-6000 9000-20000", s(Parts.follow(0, 20000, before, cut(r(), r(6000, 9000)))));
    }

    @Test public void sperreEntferntDenClip() {
        List<Parts.Part> before = cut(r(5000, 8000), r());
        assertEquals("", s(Parts.follow(5000, 8000, before, cut(r(), r(5000, 8000)))));
    }

    @Test public void selbstGekuerzteClipsBleiben() {
        List<Parts.Part> before = cut(r(5000, 9000), r());
        assertEquals("6000-7000", s(Parts.follow(6000, 7000, before, cut(r(4000, 9500), r()))));
        assertEquals("6000-6500", s(Parts.follow(6000, 7000, before, cut(r(4000, 9500), r(6500, 12000)))));
        assertEquals("4000-7000", s(Parts.follow(5000, 7000, before, cut(r(4000, 9500), r()))));
        assertEquals("7000-9500", s(Parts.follow(7000, 9000, before, cut(r(4000, 9500), r()))));
    }

    @Test public void geloeschteMarkierungVerdoppeltNichts() {
        List<Parts.Part> before = cut(r(5000, 8000), r()), after = cut(r(), r());
        List<long[]> all = new ArrayList<>();
        for (Parts.Part p : before) all.addAll(Parts.follow(p.from, p.to, before, after));
        assertEquals("0-20000", s(all));
    }

    /** Aus ganzen Teilen bestehend, deckt der Film nach jeder Aenderung genau das Erlaubte ab, ohne Doppeltes. */
    @Test public void zufall() {
        Random q = new Random(8);
        for (int i = 0; i < 3000; i++) {
            List<List<long[]>> m = new ArrayList<>();
            for (int k = 0; k < 4; k++) { List<long[]> l = new ArrayList<>(); for (int n = q.nextInt(3); n > 0; n--) { long a = q.nextInt(180) * 100; l.add(new long[] {a, Math.min(20000, a + 200 + q.nextInt(50) * 100)}); } m.add(l); }
            List<Parts.Part> before = cut(m.get(0), m.get(1)), after = cut(m.get(2), m.get(3));
            List<long[]> film = new ArrayList<>();
            for (Parts.Part p : before) if (p.kind != Parts.BANNED) film.addAll(Parts.follow(p.from, p.to, before, after));
            for (long[] a : film) {
                for (long[] b : film) if (a != b) assertTrue(a[1] <= b[0] || b[1] <= a[0]);
                for (Parts.Part p : after) if (p.kind == Parts.BANNED) assertTrue(a[1] <= p.from || a[0] >= p.to);
            }
        }
    }
}
