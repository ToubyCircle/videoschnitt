package de.videoschnitt;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES30;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.Surface;
import androidx.media3.common.VideoFrameProcessingException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** Dekodiert einen Abschnitt eines Videos zu kleinen Graustufenbildern oder zu farbigen; das Verkleinern uebernimmt die Grafikeinheit. */
final class Look {
    interface Eye {
        /** luma: Breite mal Hoehe Bytes von oben nach unten, wird wiederverwendet; false beendet. */
        boolean see(byte[] luma, double ms);
    }

    private interface Raw {
        /** Vier Byte je Bildpunkt von oben nach unten; false beendet. */
        boolean see(ByteBuffer rgba, double ms) throws IOException;
    }

    interface Picture { void take(android.graphics.Bitmap b, double ms) throws IOException; }

    private static final String VERTEX = "#version 300 es\nout vec2 at;\n"
            + "void main() { vec2 p = vec2(gl_VertexID & 1, gl_VertexID >> 1); at = p; gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0); }\n";
    private static final String FRAGMENT = "#version 300 es\n#extension GL_OES_EGL_image_external_essl3 : require\nprecision highp float;\n"
            + "in vec2 at;\nout vec4 colour;\nuniform samplerExternalOES tex;\nuniform mat4 turn;\nuniform vec2 cell;\nuniform int full;\n"
            + "void main() {\n  if (full == 1) { colour = vec4(texture(tex, (turn * vec4(at.x, 1.0 - at.y, 0.0, 1.0)).xy).rgb, 1.0); return; }\n  vec3 sum = vec3(0.0);\n"
            // Zeile 0 beim Auslesen ist unten, deshalb steht das Bild hier auf dem Kopf
            + "  for (int j = 0; j < 4; j++) for (int i = 0; i < 4; i++) { vec2 p = at + (vec2(i, j) - 1.5) * 0.25 * cell; sum += texture(tex, (turn * vec4(p.x, 1.0 - p.y, 0.0, 1.0)).xy).rgb; }\n"
            + "  colour = vec4(vec3(dot(sum / 16.0, vec3(0.299, 0.587, 0.114))), 1.0);\n}\n";

    private Look() {}

    static void watch(Context c, String uri, double fromMs, double toMs, int w, int h, Eye eye, BooleanSupplier cancelled) throws IOException {
        byte[] rgba = new byte[w * h * 4], luma = new byte[w * h];
        // Mehr als etwa 30 Bilder je Sekunde braucht die Suche nicht
        read(c, uri, fromMs, toMs, 24, w, h, false, (pixels, ms) -> {
            pixels.get(rgba);
            for (int i = 0; i < luma.length; i++) luma[i] = rgba[4 * i];
            return eye.see(luma, ms);
        }, cancelled);
    }

    /** Farbige Bilder mit mindestens diesem Abstand; das Bitmap wird wiederverwendet. */
    static void pictures(Context c, String uri, double fromMs, double toMs, double gapMs, int w, int h, Picture picture, BooleanSupplier cancelled) throws IOException {
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
        read(c, uri, fromMs, toMs, gapMs, w, h, true, (pixels, ms) -> { b.copyPixelsFromBuffer(pixels); picture.take(b, ms); return true; }, cancelled);
        b.recycle();
    }

