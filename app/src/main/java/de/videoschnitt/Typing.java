package de.videoschnitt;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;

/** Rhythmus und Klang einer Schreibmaschine. Bild und Ton nehmen dieselben Zeiten, gleicher Text tippt sich immer gleich. */
final class Typing {
    /** Anschlaege je Sekunde. */
    static final int SLOWEST = 2, FASTEST = 20, USUAL = 9;
    /** So lange bleibt der fertige Text mindestens stehen, wenn die App die Dauer waehlt. */
    static final int REST = 1200;
    /** Stille am Anfang der Tondatei. */
    static final int LEAD = 100;
    private static final int RATE = 48000, FIRST = 250;

    /** Zeit jedes Zeichens in ms ab Beginn des Textes, auch der Leerzeichen und Zeilenwechsel. */
    final double[] times;
    private final String text;

    Typing(String text, int pace, long durationMs) {
        this.text = text;
        times = rhythm(text, pace);
        double last = times.length == 0 ? 0 : times[times.length - 1], room = Math.max(100, durationMs - Math.max(400, durationMs * 0.15));
        if (last > room) for (int i = 0; i < times.length; i++) times[i] *= room / last;
    }

    /** Dauer, in der sich der Text ungekuerzt tippen und noch lesen laesst. */
    static long needed(String text, int pace) {
        double[] t = rhythm(text, pace);
        return (long) Math.ceil((t.length == 0 ? 0 : t[t.length - 1]) + REST);
    }

    private static double[] rhythm(String text, int pace) {
        Random r = new Random(text.hashCode() * 31L + 7);
        double base = 1000.0 / Math.max(SLOWEST, Math.min(FASTEST, pace)), at = FIRST, flow = 0;
        double[] out = new double[text.length()];
        for (int i = 0; i < out.length; i++) {
            char c = text.charAt(i), before = i == 0 ? 0 : text.charAt(i - 1);
            if (i > 0) {
                // Mal laeuft es, mal stockt es; dazu streut jeder Anschlag fuer sich
                flow = 0.6 * flow + 0.22 * r.nextGaussian();
                double gap = 0.82 * Math.exp(Math.max(-0.75, Math.min(0.8, flow + 0.26 * r.nextGaussian())));
                if (c == before) gap *= 0.75;
                if (Character.isUpperCase(c)) gap += 0.3; // erst umschalten
                if (before == ' ') gap += 0.25 + 0.5 * r.nextDouble();
                if (",;:-–".indexOf(before) >= 0) gap += 0.7;
                if (".!?…".indexOf(before) >= 0 && c != before) gap += 1.6;
                if (r.nextInt(16) == 0) gap += 0.8 + 1.2 * r.nextDouble(); // kurz ueberlegt
                double ms = gap * base;
                if (before == '\n') ms = Math.max(ms, 400 + 200 * r.nextDouble() + 2 * base); // der Wagen faehrt zurueck
                at += Math.max(35, ms);
            }
            out[i] = at;
        }
        return out;
    }

    /** Zeiten nur der sichtbaren Buchstaben. */
    double[] letters() {
        double[] out = new double[times.length];
        int n = 0;
        for (int i = 0; i < times.length; i++) if (!Character.isWhitespace(text.charAt(i))) out[n++] = times[i];
        return Arrays.copyOf(out, n);
    }

    // ---------- Klang ----------

    /** Echte Maschinen: Leipziger Buero-, Royal Reise- und Hermes Schreibmaschine. */
    static final String[] MACHINES = {"Büromaschine", "Reisemaschine", "Leichter Anschlag"};
    // Aufnahmen: je Maschine 16 Anschlaege, dann Leertaste und Glocke der Hermes; der Schlag liegt jeweils ONSET ms nach dem Anfang
    private static final int KEYS = 16, KEY = 190, BAR = MACHINES.length * KEYS * KEY, SPACE = 300, BELL = 1130, ONSET = 10;
    private static volatile float[] tape;

    /** Liest die Aufnahmen: 16 Bit, ein Kanal, 48 kHz, alle hintereinander. */
    static void load(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream all = new java.io.ByteArrayOutputStream();
        byte[] part = new byte[65536];
        for (int n; (n = in.read(part)) > 0; ) all.write(part, 0, n);
        ByteBuffer b = ByteBuffer.wrap(all.toByteArray()).order(ByteOrder.LITTLE_ENDIAN);
        float[] out = new float[b.remaining() / 2];
        if (out.length != (BAR + SPACE + BELL) * RATE / 1000) throw new IOException("Tippgeraeusche unvollstaendig");
        for (int i = 0; i < out.length; i++) out[i] = b.getShort() / 32768f;
        tape = out;
    }

    static boolean loaded() { return tape != null; }

    /**
     * Mischt ein Stueck der Aufnahme dazu, sein Schlag trifft atMs.
     * @param firstMs Beginn auf dem Band, @param ms Laenge, @param speed ueber 1 hoeher und kuerzer, @param dull 0 hell bis 1 dumpf
     */
    private static void play(float[] mix, double atMs, int firstMs, int ms, double speed, double gain, double dull) {
        float[] from = tape;
        int first = firstMs * RATE / 1000, n = (int) (ms * RATE / 1000 / speed), start = (int) Math.round((atMs - ONSET / speed) * RATE / 1000), fade = Math.min(n / 3, 240);
        double low = 0, a = 1 - 0.82 * dull;
        for (int i = 0; i < n; i++) {
            double x = i * speed;
            int k = first + (int) x;
            if (k + 1 >= from.length) break;
            double v = from[k] + (from[k + 1] - from[k]) * (x - (int) x);
            low += a * (v - low);
            int to = start + i;
            if (to >= 0 && to < mix.length) mix[to] += (float) (gain * low * Math.min(1, (n - i) / (double) fade));
        }
    }

