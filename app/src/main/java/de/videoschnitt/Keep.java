package de.videoschnitt;

import android.content.Context;
import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;

/** Bewahrt Berechnetes im Zwischenspeicher auf, damit es nach dem naechsten Start nicht noch einmal noetig ist. */
final class Keep {
    private static final int VERSION = 1;
    /** Mehr Platz bekommt die Ablage nicht; zuerst geht, was am laengsten nicht gebraucht wurde. */
    private static final long MOST = 400_000_000;

    private Keep() {}

    private static File folder(Context c) { File f = new File(c.getCacheDir(), "ruhe"); f.mkdirs(); return f; }

    private static File file(Context c, String kind, String key) {
        return new File(folder(c), kind + '-' + UUID.nameUUIDFromBytes((VERSION + "|" + key).getBytes(StandardCharsets.UTF_8)));
    }

    static boolean has(Context c, String kind, String key) { return file(c, kind, key).length() > 0; }

    /** Inhalt oder null. */
    static ByteBuffer load(Context c, String kind, String key) {
        File f = file(c, kind, key);
        if (f.length() == 0) return null;
        try (RandomAccessFile in = new RandomAccessFile(f, "r")) {
            f.setLastModified(System.currentTimeMillis());
            return in.getChannel().map(FileChannel.MapMode.READ_ONLY, 0, in.length()).order(ByteOrder.LITTLE_ENDIAN);
        } catch (IOException | RuntimeException e) { Log.w("videoschnitt", "Ablage lesen", e); return null; }
    }

    static void save(Context c, String kind, String key, ByteBuffer data) {
        File f = file(c, kind, key), part = new File(f.getPath() + ".neu");
        try (RandomAccessFile out = new RandomAccessFile(part, "rw")) {
            out.setLength(0);
            while (data.hasRemaining()) out.getChannel().write(data);
        } catch (IOException e) { Log.w("videoschnitt", "Ablage schreiben", e); part.delete(); return; }
        if (!part.renameTo(f)) { part.delete(); return; }
        prune(folder(c), MOST);
    }

    static void drop(Context c, String kind, String key) { file(c, kind, key).delete(); }

    static void prune(File folder, long most) {
        File[] all = folder.listFiles();
        if (all == null) return;
        long sum = 0;
        for (File f : all) sum += f.length();
        if (sum <= most) return;
        long[] age = new long[all.length];
        Integer[] order = new Integer[all.length];
        for (int i = 0; i < all.length; i++) { age[i] = all[i].lastModified(); order[i] = i; }
        Arrays.sort(order, (a, b) -> Long.compare(age[a], age[b]));
        for (int i : order) { if (sum <= most * 3 / 4) break; sum -= all[i].length(); all[i].delete(); }
    }
}
