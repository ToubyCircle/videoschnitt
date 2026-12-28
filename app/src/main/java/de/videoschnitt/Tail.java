package de.videoschnitt;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.opengl.GLES11Ext;
import android.opengl.GLES30;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.view.Surface;
import androidx.media3.common.VideoFrameProcessingException;
import androidx.media3.effect.BaseGlShaderProgram;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Laesst die alte Aufnahme waehrend eines Uebergangs weiterlaufen. Im Film ist ihr Clip dann schon zu Ende; ein eigener Decoder
 * liest deshalb, was im Original danach kommt, und bereitet es wie den Clip auf: Stabilisierung oder Zuschnitt, dann Farben.
 * Beim Export bringt ein weiterer Decoder den Encoder zum Stehen; dort liegen die Bilder deshalb schon vorher bereit (stock).
 */
final class Tail {
    private static final String VERTEX = "#version 300 es\nout vec2 pos;\n"
            + "void main() { pos = vec2(gl_VertexID & 1, gl_VertexID >> 1) * 2.0 - 1.0; gl_Position = vec4(pos, 0.0, 1.0); }\n";
    private static final String FRAGMENT = "#version 300 es\n#extension GL_OES_EGL_image_external_essl3 : require\nprecision highp float;\n"
            + "in vec2 pos; uniform samplerExternalOES tex; uniform mat4 turn; uniform vec2 part; out vec4 o;\n"
            + "void main() { vec2 p = pos * part * 0.5 + 0.5; bool there = all(greaterThanEqual(p, vec2(0.0))) && all(lessThanEqual(p, vec2(1.0)));\n"
            + "  o = there ? vec4(texture(tex, (turn * vec4(p, 0.0, 1.0)).xy).rgb, 1.0) : vec4(0.0, 0.0, 0.0, 1.0); }\n";

    private final String uri;
    private final long fromUs, spareUs;
    private final double speed;
    private final SteadyEffect steady;
    private final GradeEffect grade;
    private final boolean fill, export;
    private final int width, height;

    /**
     * fromUs: Ende des Clips im Original, spareUs: so viel darf danach noch gezeigt werden. steady rechnet mit Zeiten des Originals;
     * steady und grade duerfen null sein.
     */
    Tail(String uri, long fromUs, long spareUs, double speed, SteadyEffect steady, GradeEffect grade, boolean fill, int width, int height, boolean export) {
        this.uri = uri; this.fromUs = fromUs; this.spareUs = spareUs; this.speed = speed; this.steady = steady; this.grade = grade;
        this.fill = fill; this.width = width; this.height = height; this.export = export;
    }

    private static final java.util.Set<Run> OPEN = java.util.concurrent.ConcurrentHashMap.newKeySet();

    Run start(Context c) {
        abandon(export);
        Run r = new Run(c.getApplicationContext());
        OPEN.add(r);
        return r;
    }

    /** Schliesst vorbereitete Durchlaeufe, die nie gebraucht wurden, etwa nach einem Sprung; Decoder sind knapp. */
    static void abandon(boolean export) { for (Run r : OPEN) if (r.of().export == export && !r.used) r.close(); }

    /** Nach einem fehlgeschlagenen Export geht es ohne weiter; dann bleibt das letzte Bild stehen. */
    static volatile boolean off;

    /** Vorab gelesene Bilder und ihre Zeiten im Original. */
    private static final class Stock {
        final java.util.List<File> files = new java.util.ArrayList<>();
        final java.util.List<Long> times = new java.util.ArrayList<>();
    }

    private static final java.util.Map<String, Stock> STOCKS = new java.util.concurrent.ConcurrentHashMap<>();

    private String key() { return uri + '|' + fromUs + '|' + spareUs + '|' + speed; }

    /** Beim Zeitraffer oder knappem Rest wird das Original schneller oder langsamer verbraucht. */
    private double rate() { return speed * Math.min(1, spareUs / speed / TransitionEffect.BOTH_US); }

    private static File folder(Context c) { return new File(c.getCacheDir(), "nachlauf"); }

    /** Vor und nach dem Export: alles Vorbereitete loeschen. */
    static void clear(Context c) {
        STOCKS.clear();
        File[] all = folder(c).listFiles();
        if (all != null) for (File f : all) if (!f.delete()) Log.w("videoschnitt", "Zwischenbild bleibt liegen");
    }

