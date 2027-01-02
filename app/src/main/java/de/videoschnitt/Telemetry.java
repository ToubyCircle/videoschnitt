package de.videoschnitt;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/**
 * Liest die Lagedaten der Kamera aus der Videodatei: DJI (O3, O4, Action, Avata, Neo) und GoPro (ab HERO5).
 * Aufbau der Daten nach github.com/AdrianEddy/telemetry-parser (MIT oder Apache 2.0). Reines Java mit Tests.
 */
final class Telemetry {
    String camera = "";
    int width, height;
    /** Zeitpunkte in Millisekunden im Video und dazu die Lage als Quaternion w, x, y, z (Kamera zu Welt; x rechts, y oben, z hinten). */
    double[] times = new double[0], quats = new double[0];
    /** Auslesedauer des Sensors von der ersten bis zur letzten Zeile; negativ, wenn von unten gelesen wird. */
    double readoutMs;
    /** Objektiv laut Kamera oder null. */
    Lens lens;
    /** Die Kamera hat schon selbst stabilisiert. */
    boolean stabilised;
    /** Laut Kamera schon entzerrt, zum Beispiel im Linear-Modus der GoPro. */
    boolean flat;
    /** Die Lage bezieht sich auf die Schwerkraft, der Horizont ist also bekannt. */
    boolean upright;

    boolean hasMotion() { return times.length > 1; }

    /** Alles in einem Block, um es aufzubewahren. */
    ByteBuffer pack() {
        byte[] name = camera.getBytes(StandardCharsets.UTF_8), glass = lens == null ? new byte[0] : lens.name.getBytes(StandardCharsets.UTF_8);
        ByteBuffer b = ByteBuffer.allocate(200 + name.length + glass.length + 24 * times.length).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(times.length).putInt(width).putInt(height).putDouble(readoutMs).put((byte) ((stabilised ? 1 : 0) | (flat ? 2 : 0) | (upright ? 4 : 0) | (lens == null ? 0 : 8)));
        b.putInt(name.length).put(name);
        if (lens != null) {
            b.putInt(glass.length).put(glass).putDouble(lens.fx).putDouble(lens.fy).putDouble(lens.cx).putDouble(lens.cy).putDouble(lens.readoutMs);
            for (double k : lens.k) b.putDouble(k);
        }
        for (double t : times) b.putDouble(t);
        for (double q : quats) b.putFloat((float) q);
        b.flip();
        return b;
    }

    /** Gegenstueck zu pack(). Wirft bei beschaedigten Daten eine RuntimeException. */
    static Telemetry unpack(ByteBuffer b) {
        b.order(ByteOrder.LITTLE_ENDIAN);
        Telemetry t = new Telemetry();
        int n = b.getInt();
        t.width = b.getInt(); t.height = b.getInt(); t.readoutMs = b.getDouble();
        byte flags = b.get();
        t.stabilised = (flags & 1) != 0; t.flat = (flags & 2) != 0; t.upright = (flags & 4) != 0;
        t.camera = string(b);
        if ((flags & 8) != 0) {
            String glass = string(b);
            double fx = b.getDouble(), fy = b.getDouble(), cx = b.getDouble(), cy = b.getDouble(), readout = b.getDouble();
            t.lens = new Lens(glass, fx, fy, cx, cy, new double[] {b.getDouble(), b.getDouble(), b.getDouble(), b.getDouble()}, readout);
        }
        if (n < 0 || b.remaining() != 24L * n) throw new IllegalArgumentException("Laenge");
        t.times = new double[n];
        for (int i = 0; i < n; i++) t.times[i] = b.getDouble();
        t.quats = new double[4 * n];
        for (int i = 0; i < 4 * n; i++) t.quats[i] = b.getFloat();
        return t;
    }

