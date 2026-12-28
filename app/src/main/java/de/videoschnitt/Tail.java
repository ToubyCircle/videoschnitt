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
        private final double rate = speed * Math.min(1, spareUs / speed / TransitionEffect.BOTH_US);
        private Future<Boolean> job;
        /** So lange darf der Film insgesamt auf diesen Decoder warten, sonst geht es ohne ihn weiter. */
        private long patience = export ? 4000 : Long.MAX_VALUE;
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
        private int program, external, shown;
        private long shownUs;
        private boolean any;
        private final int[] textures = new int[3], buffers = new int[3];
        private BaseGlShaderProgram straighten, colour;

        private Run(Context c) {
            context = c;
            job = worker.submit(this::open);
        }

        private Tail of() { return Tail.this; }

        boolean fresh() { return !used && !closed; }

        private Boolean open() throws IOException {
            ex = new MediaExtractor();
            ex.setDataSource(context, Uri.parse(uri), null);
            MediaFormat format = null;
            for (int i = 0; i < ex.getTrackCount() && format == null; i++) {
                MediaFormat f = ex.getTrackFormat(i);
                if (String.valueOf(f.getString(MediaFormat.KEY_MIME)).startsWith("video/")) { ex.selectTrack(i); format = f; }
            }
            if (format == null) throw new IOException("Kein Bild");
            // HDR rechnet der Player auf SDR um, das passte hier nicht zusammen
            int transfer = format.containsKey(MediaFormat.KEY_COLOR_TRANSFER) ? format.getInteger(MediaFormat.KEY_COLOR_TRANSFER) : 0;
            if (transfer == MediaFormat.COLOR_TRANSFER_HLG || transfer == MediaFormat.COLOR_TRANSFER_ST2084) throw new IOException("HDR");
            boolean upright = !format.containsKey(MediaFormat.KEY_ROTATION) || format.getInteger(MediaFormat.KEY_ROTATION) % 180 == 0;
            int w = format.getInteger(MediaFormat.KEY_WIDTH), h = format.getInteger(MediaFormat.KEY_HEIGHT);
            rawWidth = upright ? w : h; rawHeight = upright ? h : w;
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
                if (job != null) collect();
                if (job == null && heldUs <= want) { job = worker.submit(() -> advance(want)); collect(); }
            } catch (ExecutionException | InterruptedException | RuntimeException e) {
                Log.w("videoschnitt", "Nachlauf nicht möglich: " + (e.getCause() == null ? e : e.getCause()));
                close();
                return 0;
            }
            return any ? textures[grade != null ? 2 : steady != null ? 1 : 0] : 0;
        }

        /** Beim Export wird auf das Bild gewartet, in der Vorschau nur kurz; dann bleibt das vorige stehen. */
        private void collect() throws ExecutionException, InterruptedException, VideoFrameProcessingException {
            boolean arrivedNow;
            long began = android.os.SystemClock.elapsedRealtime();
            try { arrivedNow = job.get(export ? patience : 15, TimeUnit.MILLISECONDS); }
            catch (TimeoutException e) {
                if (export) throw new IllegalStateException("Decoder zu langsam");
                return;
            }
            if (export) patience = Math.max(1, patience - (android.os.SystemClock.elapsedRealtime() - began));
            job = null;
            if (arrivedNow) prepare();
        }

        private void prepare() throws VideoFrameProcessingException {
            int[] before = new int[1], view = new int[4];
            GLES30.glGetIntegerv(GLES30.GL_FRAMEBUFFER_BINDING, before, 0);
            GLES30.glGetIntegerv(GLES30.GL_VIEWPORT, view, 0);
            int w = steady != null ? rawWidth : width, h = steady != null ? rawHeight : height;
            if (program == 0) {
                program = SteadyEffect.link(VERTEX, FRAGMENT, "Nachlauf");
                int[] id = {0};
                GLES30.glGenTextures(1, id, 0);
                external = id[0];
                frames.attachToGLContext(external);
                GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
                GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
                target(0, w, h);
                if (steady != null) { target(1, width, height); straighten = steady.toGlShaderProgram(context, false); straighten.configure(w, h); }
                if (grade != null) { target(2, width, height); colour = grade.toGlShaderProgram(context, false); colour.configure(width, height); }
            }
            frames.updateTexImage();
            float[] turn = new float[16];
            frames.getTransformMatrix(turn);
            focus(0, w, h);
            GLES30.glUseProgram(program);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, external);
            GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "tex"), 0);
            GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(program, "turn"), 1, false, turn, 0);
            float x = 1, y = 1;
            if (steady == null) {
                float k = width / (float) height / (rawWidth / (float) rawHeight);
                if (fill == k < 1) x = k; else y = 1 / k;
            }
            GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "part"), x, y);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
            GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0);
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
