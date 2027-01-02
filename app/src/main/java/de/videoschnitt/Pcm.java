package de.videoschnitt;

import android.content.Context;
import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;

/**
 * Unkomprimierte Fassungen der Lieder. In MP3 oder AAC laesst sich nicht auf die Millisekunde genau einsetzen oder wiederholen;
 * so laeuft genau der Ton, in dem auch der Takt gemessen wurde.
 */
final class Pcm {
    private static final int HEAD = 44, KEEP = 6;
    private static volatile File root, keys;

    private final File file, temp;
    private RandomAccessFile out;
    private int channels, rate;

    static void init(Context c) { File f = new File(c.getCacheDir(), "lieder"); f.mkdirs(); root = f; keys = new File(c.getCacheDir(), "tippen");
        if (Typing.loaded()) return;
        try (java.io.InputStream in = c.getAssets().open("tippen.pcm")) { Typing.load(in); }
        catch (java.io.IOException e) { android.util.Log.w("videoschnitt", "Tippgeraeusche", e); }
    }

    /** Tondatei zum Tippen dieses Textes oder null. */
    static File typing(Project.Text t) { return keys == null ? null : Typing.file(keys, t.text, t.pace, t.durationMs, t.machine); }

    private static File file(String uri) { return new File(root, UUID.nameUUIDFromBytes(uri.getBytes(StandardCharsets.UTF_8)) + ".wav"); }

    /** Die Fassung zu diesem Lied oder null. */
    static File get(String uri) {
        if (root == null) return null;
        File f = file(uri);
        return f.length() > HEAD ? f : null;
    }

    /** Merkt sich, dass dieses Lied gerade gebraucht wird; aufgeraeumt werden zuerst die anderen. */
    static void touch(String uri) { file(uri).setLastModified(System.currentTimeMillis()); }

    static long durationMs(File f) {
        try (RandomAccessFile in = new RandomAccessFile(f, "r")) {
            in.seek(28);
            return (f.length() - HEAD) * 1000 / Math.max(1, Integer.reverseBytes(in.readInt()));
        } catch (IOException e) { return 0; }
    }

    Pcm(String uri) { file = file(uri); temp = new File(file.getPath() + ".neu"); }

    /** Nimmt 16-Bit-Werte entgegen; geht etwas schief (Speicher voll), bleibt es beim Original. */
    void write(ByteBuffer samples, int channels, int rate) {
        if (this.rate < 0) return;
        try {
            if (out == null) {
                this.channels = channels; this.rate = rate;
                out = new RandomAccessFile(temp, "rw");
                out.setLength(0);
                out.write(new byte[HEAD]);
            }
            while (samples.hasRemaining()) out.getChannel().write(samples);
        } catch (IOException e) { Log.w("videoschnitt", "Lied ablegen", e); this.rate = -1; close(false); }
    }

    /** good: vollstaendig; sonst wird verworfen. */
    void close(boolean good) {
        if (out == null) return;
        try {
            if (good) {
                int data = (int) (out.length() - HEAD);
                ByteBuffer h = ByteBuffer.allocate(HEAD).order(ByteOrder.LITTLE_ENDIAN);
                h.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(data + 36).put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short) 1).putShort((short) channels)
                        .putInt(rate).putInt(rate * channels * 2).putShort((short) (channels * 2)).putShort((short) 16).put("data".getBytes(StandardCharsets.US_ASCII)).putInt(data);
                out.seek(0);
                out.write(h.array());
            }
            out.close();
            if (good && temp.renameTo(file)) prune();
        } catch (IOException e) { Log.w("videoschnitt", "Lied ablegen", e); }
        out = null;
        temp.delete();
    }

    private static void prune() {
        File[] all = root.listFiles((d, n) -> n.endsWith(".wav"));
        if (all == null || all.length <= KEEP) return;
        Arrays.sort(all, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (int i = KEEP; i < all.length; i++) all[i].delete();
    }
}
