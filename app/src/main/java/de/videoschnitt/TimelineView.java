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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Zeitleiste mit Spuren fuer Video, Text, Musik und Ton. Die Abspielposition steht fest in der Mitte. */
public class TimelineView extends View {
    interface Listener {
        void onScrub(long ms);
        void onSelect(int clip);
        /** Text oder Ton angetippt, null hebt die Auswahl auf. */
        void onPick(Object item);
        /** Ein Griff wurde losgelassen. */
        void onTrimmed(long positionMs);
        /** Text oder Ton wurde verschoben oder gekuerzt. */
        void onMoved();
        /** Ein Punkt der Lautstaerke wurde angetippt. */
        void onPointed();
        /** Fuer eine Aufnahme steht jetzt fest, wo sie erschuettert ist. */
        void onShocks();
        /** Die Zacken einer Erschuetterung wurden angetippt. */
        void onShock(Project.Clip clip, int[] spot);
    }

    /** Ein Balken unter dem Video. */
    private static final class Bar {
        final Object item;
        final int row;
        Bar(Object item, int row) { this.item = item; this.row = row; }
    }

    private static final int START = 1, END = 2, BODY = 3, POINT = 4, LINE = 5, FADE_IN = 6, FADE_OUT = 7;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private final OverScroller scroller;
    private final GestureDetector gestures;
    private final ScaleGestureDetector pinch;
    private final LruCache<String, Bitmap> thumbs = new LruCache<String, Bitmap>(24 << 20) {
        @Override protected int sizeOf(String key, Bitmap b) { return b.getByteCount(); }
    };
    private final Set<String> asked = new HashSet<>();
    private final List<Bar> bars = new ArrayList<>();
    private final RectF box = new RectF(), dst = new RectF();
    private final Rect src = new Rect();
    private int rows;
    private ExecutorService loader;
    private Project project = new Project();
    private Listener listener;
    private int selected = -1;
    private Object picked;
    private long markFrom = -1;
    /** Bereich Aufnahmen: Clips werden nicht gekuerzt, dafuer lassen sich Markierungen antippen und ziehen. */
    private boolean raw;
    private double position, pxPerMs;
    private int grip;
    private float gripX;
    private long gripStart, gripEnd, gripAt;
    private double gripPosition;
    /** Gewaehlter Punkt auf der Lautstaerke des gewaehlten Tons, -1: keiner. */
    private int point = -1;
    /** Zeile des gewaehlten Tons; sie ist hoeher und zeigt ihn als Kurve. */
    private int open = Integer.MAX_VALUE;
    private float gripY;
    private boolean byLine, dragged;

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
                if (byLine && a != null) {
                    byLine = false;
                    if (Math.abs(b.getY() - a.getY()) > Math.abs(b.getX() - a.getX()) && !pinch.isInProgress()) { grip = LINE; gripY = a.getY(); gripStart = ((Project.Sound) picked).volume; return true; }
                }
                if (!pinch.isInProgress()) move(position + dx / pxPerMs);
                return true;
            }
            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                scroller.fling((int) (position * pxPerMs), 0, (int) -vx, 0, 0, (int) (project.durationMs() * pxPerMs), 0, 0);
                postInvalidateOnAnimation();
                return true;
            }
            @Override public boolean onSingleTapUp(MotionEvent e) {
                performClick();
                if (markFrom >= 0) return true;
                double ms = position + (e.getX() - getWidth() / 2f) / pxPerMs;
                if (e.getY() < bottom()) {
                    if (raw && e.getY() > top()) for (Project.Mark m : project.marks) {
                        long[] at = film(m);
                        if (at != null && ms >= at[0] && ms < at[1] && m != picked) { listener.onPick(m); return true; }
                    }
                    if (raw && shocks && e.getY() > bottom() - 20 * dp) for (int i = 0; i < project.clips.size(); i++) {
                        Project.Clip c = project.clips.get(i);
                        double in = (ms - project.startOf(i)) * c.speed + c.startMs, near = 12 * dp / pxPerMs * c.speed;
                        if (in < c.startMs || in >= c.endMs) continue;
                        for (int[] r : Shocks.get(getContext(), c, () -> { })) if (in > r[0] - near && in < r[1] + near) { listener.onShock(c, r); return true; }
                    }
                    int hit = e.getY() > top() && ms >= 0 && ms < project.durationMs() ? project.clipAt((long) ms) : -1;
                    listener.onSelect(hit == selected ? -1 : hit);
                    return true;
                }
                if (inWave(e)) {
                    Project.Sound s = (Project.Sound) picked;
                    if (ms <= from(s) || ms >= to(s)) return true;
                    int before = s.levels.size();
                    point = Curve.add(s.levels, ms - s.atMs);
                    if (s.levels.size() != before) listener.onMoved(); else listener.onPointed();
                    return true;
                }
                Object hit = null;
                for (Bar b : bars) if (e.getY() >= rowTop(b.row) - 2 * dp && e.getY() < rowTop(b.row) + 26 * dp && ms >= from(b.item) - 6 * dp / pxPerMs && ms <= to(b.item) + 6 * dp / pxPerMs) hit = b.item;
                listener.onPick(hit == picked ? null : hit);
                return true;
            }
        });
        gestures.setIsLongpressEnabled(false); // auch nach langem Halten laesst sich noch ziehen
        setContentDescription("Zeitleiste");
    }

    /** Massstab in Bildpunkten je Millisekunde und Dichte; 0 laesst ihn unveraendert. */
    void zoom(float z) { if (z > 0) { pxPerMs = Math.max(0.004, Math.min(0.4, z)) * dp; invalidate(); } }
    float zoom() { return (float) (pxPerMs / dp); }

    @Override public boolean performClick() { return super.performClick(); }

    void setListener(Listener l) { listener = l; }

    /** markFrom: Filmzeit, ab der gerade markiert wird, oder -1. */
    void show(Project p, int selected, Object picked, long markFrom, boolean raw) {
        project = p;
        this.raw = raw;
        if (picked != this.picked) point = -1;
        this.selected = selected;
        this.picked = picked;
        this.markFrom = markFrom;
        position = Math.max(0, Math.min(p.durationMs(), position));
        int before = rows, was = open;
        arrange();
        open = Integer.MAX_VALUE;
        if (!raw && picked instanceof Project.Sound) {
            for (Bar b : bars) if (b.item == picked) open = b.row;
            if (point >= ((Project.Sound) picked).levels.size()) point = -1;
        }
        if (rows != before || open != was) requestLayout();
        invalidate();
    }

    /** Verteilt Texte, Musik und Toene auf Zeilen, in denen sich nichts ueberdeckt. */
    private void arrange() {
        bars.clear();
        rows = 0;
        List<Project.Text> texts = new ArrayList<>(project.texts);
        texts.sort((a, b) -> Long.compare(a.atMs, b.atMs));
        rows += pack(texts);
        if (project.music != null) bars.add(new Bar(project.music, rows++));
        List<Project.Sound> sounds = new ArrayList<>(project.sounds);
        sounds.sort((a, b) -> Long.compare(a.atMs, b.atMs));
        rows += pack(sounds);
    }

    private int pack(List<?> items) {
        List<Long> ends = new ArrayList<>();
        for (Object o : items) {
            int r = 0;
            while (r < ends.size() && ends.get(r) > from(o)) r++;
            if (r == ends.size()) ends.add(0L);
            ends.set(r, to(o));
            bars.add(new Bar(o, rows + r));
        }
        return ends.size();
    }

    private long from(Object o) { return o instanceof Project.Text ? ((Project.Text) o).atMs : ((Project.Sound) o).atMs; }
    private long to(Object o) {
        if (o instanceof Project.Text) return ((Project.Text) o).atMs + ((Project.Text) o).durationMs;
        Project.Sound s = (Project.Sound) o;
        return s.atMs + (s.durationMs < 0 ? s.length(project.durationMs()) : s.durationMs);
    }

    void setPosition(long ms) {
        if (grip != 0 || !scroller.isFinished()) return;
        position = ms;
        invalidate();
    }

    /** Lage einer Markierung in der Zeitleiste oder null, wenn ihre Aufnahme fehlt. */
    private long[] film(Project.Mark m) {
        for (int i = 0; i < project.clips.size(); i++) {
            Project.Clip c = project.clips.get(i);
            if (!c.uri.equals(m.uri) || m.to <= c.startMs || m.from >= c.endMs) continue;
            long at = project.startOf(i);
            return new long[] {at + Math.round((Math.max(m.from, c.startMs) - c.startMs) / (double) c.speed), at + Math.round((Math.min(m.to, c.endMs) - c.startMs) / (double) c.speed)};
        }
        return null;
    }

    private void dragMark(MotionEvent e, boolean up) {
        Project.Mark m = (Project.Mark) picked;
        long d = Math.round((e.getX() - gripX) / pxPerMs), low = 0, high = Long.MAX_VALUE;
        for (Project.Clip c : project.clips) if (c.uri.equals(m.uri)) high = c.sourceMs;
        for (Project.Mark o : project.marks) if (o != m && o.uri.equals(m.uri)) { if (o.to <= gripStart) low = Math.max(low, o.to); if (o.from >= gripEnd) high = Math.min(high, o.from); }
        if (grip == START) m.from = Math.max(low, Math.min(gripEnd - 200, gripStart + d));
        else m.to = Math.min(high, Math.max(gripStart + 200, gripEnd + d));
        if (!up) return;
        boolean changed = m.from != gripStart || m.to != gripEnd;
        grip = 0;
        if (changed) listener.onMoved();
    }

    private void move(double ms) {
        position = Math.max(0, Math.min(project.durationMs(), ms));
        listener.onScrub((long) position);
        invalidate();
    }

    @Override public void computeScroll() {
        if (scroller.computeScrollOffset()) { move(scroller.getCurrX() / pxPerMs); postInvalidateOnAnimation(); }
    }

    private float top() { return 14 * dp; }
    private float bottom() { return top() + 58 * dp; }
    private float rowTop(int row) { return bottom() + (6 + 28 * row) * dp + (row > open ? extra() : 0); }
    /** So viel hoeher ist die Zeile des gewaehlten Tons. */
    private float extra() { return (getResources().getConfiguration().screenHeightDp < 600 ? 60 : 92) * dp; }
    private float waveTop() { return rowTop(open) + 27 * dp; }
    private float waveBottom() { return rowTop(open) + 20 * dp + extra(); }
    private float level(double loud) { return (float) (waveBottom() - 5 * dp - loud * (waveBottom() - waveTop() - 16 * dp)); }
    private double loudAt(float y) { return (waveBottom() - 5 * dp - y) / (waveBottom() - waveTop() - 16 * dp); }
    private boolean inWave(MotionEvent e) { return open < Integer.MAX_VALUE && picked instanceof Project.Sound && e.getY() >= waveTop() && e.getY() < waveBottom() + 4 * dp; }
    private boolean shocks;
    private int[] jolt;
    /** Zeigt an, wo starke Erschuetterungen sind; die gewaehlte bekommt einen weissen Rahmen. */
    void shocks(boolean on, int[] chosen) { shocks = on; jolt = chosen; }

    /** Orange Zacken, bei sehr starken rot. Unter den Aufnahmen unten, im Schnitt oben, wo nichts anderes steht. */
    private void drawShocks(Canvas canvas, Project.Clip c, long begin, float t, float b) {
        float high = 12 * dp, top = raw ? b - high : t, tooth = 4 * dp;
        for (int[] r : Shocks.get(getContext(), c, () -> { invalidate(); listener.onShocks(); })) {
            if (r[1] <= c.startMs || r[0] >= c.endMs) continue;
            float a = x(begin + (Math.max(r[0], c.startMs) - c.startMs) / (double) c.speed), z = x(begin + (Math.min(r[1], c.endMs) - c.startMs) / (double) c.speed);
            if (z - a < 3 * tooth) { a = (a + z) / 2 - 1.5f * tooth; z = a + 3 * tooth; } // auch weit herausgezoomt noch zu sehen
            if (z < 0 || a > getWidth()) continue;
            paint.setColor(0xB0000000);
            canvas.drawRect(a, top, z, top + high, paint);
            paint.setColor(r[2] >= Shock.FIERCE ? 0xFFFF4A3D : 0xFFFF9A3D);
            paint.setStrokeWidth(1.8f * dp);
            int i = (int) Math.max(0, Math.floor((-a) / tooth));
            for (float x = a + i * tooth; x < Math.min(z, getWidth()); x += tooth, i++)
                canvas.drawLine(x, top + (i % 2 == 0 ? high - 2 * dp : 2 * dp), Math.min(z, x + tooth), top + (i % 2 == 0 ? 2 * dp : high - 2 * dp), paint);
            if (r == jolt) {
                paint.setColor(0xFFFFFFFF);
                paint.setStyle(Paint.Style.STROKE);
                canvas.drawRect(a - 2 * dp, top - 2 * dp, z + 2 * dp, top + high - dp, paint);
                paint.setStyle(Paint.Style.FILL);
            }
        }
    }

    /** Haelt das Ausrollen an. */
    void halt() { scroller.forceFinished(true); }

    /** Gewaehlter Punkt der Lautstaerke oder -1. */
    int point() { return point; }
    void forgetPoint() { point = -1; }
    private float x(double ms) { return (float) (getWidth() / 2f + (ms - position) * pxPerMs); }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), (int) (bottom() + (12 + 28 * (raw ? 0 : Math.max(1, rows))) * dp + (open < Integer.MAX_VALUE ? extra() : 0))); }

    private int gripAt(MotionEvent e, float a, float b, boolean body) {
        // Die Griffe liegen aussen, damit sie auch kurze Stuecke nicht verdecken
        if (e.getX() > a - 30 * dp && e.getX() < a + 4 * dp) return START;
        if (e.getX() > b - 4 * dp && e.getX() < b + 30 * dp) return END;
        return body && e.getX() >= a && e.getX() <= b ? BODY : 0;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (project.clips.isEmpty()) return false;
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN && markFrom < 0) {
            grip = 0;
            byLine = false;
            if (inWave(e)) gripWave(e);
            else if (picked instanceof Project.Mark) {
                long[] at = film((Project.Mark) picked);
                if (at != null && e.getY() > top() - 8 * dp && e.getY() < bottom() + 3 * dp) grip = gripAt(e, x(at[0]), x(at[1]), false);
                gripStart = ((Project.Mark) picked).from; gripEnd = ((Project.Mark) picked).to;
            } else if (!raw && selected >= 0 && selected < project.clips.size() && e.getY() > top() - 8 * dp && e.getY() < bottom() + 3 * dp) {
                grip = gripAt(e, x(project.startOf(selected)), x(project.startOf(selected + 1)), false);
                Project.Clip c = project.clips.get(selected);
                gripStart = c.startMs; gripEnd = c.endMs;
            } else if (picked != null) for (Bar b : bars) if (b.item == picked && e.getY() >= rowTop(b.row) - 4 * dp && e.getY() < rowTop(b.row) + 28 * dp) {
                grip = gripAt(e, x(from(picked)), x(to(picked)), true);
                gripAt = from(picked);
                gripEnd = to(picked);
                gripStart = picked instanceof Project.Sound ? ((Project.Sound) picked).startMs : 0;
            }
            if (grip != 0) {
                gripX = e.getX();
                gripPosition = position;
                scroller.forceFinished(true);
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
        }
        if (grip != 0) {
            boolean up = e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL;
            if (grip >= POINT) dragWave(e, up); else if (picked instanceof Project.Mark) dragMark(e, up); else if (selected >= 0) dragClip(e, up); else dragItem(e, up);
            invalidate();
            return true;
        }
        pinch.onTouchEvent(e);
        gestures.onTouchEvent(e);
        return true;
    }

    private void dragClip(MotionEvent e, boolean up) {
        Project.Clip c = project.clips.get(selected);
        long d = Math.round((e.getX() - gripX) / pxPerMs * c.speed), least = (long) (200 * c.speed);
        if (grip == START) {
            c.startMs = Math.max(0, Math.min(gripEnd - least, gripStart + d));
            position = gripPosition - (c.startMs - gripStart) / (double) c.speed; // das Ende bleibt stehen
        } else c.endMs = Math.min(c.sourceMs, Math.max(gripStart + least, gripEnd + d));
        if (!up) return;
        boolean changed = c.startMs != gripStart || c.endMs != gripEnd;
        // Danach steht die Vorschau auf dem neuen Anfang oder Ende
        position = grip == START ? project.startOf(selected) : Math.max(0, project.startOf(selected + 1) - 1);
        grip = 0;
        if (changed) listener.onTrimmed((long) position);
    }

    /** Rastet an Schnitten, Schlaegen, der Abspielposition und den Filmenden ein. */
    private long snap(long ms) {
        double reach = 7 * dp / pxPerMs, best = reach;
        long out = ms, at = 0;
        List<Long> points = new ArrayList<>();
        points.add(0L);
        points.add((long) position);
        for (Project.Clip c : project.clips) points.add(at += c.durationMs());
        if (picked != project.music && 60 * dp / pxPerMs < 4000) for (long b : project.beatsInFilm()) points.add(b);
        for (long p : points) if (Math.abs(p - ms) < best) { best = Math.abs(p - ms); out = p; }
        return out;
    }

    private void dragItem(MotionEvent e, boolean up) {
        long d = Math.round((e.getX() - gripX) / pxPerMs), film = project.durationMs(), length = gripEnd - gripAt;
        Project.Text t = picked instanceof Project.Text ? (Project.Text) picked : null;
        Project.Sound s = t == null ? (Project.Sound) picked : null;
        if (grip == BODY) {
            long at = snap(gripAt + d), end = snap(gripEnd + d);
            if (at == gripAt + d && end != gripEnd + d) at = end - length;
            at = Math.max(0, Math.min(film - 100, at));
            if (t != null) t.atMs = at; else s.atMs = at;
        } else if (grip == START) {
            long at = Math.max(0, Math.min(gripEnd - 200, snap(gripAt + d)));
            if (t != null) { t.atMs = at; t.durationMs = gripEnd - at; }
            else {
                long start = gripStart + Math.round((at - gripAt) * (double) s.speed);
                if (start < 0) { at = gripAt - Math.round(gripStart / (double) s.speed); start = 0; }
                if (start < s.sourceMs - 200) { s.atMs = at; s.startMs = start; if (s.durationMs >= 0) s.durationMs = gripEnd - at; }
            }
        } else {
            long end = Math.max(gripAt + 200, snap(gripEnd + d));
            if (t != null) t.durationMs = Math.min(film, end) - t.atMs;
            else if (s == project.music) s.durationMs = end >= film ? -1 : end - s.atMs;
            else s.durationMs = Math.min(end - s.atMs, (long) ((s.sourceMs - s.startMs) / s.speed));
        }
        if (!up) return;
        boolean changed = from(picked) != gripAt || to(picked) != gripEnd;
        if (grip == START && s != null) s.levels = Curve.shifted(s.levels, gripAt - s.atMs); // der Verlauf bleibt an seiner Stelle im Lied
        grip = 0;
        if (changed) listener.onMoved();
    }

    @Override protected void onDraw(Canvas canvas) {
        float t = top(), b = bottom();
        if (project.clips.isEmpty()) return;
        long at = 0;
        for (int i = 0; i < project.clips.size(); i++) {
            Project.Clip c = project.clips.get(i);
            long begin = at;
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
            for (Project.Mark m : project.marks) {
                if (!raw || !m.uri.equals(c.uri) || m.to <= c.startMs || m.from >= c.endMs) continue;
                float a = x(begin + (Math.max(m.from, c.startMs) - c.startMs) / (double) c.speed), z = x(begin + (Math.min(m.to, c.endMs) - c.startMs) / (double) c.speed);
                paint.setColor(m.wanted ? 0x5535C26A : 0xA0901818);
                canvas.drawRect(a, t, z, b, paint);
                paint.setColor(m.wanted ? 0xFF35C26A : 0xFFE5483D);
                canvas.drawRect(a, t, z, t + 5 * dp, paint);
                if (m.first) { paint.setColor(0x554FD1FF); canvas.drawRect(a, t, z, b, paint); paint.setColor(0xFF4FD1FF); canvas.drawRect(a, t, z, t + 5 * dp, paint); label(canvas, "Start", a, b); }
            }
            for (double[] p : c.points) {
                if (p[0] < c.startMs - 20 || p[0] > c.endMs) continue;
                float px = x(begin + Math.max(0, p[0] - c.startMs) / (double) c.speed), py = t + 14 * dp;
                paint.setColor(0xB0000000);
                canvas.drawCircle(px, py, 9 * dp, paint);
                paint.setColor(p[1] < 0 ? 0xFFB9BDC4 : 0xFF4FD1FF);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2 * dp);
                canvas.drawCircle(px, py, 6 * dp, paint);
                if (p[1] < 0) canvas.drawLine(px - 4 * dp, py + 4 * dp, px + 4 * dp, py - 4 * dp, paint);
                paint.setStyle(Paint.Style.FILL);
                if (p[1] >= 0) canvas.drawCircle(px, py, 2 * dp, paint);
            }
            if (shocks) drawShocks(canvas, c, begin, t, b);
            String mark = (c.speed != 1 ? speedLabel(c.speed) + "  " : "") + (c.volume == 0 ? "stumm" : "");
            if (!mark.trim().isEmpty()) label(canvas, mark.trim(), x0, b);
            canvas.restore();
            if (raw) label(canvas, c.name, Math.max(x0, 0), t + 22 * dp);
            if (i > 0 && c.transition != Project.CUT) {
                paint.setColor(getContext().getColor(R.color.accent));
                canvas.save();
                canvas.rotate(45, x0, (t + b) / 2);
                canvas.drawRect(x0 - 6 * dp, (t + b) / 2 - 6 * dp, x0 + 6 * dp, (t + b) / 2 + 6 * dp, paint);
                canvas.restore();
            }
        }
        for (Bar bar : bars) drawBar(canvas, bar);
        if (markFrom >= 0) {
            float a = x(Math.min(markFrom, position)), z = x(Math.max(markFrom, position));
            paint.setColor(0x66FFC24B);
            canvas.drawRect(a, t, z, b, paint);
            paint.setColor(getContext().getColor(R.color.accent));
            canvas.drawRect(x(markFrom) - dp, t - 6 * dp, x(markFrom) + dp, b + 4 * dp, paint);
        }
        if (selected >= 0 && selected < project.clips.size() && markFrom < 0) grips(canvas, x(project.startOf(selected)), x(project.startOf(selected + 1)), t, b);
        if (picked instanceof Project.Mark && film((Project.Mark) picked) != null) { long[] m = film((Project.Mark) picked); grips(canvas, x(m[0]), x(m[1]), t, b); }
        if (picked != null) for (Bar bar : bars) if (bar.item == picked) {
            if (bar.row == open) drawWave(canvas, (Project.Sound) picked);
            grips(canvas, x(from(picked)), x(to(picked)), rowTop(bar.row), rowTop(bar.row) + 24 * dp);
        }
        paint.setColor(0xFFFFFFFF);
        canvas.drawRect(getWidth() / 2f - dp, 4 * dp, getWidth() / 2f + dp, getHeight() - 4 * dp, paint);
    }

    private void label(Canvas canvas, String text, float x, float b) {
        paint.setTextSize(11 * dp);
        paint.setColor(0xB0000000);
        canvas.drawRect(x, b - 16 * dp, x + paint.measureText(text) + 10 * dp, b, paint);
        paint.setColor(0xFFFFFFFF);
        canvas.drawText(text, x + 6 * dp, b - 4 * dp, paint);
    }

    private void grips(Canvas canvas, float a, float z, float t, float b) {
        paint.setColor(getContext().getColor(R.color.accent));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3 * dp);
        canvas.drawRect(a, t, z, b, paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawRoundRect(a - 16 * dp, t - 1.5f * dp, a, b + 1.5f * dp, 5 * dp, 5 * dp, paint);
        canvas.drawRoundRect(z, t - 1.5f * dp, z + 16 * dp, b + 1.5f * dp, 5 * dp, 5 * dp, paint);
        paint.setColor(getContext().getColor(R.color.surface));
        float in = (b - t) / 3;
        canvas.drawRect(a - 9 * dp, t + in, a - 7 * dp, b - in, paint);
        canvas.drawRect(z + 7 * dp, t + in, z + 9 * dp, b - in, paint);
    }

    private void drawBar(Canvas canvas, Bar bar) {
        float x0 = x(from(bar.item)), x1 = x(to(bar.item)), y = rowTop(bar.row), h = 24 * dp;
        if (x1 < 0 || x0 > getWidth()) return;
        boolean text = bar.item instanceof Project.Text, music = bar.item == project.music;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(getContext().getColor(text ? R.color.lettering : music ? R.color.music : R.color.sound));
        canvas.drawRoundRect(x0, y, Math.max(x0 + 2 * dp, x1), y + h, 4 * dp, 4 * dp, paint);
        canvas.save();
        canvas.clipRect(x0, y, x1, y + h);
        Beats beats = music ? project.music.heard() : null;
        if (beats != null && beats.found()) {
            boolean dense = 60000 / beats.bpm * pxPerMs < 7 * dp;
            for (int i = 0; i < beats.times.length; i++) {
                float x = x(beats.times[i] - project.music.startMs + project.music.atMs);
                if (x < Math.max(0, x0) || x > Math.min(getWidth(), x1) || dense && !beats.isDownbeat(i)) continue;
                boolean one = beats.isDownbeat(i);
                paint.setColor(one ? 0xFFFFFFFF : 0x90FFFFFF);
                canvas.drawRect(x - dp / 2, y + (one ? 3 : 13) * dp, x + dp / 2, y + h - 3 * dp, paint);
            }
            for (long c : project.music.cutsHeard(project.music.loops() ? project.music.loopFrom : 0, project.music.loops() ? project.music.loopTo : 0, project.music.startMs + to(bar.item) - project.music.atMs)) {
                float x = x(c - project.music.startMs + project.music.atMs); // selbst markierte Schnittstellen
                if (x < Math.max(0, x0) || x > Math.min(getWidth(), x1)) continue;
                paint.setColor(getContext().getColor(R.color.accent));
                canvas.drawRect(x - 1.2f * dp, y, x + 1.2f * dp, y + h, paint);
                canvas.drawCircle(x, y + 5 * dp, 4 * dp, paint);
            }
        } else {
            String name = text ? ((Project.Text) bar.item).text.replace('\n', ' ') : ((Project.Sound) bar.item).name;
            paint.setColor(0xFFFFFFFF);
            paint.setTextSize(12 * dp);
            canvas.drawText(name, Math.max(x0, 0) + 8 * dp, y + 16 * dp, paint);
        }
        canvas.restore();
    }

    /** Was liegt unter dem Finger: ein Griff zum Blenden, ein Punkt oder die Linie? */
    private void gripWave(MotionEvent e) {
        Project.Sound s = (Project.Sound) picked;
        float a = x(from(s)), z = x(to(s)), x = e.getX(), y = e.getY();
        long length = to(s) - from(s);
        getParent().requestDisallowInterceptTouchEvent(true);
        double near = 24 * dp;
        int hit = -1;
        for (int i = 0; i < s.levels.size(); i++) {
            double[] p = s.levels.get(i);
            if (p[0] < 0 || p[0] > length) continue;
            double d = Math.hypot(x(s.atMs + p[0]) - x, level(Math.min(1, s.volume * p[1] / 10_000)) - y);
            if (d < near) { near = d; hit = i; }
        }
        if (hit >= 0) { grip = POINT; point = hit; }
        else if (y < waveTop() + 20 * dp && Math.abs(x - (a + Math.min(s.fadeIn, length / 2) * pxPerMs)) < 18 * dp) { grip = FADE_IN; gripStart = Math.min(s.fadeIn, length / 2); }
        else if (y < waveTop() + 20 * dp && Math.abs(x - (z - Math.min(s.fadeOut, length / 2) * pxPerMs)) < 18 * dp) { grip = FADE_OUT; gripStart = Math.min(s.fadeOut, length / 2); }
        else byLine = Math.abs(y - level(Math.min(1, s.volume * Curve.at(s.levels, position + (x - getWidth() / 2f) / pxPerMs - s.atMs) / 10_000))) < 22 * dp;
        gripX = x;
        gripY = y;
        dragged = false;
    }

    private void dragWave(MotionEvent e, boolean up) {
        Project.Sound s = (Project.Sound) picked;
        long length = to(s) - from(s);
        dragged |= Math.hypot(e.getX() - gripX, e.getY() - gripY) > 6 * dp;
        if (dragged) {
            double d = (e.getX() - gripX) / pxPerMs;
            if (grip == POINT && point < s.levels.size()) {
                if (s.volume == 0) { s.volume = 100; for (double[] p : s.levels) p[1] = 0; }
                Curve.move(s.levels, point, position + (e.getX() - getWidth() / 2f) / pxPerMs - s.atMs, loudAt(e.getY()) * 10_000 / s.volume, length, 10_000.0 / s.volume);
            } else if (grip == LINE) s.volume = (int) Math.max(0, Math.min(100, Math.round(gripStart + 100 * (loudAt(e.getY()) - loudAt(gripY)))));
            else if (grip == FADE_IN) s.fadeIn = (int) Math.max(0, Math.min(Math.min(5000, length / 2), Math.round((gripStart + d) / 100) * 100));
            else if (grip == FADE_OUT) s.fadeOut = (int) Math.max(0, Math.min(Math.min(5000, length / 2), Math.round((gripStart - d) / 100) * 100));
        }
        if (!up) return;
        grip = 0;
        if (dragged) listener.onMoved(); else listener.onPointed();
    }

    /** Der gewaehlte Ton als Kurve: hell, was zu hoeren ist, dunkel das Original. */
    private void drawWave(Canvas canvas, Project.Sound s) {
        float a = x(from(s)), z = x(to(s)), t = waveTop(), b = waveBottom(), left = Math.max(0, a), right = Math.min(getWidth(), z);
        if (right <= left) return;
        double length = to(s) - from(s);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(getContext().getColor(R.color.panel));
        canvas.drawRoundRect(a, t, z, b, 4 * dp, 4 * dp, paint);
        byte[] wave = Wave.get(getContext(), s.uri, this::invalidate);
        int tone = getContext().getColor(s == project.music ? R.color.music : R.color.sound);
        float middle = (t + b) / 2, half = (b - t) / 2 - 3 * dp, step = 2 * dp;
        if (wave != null && wave.length > 0) {
            // Auf dem Raster des Tons, damit die Balken beim Schieben nicht flimmern
            for (float x = a + (float) Math.floor((left - a) / step) * step; x < right; x += step) {
                double at = (x - a) / pxPerMs;
                if (at < 0 || at >= length) continue;
                int from = (int) (s.original(at) / Wave.STEP), n = (int) Math.max(1, step / pxPerMs * s.speed / Wave.STEP), top = 0;
                for (int i = from; i < Math.min(wave.length, from + n); i++) top = Math.max(top, wave[i] & 255);
                float full = Math.max(dp / 2, half * top / 255), now = full * (float) s.loud(at, length);
                paint.setColor(tone & 0x00FFFFFF | 0x80000000);
                canvas.drawRect(x, middle - full, x + 1.4f * dp, middle + full, paint);
                paint.setColor(0xFFC9D6E8);
                if (now > 0.3f) canvas.drawRect(x, middle - now, x + 1.4f * dp, middle + now, paint);
            }
        } else label(canvas, wave == null ? "Ton wird gelesen …" : "Dieser Ton lässt sich nicht darstellen", left + 4 * dp, b - 4 * dp);
        int accent = getContext().getColor(R.color.accent);
        paint.setColor(accent);
        paint.setStrokeWidth(2 * dp);
        float before = 0;
        for (float x = left; x <= right; x += step) {
            float y = level(s.loud(Math.max(0, Math.min(length, (x - a) / pxPerMs)), length));
            if (x > left) canvas.drawLine(x - step, before, x, y, paint);
            before = y;
        }
        for (boolean in : new boolean[] {true, false}) {
            float x = in ? a + (float) (Math.min(s.fadeIn, length / 2) * pxPerMs) : z - (float) (Math.min(s.fadeOut, length / 2) * pxPerMs);
            paint.setColor(grip == (in ? FADE_IN : FADE_OUT) ? accent : 0xFFFFFFFF);
            canvas.drawRect(x - 5 * dp, t, x + 5 * dp, t + 10 * dp, paint);
            if (grip == (in ? FADE_IN : FADE_OUT)) label(canvas, String.format(java.util.Locale.GERMAN, "%.1f s", (in ? s.fadeIn : s.fadeOut) / 1000f), Math.max(0, Math.min(getWidth() - 50 * dp, x + 8 * dp)), t + 18 * dp);
        }
        for (int i = 0; i < s.levels.size(); i++) {
            double[] p = s.levels.get(i);
            if (p[0] < 0 || p[0] > length) continue;
            float x = x(s.atMs + p[0]), y = level(Math.min(1, s.volume * p[1] / 10_000));
            paint.setColor(0xFF000000);
            canvas.drawCircle(x, y, 8 * dp, paint);
            paint.setColor(i == point ? 0xFFFFFFFF : accent);
            canvas.drawCircle(x, y, 6 * dp, paint);
            if (i == point) label(canvas, Math.round(s.volume * p[1] / 100) + " %", Math.max(0, Math.min(getWidth() - 50 * dp, x + 10 * dp)), Math.max(t + 17 * dp, y));
        }
        if (grip == LINE) label(canvas, "Lautstärke " + s.volume + " %", left + 4 * dp, b - 4 * dp);
    }

    private void drawThumbs(Canvas canvas, Project.Clip c, float x0, float x1, float t, float b) {
        float w = (b - t) * 16 / 9;
        // Abstand der Bilder im Original auf Zweierpotenzen runden, damit beim Zoomen nicht alles neu geladen wird
        long step = 1000;
        while (step < w / pxPerMs * c.speed) step *= 2;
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
