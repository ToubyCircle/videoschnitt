package de.videoschnitt;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.provider.OpenableColumns;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/** Liest Eckdaten, Vorschaubilder und Musik aus Dateien. */
final class Media {
    private Media() {}

    static Project.Clip clip(Context c, Uri uri) throws IOException {
        try (MediaMetadataRetriever r = open(c, uri)) {
            long ms = number(r, MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (ms < 200 || r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == null) throw new IOException("Kein Video");
            Project.Clip clip = new Project.Clip();
            clip.uri = uri.toString();
            clip.name = name(c, uri);
            clip.sourceMs = clip.endMs = ms;
            long frames = number(r, MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT);
            if (frames > 0) clip.fps = frames * 1000f / ms;
            long w = number(r, MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH), h = number(r, MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            if (w > 0 && h > 0) clip.ratio = w / (double) h;
            long angle = number(r, MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            boolean turned = angle != 0;
            if (angle == 90 || angle == 270) clip.ratio = 1 / clip.ratio;
            try {
                Telemetry t = turned ? null : Steadies.telemetry(c, clip.uri, true, p -> { }, () -> false);
                if (t != null) { clip.camera = t.camera; clip.motion = t.hasMotion(); clip.ownLens = t.lens != null; clip.inCamera = t.stabilised; clip.flat = t.flat; clip.upright = t.upright; }
            } catch (IOException | RuntimeException e) { android.util.Log.w("videoschnitt", "Lagedaten", e); }
            return clip;
        }
    }

    static Project.Sound sound(Context c, Uri uri) throws IOException {
        try (MediaMetadataRetriever r = open(c, uri)) {
            Project.Sound m = new Project.Sound();
            m.uri = uri.toString();
            Tracks own = Tracks.of(m.uri);
            m.name = own != null ? own.title : name(c, uri);
            m.sourceMs = number(r, MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (m.sourceMs < 100 || r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == null) throw new IOException("Kein Ton");
            return m;
        }
    }

    static MediaMetadataRetriever open(Context c, Uri uri) throws IOException {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(c, uri);
            return r;
        } catch (RuntimeException e) {
            r.release();
            throw new IOException("Datei nicht lesbar", e);
        }
    }

    static boolean readable(Context c, String uri) {
        if (Tracks.of(uri) != null) return true;
        try (android.os.ParcelFileDescriptor f = c.getContentResolver().openFileDescriptor(Uri.parse(uri), "r")) {
            return f != null;
        } catch (IOException | RuntimeException e) { return false; }
    }

    private static long number(MediaMetadataRetriever r, int key) {
        String s = r.extractMetadata(key);
        try { return s == null ? 0 : Long.parseLong(s); } catch (NumberFormatException e) { return 0; }
    }

    static String name(Context c, Uri uri) {
        try (Cursor q = c.getContentResolver().query(uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (q != null && q.moveToFirst() && q.getString(0) != null) return q.getString(0);
        } catch (RuntimeException e) { android.util.Log.w("videoschnitt", "Name", e); }
        return "Datei";
    }

    /** Alle Angaben zur Aufnahmezeit, siehe Taken. */
    static long[] taken(Context c, String uri, String name) {
        String date = null;
        long file = 0;
        try (MediaMetadataRetriever r = open(c, Uri.parse(uri))) { date = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE); }
        catch (IOException | RuntimeException e) { android.util.Log.w("videoschnitt", "Aufnahmezeit", e); }
        try (Cursor q = c.getContentResolver().query(Uri.parse(uri), null, null, null, null)) {
            if (q != null && q.moveToFirst()) for (String k : new String[] {"datetaken", "last_modified"}) {
                int i = q.getColumnIndex(k);
                if (file <= 0 && i >= 0 && !q.isNull(i)) file = q.getLong(i);
            }
        } catch (RuntimeException e) { android.util.Log.w("videoschnitt", "Aufnahmezeit", e); }
        return Taken.of(date, name, file);
    }

    /** Die Aufnahmen nach ihrer Aufnahmezeit, aelteste zuerst. */
    static java.util.List<Project.Clip> byTime(Context c, java.util.List<Project.Clip> in) {
        java.util.Map<Project.Clip, long[]> times = new java.util.IdentityHashMap<>();
        java.util.Map<Project.Clip, String> names = new java.util.IdentityHashMap<>();
        for (Project.Clip x : in) { times.put(x, taken(c, x.uri, x.name)); names.put(x, x.name); }
        return Taken.sorted(in, times, names);
    }

    /** Schaut sich das Video in Abstaenden von mindestens einer Sekunde an. */
    static Scenes scenes(Context c, String uri, long durationMs, IntConsumer percent, BooleanSupplier cancelled) throws IOException {
        long step = Math.max(1000, durationMs / 180);
        int n = (int) (durationMs / step) + 1;
        float[][] luma = new float[n][];
        int[] pixels = new int[Scenes.W * Scenes.H];
        try (MediaMetadataRetriever r = open(c, Uri.parse(uri))) {
            for (int i = 0; i < n && !cancelled.getAsBoolean(); i++) {
                Bitmap b = frame(r, Math.min(durationMs - 1, i * step), Scenes.W * 4, Scenes.H * 4);
                if (b != null) {
                    Bitmap small = Bitmap.createScaledBitmap(b, Scenes.W, Scenes.H, true);
                    small.getPixels(pixels, 0, Scenes.W, 0, 0, Scenes.W, Scenes.H);
                    luma[i] = new float[pixels.length];
                    for (int k = 0; k < pixels.length; k++)
                        luma[i][k] = 0.3f * (pixels[k] >> 16 & 255) + 0.59f * (pixels[k] >> 8 & 255) + 0.11f * (pixels[k] & 255);
                }
                percent.accept(100 * (i + 1) / n);
            }
        }
        return Scenes.rate(luma, step);
    }

    static Bitmap frame(MediaMetadataRetriever r, long ms, int w, int h) {
        try { return r.getScaledFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, w, h); }
        catch (RuntimeException e) { return null; }
    }

    /** Dekodiert das Lied (hoechstens 15 Minuten) und sucht den Takt. */
    static Beats beats(Context c, String uri, IntConsumer percent, BooleanSupplier cancelled) throws IOException {
        // Bleibt ein Decoder ohne Meldung stehen, hilft meist ein neuer
        for (int attempt = 0; ; attempt++) {
            try { return decode(c, uri, percent, cancelled); }
            catch (StalledException e) { if (attempt == 2) throw e; android.util.Log.w("videoschnitt", "Decoder steht, neuer Versuch"); }
        }
    }

    private static final class StalledException extends IOException { StalledException() { super("Der Decoder reagiert nicht"); } }

    static boolean hasSound(Context c, String uri) {
        MediaExtractor ex = new MediaExtractor();
        try {
            ex.setDataSource(c, Uri.parse(uri), null);
            for (int i = 0; i < ex.getTrackCount(); i++) if (String.valueOf(ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)).startsWith("audio/")) return true;
        } catch (IOException | IllegalArgumentException e) { android.util.Log.w("videoschnitt", "Ton", e); }
        finally { ex.release(); }
        return false;
    }

    /** Lieder, von denen fuer einen genauen Einsatz noch eine unkomprimierte Fassung fehlt. */
    static boolean unready(Context c, String uri) {
        if (Pcm.get(uri) != null) return false;
        MediaExtractor ex = new MediaExtractor();
        try {
            ex.setDataSource(c, Uri.parse(uri), null);
            for (int i = 0; i < ex.getTrackCount(); i++) if (String.valueOf(ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)).startsWith("audio/")) return true;
        } catch (IOException | IllegalArgumentException e) { android.util.Log.w("videoschnitt", "Lied", e); }
        finally { ex.release(); }
        return false;
    }

