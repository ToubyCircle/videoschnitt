package de.videoschnitt;

import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.util.Log;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Spitzenwerte eines Tons fuer die Darstellung, einer je 10 ms. Sie werden im Hintergrund gelesen und im Cache behalten. */
final class Wave {
    static final int STEP = 10;
    private static final int KEEP = 80;
    private static final Map<String, byte[]> known = new ConcurrentHashMap<>();
    private static final Set<String> asked = new HashSet<>();
    private static final ExecutorService reader = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "Tonbild"); t.setPriority(Thread.MIN_PRIORITY); return t; });

    private Wave() {}

    /** Die Werte von 0 bis 255 oder null, solange sie noch gelesen werden; dann folgt ready. Leer: nicht lesbar. */
    static byte[] get(Context c, String uri, Runnable ready) {
        byte[] w = known.get(uri);
        if (w != null || !asked.add(uri)) return w;
        Context app = c.getApplicationContext();
        reader.execute(() -> {
            byte[] made;
            try { made = read(app, uri); }
            catch (IOException | RuntimeException e) { Log.w("videoschnitt", "Tonbild", e); made = new byte[0]; }
            known.put(uri, made);
            Log.i("videoschnitt", "Tonbild " + made.length);
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> { asked.remove(uri); ready.run(); });
        });
        return null;
    }

    private static byte[] read(Context c, String uri) throws IOException {
        File folder = new File(c.getCacheDir(), "tonbilder"), kept = new File(folder, UUID.nameUUIDFromBytes(uri.getBytes(StandardCharsets.UTF_8)) + ".spitzen");
        if (kept.length() > 0) return Files.readAllBytes(kept.toPath());
        File pcm = Pcm.get(uri);
        byte[] made = pcm != null ? plain(pcm) : decoded(c, uri);
        folder.mkdirs();
        File[] old = folder.listFiles();
        if (old != null && old.length >= KEEP) { Arrays.sort(old, (a, b) -> Long.compare(a.lastModified(), b.lastModified())); for (int i = 0; i <= old.length - KEEP; i++) old[i].delete(); }
        try (FileOutputStream out = new FileOutputStream(kept)) { out.write(made); } catch (IOException e) { kept.delete(); }
        return made;
    }

    /** Sammelt Abtastwerte zu Spitzen. */
    private static final class Peaks {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private final int channels, rate;
        private long frames, border;
        private int channel, steps;
        private float top;
        Peaks(int channels, int rate) { this.channels = channels; this.rate = rate; border = (long) rate * STEP / 1000; }
        void add(float v) {
            top = Math.max(top, Math.abs(v));
            if (++channel < channels) return;
            channel = 0;
            if (++frames < border) return;
            out.write(Math.min(255, Math.round(top * 255)));
            top = 0;
            border = (long) rate * STEP * (++steps + 1) / 1000;
        }
        byte[] done() { return out.toByteArray(); }
    }

    private static byte[] plain(File wav) throws IOException {
        try (InputStream in = new BufferedInputStream(new FileInputStream(wav), 1 << 16)) {
            byte[] head = new byte[44], some = new byte[1 << 16];
            for (int at = 0, n; at < head.length; at += n) if ((n = in.read(head, at, head.length - at)) < 0) throw new IOException("Datei zu kurz");
            ByteBuffer h = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
            Peaks p = new Peaks(h.getShort(22), h.getInt(24));
            int left = 0;
            for (int n; (n = in.read(some, left, some.length - left)) > 0; ) {
                n += left;
                for (int i = 0; i + 1 < n; i += 2) p.add((short) (some[i] & 255 | some[i + 1] << 8) / 32768f);
                left = n & 1;
                if (left == 1) some[0] = some[n - 1];
            }
            return p.done();
        }
    }

    private static byte[] decoded(Context c, String uri) throws IOException {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec codec = null;
        try {
            ex.setDataSource(c, Uri.parse(uri), null);
            MediaFormat format = null;
            for (int i = 0; i < ex.getTrackCount() && format == null; i++) {
                MediaFormat f = ex.getTrackFormat(i);
                if (String.valueOf(f.getString(MediaFormat.KEY_MIME)).startsWith("audio/")) { ex.selectTrack(i); format = f; }
            }
            if (format == null) throw new IOException("Kein Ton");
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            codec.configure(format, null, null, 0);
            codec.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            Peaks p = null;
            boolean fine = false, fed = false;
            long alive = android.os.SystemClock.elapsedRealtime();
            while (true) {
                int in = fed ? -1 : codec.dequeueInputBuffer(5000);
                if (in >= 0) {
                    int size = ex.readSampleData(codec.getInputBuffer(in), 0);
                    fed = size < 0;
                    codec.queueInputBuffer(in, 0, Math.max(0, size), fed ? 0 : ex.getSampleTime(), fed ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
                    if (!fed) ex.advance();
                }
                int out = codec.dequeueOutputBuffer(info, 5000);
                if (out < 0) { if (android.os.SystemClock.elapsedRealtime() - alive > 8000) throw new IOException("Der Decoder reagiert nicht"); continue; }
                alive = android.os.SystemClock.elapsedRealtime();
                if (info.size > 0) {
                    if (p == null) {
                        MediaFormat f = codec.getOutputFormat(out);
                        fine = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT;
                        p = new Peaks(f.getInteger(MediaFormat.KEY_CHANNEL_COUNT), f.getInteger(MediaFormat.KEY_SAMPLE_RATE));
                    }
                    ByteBuffer b = codec.getOutputBuffer(out).order(ByteOrder.nativeOrder());
                    b.position(info.offset).limit(info.offset + info.size);
                    while (b.remaining() >= (fine ? 4 : 2)) p.add(fine ? b.getFloat() : b.getShort() / 32768f);
                }
                codec.releaseOutputBuffer(out, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return p == null ? new byte[0] : p.done();
            }
        } catch (IllegalStateException | IllegalArgumentException e) { throw new IOException("Ton nicht lesbar", e); }
        finally {
            if (codec != null) codec.release();
            ex.release();
        }
    }
}
