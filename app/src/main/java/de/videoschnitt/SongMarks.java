package de.videoschnitt;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.OverScroller;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Das Lied als Kurve zum Schieben und Zoomen; die gelben Linien sind Stellen, an denen geschnitten werden soll. Die weisse Linie in der Mitte ist die aktuelle Stelle. */
@SuppressLint("ViewConstructor")
final class SongMarks extends View {
    interface Listener {
        /** Von Hand an diese Stelle geschoben. */
        void onMoved(long ms);
        /** Andere Auswahl oder andere Stellen. */
        void onChanged();
    }

    private static final int GAP = 80; // dichter beieinander waere nur ein Flackern

    final List<Long> cuts;
    private final Project.Sound song;
    private final Listener listener;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private final OverScroller scroller;
    private final GestureDetector gestures;
    private final ScaleGestureDetector pinch;
    private double position, pxPerMs;
    private int selected = -1;

    SongMarks(Context c, Project.Sound song, Listener listener) {
        super(c);
        this.song = song;
        this.listener = listener;
        cuts = new ArrayList<>(song.cuts);
        dp = getResources().getDisplayMetrics().density;
        pxPerMs = 0.045 * dp;
        scroller = new OverScroller(c);
        setContentDescription("Lied als Kurve");
        pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) { pxPerMs = Math.max(0.003 * dp, Math.min(0.5 * dp, pxPerMs * d.getScaleFactor())); invalidate(); return true; }
        });
        gestures = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { scroller.forceFinished(true); return true; }
            @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) { if (!pinch.isInProgress()) slide(position + dx / pxPerMs); return true; }
            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                scroller.fling((int) (position * pxPerMs), 0, (int) -vx, 0, 0, (int) (song.sourceMs * pxPerMs), 0, 0);
                postInvalidateOnAnimation();
                return true;
            }
            @Override public boolean onSingleTapUp(MotionEvent e) {
                performClick();
                int hit = -1;
                double near = 22 * dp;
                for (int i = 0; i < cuts.size(); i++) { double d = Math.abs(x(cuts.get(i)) - e.getX()); if (d < near) { near = d; hit = i; } }
                if (hit >= 0) { select(hit == selected ? -1 : hit); return true; }
                selected = -1;
                slide(position + (e.getX() - getWidth() / 2f) / pxPerMs);
                listener.onChanged();
                return true;
            }
        });
        gestures.setIsLongpressEnabled(false);
    }

    private float x(double ms) { return (float) (getWidth() / 2f + (ms - position) * pxPerMs); }

    private void slide(double ms) {
        position = Math.max(0, Math.min(song.sourceMs, ms));
        listener.onMoved((long) position);
        invalidate();
    }

    long position() { return (long) position; }

    /** Beim Abspielen oder Spulen; ohne Rueckmeldung. */
    void position(long ms) { if (!scroller.isFinished()) scroller.forceFinished(true); position = Math.max(0, Math.min(song.sourceMs, ms)); invalidate(); }

    int selected() { return selected; }

    void select(int i) {
        selected = i >= 0 && i < cuts.size() ? i : -1;
        listener.onChanged();
        invalidate();
    }

    /** Setzt eine Stelle und waehlt sie; snap: auf den naechsten Schlag. false: dort ist schon eine. */
    boolean add(long ms, boolean snap) {
        ms = place(ms, snap);
        for (long c : cuts) if (Math.abs(c - ms) < GAP) return false;
        cuts.add(ms);
        Collections.sort(cuts);
        select(cuts.indexOf(ms));
        return true;
    }

    private long place(long ms, boolean snap) {
        if (snap && song.beats != null && song.beats.found()) ms = song.beats.times[song.beats.nearest(ms)];
        return Math.max(0, Math.min(song.sourceMs - 1, ms));
    }

    /** Verschiebt die gewaehlte Stelle um einen Schlag oder, ohne snap, um 20 ms. */
    void nudge(int by, boolean snap) {
        if (selected < 0) return;
        long now = cuts.get(selected), to = now + 20L * by;
        if (snap && song.beats != null && song.beats.found()) {
            long[] t = song.beats.times;
            int b = song.beats.nearest(now);
            if (by < 0 ? t[b] >= now - 5 : t[b] <= now + 5) b += by;
            to = t[Math.max(0, Math.min(t.length - 1, b))];
        }
        to = Math.max(0, Math.min(song.sourceMs - 1, to));
        for (int i = 0; i < cuts.size(); i++) if (i != selected && Math.abs(cuts.get(i) - to) < GAP) return;
        cuts.remove(selected);
        cuts.add(to);
        Collections.sort(cuts);
        position = to;
        listener.onMoved(to);
        select(cuts.indexOf(to));
    }

    void remove() {
        if (selected < 0) return;
        cuts.remove(selected);
        select(-1);
    }

    void clear() { cuts.clear(); select(-1); }

    @Override public boolean performClick() { return super.performClick(); }

    @Override public boolean onTouchEvent(MotionEvent e) {
        getParent().requestDisallowInterceptTouchEvent(true);
        pinch.onTouchEvent(e);
        gestures.onTouchEvent(e);
        return true;
    }

    @Override public void computeScroll() { if (scroller.computeScrollOffset()) { slide(scroller.getCurrX() / pxPerMs); postInvalidateOnAnimation(); } }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), (int) (120 * dp)); }

    @Override protected void onDraw(Canvas c) {
        float h = getHeight(), middle = h / 2, step = 2 * dp;
        float a = Math.max(0, x(0)), z = Math.min(getWidth(), x(song.sourceMs));
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(getContext().getColor(R.color.panel));
        c.drawRect(a, 0, z, h, paint);
        if (song.beats != null && song.beats.found()) {
            boolean dense = 60_000 / song.beats.bpm * pxPerMs < 7 * dp;
            for (int i = 0; i < song.beats.times.length; i++) {
                float x = x(song.beats.times[i]);
                boolean one = song.beats.isDownbeat(i);
                if (x < a || x > z || dense && !one) continue;
                paint.setColor(one ? 0x66FFFFFF : 0x28FFFFFF);
                c.drawRect(x - dp / 2, 0, x + dp / 2, h, paint);
            }
        }
        byte[] wave = Wave.get(getContext(), song.uri, this::invalidate);
        if (wave != null) {
            paint.setColor(0xFF58B7A4);
            for (float x = x(0) + (float) Math.ceil((a - x(0)) / step) * step; x < z; x += step) {
                int from = (int) ((x - x(0)) / pxPerMs / Wave.STEP), n = (int) Math.max(1, step / pxPerMs / Wave.STEP), top = 0;
                for (int i = Math.max(0, from); i < Math.min(wave.length, from + n); i++) top = Math.max(top, wave[i] & 255);
                float high = Math.max(dp / 2, (middle - 16 * dp) * top / 255);
                c.drawRect(x, middle - high, x + 1.4f * dp, middle + high, paint);
            }
        }
        for (int i = 0; i < cuts.size(); i++) {
            float x = x(cuts.get(i));
            if (x < -10 * dp || x > getWidth() + 10 * dp) continue;
            paint.setColor(i == selected ? 0xFFFFFFFF : getContext().getColor(R.color.accent));
            c.drawRect(x - dp, 0, x + dp, h, paint);
            c.drawCircle(x, 7 * dp, 7 * dp, paint);
            c.drawCircle(x, h - 7 * dp, 7 * dp, paint);
        }
        paint.setColor(0xFFFFFFFF);
        c.drawRect(getWidth() / 2f - dp, 0, getWidth() / 2f + dp, h, paint);
    }
}
