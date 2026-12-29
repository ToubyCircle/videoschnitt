package de.videoschnitt;

import static org.junit.Assert.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Random;
import org.junit.Test;

public class PackTest {
    private static byte[] sample(byte[] big) throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        long[] seen = {0};
        try (Pack.Out o = new Pack.Out(all)) {
            o.put("projekt.json", "{ü}".getBytes("UTF-8"));
            o.put("leer", new byte[0]);
            o.put("medien/0", new ByteArrayInputStream(big), n -> seen[0] += n, () -> false);
            o.end();
        }
        assertEquals(big.length, seen[0]);
        return all.toByteArray();
    }

    private static byte[] big() { byte[] b = new byte[700_001]; new Random(3).nextBytes(b); return b; }

    @Test public void hinUndZurueck() throws IOException {
        byte[] big = big(), file = sample(big);
        Pack.In in = new Pack.In(new ByteArrayInputStream(file));
        assertEquals("projekt.json", in.next());
        assertEquals("{ü}", new String(in.bytes(100), "UTF-8"));
        assertEquals("leer", in.next());
        assertEquals("medien/0", in.next()); // leer wurde uebersprungen
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        in.copy(out, n -> { }, () -> false);
        assertArrayEquals(big, out.toByteArray());
        assertNull(in.next());
    }

    private static String problem(byte[] file) {
        try { Pack.In in = new Pack.In(new ByteArrayInputStream(file)); while (in.next() != null) in.copy(null, n -> { }, () -> false); return ""; }
        catch (IOException e) { return e.getMessage(); }
    }

    @Test public void merktSchaeden() throws IOException {
        byte[] file = sample(big());
        assertEquals("", problem(file));
        assertTrue(problem(new byte[5]).contains("keine Projektdatei"));
        assertTrue(problem("PK irgendein Zip ".getBytes("UTF-8")).contains("keine Projektdatei"));
        for (int cut : new int[] {20, 1000, file.length - 1, file.length - 2}) assertTrue(problem(Arrays.copyOf(file, cut)).contains("unvollständig"));
        byte[] bad = file.clone();
        bad[300_000] ^= 1;
        assertTrue(problem(bad).contains("beschädigt"));
        Pack.In in = new Pack.In(new ByteArrayInputStream(file));
        in.next();
        try { in.copy(null, n -> { }, () -> true); fail(); } catch (IOException e) { assertEquals("Abgebrochen", e.getMessage()); }
    }
}