    private static String string(ByteBuffer b) {
        int n = b.getInt();
        if (n < 0 || n > 10_000) throw new IllegalArgumentException("Name");
        byte[] s = new byte[n];
        b.get(s);
        return new String(s, StandardCharsets.UTF_8);
    }

    private static final class Track {
        String format = "";
        long timescale = 1;
        int width, height;
        long[] offsets = {};
        int[] sizes = {};
        double[] ms = {};
    }

    /** headOnly: nur feststellen, was vorhanden ist. Gibt null zurueck, wenn die Datei keine bekannten Daten enthaelt. */
    static Telemetry read(FileChannel file, boolean headOnly, IntConsumer percent, BooleanSupplier cancelled) throws IOException {
        List<Track> tracks = new ArrayList<>();
        ByteBuffer moov = moov(file);
        if (moov == null) return null;
        for (ByteBuffer t : boxes(moov, "trak")) tracks.add(track(t));
        Telemetry out = new Telemetry();
        Track data = null;
        for (Track t : tracks) {
            if (t.width > 0 && out.width == 0) { out.width = t.width; out.height = t.height; }
            if (t.format.equals("djmd") || t.format.equals("gpmd")) data = t;
        }
        if (data == null || data.sizes.length == 0 || out.width == 0) return null;
        if (data.format.equals("djmd")) new Dji(out).read(file, data, headOnly, percent, cancelled);
        else new GoPro(out, inside(moov, "udta", "GPMF")).read(file, data, headOnly, percent, cancelled);
        return out;
    }

    // ---------- MP4 ----------

    private static ByteBuffer read(FileChannel file, long at, int size) throws IOException {
        if (at < 0 || size < 0 || at + size > file.size() + 16) throw new IOException("Datei beschädigt");
        ByteBuffer b = ByteBuffer.allocate(size);
        while (b.hasRemaining()) if (file.read(b, at + b.position()) < 0) break;
        b.flip();
        return b;
    }

    private static ByteBuffer moov(FileChannel file) throws IOException {
        long at = 0, end = file.size();
        while (at + 8 <= end) {
            ByteBuffer h = read(file, at, 16);
            if (h.remaining() < 8) return null;
            long size = h.getInt(0) & 0xFFFFFFFFL;
            int head = 8;
            if (size == 1 && h.remaining() == 16) { size = h.getLong(8); head = 16; }
            if (size == 0) size = end - at;
            if (size < head) return null;
            if (name(h, 4).equals("moov")) return size > 200_000_000 ? null : read(file, at + head, (int) (size - head));
            at += size;
        }
        return null;
    }

    private static String name(ByteBuffer b, int at) {
        byte[] n = new byte[4];
        for (int i = 0; i < 4; i++) n[i] = b.get(at + i);
        return new String(n, StandardCharsets.ISO_8859_1);
    }

    private static List<ByteBuffer> boxes(ByteBuffer in, String wanted) {
        List<ByteBuffer> out = new ArrayList<>();
        int at = in.position();
        while (at + 8 <= in.limit()) {
            long size = in.getInt(at) & 0xFFFFFFFFL;
            if (size == 0) size = in.limit() - at;
            if (size < 8 || at + size > in.limit()) break;
            if (name(in, at + 4).equals(wanted)) out.add(part(in, at + 8, (int) size - 8));
            at += (int) size;
        }
        return out;
    }

    private static ByteBuffer part(ByteBuffer in, int at, int size) {
        ByteBuffer b = in.duplicate();
        b.position(at).limit(at + size);
        return b.slice();
    }

    private static ByteBuffer inside(ByteBuffer b, String... path) {
        for (String p : path) {
            List<ByteBuffer> found = b == null ? new ArrayList<>() : boxes(b, p);
            if (found.isEmpty()) return null;
            b = found.get(0);
        }
        return b;
    }