    /** Glocke, dann ratscht der Wagen zurueck und schlaegt an; das Ratschen sind die Rastklicke der echten Maschine. */
    private static void wind(float[] mix, double at, double untilMs, int machine, Random r) {
        play(mix, at, BAR + SPACE, BELL, 1, 0.75, 0);
        double from = at + 0.24 * untilMs, to = at + 0.8 * untilMs;
        for (double t = from; t < to; ) {
            double x = (t - from) / Math.max(1, to - from);
            play(mix, t, (machine * KEYS + r.nextInt(KEYS)) * KEY, 26, 1.15 + 0.25 * r.nextDouble(), (0.13 + 0.1 * x) * (0.75 + 0.5 * r.nextDouble()), 0.45);
            t += (21 - 8 * Math.sin(Math.PI * x)) * (0.85 + 0.3 * r.nextDouble());
        }
        play(mix, to, BAR, SPACE, 0.72, 1.1, 0.35);
    }

    /** Der Ton zum ganzen Text, beide Kanaele gleich, 16 Bit; beginnt mit LEAD ms Stille. */
    short[] sound(int machine) {
        double last = times.length == 0 ? 0 : times[times.length - 1];
        float[] mix = new float[(int) ((LEAD + last + 1300) * RATE / 1000)];
        Random r = new Random(text.hashCode());
        int before = -1, earlier = -1;
        for (int i = 0; i < times.length; i++) {
            char c = text.charAt(i);
            double at = LEAD + times[i], gap = i == 0 ? 400 : times[i] - times[i - 1];
            // Nach einer Pause faellt der Finger kraeftiger, im schnellen Lauf leichter
            double hard = Math.min(1, 0.62 + gap / 900) * (0.8 + 0.4 * r.nextDouble()), speed = 0.97 + 0.06 * r.nextDouble();
            if (c == '\n') wind(mix, at, i + 1 < times.length ? times[i + 1] - times[i] : 700, machine, r);
            else if (Character.isWhitespace(c)) play(mix, at, BAR, SPACE, speed, 0.85 * hard, 0.1);
            else {
                int key;
                do key = r.nextInt(KEYS); while (key == before || key == earlier);
                earlier = before;
                before = key;
                play(mix, at, (machine * KEYS + key) * KEY, KEY, speed, hard, 0.55 * (1 - hard) + 0.1);
                // Walze und Gehaeuse: der dumpfe Teil, der den Einzelaufnahmen fehlt
                play(mix, at, BAR, 120, 1.12 * speed, 0.5 * hard, 0.85);
            }
        }
        // Ein Hauch Raum
        int[] walls = {(int) (0.0071 * RATE), (int) (0.0163 * RATE), (int) (0.0277 * RATE)};
        float[] wet = mix.clone();
        for (int w = 0; w < walls.length; w++) for (int i = walls[w]; i < mix.length; i++) wet[i] += mix[i - walls[w]] * (0.07f - 0.018f * w);
        short[] out = new short[wet.length];
        // Spitzen weich begrenzen
        for (int i = 0; i < out.length; i++) out[i] = (short) Math.round(31000 * Math.tanh(1.35 * wet[i]));
        return out;
    }

    static final int CHANNELS = 2;

    static byte[] wav(short[] mono) {
        int data = mono.length * 2 * CHANNELS;
        ByteBuffer b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(data + 36).put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short) 1).putShort((short) CHANNELS)
                .putInt(RATE).putInt(RATE * CHANNELS * 2).putShort((short) (CHANNELS * 2)).putShort((short) 16).put("data".getBytes(StandardCharsets.US_ASCII)).putInt(data);
        for (short s : mono) for (int k = 0; k < CHANNELS; k++) b.putShort(s);
        return b.array();
    }

    /** Legt den Ton ab, falls es ihn noch nicht gibt; null, wenn das nicht geht. */
    static synchronized File file(File folder, String text, int pace, long durationMs, int machine) {
        if (!loaded()) return null;
        folder.mkdirs();
        File out = new File(folder, java.util.UUID.nameUUIDFromBytes(("3|" + machine + "|" + pace + "|" + durationMs + "|" + text).getBytes(StandardCharsets.UTF_8)) + ".wav");
        if (out.length() > 44) { out.setLastModified(System.currentTimeMillis()); return out; }
        File part = new File(out.getPath() + ".neu");
        try (OutputStream o = new BufferedOutputStream(new FileOutputStream(part))) { o.write(wav(new Typing(text, pace, durationMs).sound(machine))); }
        catch (IOException e) { part.delete(); return null; }
        if (!part.renameTo(out)) return null;
        // Beim Ausprobieren entstehen viele, die aeltesten gehen wieder
        File[] all = folder.listFiles((d, n) -> n.endsWith(".wav"));
        if (all != null && all.length > 60) {
            Arrays.sort(all, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
            for (int i = 0; i < all.length - 60; i++) all[i].delete();
        }
        return out;
    }

    static long lengthMs(File wav) { return (wav.length() - 44) * 1000 / (RATE * CHANNELS * 2); }
}