    /** Liest die Bilder fuer den Export und legt sie ab; dauert je Uebergang etwa eine Sekunde. */
    void stock(Context c, java.util.function.BooleanSupplier cancelled) throws IOException {
        if (STOCKS.containsKey(key())) return;
        MediaExtractor ex = new MediaExtractor();
        int w, h;
        try { ex.setDataSource(c, Uri.parse(uri), null); int[] size = size(pick(ex)); w = size[0]; h = size[1]; }
        finally { ex.release(); }
        // Mehr Bildpunkte als der Film braucht es nicht, und bis 1920 genuegt fuer die kurze Bewegung
        double k = Math.min(1, Math.min(1920, Math.max(width, height) * 1.25) / Math.max(w, h));
        w = Math.max(2, (int) Math.round(w * k)); h = Math.max(2, (int) Math.round(h * k));
        File dir = folder(c);
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("Kein Platz für Zwischenbilder");
        Stock s = new Stock();
        String name = Integer.toHexString(key().hashCode()) + "-" + STOCKS.size() + "-";
        Look.pictures(c, uri, fromUs / 1000.0, Math.min(fromUs + spareUs, fromUs + TransitionEffect.BOTH_US * rate()) / 1000.0, rate() * 1000 / 30 - 9, w, h, (b, ms) -> {
            File f = new File(dir, name + s.files.size() + ".jpg");
            try (java.io.OutputStream out = new java.io.BufferedOutputStream(new java.io.FileOutputStream(f))) { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 95, out); }
            s.files.add(f);
            s.times.add(Math.round(ms * 1000));
        }, cancelled);
        if (!s.files.isEmpty()) STOCKS.put(key(), s);
        Log.i("videoschnitt", "Nachlauf vorbereitet: " + s.files.size() + " Bilder mit " + w + "x" + h);
    }

    private static MediaFormat pick(MediaExtractor ex) throws IOException {
        for (int i = 0; i < ex.getTrackCount(); i++) {
            MediaFormat f = ex.getTrackFormat(i);
            if (!String.valueOf(f.getString(MediaFormat.KEY_MIME)).startsWith("video/")) continue;
            ex.selectTrack(i);
            // HDR rechnet der Player auf SDR um, das passte hier nicht zusammen
            int transfer = f.containsKey(MediaFormat.KEY_COLOR_TRANSFER) ? f.getInteger(MediaFormat.KEY_COLOR_TRANSFER) : 0;
            if (transfer == MediaFormat.COLOR_TRANSFER_HLG || transfer == MediaFormat.COLOR_TRANSFER_ST2084) throw new IOException("HDR");
            return f;
        }
        throw new IOException("Kein Bild");
    }

    /** Breite und Hoehe, wie das Bild zu sehen ist. */
    private static int[] size(MediaFormat f) {
        boolean upright = !f.containsKey(MediaFormat.KEY_ROTATION) || f.getInteger(MediaFormat.KEY_ROTATION) % 180 == 0;
        int w = f.getInteger(MediaFormat.KEY_WIDTH), h = f.getInteger(MediaFormat.KEY_HEIGHT);
        return upright ? new int[] {w, h} : new int[] {h, w};
    }

    /** Zum Vergleichen im Test abschaltbar. */
    static boolean disabled() {
        try (java.util.Scanner s = new java.util.Scanner(Runtime.getRuntime().exec(new String[] {"getprop", "debug.gyrocut.nachlauf"}).getInputStream(), "UTF-8")) { return s.hasNext() && s.next().equals("aus"); }
        catch (IOException e) { return false; }
    }

    /** Ein Durchlauf. Der Decoder arbeitet auf einem eigenen Faden, gezeichnet wird auf dem der Grafik. */
    final class Run {
        private final Context context;
        private final ExecutorService worker = Executors.newSingleThreadExecutor();
        private final HandlerThread callbacks = new HandlerThread("Nachlauf");
        private final Semaphore arrived = new Semaphore(0);
        private final double rate = rate();
        private Future<Boolean> job;
        private volatile boolean used, closed;
        // nur auf dem Faden des Decoders
        private MediaExtractor ex;
        private MediaCodec codec;
        private Surface surface;
        private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        private boolean fed;
        private int held = -1;
        private volatile SurfaceTexture frames;
        private volatile long heldUs = Long.MAX_VALUE;
        private volatile int rawWidth, rawHeight;
        // nur auf dem Faden der Grafik
        private int program, external, shown, stored = -1;
        private long shownUs;
        private boolean any;
        private final int[] textures = new int[3], buffers = new int[3];
        private BaseGlShaderProgram straighten, colour;

        private Run(Context c) {
            context = c;
            if (!export) job = worker.submit(this::open);
        }

        private Tail of() { return Tail.this; }

        boolean fresh() { return !used && !closed; }

        private Boolean open() throws IOException {
            ex = new MediaExtractor();
            ex.setDataSource(context, Uri.parse(uri), null);
            MediaFormat format = pick(ex);
            int[] size = size(format);
            rawWidth = size[0]; rawHeight = size[1];
            callbacks.start();
            SurfaceTexture t = new SurfaceTexture(false);
            t.setOnFrameAvailableListener(x -> arrived.release(), new Handler(callbacks.getLooper()));
            frames = t;
            surface = new Surface(t);
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            codec.configure(format, surface, null, 0);
            codec.start();
            ex.seekTo(fromUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            next();
            return false;
        }

        /** Holt das naechste Bild ab dem Clipende; heldUs ist danach seine Zeit oder das Maximum, wenn keines mehr kommt. */
        private void next() throws IOException {
            held = -1;
            heldUs = Long.MAX_VALUE;
            long alive = System.nanoTime();
            while (!Thread.currentThread().isInterrupted()) {
                if (!fed) {
                    int in = codec.dequeueInputBuffer(1000);
                    if (in >= 0) {
                        int size = ex.readSampleData(codec.getInputBuffer(in), 0);
                        if (size < 0) { codec.queueInputBuffer(in, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true; }
                        else { codec.queueInputBuffer(in, 0, size, ex.getSampleTime(), 0); ex.advance(); }
                    }
                }
                int out = codec.dequeueOutputBuffer(info, 1000);
                if (out < 0) { if (System.nanoTime() - alive > 5_000_000_000L) throw new IOException("Der Decoder reagiert nicht"); continue; }
                alive = System.nanoTime();
                boolean end = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                if (info.size > 0 && info.presentationTimeUs >= fromUs - 2000 && info.presentationTimeUs < fromUs + spareUs) { held = out; heldUs = info.presentationTimeUs; return; }
                boolean past = info.presentationTimeUs >= fromUs + spareUs;
                codec.releaseOutputBuffer(out, false);
                if (end || past) return;
            }
        }

        /** Gibt das letzte Bild bis zu dieser Zeit an die Grafik; true, wenn eines angekommen ist. */
        private Boolean advance(long wantUs) throws IOException, InterruptedException {
            if (held < 0 || heldUs > wantUs) return false;
            while (true) {
                int now = held;
                long time = heldUs;
                next();
                if (held >= 0 && heldUs <= wantUs) { codec.releaseOutputBuffer(now, false); continue; }
                shownUs = time;
                codec.releaseOutputBuffer(now, true);
                if (!arrived.tryAcquire(1500, TimeUnit.MILLISECONDS)) throw new IOException("Der Decoder liefert kein Bild");
                return true;
            }
        }

        /** Textur mit dem alten Clip, afterUs (Filmzeit) nach dem Schnitt; 0, solange es noch keine gibt. */
        int at(long afterUs) throws VideoFrameProcessingException {
            used = true;
            if (closed) return 0;
            long want = fromUs + (long) (afterUs * rate) + 1000;
            try {
                if (export) fetch(want);
                if (job != null) collect();
                if (!export && job == null && heldUs <= want) { job = worker.submit(() -> advance(want)); collect(); }
            } catch (ExecutionException | InterruptedException | RuntimeException e) {
                Log.w("videoschnitt", "Nachlauf nicht möglich: " + (e.getCause() == null ? e : e.getCause()));
                close();
                return 0;
            }
            return any ? textures[grade != null ? 2 : steady != null ? 1 : 0] : 0;
        }

        /** Export: das vorab gelesene Bild zu dieser Zeit. */
        private void fetch(long want) throws VideoFrameProcessingException {
            Stock s = STOCKS.get(key());
            if (s == null) return;
            int i = -1;
            while (i + 1 < s.times.size() && s.times.get(i + 1) <= want) i++;
            if (i < 0 || i == stored) return;
            android.graphics.Bitmap b = android.graphics.BitmapFactory.decodeFile(s.files.get(i).getPath());
            if (b == null) throw new IllegalStateException("Zwischenbild fehlt");
            stored = i;
            shownUs = s.times.get(i);
            rawWidth = b.getWidth(); rawHeight = b.getHeight();
            prepare(b);
            b.recycle();
        }

        /** Es wird nur kurz auf das Bild gewartet; ist es noch nicht da, bleibt das vorige stehen. */
        private void collect() throws ExecutionException, InterruptedException, VideoFrameProcessingException {
            boolean arrivedNow;
            try { arrivedNow = job.get(15, TimeUnit.MILLISECONDS); } catch (TimeoutException e) { return; }
            job = null;
            if (arrivedNow) prepare(null);
        }

        /** b: Bild von oben nach unten oder null fuer das naechste vom Decoder. */
        private void prepare(android.graphics.Bitmap b) throws VideoFrameProcessingException {
            int kind = b != null ? GLES30.GL_TEXTURE_2D : GLES11Ext.GL_TEXTURE_EXTERNAL_OES;
            int[] before = new int[1], view = new int[4];
            GLES30.glGetIntegerv(GLES30.GL_FRAMEBUFFER_BINDING, before, 0);
            GLES30.glGetIntegerv(GLES30.GL_VIEWPORT, view, 0);
            int w = steady != null ? rawWidth : width, h = steady != null ? rawHeight : height;
            if (program == 0) {
                program = SteadyEffect.link(VERTEX, b != null ? FRAGMENT.replace("#extension GL_OES_EGL_image_external_essl3 : require\n", "").replace("samplerExternalOES", "sampler2D") : FRAGMENT, "Nachlauf");
                int[] id = {0};
                GLES30.glGenTextures(1, id, 0);
                external = id[0];
                if (b == null) frames.attachToGLContext(external); else GLES30.glBindTexture(kind, external);
                for (int[] p : new int[][] {{GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR}, {GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR}, {GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE}, {GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE}}) GLES30.glTexParameteri(kind, p[0], p[1]);
                target(0, w, h);
                if (steady != null) { target(1, width, height); straighten = steady.toGlShaderProgram(context, false); straighten.configure(w, h); }
                if (grade != null) { target(2, width, height); colour = grade.toGlShaderProgram(context, false); colour.configure(width, height); }
            }
            float[] turn = new float[16];
            if (b == null) { frames.updateTexImage(); frames.getTransformMatrix(turn); }
            else {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
                GLES30.glBindTexture(kind, external);
                android.opengl.GLUtils.texImage2D(kind, 0, b, 0);
                // Zeile 0 ist oben: auf den Kopf gestellt lesen
                android.opengl.Matrix.setIdentityM(turn, 0);
                turn[5] = -1; turn[13] = 1;
            }
            focus(0, w, h);
            GLES30.glUseProgram(program);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(kind, external);
            GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "tex"), 0);
            GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(program, "turn"), 1, false, turn, 0);
            float x = 1, y = 1;
            if (steady == null) {
                float k = width / (float) height / (rawWidth / (float) rawHeight);
                if (fill == k < 1) x = k; else y = 1 / k;
            }
            GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "part"), x, y);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
            GLES30.glBindTexture(kind, 0);
            int last = textures[0];
            if (straighten != null) { focus(1, width, height); straighten.drawFrame(last, shownUs); last = textures[1]; }
            if (colour != null) { focus(2, width, height); colour.drawFrame(last, shownUs); }
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, before[0]);
            GLES30.glViewport(view[0], view[1], view[2], view[3]);
            any = true;
            shown++;
        }

        private void target(int i, int w, int h) {
            GLES30.glGenTextures(1, textures, i);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures[i]);
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null);
            for (int[] p : new int[][] {{GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR}, {GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR}, {GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE}, {GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE}})
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, p[0], p[1]);
            GLES30.glGenFramebuffers(1, buffers, i);
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, buffers[i]);
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, textures[i], 0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0);
        }

        private void focus(int i, int w, int h) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, buffers[i]);
            GLES30.glViewport(0, 0, w, h);
            GLES30.glClearColor(0, 0, 0, 1);
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
        }

        /** Raeumt auf; auf dem Faden der Grafik rufen, sobald einmal gezeichnet wurde. */
        synchronized void close() {
            if (closed) return;
            closed = true;
            OPEN.remove(this);
            if (used) Log.i("videoschnitt", "Nachlauf ab " + fromUs / 1000 + " ms: " + shown + " Bilder, Tempo " + Math.round(rate * 100) + " %");
            if (program != 0) {
                GLES30.glDeleteProgram(program);
                GLES30.glDeleteTextures(1, new int[] {external}, 0);
                GLES30.glDeleteTextures(3, textures, 0);
                GLES30.glDeleteFramebuffers(3, buffers, 0);
                try {
                    if (straighten != null) straighten.release();
                    if (colour != null) colour.release();
                } catch (VideoFrameProcessingException e) { Log.w("videoschnitt", "Nachlauf", e); }
            }
            worker.submit(() -> {
                try { if (codec != null) codec.release(); } catch (RuntimeException e) { Log.w("videoschnitt", "Nachlauf", e); }
                if (surface != null) surface.release();
                if (frames != null) frames.release();
                if (ex != null) ex.release();
                callbacks.quit();
            });
            worker.shutdown();
        }
    }
}