    private static Track track(ByteBuffer trak) {
        Track t = new Track();
        ByteBuffer mdhd = inside(trak, "mdia", "mdhd"), stbl = inside(trak, "mdia", "minf", "stbl"), hdlr = inside(trak, "mdia", "hdlr");
        ByteBuffer stsd = inside(stbl, "stsd");
        if (mdhd == null || hdlr == null || stsd == null || stsd.limit() < 16) return t;
        t.timescale = Math.max(1, mdhd.getInt(mdhd.get(0) == 1 ? 20 : 12) & 0xFFFFFFFFL);
        t.format = name(stsd, 12);
        if (name(hdlr, 8).equals("vide") && stsd.limit() >= 44) { t.width = stsd.getShort(40) & 0xFFFF; t.height = stsd.getShort(42) & 0xFFFF; }
        ByteBuffer stsz = inside(stbl, "stsz"), stsc = inside(stbl, "stsc"), stts = inside(stbl, "stts"), stco = inside(stbl, "stco"), co64 = inside(stbl, "co64");
        if (t.width > 0 || stsz == null || stsc == null || stts == null || stco == null && co64 == null) return t;
        int n = stsz.getInt(8), same = stsz.getInt(4);
        if (n < 0 || same == 0 && 12 + 4L * n > stsz.limit()) return t;
        t.sizes = new int[n];
        for (int i = 0; i < n; i++) t.sizes[i] = same != 0 ? same : stsz.getInt(12 + 4 * i);
        t.offsets = new long[n];
        ByteBuffer co = stco != null ? stco : co64;
        int chunks = co.getInt(4), groups = stsc.getInt(4), sample = 0;
        for (int c = 0, g = 0; c < chunks && sample < n; c++) {
            while (g + 1 < groups && stsc.getInt(8 + 12 * (g + 1)) <= c + 1) g++;
            long at = stco != null ? co.getInt(8 + 4 * c) & 0xFFFFFFFFL : co.getLong(8 + 8 * c);
            for (int k = stsc.getInt(12 + 12 * g); k > 0 && sample < n; k--) { t.offsets[sample] = at; at += t.sizes[sample++]; }
        }
        t.ms = new double[n + 1];
        long ticks = 0;
        int i = 0;
        for (int e = 0; e < stts.getInt(4); e++) for (int k = stts.getInt(8 + 8 * e); k > 0 && i < n; k--) {
            t.ms[i++] = ticks * 1000.0 / t.timescale;
            ticks += stts.getInt(12 + 8 * e) & 0xFFFFFFFFL;
        }
        while (i <= n) t.ms[i++] = ticks * 1000.0 / t.timescale;
        return t;
    }

    // ---------- DJI ----------

    /** Ein Feld einer Protobuf-Nachricht; genuegt fuer die wenigen Werte, die hier gebraucht werden. */
    private static final class Field {
        final int number;
        final long value;
        final ByteBuffer data;
        Field(int number, long value, ByteBuffer data) { this.number = number; this.value = value; this.data = data; }
        float number() { return Float.intBitsToFloat((int) value); }
    }