    /** Legt die unkomprimierte Fassung eines schon bekannten Lieds neu an, falls sie fehlt. Ohne sie geht es auch, nur weniger genau. */
    static synchronized void restore(Context c, String uri, BooleanSupplier cancelled) {
        if (!unready(c, uri)) return;
        try { beats(c, uri, p -> { }, cancelled); android.util.Log.i("videoschnitt", "Lied wieder vorbereitet"); }
        catch (IOException | RuntimeException e) { android.util.Log.w("videoschnitt", "Lied vorbereiten", e); }
    }

    private static Beats decode(Context c, String uri, IntConsumer percent, BooleanSupplier cancelled) throws IOException {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec codec = null;
        Pcm pcm = null;
        try {
            ex.setDataSource(c, Uri.parse(uri), null);
            MediaFormat format = null;
            for (int i = 0; i < ex.getTrackCount() && format == null; i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) { ex.selectTrack(i); format = f; }
            }
            if (format == null) throw new IOException("Kein Ton");
            long total = format.containsKey(MediaFormat.KEY_DURATION) ? Math.max(1, format.getLong(MediaFormat.KEY_DURATION)) : 240_000_000L;
            total = Math.min(total, 900_000_000L);
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            codec.configure(format, null, null, 0);
            codec.start();
            pcm = new Pcm(uri);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            Beats.Analyzer analyzer = null;
            int channels = 1, rate = 0;
            boolean isFloat = false, inputDone = false;
            long alive = android.os.SystemClock.elapsedRealtime();
            while (!cancelled.getAsBoolean()) {
                if (!inputDone) {
                    int in = codec.dequeueInputBuffer(5000);
                    if (in >= 0) {
                        int size = ex.readSampleData(codec.getInputBuffer(in), 0);
                        if (size < 0 || ex.getSampleTime() > total) {
                            codec.queueInputBuffer(in, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(in, 0, size, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                    }
                }
                int out = codec.dequeueOutputBuffer(info, 5000);
                if (out < 0) {
                    if (android.os.SystemClock.elapsedRealtime() - alive > 8000) throw new StalledException();
                    continue;
                }
                alive = android.os.SystemClock.elapsedRealtime();
                if (info.size > 0) {
                    if (analyzer == null) {
                        MediaFormat f = codec.getOutputFormat(out);
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                        isFloat = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT;
                        rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                        analyzer = new Beats.Analyzer(rate);
                    }
                    ByteBuffer b = codec.getOutputBuffer(out).order(ByteOrder.nativeOrder());
                    b.position(info.offset).limit(info.offset + info.size);
                    int bytes = channels * (isFloat ? 4 : 2);
                    if (pcm != null) {
                        ByteBuffer raw = b.duplicate().order(ByteOrder.nativeOrder());
                        if (isFloat) {
                            ByteBuffer small = ByteBuffer.allocate(raw.remaining() / 2).order(ByteOrder.LITTLE_ENDIAN);
                            while (raw.remaining() >= 4) small.putShort((short) Math.max(-32768, Math.min(32767, Math.round(raw.getFloat() * 32767))));
                            small.flip();
                            raw = small;
                        }
                        pcm.write(raw, channels, rate);
                    }
                    while (b.remaining() >= bytes) {
                        float sum = 0;
                        for (int k = 0; k < channels; k++) sum += isFloat ? b.getFloat() : b.getShort() / 32768f;
                        analyzer.add(sum / channels);
                    }
                    percent.accept((int) Math.min(99, 100 * info.presentationTimeUs / total));
                }
                codec.releaseOutputBuffer(out, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
            }
            if (analyzer == null) throw new IOException("Kein Ton");
            if (pcm != null) pcm.close(!cancelled.getAsBoolean());
            Tracks own = Tracks.of(uri);
            return own != null ? analyzer.finish().onGrid(own.bpm) : analyzer.finish();
        } catch (IllegalStateException | IllegalArgumentException e) {
            throw new IOException("Musik nicht lesbar", e);
        } finally {
            if (pcm != null) pcm.close(false);
            if (codec != null) codec.release();
            ex.release();
        }
    }
}
