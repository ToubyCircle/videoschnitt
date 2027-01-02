package de.videoschnitt;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.opengl.GLES30;
import android.opengl.GLUtils;
import android.util.Log;
import androidx.media3.common.VideoFrameProcessingException;
import androidx.media3.effect.BaseGlShaderProgram;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/**
 * Laesst die alte Aufnahme waehrend eines Uebergangs weiterlaufen. Im Film ist ihr Clip dann schon zu Ende; was im Original danach
 * kommt, wird deshalb vorab gelesen und im Uebergang wie der Clip aufbereitet: Stabilisierung oder Zuschnitt, dann Farben.
 * Vorab, weil ein weiterer Decoder neben Player oder Encoder diese zum Stehen bringen kann.
 */
final class Tail {
    private static final String VERTEX = "#version 300 es\nout vec2 pos;\n"
            + "void main() { pos = vec2(gl_VertexID & 1, gl_VertexID >> 1) * 2.0 - 1.0; gl_Position = vec4(pos, 0.0, 1.0); }\n";
    // Zeile 0 der Bilder ist oben, auf der Grafikeinheit liegt alles auf dem Kopf
    private static final String FRAGMENT = "#version 300 es\nprecision highp float;\n"
            + "in vec2 pos; uniform sampler2D tex; uniform vec2 part; out vec4 o;\n"
            + "void main() { vec2 p = pos * part * 0.5 + 0.5; bool there = all(greaterThanEqual(p, vec2(0.0))) && all(lessThanEqual(p, vec2(1.0)));\n"
            + "  o = there ? vec4(texture(tex, vec2(p.x, 1.0 - p.y)).rgb, 1.0) : vec4(0.0, 0.0, 0.0, 1.0); }\n";

    /** Vorab gelesene Bilder und ihre Zeiten im Original; leer, wenn es nicht ging. */
    private static final class Stock {
        final List<File> files = new ArrayList<>();
        final List<Long> times = new ArrayList<>();
    }

    private static final Map<String, Stock> PREVIEW = new ConcurrentHashMap<>(), EXPORT = new ConcurrentHashMap<>();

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

    private Map<String, Stock> stocks() { return export ? EXPORT : PREVIEW; }

    private String key() { return uri + '|' + fromUs + '|' + spareUs + '|' + speed + '|' + Math.max(width, height); }

    /** Beim Zeitraffer oder knappem Rest wird das Original schneller oder langsamer verbraucht. */
    private double rate() { return speed * Math.min(1, spareUs / speed / TransitionEffect.BOTH_US); }

    private static File folder(Context c, boolean export) { return new File(c.getCacheDir(), export ? "nachlauf-film" : "nachlauf"); }

    private static volatile File root;

    /** Beim Start: Was fuer die Vorschau schon vorbereitet wurde, gilt weiter, solange Platz ist. */
    static void open(Context c) {
        root = folder(c, false);
        new Thread(() -> Keep.prune(root, 300_000_000), "Aufraeumen").start();
    }

    private File index() { return new File(root, java.util.UUID.nameUUIDFromBytes(key().getBytes(java.nio.charset.StandardCharsets.UTF_8)) + ".zeiten"); }

    /** Holt zurueck, was ein frueherer Lauf der App fuer die Vorschau vorbereitet hat. */
    private boolean revive() {
        if (export || root == null) return false;
        File f = index();
        if (f.length() == 0) return false;
        Stock s = new Stock();
        try (java.io.DataInputStream in = new java.io.DataInputStream(new java.io.BufferedInputStream(new java.io.FileInputStream(f)))) {
            String name = in.readUTF();
            int n = in.readInt();
            for (int i = 0; i < n; i++) {
                File p = new File(root, name + i + ".jpg");
                if (p.length() == 0) return false;
                s.files.add(p);
                s.times.add(in.readLong());
            }
        } catch (IOException e) { return false; }
        if (s.files.isEmpty()) return false;
        PREVIEW.put(key(), s);
        return true;
    }

    private void keep(Stock s, String name) {
        if (export || root == null || s.files.isEmpty()) return;
        File f = index();
        try (java.io.DataOutputStream out = new java.io.DataOutputStream(new java.io.BufferedOutputStream(new FileOutputStream(f)))) {
            out.writeUTF(name);
            out.writeInt(s.times.size());
            for (long t : s.times) out.writeLong(t);
        } catch (IOException e) { f.delete(); }
    }