    static long varint(ByteBuffer b) {
        long v = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            byte x = b.get();
            v |= (long) (x & 127) << shift;
            if (x >= 0) break;
        }
        return v;
    }

    private static List<Field> fields(ByteBuffer in) {
        List<Field> out = new ArrayList<>();
        if (in == null) return out;
        ByteBuffer b = in.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        try {
            while (b.hasRemaining()) {
                long tag = varint(b);
                int number = (int) (tag >>> 3);
                switch ((int) (tag & 7)) {
                    case 0: out.add(new Field(number, varint(b), null)); break;
                    case 1: out.add(new Field(number, b.getLong(), null)); break;
                    case 5: out.add(new Field(number, b.getInt(), null)); break;
                    case 2:
                        int size = (int) varint(b);
                        if (size < 0 || size > b.remaining()) return out;
                        out.add(new Field(number, 0, part(b, b.position(), size).order(ByteOrder.LITTLE_ENDIAN)));
                        b.position(b.position() + size);
                        break;
                    default: return out;
                }
            }
        } catch (java.nio.BufferUnderflowException e) { return out; }
        return out;
    }

    private static Field field(ByteBuffer in, int... path) {
        Field found = null;
        for (int p : path) {
            found = null;
            for (Field f : fields(in)) if (f.number == p) { found = f; break; }
            if (found == null) return null;
            in = found.data;
        }
        return found;
    }

    private static String text(Field f) { return f == null || f.data == null ? "" : StandardCharsets.UTF_8.decode(f.data.duplicate()).toString(); }

    private static final class Dji {
        /** Dreht die Achsen des Fluggeraets (x vorn, y rechts, z unten) in die der Kamera. */
        private static final double[] AXES = {0.5, -0.5, -0.5, 0.5};
        private final Telemetry out;
        Dji(Telemetry out) { this.out = out; }

        void read(FileChannel file, Track t, boolean headOnly, IntConsumer percent, BooleanSupplier cancelled) throws IOException {
            out.upright = true;
            ByteBuffer first = Telemetry.read(file, t.offsets[0], t.sizes[0]);
            Field clip = field(first, 1);
            if (clip != null && clip.data != null) {
                ByteBuffer meta = clip.data;
                out.camera = text(field(meta, 1, 10));
                if (!out.camera.startsWith("DJI")) out.camera = ("DJI " + out.camera).trim();
                Field focal = field(meta, 8, 1), readout = field(meta, 4, 1), direction = field(meta, 5, 1), eis = field(meta, 9, 1), sensor = field(meta, 11, 1);
                Field fps = field(first, 2, 3, 3);
                if (readout != null) out.readoutMs = readout.value / 1e6;
                double videoFps = t.sizes.length > 1 ? 1000.0 * t.sizes.length / t.ms[t.sizes.length] : 0;
                // Zeitlupenaufnahmen: der Sensor lief schneller, als das Video abgespielt wird
                if (sensor != null && videoFps > 0 && sensor.number() > videoFps * 1.5) out.readoutMs *= sensor.number() / videoFps;
                if (direction != null && (direction.value == 2 || direction.value == 3)) out.readoutMs = -out.readoutMs;
                out.stabilised = eis != null && eis.value != 0 && eis.value != 7;
                Field view = field(first, 2, 5, 1);
                out.flat = view != null && view.value == 7;
                double[] k = new double[4];
                int n = 0;
                Field coefficients = field(meta, 3);
                if (coefficients != null) for (Field f : fields(coefficients.data)) {
                    if (f.number != 1) continue;
                    if (f.data == null) { if (n < 4) k[n++] = f.number(); }
                    else while (f.data.remaining() >= 4 && n < 4) k[n++] = f.data.getFloat();
                }
                if (focal != null && focal.number() > 1 && n == 4)
                    out.lens = new Lens("Laut Kamera", focal.number() / out.width, focal.number() / out.height, 0.5, 0.5, k, 0);
            }
            int count = headOnly ? Math.min(3, t.sizes.length) : t.sizes.length;
            double[] times = new double[count * 8], quats = new double[count * 32];
            int n = 0;
            for (int i = 0; i < count && !cancelled.getAsBoolean(); i++) {
                Field attitude = field(Telemetry.read(file, t.offsets[i], t.sizes[i]), 3, 3, 2);
                if (attitude == null || attitude.data == null) continue;
                List<Field> all = fields(attitude.data), readings = new ArrayList<>();
                double offset = 0;
                for (Field f : all) { if (f.number == 3 && f.data != null) readings.add(f); if (f.number == 4) offset = f.number(); }
                double frame = t.ms[i + 1] - t.ms[i];
                for (int r = 0; r < readings.size(); r++) {
                    double[] q = new double[4];
                    for (Field f : fields(readings.get(r).data)) if (f.number >= 1 && f.number <= 4) q[f.number - 1] = f.number();
                    double norm = Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]);
                    double at = t.ms[i] + (r - offset) / readings.size() * frame;
                    if (!(norm > 0.5 && norm < 2) || n > 0 && at < times[n - 1] + 1.5) continue;
                    if (n == times.length) { times = Arrays.copyOf(times, 2 * n); quats = Arrays.copyOf(quats, 8 * n); }
                    times[n] = at;
                    System.arraycopy(Quat.unit(Quat.times(q, AXES)), 0, quats, 4 * n++, 4);
                }
                if (i % 200 == 0) percent.accept(100 * i / count);
            }
            out.times = Arrays.copyOf(times, n);
            out.quats = Arrays.copyOf(quats, 4 * n);
        }
    }

    // ---------- GoPro ----------

    private static final class GoPro {
        private final Telemetry out;
        private double[] scale = {1};
        private String in = "", target = "", model = "";
        private double[] matrix;
        private double[] gyro = new double[3 * 4096];
        private int count;
        private final ByteBuffer settings;
        private String eis = "", mode = "", view = "";
        /** settings: die Kameraeinstellungen im Kopf der Datei oder null. */
        GoPro(Telemetry out, ByteBuffer settings) { this.out = out; this.settings = settings; }

        void read(FileChannel file, Track t, boolean headOnly, IntConsumer percent, BooleanSupplier cancelled) throws IOException {
            int packets = headOnly ? Math.min(2, t.sizes.length) : t.sizes.length;
            double[] times = new double[4096];
            int before = 0;
            for (int i = 0; i < packets && !cancelled.getAsBoolean(); i++) {
                parse(Telemetry.read(file, t.offsets[i], t.sizes[i]), 0);
                if (count > times.length) times = Arrays.copyOf(times, 2 * count);
                for (int k = before; k < count; k++) times[k] = t.ms[i] + (k - before + 0.5) / (count - before) * (t.ms[i + 1] - t.ms[i]);
                before = count;
                if (i % 20 == 0) percent.accept(100 * i / packets);
            }
            // Gleichmaessiger Takt des Kreisels, die Paketgrenzen schwanken
            if (count > 2 && packets > 4) {
                double sx = 0, sy = 0, sxx = 0, sxy = 0;
                for (int k = 0; k < count; k++) { sx += k; sy += times[k]; sxx += (double) k * k; sxy += k * times[k]; }
                double slope = (count * sxy - sx * sy) / (count * sxx - sx * sx), base = (sy - slope * sx) / count;
                boolean steady = true;
                for (int k = 0; k < count; k += 97) steady &= Math.abs(base + slope * k - times[k]) < 60;
                if (steady) for (int k = 0; k < count; k++) times[k] = base + slope * k;
            }
            if (settings != null) {
                double[] turn = matrix;
                String a = in, b = target;
                parse(settings, 0);
                matrix = turn; in = a; target = b;
            }
            // EISA nennt die Art (N/A oder N: aus), aeltere Modelle nur EISE mit Y oder N
            out.stabilised = !mode.isEmpty() && !mode.equals("N/A") ? !mode.equals("N") : eis.equals("Y");
            out.flat = view.equals("L");
            out.camera = model.isEmpty() ? "GoPro" : model.startsWith("GoPro") ? model : "GoPro " + model;
            if (out.flat) out.camera += " Linear"; // hat ein eigenes Objektivprofil
            out.times = Arrays.copyOf(times, count);
            out.quats = new double[4 * count];
            double[][] m = axes();
            double[] q = {1, 0, 0, 0};
            for (int k = 0; k < count; k++) {
                double[] g = new double[3];
                for (int a = 0; a < 3; a++) for (int b = 0; b < 3; b++) g[a] += m[a][b] * gyro[3 * k + b];
                double dt = (k == 0 ? 0 : times[k] - times[k - 1]) / 1000;
                q = Quat.unit(Quat.times(q, Quat.rotation(-g[1] * dt, g[0] * dt, g[2] * dt)));
                System.arraycopy(q, 0, out.quats, 4 * k, 4);
            }
        }

        private double[][] axes() {
            double[][] m = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
            if (matrix != null) { for (int i = 0; i < 9; i++) m[i / 3][i % 3] = Math.rint(matrix[i]); return m; }
            String order = model.contains("HERO6") ? "ZyX" : model.contains("HERO7 Silver") ? "YXz" : null;
            String from = "XYZ", to = order;
            if (in.length() == 3 && target.length() == 3) { from = in; to = target; }
            if (to == null) return m;
            for (int a = 0; a < 3; a++) for (int b = 0; b < 3; b++) {
                char x = to.charAt(a), y = from.charAt(b);
                m[a][b] = x == y ? 1 : Character.toLowerCase(x) == Character.toLowerCase(y) ? -1 : 0;
            }
            return m;
        }

        private void parse(ByteBuffer b, int depth) {
            int at = b.position();
            while (at + 8 <= b.limit()) {
                String key = name(b, at);
                char type = (char) (b.get(at + 4) & 0xFF);
                int size = b.get(at + 5) & 0xFF, repeat = b.getShort(at + 6) & 0xFFFF, length = size * repeat;
                if (at + 8 + length > b.limit()) return;
                ByteBuffer d = part(b, at + 8, length);
                if (type == 0) { if (depth < 6) parse(d, depth + 1); }
                else switch (key) {
                    case "SCAL": scale = numbers(d, type); break;
                    case "ORIN": in = text(new Field(0, 0, d)).trim(); break;
                    case "ORIO": target = text(new Field(0, 0, d)).trim(); break;
                    case "MTRX": double[] m = numbers(d, type); matrix = m.length >= 9 ? m : null; break;
                    case "MINF": model = text(new Field(0, 0, d)).replace("\0", "").trim(); break;
                    case "EISE": eis = text(new Field(0, 0, d)).replace("\0", "").trim(); break;
                    case "EISA": mode = text(new Field(0, 0, d)).replace("\0", "").trim(); break;
                    case "VFOV": view = text(new Field(0, 0, d)).replace("\0", "").trim(); break;
                    case "GYRO":
                        double[] v = numbers(d, type);
                        if (gyro.length < 3 * count + v.length) gyro = Arrays.copyOf(gyro, 2 * (3 * count + v.length));
                        for (int i = 0; i + 2 < v.length; i += 3, count++)
                            for (int k = 0; k < 3; k++) gyro[3 * count + k] = v[i + k] / scale[scale.length == 3 ? k : 0];
                        gyroMatrix();
                        break;
                    default: break;
                }
                at += 8 + (length + 3) / 4 * 4;
            }
        }

        // Ausrichtung und Skala gelten je Datenstrom, hier interessiert nur die des Kreisels
        private double[] savedMatrix;
        private String savedIn = "", savedTarget = "";
        private boolean kept;
        private void gyroMatrix() {
            if (kept) { matrix = savedMatrix; in = savedIn; target = savedTarget; return; }
            savedMatrix = matrix; savedIn = in; savedTarget = target; kept = true;
        }

        private static double[] numbers(ByteBuffer d, char type) {
            int size = type == 's' || type == 'S' ? 2 : 4;
            if ("sSlLf".indexOf(type) < 0) return new double[] {1};
            double[] out = new double[d.limit() / size];
            for (int i = 0; i < out.length; i++)
                out[i] = type == 's' ? d.getShort(2 * i) : type == 'S' ? d.getShort(2 * i) & 0xFFFF : type == 'f' ? d.getFloat(4 * i) : type == 'l' ? d.getInt(4 * i) : d.getInt(4 * i) & 0xFFFFFFFFL;
            return out.length == 0 ? new double[] {1} : out;
        }
    }
}
