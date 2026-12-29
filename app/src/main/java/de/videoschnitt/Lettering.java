package de.videoschnitt;

import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.LruCache;
import java.nio.ByteBuffer;

/** Ein gezeichneter Text als Textur: Deckung, Reihenfolge der Buchstaben, Schatten und Abstand zur Kante. */
final class Lettering {
    private static final Typeface[] FACES = {
        // Die fuenfte ersetzt init() durch die mitgelieferte Schreibmaschinenschrift
        Typeface.create("sans-serif-medium", Typeface.BOLD), Typeface.create("sans-serif-black", Typeface.NORMAL), Typeface.create("sans-serif-condensed", Typeface.BOLD),
        Typeface.create("serif", Typeface.BOLD), Typeface.create("monospace", Typeface.BOLD), Typeface.create("cursive", Typeface.BOLD), Typeface.create("monospace", Typeface.BOLD)};
    private static boolean ready;

    static synchronized void init(android.content.Context c) {
        if (ready) return;
        try { FACES[Project.Text.TYPEWRITER] = Typeface.createFromAsset(c.getAssets(), "schreibmaschine.ttf"); }
        catch (RuntimeException e) { android.util.Log.w("videoschnitt", "Schrift", e); }
        ready = true;
    }

    private static final LruCache<String, Lettering> READY = new LruCache<String, Lettering>(48 << 20) {
        @Override protected int sizeOf(String k, Lettering l) { return l.pixels.capacity(); }
    };

    final int width, height;
    final ByteBuffer pixels;
    /** Groesse und Mitte im Film, Einheit ist die Bildhoehe, Ursprung die Bildmitte, y nach unten. */
    final float w, h, cx, cy;
    /** Punkt im gewaehlten Buchstaben, durch den gezoomt wird, und wie weit die Kante davon entfernt ist. */
    final float fx, fy, depth;
    final int letters;

    static synchronized Lettering of(Project.Text t, int outW, int outH) {
        String key = t.text + "|" + t.font + "|" + t.size + "|" + t.place + "|" + t.cutout() + "|" + t.letter + "|" + outW + "x" + outH;
        Lettering l = READY.get(key);
        if (l == null) READY.put(key, l = new Lettering(t, outW, outH));
        return l;
    }

    private Lettering(Project.Text t, int outW, int outH) {
        float aspect = outW / (float) outH, small = Math.min(aspect, 1);
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        paint.setTypeface(FACES[Math.max(0, Math.min(FACES.length - 1, t.font))]);
        paint.setColor(0xFFFFFFFF);
        // Gemessen wird in Tausendsteln der Bildhoehe
        float size = 1000 * small * 0.1f, room = 1000 * aspect * 0.92f;
        if (t.cutout()) {
            paint.setTextSize(100);
            float widest = 1;
            for (String line : t.text.split("\n")) widest = Math.max(widest, paint.measureText(line));
            size = Math.min(100 * room * 0.95f / widest, 700);
        }
        size *= t.size / 100f;
        StaticLayout layout;
        do {
            paint.setTextSize(size);
            layout = layout(t.text, paint, t.cutout() ? Math.max(room, widest(t.text, paint)) : room);
            size *= 0.92f;
        } while (!t.cutout() && layout.getHeight() > 900 && size > 5);
        float left = 1e9f, right = 0;
        for (int i = 0; i < layout.getLineCount(); i++) { left = Math.min(left, layout.getLineLeft(i)); right = Math.max(right, layout.getLineRight(i)); }
        float pad = paint.getTextSize() * 0.25f, unitsW = Math.max(1, right - left) + 2 * pad, unitsH = layout.getHeight() + 2 * pad;
        float scale = outH / 1000f;
        if (t.cutout()) scale = Math.max(scale, 1400 / unitsW);
        scale = Math.min(scale, Math.min(2048 / unitsW, 2048 / unitsH));
        width = Math.max(4, (int) Math.ceil(unitsW * scale));
        height = Math.max(4, (int) Math.ceil(unitsH * scale));

        float dx = pad - left;
        byte[] cover = draw(layout, paint, scale, dx, pad, 0), shade = draw(layout, paint, scale, dx, pad, paint.getTextSize() * 0.07f);
        float[] distance = t.cutout() ? Shape.distance(cover, width, height) : null;
        byte[] order = new byte[width * height];
        int count = 0;
        for (int i = 0; i < t.text.length(); i++) if (!Character.isWhitespace(t.text.charAt(i))) count++;
        letters = Math.max(1, count);
        int[] zone = null;
        int seen = 0;
        for (int i = 0; i < t.text.length(); i++) {
            if (Character.isWhitespace(t.text.charAt(i))) continue;
            int line = layout.getLineForOffset(i);
            float x0 = layout.getPrimaryHorizontal(i), x1 = i + 1 < layout.getLineVisibleEnd(line) ? layout.getPrimaryHorizontal(i + 1) : layout.getLineRight(line);
            int a = (int) ((Math.min(x0, x1) + dx) * scale), b = (int) Math.ceil((Math.max(x0, x1) + dx) * scale);
            int top = (int) ((layout.getLineTop(line) + pad) * scale), bottom = (int) Math.ceil((layout.getLineBottom(line) + pad) * scale);
            byte value = (byte) Math.round(255f * (seen + 1) / letters);
            for (int y = Math.max(0, top); y < Math.min(height, bottom); y++) for (int x = Math.max(0, a); x < Math.min(width, b); x++) order[y * width + x] = value;
            if (seen == Math.min(t.letter, letters - 1)) zone = new int[] {a, top, b, bottom};
            seen++;
        }
        float[] focus = distance == null || zone == null ? new float[] {width / 2f, height / 2f, 1} : Shape.deepest(distance, width, height, zone[0], zone[1], zone[2], zone[3]);

        float[] edge = distance == null ? null : Shape.smooth(distance, width, height);
        pixels = ByteBuffer.allocateDirect(4 * width * height);
        for (int i = 0; i < width * height; i++) {
            pixels.put(cover[i]).put(order[i]).put(shade[i]);
            pixels.put((byte) (edge == null ? 0 : Math.max(0, Math.min(255, Math.round(127.5f + 127.5f * edge[i] / Shape.SPREAD)))));
        }
        pixels.flip();
        w = width / scale / 1000;
        h = height / scale / 1000;
        cx = 0;
        cy = t.place == 1 ? 0 : (t.place == 2 ? -1 : 1) * Math.max(0, 0.46f - h / 2);
        fx = cx + (focus[0] / width - 0.5f) * w;
        fy = cy + (focus[1] / height - 0.5f) * h;
        depth = Math.max(0.5f, focus[2]) / scale / 1000;
    }

    private static float widest(String text, TextPaint p) { float m = 1; for (String l : text.split("\n")) m = Math.max(m, p.measureText(l) + 2); return m; }

    private static StaticLayout layout(String text, TextPaint p, float room) {
        return StaticLayout.Builder.obtain(text, 0, text.length(), p, (int) Math.ceil(room)).setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false).build();
    }

    private byte[] draw(StaticLayout layout, TextPaint paint, float scale, float dx, float dy, float blur) {
        Bitmap b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.scale(scale, scale);
        c.translate(dx, dy + blur * 0.6f);
        paint.setMaskFilter(blur > 0 ? new BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL) : null);
        layout.draw(c);
        paint.setMaskFilter(null);
        int[] px = new int[width * height];
        b.getPixels(px, 0, width, 0, 0, width, height);
        b.recycle();
        byte[] out = new byte[px.length];
        for (int i = 0; i < px.length; i++) out[i] = (byte) (px[i] >>> 24);
        return out;
    }
}
