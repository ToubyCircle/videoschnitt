package de.videoschnitt;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import androidx.media3.common.C;
import androidx.media3.common.Effect;
import androidx.media3.common.MediaItem;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.GainProcessor;
import androidx.media3.common.audio.SonicAudioProcessor;
import androidx.media3.common.audio.SpeedProvider;
import androidx.media3.effect.BitmapOverlay;
import androidx.media3.effect.FrameDropEffect;
import androidx.media3.effect.MatrixTransformation;
import androidx.media3.effect.OverlayEffect;
import androidx.media3.effect.Presentation;
import androidx.media3.effect.RgbMatrix;
import androidx.media3.effect.SpeedChangeEffect;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.EditedMediaItemSequence;
import androidx.media3.transformer.Effects;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

/** Uebersetzt das Projekt in eine Media3-Komposition, fuer Vorschau und Export gleich. */
final class Film {
    private static final long FADE_MS = 2000;

    private Film() {}

    /** Breite und Hoehe fuer die gewuenschte kurze Seite, beide gerade. */
    static int[] size(Project p, int shortSide) {
        int[] r = Project.RATIOS[p.format];
        int small = Math.min(r[0], r[1]);
        return new int[] {even(shortSide * r[0] / (double) small), even(shortSide * r[1] / (double) small)};
    }

    private static int even(double v) { return (int) Math.round(v / 2) * 2; }