    private static void read(Context c, String uri, double fromMs, double toMs, double gapMs, int w, int h, boolean full, Raw eye, BooleanSupplier cancelled) throws IOException {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec codec = null;
        HandlerThread thread = new HandlerThread("Bilder");
        EGLDisplay display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        EGLContext context = EGL14.EGL_NO_CONTEXT;
        EGLSurface target = EGL14.EGL_NO_SURFACE;
        SurfaceTexture texture = null;
        Surface surface = null;
        try {
            ex.setDataSource(c, Uri.parse(uri), null);
            MediaFormat format = null;
            for (int i = 0; i < ex.getTrackCount() && format == null; i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/")) { ex.selectTrack(i); format = f; }
            }
            if (format == null) throw new IOException("Kein Bild");

            int[] v = new int[2];
            if (!EGL14.eglInitialize(display, v, 0, v, 1)) throw new IOException("Grafik nicht bereit");
            EGLConfig[] configs = new EGLConfig[1];
            EGL14.eglChooseConfig(display, new int[] {EGL14.EGL_RENDERABLE_TYPE, 0x40, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_NONE}, 0, configs, 0, 1, v, 0);
            if (configs[0] == null) throw new IOException("Grafik nicht bereit");
            context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, new int[] {EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE}, 0);
            target = EGL14.eglCreatePbufferSurface(display, configs[0], new int[] {EGL14.EGL_WIDTH, w, EGL14.EGL_HEIGHT, h, EGL14.EGL_NONE}, 0);
            if (!EGL14.eglMakeCurrent(display, target, target, context)) throw new IOException("Grafik nicht bereit");
            int program = SteadyEffect.link(VERTEX, FRAGMENT, "Bilder");
            int[] name = new int[1];
            GLES30.glGenTextures(1, name, 0);
            GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, name[0]);
            for (int[] p : new int[][] {{GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR}, {GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR}, {GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE}, {GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE}})
                GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, p[0], p[1]);

            thread.start();
            Semaphore ready = new Semaphore(0);
            texture = new SurfaceTexture(name[0]);
            texture.setOnFrameAvailableListener(t -> ready.release(), new Handler(thread.getLooper()));
            surface = new Surface(texture);
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            // HDR wie in der Vorschau als SDR; kann das Geraet es nicht, gleicht der Uebergang die Farben an
            if (android.os.Build.VERSION.SDK_INT >= 31 && format.containsKey(MediaFormat.KEY_COLOR_TRANSFER) && format.getInteger(MediaFormat.KEY_COLOR_TRANSFER) >= MediaFormat.COLOR_TRANSFER_ST2084)
                format.setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO);
            codec.configure(format, surface, null, 0);
            codec.start();
            ex.seekTo((long) (fromMs * 1000), MediaExtractor.SEEK_TO_PREVIOUS_SYNC);

            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            ByteBuffer pixels = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
            float[] turn = new float[16];
            boolean fed = false;
            double last = -1e9;
            long alive = SystemClock.elapsedRealtime();
            while (!cancelled.getAsBoolean()) {
                if (!fed) {
                    int in = codec.dequeueInputBuffer(2000);
                    if (in >= 0) {
                        int size = ex.readSampleData(codec.getInputBuffer(in), 0);
                        if (size < 0) { codec.queueInputBuffer(in, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true; }
                        else { codec.queueInputBuffer(in, 0, size, ex.getSampleTime(), 0); ex.advance(); }
                    }
                }
                int out = codec.dequeueOutputBuffer(info, 2000);
                if (out < 0) {
                    if (SystemClock.elapsedRealtime() - alive > 8000) throw new IOException("Der Decoder reagiert nicht");
                    continue;
                }
                alive = SystemClock.elapsedRealtime();
                double ms = info.presentationTimeUs / 1000.0;
                boolean end = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                boolean use = info.size > 0 && ms >= fromMs - 9 && ms <= toMs && ms - last > gapMs;
                codec.releaseOutputBuffer(out, use);
                if (use) {
                    if (!ready.tryAcquire(3, TimeUnit.SECONDS)) throw new IOException("Der Decoder liefert kein Bild");
                    texture.updateTexImage();
                    texture.getTransformMatrix(turn);
                    GLES30.glViewport(0, 0, w, h);
                    GLES30.glUseProgram(program);
                    GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "tex"), 0);
                    GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(program, "turn"), 1, false, turn, 0);
                    GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "cell"), 1f / w, 1f / h);
                    GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "full"), full ? 1 : 0);
                    GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
                    pixels.rewind();
                    GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels);
                    pixels.rewind();
                    last = ms;
                    if (!eye.see(pixels, ms)) return;
                }
                if (end || ms > toMs) return;
            }
        } catch (VideoFrameProcessingException | IllegalStateException | IllegalArgumentException e) {
            throw new IOException("Video nicht lesbar", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Abgebrochen", e);
        } finally {
            if (codec != null) codec.release();
            ex.release();
            if (surface != null) surface.release();
            if (texture != null) texture.release();
            thread.quitSafely();
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (target != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, target);
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
            EGL14.eglReleaseThread();
        }
    }
}
