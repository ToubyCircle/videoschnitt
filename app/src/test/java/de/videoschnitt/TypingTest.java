package de.videoschnitt;

import static org.junit.Assert.*;

import org.junit.Test;

public class TypingTest {
    @org.junit.BeforeClass public static void aufnahmen() throws Exception {
        java.io.File f = new java.io.File("src/main/assets/tippen.pcm");
        if (!f.exists()) f = new java.io.File("app/src/main/assets/tippen.pcm");
        try (java.io.InputStream in = new java.io.FileInputStream(f)) { Typing.load(in); }
    }

    private static final String TEXT = "Wir fliegen heute, bei Sonne,\nüber die Berge. Komm mit!";

    @Test public void unregelmaessigUndNichtZuSchnell() {
        for (int pace : new int[] {2, 5, 9, 14, 20}) {
            Typing t = new Typing(TEXT, pace, Typing.needed(TEXT, pace));
            double sum = 0, squares = 0, shortest = 1e9;
            int n = t.times.length - 1;
            for (int i = 1; i <= n; i++) { double d = t.times[i] - t.times[i - 1]; sum += d; squares += d * d; shortest = Math.min(shortest, d); }
            double mean = sum / n, spread = Math.sqrt(squares / n - mean * mean) / mean;
            System.out.printf("Tempo %d: %.0f ms je Anschlag, Streuung %.2f, kuerzester %.0f, Dauer %d%n", pace, mean, spread, shortest, Typing.needed(TEXT, pace));
            assertTrue(mean > 950.0 / pace && mean < 1500.0 / pace + 25 && spread > 0.3 && shortest >= 34);
            assertTrue(Typing.needed(TEXT, pace) - t.times[n] >= Typing.REST - 1);
        }
        assertArrayEquals(new Typing(TEXT, 5, 60000).times, new Typing(TEXT, 5, 60000).times, 0);
        assertEquals(TEXT.replaceAll("\\s", "").length(), new Typing(TEXT, 5, 60000).letters().length);
    }

    @Test public void passtInKurzeDauer() {
        double[] t = new Typing(TEXT, 5, 2000).times;
        assertTrue(t[t.length - 1] <= 1600.1);
        assertEquals(0, new Typing("", 5, 2000).letters().length);
        assertTrue(new Typing("", 5, 2000).sound(0).length > 0);
    }

    /** Jeder Anschlag ist genau zu seiner Zeit zu hoeren. */
    @Test public void tonLiegtAufDenBuchstaben() {
        Typing t = new Typing(TEXT, 5, 60000);
        for (int machine = 0; machine < Typing.MACHINES.length; machine++) {
        short[] s = t.sound(machine);
        int peak = 0, late = 0;
        for (short v : s) peak = Math.max(peak, Math.abs(v));
        assertTrue("Spitze " + peak, peak > 12000 && peak < 32000);
        for (int i = 0; i < t.times.length; i++) {
            if (TEXT.charAt(i) == '\n') continue;
            int at = (int) ((t.times[i] + Typing.LEAD) * 48);
            double before = 0, after = 0;
            for (int k = 0; k < 480; k++) { before += Math.abs(s[at - 485 + k]); after += Math.abs(s[at + k]); }
            if (after < 2 * before) late++;
        }
        System.out.println("Maschine " + machine + ": Spitze " + peak + ", undeutlich " + late + " von " + t.times.length);
        assertTrue("undeutlich " + late, late <= 5);
        byte[] w = Typing.wav(s);
        assertEquals(44 + 4 * s.length, w.length);
        }
    }
}