    /** Loescht alles Vorbereitete vor und nach dem Export. */
    static void clear(Context c, boolean export) {
        (export ? EXPORT : PREVIEW).clear();
        File[] all = folder(c, export).listFiles();
        if (all != null) for (File f : all) if (!f.delete()) Log.w("videoschnitt", "Zwischenbild bleibt liegen");
    }

    static int missing(List<Tail> tails) { int n = 0; for (Tail t : tails) if (!t.stocks().containsKey(t.key()) && !t.revive()) n++; return n; }

    /** Liest, was noch fehlt. Klappt es an einer Stelle nicht, bleibt dort im Uebergang das letzte Bild stehen. */
    static void prepare(Context c, List<Tail> tails, IntConsumer percent, BooleanSupplier cancelled) {
        if (!tails.isEmpty() && !tails.get(0).export && PREVIEW.size() > 80) {
            // Aufraeumen: nur behalten, was dieser Film braucht
            Set<String> used = new java.util.HashSet<>();
            for (Tail t : tails) used.add(t.key());
            for (Map.Entry<String, Stock> e : PREVIEW.entrySet()) if (!used.contains(e.getKey())) { for (File f : e.getValue().files) f.delete(); PREVIEW.remove(e.getKey()); }
        }
        int done = 0;
        for (Tail t : tails) {
            if (!t.stocks().containsKey(t.key())) {
                Stock s = new Stock();
                if (cancelled.getAsBoolean()) return;
                try { t.read(c, s, cancelled); }
                catch (IOException | RuntimeException e) { Log.w("videoschnitt", "Nachlauf: " + e.getMessage(), e); s.files.clear(); s.times.clear(); }
                if (cancelled.getAsBoolean()) return;
                t.stocks().put(t.key(), s);
            }
            percent.accept(100 * ++done / tails.size());
        }
    }

    /** Der Nutzer will nicht warten: was fehlt, bleibt im Uebergang stehen. */
    static void skip(List<Tail> tails) { for (Tail t : tails) t.stocks().putIfAbsent(t.key(), new Stock()); }

    private static int count;

    private void read(Context c, Stock s, BooleanSupplier cancelled) throws IOException {
        MediaExtractor ex = new MediaExtractor();
        int w = 0, h = 0;
        try {
            ex.setDataSource(c, Uri.parse(uri), null);
            for (int i = 0; i < ex.getTrackCount() && w == 0; i++) {
                MediaFormat f = ex.getTrackFormat(i);
                if (!String.valueOf(f.getString(MediaFormat.KEY_MIME)).startsWith("video/")) continue;
                // HDR rechnet der Player auf SDR um, das passte hier nicht zusammen
                int transfer = f.containsKey(MediaFormat.KEY_COLOR_TRANSFER) ? f.getInteger(MediaFormat.KEY_COLOR_TRANSFER) : 0;
                if (transfer == MediaFormat.COLOR_TRANSFER_HLG || transfer == MediaFormat.COLOR_TRANSFER_ST2084) throw new IOException("HDR");
                boolean upright = !f.containsKey(MediaFormat.KEY_ROTATION) || f.getInteger(MediaFormat.KEY_ROTATION) % 180 == 0;
                w = f.getInteger(upright ? MediaFormat.KEY_WIDTH : MediaFormat.KEY_HEIGHT);
                h = f.getInteger(upright ? MediaFormat.KEY_HEIGHT : MediaFormat.KEY_WIDTH);
            }
        } finally { ex.release(); }
        if (w == 0) throw new IOException("Kein Bild");
        // Fuer die kurze Bewegung genuegt das; mehr Bildpunkte als der Film hat, braucht es ohnehin nicht
        double k = Math.min(1, (export ? Math.min(1920, Math.max(width, height) * 1.25) : 960) / Math.max(w, h));
        w = Math.max(2, (int) Math.round(w * k)); h = Math.max(2, (int) Math.round(h * k));
        File dir = folder(c, export);
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("Kein Platz für Zwischenbilder");
        String name = (export ? "" : java.util.UUID.randomUUID()) + "" + ++count + "-";
        Look.pictures(c, uri, fromUs / 1000.0, Math.min(fromUs + spareUs, fromUs + TransitionEffect.BOTH_US * rate()) / 1000.0, rate() * 1000 / 30 - 9, w, h, (b, ms) -> {
            File f = new File(dir, name + s.files.size() + ".jpg");
            try (OutputStream out = new BufferedOutputStream(new FileOutputStream(f))) { b.compress(Bitmap.CompressFormat.JPEG, export ? 95 : 88, out); }
            s.files.add(f);
            s.times.add(Math.round(ms * 1000));
        }, cancelled);
        if (!cancelled.getAsBoolean()) keep(s, name);
        Log.i("videoschnitt", "Nachlauf vorbereitet: " + s.files.size() + " Bilder mit " + w + "x" + h);
    }

