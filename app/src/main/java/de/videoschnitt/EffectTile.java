package de.videoschnitt;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

/** Kleine Vorschau eines Filters oder laufend wiederholter Uebergaenge mit Bildern aus dem eigenen Film. */
public class EffectTile extends View {
    private static final long REST = 500; // so lange steht das Bild vor und nach dem Uebergang still
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG), frame = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect src = new Rect();
    private final RectF dst = new RectF();
    private final Bitmap still;
    private final Bitmap[][] moving;
    private final boolean chosen;
    private final float dp;

    /** moving: Bildfolgen, die nacheinander laufen, oder null fuer das stehende Bild mit Filter. */
    EffectTile(Context c, Bitmap still, Bitmap[][] moving, int filter, boolean chosen) {
        super(c);
        this.still = still; this.moving = moving; this.chosen = chosen;
        dp = getResources().getDisplayMetrics().density;
        if (filter != 0) {
            float[] m = Film.filter(filter);
            paint.setColorFilter(new ColorMatrixColorFilter(new ColorMatrix(new float[] {
                m[0], m[4], m[8], 0, 255 * m[12], m[1], m[5], m[9], 0, 255 * m[13], m[2], m[6], m[10], 0, 255 * m[14], 0, 0, 0, 1, 0})));
        }
    }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension((int) (112 * dp), (int) (63 * dp)); }

    @Override protected void onDraw(Canvas canvas) {
        canvas.drawColor(getContext().getColor(R.color.panel));
        Bitmap b = still;
        if (moving != null && moving.length > 0) {
            long run = (TransitionEffect.moment(TransitionEffect.FRAMES - 1) - TransitionEffect.moment(0)) / 1000, cycle = run + 2 * REST, now = SystemClock.uptimeMillis();
            long t = Math.max(0, Math.min(run, now % cycle - REST));
            b = moving[(int) (now / cycle % moving.length)][(int) (t * (TransitionEffect.FRAMES - 1) / run)];
            if (isShown()) postInvalidateDelayed(33);
        }
        if (b != null) {
            float s = Math.max(getWidth() / (float) b.getWidth(), getHeight() / (float) b.getHeight());
            int w = Math.round(getWidth() / s), h = Math.round(getHeight() / s);
            src.set((b.getWidth() - w) / 2, (b.getHeight() - h) / 2, (b.getWidth() + w) / 2, (b.getHeight() + h) / 2);
            dst.set(0, 0, getWidth(), getHeight());
            canvas.drawBitmap(b, src, dst, paint);
        }
        frame.setStyle(Paint.Style.STROKE);
        frame.setStrokeWidth((chosen ? 3 : 1) * dp);
        frame.setColor(getContext().getColor(chosen ? R.color.accent : R.color.panel));
        canvas.drawRect(dp, dp, getWidth() - dp, getHeight() - dp, frame);
    }

    @Override protected void onVisibilityChanged(View changed, int visibility) { super.onVisibilityChanged(changed, visibility); if (visibility == VISIBLE) invalidate(); }
}
