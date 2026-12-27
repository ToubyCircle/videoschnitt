package de.videoschnitt;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.util.LruCache;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.OverScroller;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Zeitleiste: Die Abspielposition steht fest in der Mitte, der Film wird darunter durchgeschoben. */
public class TimelineView extends View {
    interface Listener {
        void onScrub(long ms);
        void onSelect(int index);
        /** Ein Griff wurde losgelassen. */
        void onTrimmed(long positionMs);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private final OverScroller scroller;
    private final GestureDetector gestures;
    private final ScaleGestureDetector pinch;
    private final LruCache<String, Bitmap> thumbs = new LruCache<String, Bitmap>(24 << 20) {
        @Override protected int sizeOf(String key, Bitmap b) { return b.getByteCount(); }
    };
    private final Set<String> asked = new HashSet<>();
    private ExecutorService loader;
    private Project project = new Project();
    private Listener listener;
    private int selected = -1;
    private double position, pxPerMs;
    private int grip; // 0 keiner, 1 Anfang, 2 Ende
    private float gripX;
    private long gripStart, gripEnd;
    private double gripPosition;

    public TimelineView(Context c) {
        super(c);
        dp = getResources().getDisplayMetrics().density;
        pxPerMs = 0.05 * dp;
        scroller = new OverScroller(c);
        pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                pxPerMs = Math.max(0.004 * dp, Math.min(0.4 * dp, pxPerMs * d.getScaleFactor()));
                invalidate();
                return true;
            }
        });
        gestures = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { scroller.forceFinished(true); return true; }
            @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                if (!pinch.isInProgress()) move(position + dx / pxPerMs);
                return true;
            }
            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                scroller.fling((int) (position * pxPerMs), 0, (int) -vx, 0, 0, (int) (project.durationMs() * pxPerMs), 0, 0);
                postInvalidateOnAnimation();
                return true;
            }
            @Override public boolean onSingleTapUp(MotionEvent e) {
                double ms = position + (e.getX() - getWidth() / 2f) / pxPerMs;
                int hit = e.getY() > top() && e.getY() < bottom() && ms >= 0 && ms < project.durationMs() ? project.clipAt((long) ms) : -1;
                performClick();
                listener.onSelect(hit == selected ? -1 : hit);
                return true;
            }
        });
        setContentDescription("Zeitleiste");
    }

    @Override public boolean performClick() { return super.performClick(); }

    void setListener(Listener l) { listener = l; }

    void show(Project p, int selected) {
        project = p;
        this.selected = selected;
        position = Math.max(0, Math.min(p.durationMs(), position));
        invalidate();
    }

    void setPosition(long ms) {
        if (grip != 0 || !scroller.isFinished()) return;
        position = ms;
        invalidate();
    }

    private void move(double ms) {
        position = Math.max(0, Math.min(project.durationMs(), ms));
        listener.onScrub((long) position);
        invalidate();
    }

    @Override public void computeScroll() {
        if (scroller.computeScrollOffset()) { move(scroller.getCurrX() / pxPerMs); postInvalidateOnAnimation(); }
    }

    private float top() { return 18 * dp; }
    private float bottom() { return top() + 60 * dp; }
    private float x(double ms) { return (float) (getWidth() / 2f + (ms - position) * pxPerMs); }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), (int) (112 * dp)); }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (project.clips.isEmpty()) return false;
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN && selected >= 0 && selected < project.clips.size() && e.getY() > top() - 8 * dp && e.getY() < bottom() + 8 * dp) {
            float a = x(project.startOf(selected)), b = x(project.startOf(selected + 1));
            // Die Griffe liegen aussen am Clip, damit sie auch kurze Clips nicht verdecken
            grip = e.getX() > a - 30 * dp && e.getX() < a + 6 * dp ? 1 : e.getX() > b - 6 * dp && e.getX() < b + 30 * dp ? 2 : 0;
            if (grip != 0) {
                Project.Clip c = project.clips.get(selected);
                gripX = e.getX(); gripStart = c.startMs; gripEnd = c.endMs; gripPosition = position;
                scroller.forceFinished(true);
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
        }
        if (grip != 0) {
            Project.Clip c = project.clips.get(selected);
            long d = Math.round((e.getX() - gripX) / pxPerMs * c.speed), least = (long) (200 * c.speed);
            if (grip == 1) {
                c.startMs = Math.max(0, Math.min(gripEnd - least, gripStart + d));
                position = gripPosition - (c.startMs - gripStart) / (double) c.speed; // das Ende bleibt stehen
            } else c.endMs = Math.min(c.sourceMs, Math.max(gripStart + least, gripEnd + d));
            if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                boolean changed = c.startMs != gripStart || c.endMs != gripEnd;
                // Danach steht die Vorschau auf dem neuen Anfang oder Ende
                position = grip == 1 ? project.startOf(selected) : Math.max(0, project.startOf(selected + 1) - 1);
                grip = 0;
                if (changed) listener.onTrimmed((long) position);
            }
            invalidate();
            return true;
        }
        pinch.onTouchEvent(e);
        gestures.onTouchEvent(e);
        return true;
    }

    @Override protected void onDraw(Canvas canvas) {
        float t = top(), b = bottom();
        if (project.clips.isEmpty()) return;
        long at = 0;
        RectF box = new RectF();
        for (int i = 0; i < project.clips.size(); i++) {
            Project.Clip c = project.clips.get(i);
            float x0 = x(at), x1 = x(at + c.durationMs());
            at += c.durationMs();
            if (x1 < -40 * dp || x0 > getWidth() + 40 * dp) continue;
            box.set(x0 + dp, t, Math.max(x0 + 2 * dp, x1 - dp), b);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(getContext().getColor(R.color.panel));
            canvas.drawRoundRect(box, 4 * dp, 4 * dp, paint);
            canvas.save();
            canvas.clipRect(box);
            drawThumbs(canvas, c, x0, x1, t, b);
            String mark = (c.speed != 1 ? speedLabel(c.speed) + "  " : "") + (c.text.isEmpty() ? "" : "T  ") + (c.volume == 0 ? "stumm" : "");
            if (!mark.trim().isEmpty()) {
                paint.setTextSize(11 * dp);
                paint.setColor(0xB0000000);
                canvas.drawRect(x0, b - 16 * dp, x0 + paint.measureText(mark) + 10 * dp, b, paint);
                paint.setColor(0xFFFFFFFF);
                canvas.drawText(mark, x0 + 6 * dp, b - 4 * dp, paint);
            }
            canvas.restore();
            if (i > 0 && c.transition != Project.CUT) {
                paint.setColor(getContext().getColor(R.color.accent));
                canvas.save();
                canvas.rotate(45, x0, (t + b) / 2);
                canvas.drawRect(x0 - 6 * dp, (t + b) / 2 - 6 * dp, x0 + 6 * dp, (t + b) / 2 + 6 * dp, paint);
                canvas.restore();
            }
        }
        drawMusic(canvas, b + 6 * dp);
        if (selected >= 0 && selected < project.clips.size()) {
            float a = x(project.startOf(selected)), z = x(project.startOf(selected + 1));
            paint.setColor(getContext().getColor(R.color.accent));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3 * dp);
            canvas.drawRect(a, t, z, b, paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawRoundRect(a - 16 * dp, t - 1.5f * dp, a, b + 1.5f * dp, 5 * dp, 5 * dp, paint);
            canvas.drawRoundRect(z, t - 1.5f * dp, z + 16 * dp, b + 1.5f * dp, 5 * dp, 5 * dp, paint);
            paint.setColor(getContext().getColor(R.color.surface));
            canvas.drawRect(a - 9 * dp, t + 20 * dp, a - 7 * dp, b - 20 * dp, paint);
            canvas.drawRect(z + 7 * dp, t + 20 * dp, z + 9 * dp, b - 20 * dp, paint);
        }
        paint.setColor(0xFFFFFFFF);
        canvas.drawRect(getWidth() / 2f - dp, 4 * dp, getWidth() / 2f + dp, getHeight() - 4 * dp, paint);
    }

    private void drawMusic(Canvas canvas, float y) {
        if (project.music == null) return;
        float x0 = x(0), x1 = x(project.durationMs()), h = 22 * dp;
        paint.setColor(getContext().getColor(R.color.music));
        canvas.drawRoundRect(x0, y, x1, y + h, 4 * dp, 4 * dp, paint);
        Beats beats = project.music.beats;
        if (beats != null && beats.found()) {
            boolean dense = 60000 / beats.bpm * pxPerMs < 7 * dp;
            for (int i = 0; i < beats.times.length; i++) {
                double ms = beats.times[i] - project.music.startMs;
                float x = x(ms);
                if (ms < 0 || ms > project.durationMs() || x < 0 || x > getWidth() || dense && !beats.isDownbeat(i)) continue;
                boolean one = beats.isDownbeat(i);
                paint.setColor(one ? 0xFFFFFFFF : 0x90FFFFFF);
                canvas.drawRect(x - dp / 2, y + (one ? 3 : 12) * dp, x + dp / 2, y + h - 3 * dp, paint);
            }
        } else {
            paint.setColor(0xFFFFFFFF);
            paint.setTextSize(11 * dp);
            canvas.save();
            canvas.clipRect(x0, y, x1, y + h);
            canvas.drawText(project.music.name, Math.max(x0, 0) + 8 * dp, y + 15 * dp, paint);
            canvas.restore();
        }
    }

    private void drawThumbs(Canvas canvas, Project.Clip c, float x0, float x1, float t, float b) {
        float w = (b - t) * 16 / 9;
        // Abstand der Bilder im Original auf Zweierpotenzen runden, damit beim Zoomen nicht alles neu geladen wird
        long step = 1000;
        while (step < w / pxPerMs * c.speed) step *= 2;
        Rect src = new Rect();
        RectF dst = new RectF();
        for (float x = x0 + Math.max(0, (float) Math.floor(-x0 / w)) * w; x < x1 && x < getWidth(); x += w) {
            long ms = c.startMs + (long) ((x - x0) / pxPerMs * c.speed);
            ms = Math.min(c.sourceMs - 1, ms / step * step);
            Bitmap bmp = thumb(c.uri, ms);
            if (bmp == null) continue;
            float scale = Math.max(w / bmp.getWidth(), (b - t) / bmp.getHeight());
            int sw = (int) (w / scale), sh = (int) ((b - t) / scale);
            src.set((bmp.getWidth() - sw) / 2, (bmp.getHeight() - sh) / 2, (bmp.getWidth() + sw) / 2, (bmp.getHeight() + sh) / 2);
            dst.set(x, t, x + w, b);
            canvas.drawBitmap(bmp, src, dst, paint);
        }
    }

    private Bitmap thumb(String uri, long ms) {
        String key = uri + "@" + ms;
        Bitmap b = thumbs.get(key);
        if (b != null) return b;
        if (loader == null || !asked.add(key)) return null;
        loader.execute(() -> {
            Bitmap made = null;
            try (MediaMetadataRetriever r = Media.open(getContext(), Uri.parse(uri))) { made = Media.frame(r, ms, 200, 200); }
            catch (java.io.IOException e) { android.util.Log.w("videoschnitt", "Vorschaubild", e); }
            Bitmap done = made;
            post(() -> {
                if (done != null) { thumbs.put(key, done); asked.remove(key); }
                invalidate();
            });
        });
        return null;
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); loader = Executors.newSingleThreadExecutor(); }

    @Override protected void onDetachedFromWindow() {
        loader.shutdownNow();
        loader = null;
        asked.clear();
        super.onDetachedFromWindow();
    }

    static String speedLabel(float speed) {
        return (speed == Math.rint(speed) ? String.valueOf((int) speed) : String.valueOf(speed).replace('.', ',')) + "×";
    }
}