    Run start(Context c) { return new Run(c); }

    /** Ein Durchlauf durch den Uebergang, nur auf dem Faden der Grafik zu benutzen. */
    final class Run {
        private final Context context;
        private final Stock stock = stocks().get(key());
        private final double rate = rate();
        private int program, picture, shown, now = -1;
        private final int[] textures = new int[3], buffers = new int[3];
        private BaseGlShaderProgram straighten, colour;

        private Run(Context c) { context = c; }

        /** Textur mit dem alten Clip, afterUs (Filmzeit) nach dem Schnitt; 0, wenn es keine gibt. */
        int at(long afterUs) throws VideoFrameProcessingException {
            if (stock == null || stock.files.isEmpty()) return 0;
            long want = fromUs + (long) (afterUs * rate) + 1000;
            int i = 0;
            while (i + 1 < stock.times.size() && stock.times.get(i + 1) <= want) i++;
            if (i != now) {
                Bitmap b = BitmapFactory.decodeFile(stock.files.get(i).getPath());
                if (b != null) { draw(b, stock.times.get(i)); b.recycle(); if (++shown == 2) Log.i("videoschnitt", "Nachlauf laeuft ab " + fromUs / 1000); }
                now = i;
            }
            return shown == 0 ? 0 : textures[grade != null ? 2 : steady != null ? 1 : 0];
        }

        private void draw(Bitmap b, long timeUs) throws VideoFrameProcessingException {
            int[] before = new int[1], view = new int[4];
            GLES30.glGetIntegerv(GLES30.GL_FRAMEBUFFER_BINDING, before, 0);
            GLES30.glGetIntegerv(GLES30.GL_VIEWPORT, view, 0);
            int w = steady != null ? b.getWidth() : width, h = steady != null ? b.getHeight() : height;
            if (program == 0) {
                program = SteadyEffect.link(VERTEX, FRAGMENT, "Nachlauf");
                picture = texture();
                target(0, w, h);
                if (steady != null) { target(1, width, height); straighten = steady.toGlShaderProgram(context, false); straighten.configure(w, h); }
                if (grade != null) { target(2, width, height); colour = grade.toGlShaderProgram(context, false); colour.configure(width, height); }
            }
            focus(0, w, h);
            GLES30.glUseProgram(program);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, picture);
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, b, 0);
            GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "tex"), 0);
            float x = 1, y = 1;
            if (steady == null) {
                float k = width / (float) height / (b.getWidth() / (float) b.getHeight());
                if (fill == k < 1) x = k; else y = 1 / k;
            }
            GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "part"), x, y);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0);
            int last = textures[0];
            if (straighten != null) { focus(1, width, height); straighten.drawFrame(last, timeUs); last = textures[1]; }
            if (colour != null) { focus(2, width, height); colour.drawFrame(last, timeUs); }
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, before[0]);
            GLES30.glViewport(view[0], view[1], view[2], view[3]);
        }

        private int texture() {
            int[] id = {0};
            GLES30.glGenTextures(1, id, 0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id[0]);
            for (int[] p : new int[][] {{GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR}, {GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR}, {GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE}, {GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE}})
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, p[0], p[1]);
            return id[0];
        }

        private void target(int i, int w, int h) {
            textures[i] = texture();
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null);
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

        void close() throws VideoFrameProcessingException {
            if (program == 0) return;
            Log.i("videoschnitt", "Nachlauf ab " + fromUs / 1000 + " ms: " + shown + " Bilder, Tempo " + Math.round(rate * 100) + " %");
            GLES30.glDeleteProgram(program);
            GLES30.glDeleteTextures(1, new int[] {picture}, 0);
            GLES30.glDeleteTextures(3, textures, 0);
            GLES30.glDeleteFramebuffers(3, buffers, 0);
            program = 0;
            if (straighten != null) straighten.release();
            if (colour != null) colour.release();
        }
    }
}
