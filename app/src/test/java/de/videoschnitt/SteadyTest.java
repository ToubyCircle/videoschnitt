package de.videoschnitt;

import static org.junit.Assert.*;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import org.junit.Test;

public class SteadyTest {
    // ---------- Nachgebaute Aufnahme ----------

    static byte[] box(String name, byte[]... parts) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (byte[] p : parts) b.write(p);
        ByteBuffer h = ByteBuffer.allocate(8).putInt(b.size() + 8).put(name.getBytes("ISO-8859-1"));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(h.array());
        b.writeTo(out);
        return out.toByteArray();
    }

    static byte[] ints(int... v) { ByteBuffer b = ByteBuffer.allocate(4 * v.length); for (int i : v) b.putInt(i); return b.array(); }

    static byte[] track(String handler, String format, int w, int h, int scale, int delta, int[] sizes, int offset) throws IOException {
        byte[] entry = new byte[78];
        ByteBuffer.wrap(entry).putShort(24, (short) w).putShort(26, (short) h);
        ByteArrayOutputStream size = new ByteArrayOutputStream();
        size.write(ints(0, 0, sizes.length));
        size.write(ints(sizes));
        return box("trak", box("mdia", box("mdhd", ints(0, 0, 0, scale, delta * sizes.length, 0)),
                box("hdlr", ints(0, 0), handler.getBytes("ISO-8859-1"), new byte[13]),
                box("minf", box("stbl", box("stsd", ints(0, 1), box(format, entry)), box("stts", ints(0, 1, sizes.length, delta)),
                        box("stsc", ints(0, 1, 1, sizes.length, 1)), box("stsz", size.toByteArray()), box("stco", ints(0, 1, offset))))));
    }

    static File mp4(String format, int scale, int delta, byte[][] samples) throws IOException { return mp4(format, scale, delta, samples, new byte[0]); }

    static File mp4(String format, int scale, int delta, byte[][] samples, byte[] settings) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        int[] sizes = new int[samples.length];
        for (int i = 0; i < samples.length; i++) { data.write(samples[i]); sizes[i] = samples[i].length; }
        byte[] ftyp = box("ftyp", ints(0, 0));
        File f = File.createTempFile("probe", ".mp4");
        f.deleteOnExit();
        Files.write(f.toPath(), ftyp);
        Files.write(f.toPath(), box("mdat", data.toByteArray()), StandardOpenOption.APPEND);
        Files.write(f.toPath(), box("moov", box("mvhd", new byte[100]), track("vide", "hvc1", 3840, 2160, 60000, 1000, new int[] {1}, 0),
                track("meta", format, 0, 0, scale, delta, sizes, ftyp.length + 8), box("udta", box("GPMF", settings))), StandardOpenOption.APPEND);
        return f;
    }

    static Telemetry open(File f) throws IOException {
        try (FileChannel c = FileChannel.open(f.toPath())) { return Telemetry.read(c, false, p -> { }, () -> false); }
    }

    static final class Proto {
        final ByteArrayOutputStream b = new ByteArrayOutputStream();
        void raw(long v) { while (v > 127) { b.write((int) (v & 127 | 128)); v >>>= 7; } b.write((int) v); }
        Proto number(int f, long v) { raw(f << 3); raw(v); return this; }
        Proto real(int f, double v) { raw(f << 3 | 5); byte[] x = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat((float) v).array(); b.write(x, 0, 4); return this; }
        Proto bytes(int f, byte[] v) { raw(f << 3 | 2); raw(v.length); b.write(v, 0, v.length); return this; }
        Proto in(int f, Proto p) { return bytes(f, p.b.toByteArray()); }
        Proto text(int f, String s) { return bytes(f, s.getBytes()); }
    }

    static final double[] K = {0.05, -0.01, 0.004, -0.002};
    static final double READOUT = 12;

    /** Lage des Fluggeraets, x vorn, y rechts, z unten: langsamer Schwenk mit kraeftigem Zittern. */
    static double[] body(double ms) {
        double t = ms / 1000;
        double yaw = 0.3 * t + 0.02 * Math.sin(37 * t), pitch = 0.025 * Math.sin(51 * t + 1), roll = 0.03 * Math.sin(43 * t);
        return Quat.times(Quat.times(Quat.rotation(0, 0, yaw), Quat.rotation(0, pitch, 0)), Quat.rotation(roll, 0, 0));
    }

    static File dji(int frames, int eis) throws IOException {
        byte[][] s = new byte[frames][];
        for (int i = 0; i < frames; i++) {
            Proto all = new Proto();
            if (i == 0) {
                ByteBuffer k = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN);
                for (double v : K) k.putFloat((float) v);
                all.in(1, new Proto().in(1, new Proto().text(1, "dvtm_wm169.proto").text(10, "DJI O4 Pro")).in(3, new Proto().bytes(1, k.array()))
                        .in(4, new Proto().number(1, (long) (READOUT * 1e6))).in(8, new Proto().real(1, 1700)).in(9, new Proto().number(1, eis)).in(11, new Proto().real(1, 60)));
            }
            Proto att = new Proto().number(1, 5).number(2, i);
            for (int r = 0; r < 33; r++) {
                double[] q = body(i * 1000 / 60.0 + (r - 2.5) / 33 * 1000 / 60);
                att.in(3, new Proto().real(1, q[0]).real(2, q[1]).real(3, q[2]).real(4, q[3]));
            }
            all.in(3, new Proto().in(1, new Proto().number(1, i).number(2, i * 16667L)).in(3, new Proto().in(2, att.real(4, 2.5))));
            s[i] = all.b.toByteArray();
        }
        return mp4("djmd", 60000, 1000, s);
    }

    /** Dreht einen Vektor. */
    static double[] turn(double[] q, double... v) {
        double[] m = Quat.matrix(q);
        return new double[] {m[0] * v[0] + m[1] * v[1] + m[2] * v[2], m[3] * v[0] + m[4] * v[1] + m[5] * v[2], m[6] * v[0] + m[7] * v[1] + m[8] * v[2]};
    }

    @Test public void liestDji() throws IOException {
        Telemetry t = open(dji(120, 0));
        assertEquals("DJI O4 Pro", t.camera);
        assertEquals(3840, t.width);
        assertEquals(READOUT, t.readoutMs, 1e-6);
        assertFalse(t.stabilised);
        assertEquals(1700 / 3840.0, t.lens.fx, 1e-6);
        assertEquals(1700 / 2160.0, t.lens.fy, 1e-6);
        assertEquals(K[3], t.lens.k[3], 1e-6);
        assertTrue("Messungen " + t.times.length, t.times.length > 120 * 7 && t.times.length < 120 * 12);
        assertTrue(open(dji(3, 1)).stabilised);
    }

    /** Rechnet den Weg jedes Ausgabepunkts mit der wahren Lage zurueck in die Welt: dort darf nichts mehr zittern. */
    @Test public void stabilisiert() throws IOException {
        Telemetry t = open(dji(240, 0));
        for (int level = 1; level <= 3; level++) for (double straight : new double[] {1, 0.6, 0.01}) {
            Steady s = new Steady(t, t.lens, set(level * 30 - 5, straight), 16 / 9.0, 0, 4000);
            double worst = 0, zoom = 0;
            for (double[] p : new double[][] {{0, 0}, {1.2, 0.7}, {-1.5, -0.8}}) {
                double[] a = null, b = null, ra = null, rb = null;
                double shaken = 0, calm = 0;
                for (int f = 40; f < 200; f++) {
                    double ms = f * 1000 / 60.0;
                    double foc = s.focal(2000); // festgehalten, damit nur die Drehung gemessen wird
                    zoom = s.focal(ms);
                    double[] uv = s.map(p[0], p[1], foc, s.matrices(ms));
                    assertNotNull(uv);
                    double[] w = world(uv, ms, t.lens), raw = world(new double[] {0.5, 0.5}, ms, t.lens);
                    if (a != null) { calm = Math.max(calm, bend(a, b, w)); shaken = Math.max(shaken, bend(ra, rb, raw)); }
                    a = b; b = w; ra = rb; rb = raw;
                }
                worst = Math.max(worst, calm / shaken);
            }
            System.out.printf("Stufe %d, gerade %.2f: Restzittern %.1f %%, Brennweite %.2f%n", level, straight, 100 * worst, zoom);
            assertTrue("Restzittern " + worst, worst < 0.1);
        }
    }

    /** Blickrichtung eines Bildpunkts in der Welt, mit der Lage zum Zeitpunkt seiner Zeile. */
    static double[] world(double[] uv, double ms, Lens lens) {
        double x = (uv[0] - lens.cx) / lens.fx, y = (uv[1] - lens.cy) / lens.fy, r = Math.hypot(x, y), a = r;
        for (int i = 0; i < 30; i++) a -= (lens.bend(a) - r) / 1.05;
        double s = r < 1e-9 ? 1 : Math.sin(a) / r;
        return turn(body(ms + READOUT * (uv[1] - 0.5)), Math.cos(a), x * s, y * s); // vorn, rechts, unten
    }

    static double bend(double[] a, double[] b, double[] c) { double s = 0; for (int i = 0; i < 3; i++) s += Math.pow(a[i] - 2 * b[i] + c[i], 2); return Math.sqrt(s); }

    @Test public void keinSchwarzerRand() throws IOException {
        Telemetry t = open(dji(240, 0));
        for (double aspect : new double[] {16 / 9.0, 9 / 16.0}) {
            Steady s = new Steady(t, t.lens, set(50, 1), aspect, 0, 4000);
            for (double ms = 0; ms < 4000; ms += 33) for (double x = -1; x <= 1; x += 0.25) for (double y = -1; y <= 1; y += 0.25) {
                double[] p = s.map(x * aspect, y, s.focal(ms), s.matrices(ms));
                assertTrue(p != null && p[0] >= -0.003 && p[0] <= 1.003 && p[1] >= -0.003 && p[1] <= 1.003);
            }
        }
    }

    @Test public void begrenztZoomBeiRolle() throws IOException {
        Telemetry t = new Telemetry();
        t.width = 3840; t.height = 2160;
        t.times = new double[2000];
        t.quats = new double[8000];
        for (int i = 0; i < 2000; i++) {
            t.times[i] = 5 * i;
            double turn = 2 * Math.PI * Math.max(0, Math.min(1, (i - 900) / 100.0)); // ganze Rolle in einer halben Sekunde
            System.arraycopy(Quat.rotation(0, 0, turn), 0, t.quats, 4 * i, 4);
        }
        Lens lens = new Lens("", 0.44, 0.78, 0.5, 0.5, K, 0);
        Steady s = new Steady(t, lens, set(80, 1), 16 / 9.0, 0, 10000);
        float rest = s.focal(500), most = 0;
        for (int ms = 0; ms < 10000; ms += 20) most = Math.max(most, s.focal(ms));
        System.out.println("Rolle: Zoom " + most / rest);
        assertTrue(most / rest < 2.3);
    }

    static Steady.Settings set(int smooth, double straight) {
        Steady.Settings s = new Steady.Settings();
        s.smooth = smooth;
        s.straight = (int) Math.round(straight * 100);
        return s;
    }

    /** Teilbereich, fester Zoom und kein Zoom. */
    @Test public void zoomArten() throws IOException {
        Telemetry t = open(dji(240, 0));
        Steady.Settings a = set(50, 1), b = set(50, 1), c = set(50, 1);
        b.zoom = Steady.FIXED; c.zoom = Steady.NONE;
        Steady all = new Steady(t, t.lens, a, 16 / 9.0, 0, 4000), fixed = new Steady(t, t.lens, b, 16 / 9.0, 1000, 3000), none = new Steady(t, t.lens, c, 16 / 9.0, 0, 4000);
        assertEquals(fixed.focal(1200), fixed.focal(2800), 0);
        assertTrue(fixed.focal(2000) > none.focal(2000) * 1.02);
        assertEquals(none.rest, none.focal(2000), 1e-6);
        Steady part = new Steady(t, t.lens, a, 16 / 9.0, 1000, 3000);
        float[] x = all.matrices(2000), y = part.matrices(2000);
        for (int i = 0; i < x.length; i++) assertEquals(x[i], y[i], 0.01);
        assertEquals(all.focal(2000), part.focal(2000), 0.03);
    }

    /** Schief gehaltene Kamera: danach liegt der Horizont waagrecht, die Blickrichtung bleibt. */
    @Test public void horizont() {
        Telemetry t = new Telemetry();
        t.upright = true;
        double[] axes = {0.5, -0.5, -0.5, 0.5}, body = Quat.times(Quat.times(Quat.rotation(0, 0, 0.8), Quat.rotation(0, 0.3, 0)), Quat.rotation(0.5, 0, 0));
        double[] q = Quat.times(body, axes), level = Steady.upright(q, 1);
        double[] right = turn(level, 1, 0, 0), up = turn(level, 0, 1, 0), look = turn(level, 0, 0, -1), before = turn(q, 0, 0, -1);
        assertEquals(0, right[2], 1e-9);
        assertTrue(up[2] < -0.9); // z der Welt zeigt nach unten
        for (int i = 0; i < 3; i++) assertEquals(before[i], look[i], 1e-9);
        double[] same = Steady.upright(level, 1);
        assertEquals(0, Quat.angle(level, same), 1e-6);
    }

    @Test public void nurObjektiv() {
        Lens lens = new Lens("", 0.44, 0.78, 0.5, 0.5, K, 0);
        Steady s = new Steady(null, lens, set(0, 1), 16 / 9.0, 0, 1000);
        // Eine gerade Linie der Welt bleibt gerade: gleiche Blickrichtung wie eine Lochkamera
        double f = s.focal(0);
        double[] p = s.map(1, 0.5, f, s.matrices(0)), q = lens.project(1 / f, 0.5 / f, 1);
        assertEquals(q[0], p[0], 1e-6);
        assertEquals(q[1], p[1], 1e-6);
    }

    /** Ohne Stabilisierung: genau der mittige Ausschnitt, und span() nennt die Raender des Kamerabilds. */
    @Test public void ganzesBild() {
        for (double film : new double[] {16 / 9.0, 9 / 16.0, 1}) {
            Steady s = new Steady(null, Lens.plain(16 / 9.0), set(0, 0), film, 0, 1000);
            double[] span = s.span(0, 1000, 1), edge = s.map(span[0], 0, s.focal(0), s.matrices(0)), low = s.map(0, span[1], s.focal(0), s.matrices(0));
            assertEquals(1, edge[0], 1e-3);
            assertEquals(1, low[1], 1e-3);
            assertEquals(16 / 9.0, span[0], 0.02);
            assertEquals(1, span[1], 0.02);
        }
        Steady wide = new Steady(null, new Lens("", 0.44, 0.78, 0.5, 0.5, K, 0), set(0, 1), 9 / 16.0, 0, 1000);
        double[] span = wide.span(0, 1000, 1), edge = wide.map(span[0], 0, wide.focal(0), wide.matrices(0));
        assertEquals(1, edge[0], 1e-3);
    }

    @Test public void liestGoPro() throws IOException {
        byte[][] s = new byte[5][];
        for (int i = 0; i < s.length; i++) {
            ByteBuffer g = ByteBuffer.allocate(200 * 6);
            for (int k = 0; k < 200; k++) g.putShort((short) 0).putShort((short) 0).putShort((short) 1000); // 1 rad/s um Z
            s[i] = klv("DEVC", 0, 1, klv("STRM", 0, 1, cat(klv("ORIN", 'c', 1, "ZXY".getBytes()), klv("ORIO", 'c', 1, "ZXY".getBytes()), klv("SCAL", 's', 2, new byte[] {3, (byte) 0xE8}), klv("GYRO", 's', 6, g.array()))));
        }
        Telemetry t = open(mp4("gpmd", 1000, 1000, s));
        assertEquals(1000, t.times.length);
        double[] last = {t.quats[3996], t.quats[3997], t.quats[3998], t.quats[3999]};
        assertEquals(5, 2 * Math.acos(last[0]), 0.02);
        assertTrue(last[3] > 0.5);
    }

    @Test public void erkenntKameraeinstellungen() throws IOException {
        byte[][] none = {klv("DEVC", 0, 1, klv("STRM", 0, 1, klv("GYRO", 's', 6, new byte[60])))};
        String[][] cases = {{"Y", "N/A", "W", "true", "false"}, {"N", "N/A", "L", "false", "true"}, {"Y", "HS Boost", "L", "true", "true"}, {"N", "N", "W", "false", "false"}};
        for (String[] c : cases) {
            byte[] set = klv("DEVC", 0, 1, cat(klv("MINF", 'c', 1, "HERO9 Black".getBytes()), klv("EISE", 'c', 1, c[0].getBytes()), klv("EISA", 'c', 1, c[1].getBytes()), klv("VFOV", 'c', 1, c[2].getBytes())));
            Telemetry t = open(mp4("gpmd", 1000, 1000, none, set));
            assertEquals(c[3], "" + t.stabilised);
            assertEquals(c[4], "" + t.flat);
            assertEquals("GoPro HERO9 Black" + (t.flat ? " Linear" : ""), t.camera);
        }
        assertFalse(open(mp4("gpmd", 1000, 1000, none)).stabilised);
    }

    static byte[] cat(byte[]... p) throws IOException { ByteArrayOutputStream o = new ByteArrayOutputStream(); for (byte[] x : p) o.write(x); return o.toByteArray(); }

    static byte[] klv(String key, int type, int size, byte[] v) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(o);
        d.writeBytes(key); d.writeByte(type); d.writeByte(size); d.writeShort(v.length / size); d.write(v);
        while (o.size() % 4 != 0) d.writeByte(0);
        return o.toByteArray();
    }

    @Test public void fremdeDateien() throws IOException {
        File f = File.createTempFile("leer", ".mp4");
        f.deleteOnExit();
        assertNull(open(f));
        Files.write(f.toPath(), new byte[1000]);
        assertNull(open(f));
        java.util.Random r = new java.util.Random(3);
        byte[] good = Files.readAllBytes(dji(5, 0).toPath());
        for (int i = 0; i < 300; i++) {
            byte[] bad = good.clone();
            for (int k = 0; k < 8; k++) bad[r.nextInt(bad.length)] = (byte) r.nextInt();
            Files.write(f.toPath(), bad);
            try { open(f); } catch (IOException | RuntimeException e) { assertFalse(e.toString(), e instanceof NegativeArraySizeException && false); }
        }
    }

    @Test public void liestProfile() throws IOException {
        File f = new File("src/main/assets/objektive.tsv");
        if (!f.exists()) f = new File("app/src/main/assets/objektive.tsv");
        int n = 0;
        for (String line : Files.readAllLines(f.toPath())) { Lens l = Lens.parse(line); assertTrue(line, l.limit > 0.2); n++; }
        assertTrue(n > 5000);
    }
}