    /** overview: groesser als 1 zeigt um den Bildausschnitt herum auch, was abgeschnitten wird (nur fuer clip, nur Vorschau). */
    static Composition build(Project p, int shortSide, int maxFps, boolean export, float overview, Project.Clip shown) {
        int[] size = size(p, shortSide);
        List<EditedMediaItem> videos = new ArrayList<>();
        long at = 0;
        for (int i = 0; i < p.clips.size(); i++) {
            Project.Clip c = p.clips.get(i);
            int next = i + 1 < p.clips.size() ? p.clips.get(i + 1).transition : Project.CUT;
            videos.add(video(c, i == 0 ? Project.CUT : c.transition, next, at * 1000, size, p.fill, maxFps, export, Steadies.get(p, c), c == shown ? overview : 1));
            at += c.durationMs();
        }
        List<EditedMediaItemSequence> tracks = new ArrayList<>();
        tracks.add(new EditedMediaItemSequence.Builder(new HashSet<>(Arrays.asList(C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_VIDEO))).addItems(videos).build());
        if (p.music != null && p.music.volume > 0) {
            EditedMediaItemSequence.Builder b = new EditedMediaItemSequence.Builder(Collections.singleton(C.TRACK_TYPE_AUDIO));
            long left = at, start = Math.min(p.music.startMs, p.music.sourceMs - 500);
            while (left > 0) {
                // Ist das Lied zu kurz, beginnt es wieder von vorn
                long part = Math.min(left, p.music.sourceMs - start);
                left -= part;
                Volume volume = new Volume(p.music.volume, left == 0 ? part : -1);
                b.addItem(new EditedMediaItem.Builder(item(p.music.uri, start, start + part)).setRemoveVideo(true)
                        .setDurationUs(p.music.sourceMs * 1000)
                        .setEffects(new Effects(Collections.singletonList(new GainProcessor(volume)), Collections.emptyList())).build());
                start = 0;
            }
            tracks.add(b.build());
        }
        return new Composition.Builder(tracks).setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL).build();
    }

    private static MediaItem item(String uri, long startMs, long endMs) {
        return new MediaItem.Builder().setUri(Uri.parse(uri)).setClippingConfiguration(
                new MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs).setEndPositionMs(endMs).build()).build();
    }

    private static EditedMediaItem video(Project.Clip c, int in, int out, long startUs, int[] size, boolean fill, int maxFps, boolean export, Steady steady, float overview) {
        long endUs = startUs + c.durationMs() * 1000;
        List<AudioProcessor> audio = new ArrayList<>();
        List<Effect> video = new ArrayList<>();
        EditedMediaItem.Builder b = new EditedMediaItem.Builder(item(c.uri, c.startMs, c.endMs)).setDurationUs(c.sourceMs * 1000);
        // Vor der Tempoaenderung stehen beim Export noch die Zeiten des Originals, in der Vorschau schon die des Films
        if (steady != null) video.add(new SteadyEffect(steady, startUs, c.startMs, export ? 1 : c.speed, size[0], size[1], c.fov, c.edge, overview));
        if (c.speed != 1) {
            if (export) {
                // setSpeed() rechnet beim Export den Versatz spaeterer Clips mit um, diese beiden nicht
                SonicAudioProcessor sonic = new SonicAudioProcessor();
                sonic.setSpeed(c.speed);
                audio.add(sonic);
                video.add(new SpeedChangeEffect(c.speed));
            } else b.setSpeed(new Speed(c.speed));
        }
        if (c.volume < 100) audio.add(new GainProcessor(new Volume(c.volume, -1)));
        if (export && c.fps * c.speed > maxFps * 1.2f) video.add(FrameDropEffect.createDefaultFrameDropEffect(maxFps));
        if (steady == null) video.add(Presentation.createForWidthAndHeight(size[0], size[1], fill ? Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP : Presentation.LAYOUT_SCALE_TO_FIT));
        if (c.filter != 0) {
            float[] m = filter(c.filter);
            video.add((RgbMatrix) (t, hdr) -> m);
        }
        if (moves(in) || moves(out)) video.add((MatrixTransformation) t -> move(t, startUs, endUs, in, out, size[0] / (float) size[1]));
        if (!c.text.trim().isEmpty() && overview <= 1)
            video.add(new OverlayEffect(Collections.singletonList(BitmapOverlay.createStaticBitmapOverlay(text(c.text.trim(), c.place, size[0], size[1])))));
        if (in == Project.FLASH || in == Project.BLACK || out == Project.BLACK) video.add((RgbMatrix) (t, hdr) -> fade(t, startUs, endUs, in, out));
        return b.setEffects(new Effects(audio, video)).build();
    }

    private static boolean moves(int transition) { return transition == Project.ZOOM || transition == Project.SPIN; }

    /** 1 direkt am Schnitt, 0 ab der angegebenen Entfernung davon; hoechstens ein Drittel des Clips. */
    private static float near(long distanceUs, long rangeUs, long clipUs) {
        float range = Math.min(rangeUs, clipUs / 3f);
        float x = Math.max(0, Math.min(1, 1 - distanceUs / range));
        return x * x * (3 - 2 * x);
    }

    private static Matrix move(long t, long start, long end, int in, int out, float aspect) {
        float head = moves(in) ? near(t - start, 300_000, end - start) : 0, tail = moves(out) ? near(end - t, 200_000, end - start) : 0;
        boolean first = head >= tail;
        float k = first ? head : tail;
        Matrix m = new Matrix();
        if (k <= 0) return m;
        boolean spin = (first ? in : out) == Project.SPIN;
        m.postScale(aspect, 1);
        // Beim Drehen muss staerker vergroessert werden, sonst sind die Ecken zu sehen
        if (spin) m.postRotate((first ? 1 : -1) * 25 * k);
        float zoom = 1 + (spin ? 0.9f : 0.5f) * k;
        m.postScale(zoom, zoom);
        m.postScale(1 / aspect, 1);
        return m;
    }

    private static float[] fade(long t, long start, long end, int in, int out) {
        float white = in == Project.FLASH ? 0.9f * near(t - start, 350_000, end - start) : 0;
        float black = Math.max(in == Project.BLACK ? near(t - start, 350_000, end - start) : 0, out == Project.BLACK ? near(end - t, 350_000, end - start) : 0);
        float k = (1 - white) * (1 - black);
        return new float[] {k, 0, 0, 0, 0, k, 0, 0, 0, 0, k, 0, white, white, white, 1};
    }

    /** Farbmatrix, spaltenweise. */
    static float[] filter(int filter) {
        switch (filter) {
            case 1: return colour(1.35f, 1.12f, 0, 1, 1, 1);
            case 2: return colour(1.1f, 1.03f, 0, 1.1f, 1.01f, 0.87f);
            case 3: return colour(1.05f, 1.03f, 0, 0.9f, 1, 1.12f);
            case 4: return colour(0.85f, 1.2f, -0.02f, 1.05f, 1, 0.95f);
            case 5: return colour(1.1f, 1.1f, 0.1f, 1, 1, 1);
            case 6: return colour(0, 1.15f, 0, 1, 1, 1);
            default: return colour(1, 1, 0, 1, 1, 1);
        }
    }

    private static float[] colour(float saturation, float contrast, float lift, float r, float g, float b) {
        float[] weight = {0.213f, 0.715f, 0.072f}, gain = {r, g, b}, m = new float[16];
        for (int out = 0; out < 3; out++) {
            for (int in = 0; in < 3; in++)
                m[in * 4 + out] = gain[out] * contrast * (weight[in] * (1 - saturation) + (in == out ? saturation : 0));
            m[12 + out] = 0.5f * (1 - contrast) + lift;
        }
        m[15] = 1;
        return m;
    }

    static Bitmap text(String text, int place, int w, int h) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(b);
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        paint.setColor(Color.WHITE);
        float size = Math.min(w, h) * (place == 1 ? 0.12f : 0.08f);
        StaticLayout layout;
        do {
            paint.setTextSize(size);
            paint.setShadowLayer(size * 0.15f, 0, size * 0.04f, 0xCC000000);
            layout = StaticLayout.Builder.obtain(text, 0, text.length(), paint, (int) (w * 0.88f)).setAlignment(Layout.Alignment.ALIGN_CENTER).build();
            size *= 0.85f;
        } while (layout.getHeight() > h * 0.8f && size > 8);
        float free = h - layout.getHeight();
        canvas.translate(w * 0.06f, place == 1 ? free / 2 : place == 2 ? free * 0.08f : free * 0.92f);
        layout.draw(canvas);
        return b;
    }

    private static final class Speed implements SpeedProvider {
        private final float speed;
        Speed(float speed) { this.speed = speed; }
        @Override public float getSpeed(long timeUs) { return speed; }
        @Override public long getNextSpeedChangeTimeUs(long timeUs) { return C.TIME_UNSET; }
    }

    /** Feste Lautstaerke, auf Wunsch am Ende ausgeblendet. */
    private static final class Volume implements GainProcessor.GainProvider {
        private final float gain;
        private final long endMs;
        Volume(int percent, long endMs) { gain = Math.min(0.999f, percent / 100f); this.endMs = endMs; }
        @Override public float getGainFactorAtSamplePosition(long position, int rate) {
            if (endMs < 0) return gain;
            float left = endMs - position * 1000f / rate, range = Math.min(FADE_MS, endMs / 3f);
            return gain * Math.max(0, Math.min(1, left / range));
        }
        @Override public long isUnityUntil(long position, int rate) { return C.TIME_UNSET; } // nie genau 1
    }
}
