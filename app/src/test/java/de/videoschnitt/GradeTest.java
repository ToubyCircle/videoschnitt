package de.videoschnitt;

import static org.junit.Assert.*;

import java.io.IOException;
import java.io.StringReader;
import java.util.Arrays;
import java.util.Random;
import org.junit.Test;

public class GradeTest {
    static float[] run(Grade g, float... c) { float[] x = c.clone(); g.apply(x, null); return x; }

    @Test public void unveraendert() {
        Grade g = new Grade();
        assertTrue(g.neutral());
        Random r = new Random(1);
        for (int i = 0; i < 500; i++) { float[] c = {r.nextFloat(), r.nextFloat(), r.nextFloat()}; assertArrayEquals(c, run(g, c), 1e-4f); }
        int[] p = {0xFF102030, 0xFFFFFFFF, 0xFF000000, 0xFFC08040};
        assertArrayEquals(p, g.picture(p, null));
        g.values[Grade.SHADOW_HUE] = 200; // ein Farbton allein faerbt nichts
        assertTrue(g.neutral());
    }

    @Test public void filterLaufenGleichmaessig() {
        for (int look = 0; look < Grade.LOOKS.length; look++) {
            Grade g = new Grade();
            g.look = look;
            float last = -1;
            for (int i = 0; i <= 50; i++) {
                float[] c = run(g, i / 50f, i / 50f, i / 50f);
                float l = c[0] + c[1] + c[2];
                assertTrue(Grade.LOOKS[look] + " wird bei " + i + " dunkler", l > last - 0.02f);
                last = l;
            }
            if (look > 0) { g.mix = 0; assertTrue(g.neutral()); assertArrayEquals(new float[] {0.2f, 0.5f, 0.7f}, run(g, 0.2f, 0.5f, 0.7f), 1e-4f); }
        }
    }

    @Test public void reglerWirken() {
        Grade g = new Grade();
        g.values[Grade.SATURATION] = -100;
        float[] c = run(g, 0.8f, 0.3f, 0.1f);
        assertEquals(c[0], c[2], 1e-3f);
        g = new Grade();
        g.values[Grade.EXPOSURE] = 100;
        assertTrue(run(g, 0.3f, 0.3f, 0.3f)[0] > 0.4f);
        assertEquals(1, run(g, 1, 1, 1)[0], 1e-3f);
        g = new Grade();
        g.tones[3 * 4 + 1] = -100; // nur Blau entfaerben
        float[] blue = run(g, 0.1f, 0.1f, 0.9f), red = run(g, 0.9f, 0.1f, 0.1f);
        assertTrue(blue[2] - blue[0] < 0.05f);
        assertArrayEquals(new float[] {0.9f, 0.1f, 0.1f}, red, 1e-3f);
    }

    static String cube(int n) {
        StringBuilder s = new StringBuilder("\uFEFF# Test\r\nTITLE \"Tausch\"\r\nLUT_3D_SIZE " + n + "\r\nDOMAIN_MIN 0.0 0.0 0.0\r\nDOMAIN_MAX 1.0 1.0 1.0\r\n\r\n");
        for (int b = 0; b < n; b++) for (int g = 0; g < n; g++) for (int r = 0; r < n; r++) s.append(b / (n - 1f)).append(' ').append(g / (n - 1f)).append("  ").append(r / (n - 1f)).append("\r\n");
        return s.toString();
    }

    @Test public void liestLut() throws IOException {
        Grade.Lut l = Grade.Lut.read(new StringReader(cube(9)));
        assertArrayEquals(new float[] {0.8f, 0.4f, 0.15f}, l.at(new float[] {0.15f, 0.4f, 0.8f}), 1e-3f);
        for (String bad : new String[] {"", "Hallo Welt", "LUT_1D_SIZE 4\n0 0 0\n", "LUT_3D_SIZE 3\n0 0 0\n1 1 1\n", "LUT_3D_SIZE 9999\n", "LUT_3D_SIZE\n", "LUT_3D_SIZE 2\n0 0 x\n", cube(3) + "0 0 0\n"})
            try { Grade.Lut.read(new StringReader(bad)); fail(bad); } catch (IOException expected) { assertNotNull(expected.getMessage()); }
    }

    /** Ein flaues, dunkles, gelbstichiges Bild wird heller, kontrastreicher und neutraler. */
    @Test public void automatik() {
        Random r = new Random(2);
        int[] p = new int[4000];
        for (int i = 0; i < p.length; i++) { double v = 0.15 + 0.3 * r.nextDouble(); p[i] = 0xFF000000 | (int) (255 * v * 1.12) << 16 | (int) (255 * v) << 8 | (int) (255 * v * 0.8); }
        Grade g = new Grade();
        g.look = 0;
        g.automatic(p, null);
        double[] a = stats(p), b = stats(g.picture(p, null));
        System.out.printf("Automatik: Helligkeit %.2f auf %.2f, Spannweite %.2f auf %.2f, Farbstich %.2f auf %.2f%n", a[0], b[0], a[1], b[1], a[2], b[2]);
        assertTrue(b[0] > a[0] + 0.05);
        assertTrue(b[1] > 1.3 * a[1]);
        assertTrue(Math.abs(b[2]) < 0.85 * Math.abs(a[2]));
    }

    /** Mittlere Helligkeit, Spannweite, Farbstich. */
    static double[] stats(int[] p) {
        double[] l = new double[p.length];
        double red = 0, blue = 0;
        for (int i = 0; i < p.length; i++) { l[i] = ((p[i] >> 16 & 255) + (p[i] >> 8 & 255) + (p[i] & 255)) / 765.0; red += p[i] >> 16 & 255; blue += p[i] & 255; }
        Arrays.sort(l);
        return new double[] {l[l.length / 2], l[l.length * 9 / 10] - l[l.length / 10], (red - blue) / (red + blue)};
    }
}
