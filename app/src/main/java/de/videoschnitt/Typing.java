package de.videoschnitt;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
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

    /** Ein abklingender Ton; weit weg vom reinen Sinus, weil viele davon zusammen das Blech ergeben. */
    private static void ring(float[] mix, double atMs, double hz, double decayMs, double gain, Random r) {
        int from = (int) (atMs * RATE / 1000), n = (int) (decayMs * 7 * RATE / 1000);
        double phase = r.nextDouble() * 2 * Math.PI, step = 2 * Math.PI * hz / RATE, fall = Math.exp(-1000 / (decayMs * RATE)), level = gain;
        for (int i = 0; i < n && from + i < mix.length; i++) {
            if (from + i >= 0) mix[from + i] += (float) (level * Math.min(1, i / 24.0) * Math.sin(phase + step * i));
            level *= fall;
        }
    }

    /** Ein Rauschstoss, nach unten und oben begrenzt. */
    private static void burst(float[] mix, double atMs, double low, double high, double decayMs, double gain, Random r) {
        int from = (int) (atMs * RATE / 1000), n = (int) (decayMs * 7 * RATE / 1000);
        double a = 1 - Math.exp(-2 * Math.PI * high / RATE), b = 1 - Math.exp(-2 * Math.PI * low / RATE), fall = Math.exp(-1000 / (decayMs * RATE)), level = gain, x = 0, y = 0, z = 0;
        for (int i = 0; i < n && from + i < mix.length; i++) {
            x += a * (2 * r.nextDouble() - 1 - x);
            y += a * (x - y);
            z += b * (y - z);
            if (from + i >= 0) mix[from + i] += (float) (level * Math.min(1, i / 12.0) * (y - z));
            level *= fall;
        }
    }

    /** Taste, Typenhebel auf Papier und Walze, danach faellt der Hebel zurueck und der Wagen rueckt weiter. */
    private static void strike(float[] mix, double at, boolean space, Random r) {
        double pitch = 0.92 + 0.16 * r.nextDouble(), hard = (space ? 0.62 : 0.8) + 0.3 * r.nextDouble();
        burst(mix, at - 16 - 6 * r.nextDouble(), 900, 5000, 3, 0.22 * hard, r); // Finger auf der Taste
        if (space) {
            burst(mix, at, 150, 1400, 9, 1.5 * hard, r);
            ring(mix, at, 145 * pitch, 26, 0.4 * hard, r);
            ring(mix, at, 310 * pitch, 14, 0.2 * hard, r);
        } else {
            burst(mix, at, 1500, 9000, 3.4, 2.7 * hard, r);
            burst(mix, at + 0.6, 350, 2600, 9, 1.5 * hard, r);
            ring(mix, at, 175 * pitch, 18, 0.36 * hard, r);
            ring(mix, at, 415 * pitch, 13, 0.24 * hard, r);
            double[] steel = {1240, 2130, 3370, 4710, 6050};
            for (int k = 0; k < steel.length; k++) ring(mix, at + 0.3, steel[k] * pitch * (0.98 + 0.04 * r.nextDouble()), 11 - k, 0.17 * hard / (1 + 0.35 * k), r);
        }
        double back = at + 42 + 26 * r.nextDouble();
        burst(mix, back, 1100, 6000, 4, 0.5 * hard, r);
        ring(mix, back, 890 * pitch, 8, 0.07 * hard, r);
        burst(mix, back + 11 + 5 * r.nextDouble(), 700, 3500, 3, 0.28 * hard, r);
    }

    /** Glocke, dann ratscht der Wagen zurueck und schlaegt an. */
    private static void wind(float[] mix, double at, double untilMs, Random r) {
        double[][] bell = {{2093, 330, 0.17}, {4220, 210, 0.075}, {6310, 120, 0.04}, {2101, 300, 0.08}};
        for (double[] b : bell) ring(mix, at, b[0], b[1], b[2], r);
        double from = at + 0.22 * untilMs, to = at + 0.78 * untilMs;
        for (double t = from; t < to; ) {
            double x = (t - from) / Math.max(1, to - from);
            burst(mix, t, 1300, 6500, 2.6, 0.42 + 0.25 * x, r);
            t += (17 - 7 * Math.sin(Math.PI * x)) * (0.93 + 0.14 * r.nextDouble());
        }
        burst(mix, to, 120, 1800, 14, 1.9, r);
        ring(mix, to, 128, 34, 0.5, r);
        ring(mix, to, 760, 18, 0.12, r);
    }

    /** Der Ton zum ganzen Text, beide Kanaele gleich, 16 Bit; beginnt mit LEAD ms Stille. */
    short[] sound() {
        double last = times.length == 0 ? 0 : times[times.length - 1];
        float[] mix = new float[(int) ((LEAD + last + 900) * RATE / 1000)];
        Random r = new Random(text.hashCode());
        for (int i = 0; i < times.length; i++) {
            char c = text.charAt(i);
            double at = LEAD + times[i];
            if (c == '\n') wind(mix, at, i + 1 < times.length ? times[i + 1] - times[i] : 700, r);
            else strike(mix, at, Character.isWhitespace(c), r);
        }
        // Ein wenig Raum, damit es nicht trocken klebt
        int[] walls = {(int) (0.011 * RATE), (int) (0.0187 * RATE), (int) (0.0293 * RATE)};
        float[] wet = mix.clone();
        for (int w = 0; w < walls.length; w++) for (int i = walls[w]; i < mix.length; i++) wet[i] += mix[i - walls[w]] * (0.13f - 0.035f * w);
        short[] out = new short[wet.length];
        // Spitzen weich begrenzen
        for (int i = 0; i < out.length; i++) out[i] = (short) Math.round(30000 * Math.tanh(1.1 * wet[i]));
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
    static synchronized File file(File folder, String text, int pace, long durationMs) {
        folder.mkdirs();
        File out = new File(folder, java.util.UUID.nameUUIDFromBytes(("1|" + pace + "|" + durationMs + "|" + text).getBytes(StandardCharsets.UTF_8)) + ".wav");
        if (out.length() > 44) { out.setLastModified(System.currentTimeMillis()); return out; }
        File part = new File(out.getPath() + ".neu");
        try (OutputStream o = new BufferedOutputStream(new FileOutputStream(part))) { o.write(wav(new Typing(text, pace, durationMs).sound())); }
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
