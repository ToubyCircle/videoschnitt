package de.videoschnitt;

import android.net.Uri;
import androidx.media3.common.C;
import androidx.media3.common.Effect;
import androidx.media3.common.MediaItem;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.GainProcessor;
import androidx.media3.common.audio.SonicAudioProcessor;
import androidx.media3.common.audio.SpeedProvider;
import androidx.media3.effect.FrameDropEffect;
import androidx.media3.effect.Presentation;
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
    private Film() {}

    /** Breite und Hoehe fuer die gewuenschte kurze Seite, beide gerade. */
    static int[] size(Project p, int shortSide) {
        int[] r = Project.RATIOS[p.format];
        int small = Math.min(r[0], r[1]);
        return new int[] {even(shortSide * r[0] / (double) small), even(shortSide * r[1] / (double) small)};
    }

    static double aspect(Project p) { return Project.RATIOS[p.format][0] / (double) Project.RATIOS[p.format][1]; }

    /** Seitenverhaeltnis der Ansicht: bei den Aufnahmen so breit wie das breiteste Kamerabild. */
    static double canvas(Project p, boolean whole) {
        double a = aspect(p);
        if (whole) for (Project.Clip c : p.clips) a = Math.max(a, c.ratio);
        return a;
    }

    /** Wie viel mehr als der Film quer und hoch zu sehen ist, damit das ganze Kamerabild hineinpasst. */
    static float[] whole(Project p, Project.Clip c) {
        double film = aspect(p), canvas = canvas(p, true);
        double[] s = Steadies.view(p, c).span(c.startMs, c.endMs, Steadies.fov(p, c));
        double high = Math.min(3.4, 1.06 * Math.max(Math.max(1, s[1]), Math.max(film, s[0]) / canvas));
        return new float[] {(float) (high * canvas / film), (float) high};
    }

    private static int even(double v) { return (int) Math.round(v / 2) * 2; }

    /** whole: Ansicht der Aufnahmen, alle Clips mit dem ganzen Kamerabild. overview: groesser als 1 zeigt um den Bildausschnitt herum auch, was abgeschnitten wird (nur fuer clip, nur Vorschau). */
    static Composition build(Project p, int shortSide, int maxFps, boolean export, boolean whole, float overview, Project.Clip shown) {
        int[] size = size(p, shortSide);
        if (whole) { double a = canvas(p, true); size = new int[] {even(shortSide * Math.max(1, a)), even(shortSide * Math.max(1, 1 / a))}; }
        long[] beats = p.beatsInFilm();
        TransitionEffect.Handoff enter = null;
        List<TransitionEffect.Handoff> all = new ArrayList<>();
        List<EditedMediaItem> videos = new ArrayList<>();
        long at = 0, film = p.durationMs(), fade = whole ? 0 : p.endingMs();
        EndingEffect ending = fade == 0 ? null : new EndingEffect(p.end(), (film - fade) * 1000, film * 1000);
        for (int i = 0; i < p.clips.size(); i++) {
            Project.Clip c = p.clips.get(i);
            int next = i + 1 < p.clips.size() ? p.clips.get(i + 1).transition : Project.CUT;
            TransitionEffect.Handoff leave = TransitionEffect.mixes(next) ? new TransitionEffect.Handoff() : null;
            if (leave != null) { leave.tail = tail(p, i, size, export); }
            videos.add(video(c, i == 0 ? Project.CUT : c.transition, next, at * 1000, size, p.fill, maxFps, export, whole ? Steadies.view(p, c) : Steadies.get(p, c), Steadies.fov(p, c), aspect(p), whole ? whole(p, c) : c == shown ? new float[] {overview, overview} : new float[] {1, 1}, !export && c == shown, p.texts, beats, enter, leave, at + c.durationMs() > film - fade ? ending : null, new long[] {at, film, fade}));
            enter = leave;
            at += c.durationMs();
        }
        List<EditedMediaItemSequence> tracks = new ArrayList<>();
        List<Project.Sound> heard = new ArrayList<>(p.sounds);
        if (p.music != null) heard.add(p.music);
        if (!whole) heard.addAll(typing(p));
        // Der Export rechnet den Ton getrennt, siehe audio()
        tracks.add(new EditedMediaItemSequence.Builder(export ? Collections.singleton(C.TRACK_TYPE_VIDEO) : new HashSet<>(Arrays.asList(C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_VIDEO))).addItems(videos).build());
        if (!export) addSounds(tracks, heard, at, fade, false);
        return new Composition.Builder(tracks).setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL).build();
    }

    /** Verzoegerung durch den AAC-Encoder in ms, gemessen am fertigen Film. */
    private static final long ENCODER = 30;

    /**
     * Der ganze Ton des Films fuer den Export, null bei einem stummen Film. Getrennt vom Bild, weil sich die Encoder fuer Ton und
     * Bild sonst gegenseitig aufhalten koennen. loud: Aufnahmen, die eine Tonspur haben.
     */
    static Composition audio(Project p, java.util.Set<String> loud) {
        List<EditedMediaItemSequence> tracks = new ArrayList<>();
        boolean any = false;
        EditedMediaItemSequence.Builder own = new EditedMediaItemSequence.Builder(Collections.singleton(C.TRACK_TYPE_AUDIO));
        long gap = 0, at = 0, film = p.durationMs(), fade = p.endingMs();
        for (Project.Clip c : p.clips) {
            long from = at;
            at += c.durationMs();
            if (c.volume <= 0 || !loud.contains(c.uri)) { gap += c.durationMs(); continue; }
            if (gap > 0) own.addGap(gap * 1000);
            gap = 0;
            any = true;
            List<AudioProcessor> audio = new ArrayList<>();
            if (c.speed != 1) { SonicAudioProcessor sonic = new SonicAudioProcessor(); sonic.setSpeed(c.speed); audio.add(sonic); }
            if (c.volume < 100 || fade > 0 && at > film - fade) audio.add(new GainProcessor(new Volume(c.volume, 0, 0, 0, 0, 0, false).until(film - from, fade)));
            own.addItem(new EditedMediaItem.Builder(item(c.uri, c.startMs, c.endMs)).setRemoveVideo(true).setDurationUs(c.sourceMs * 1000).setEffects(new Effects(audio, Collections.emptyList())).build());
        }
        if (any) { if (gap > 0) own.addGap(gap * 1000); tracks.add(own.build()); }
        List<Project.Sound> heard = new ArrayList<>(p.sounds);
        if (p.music != null) heard.add(p.music);
        heard.addAll(typing(p));
        addSounds(tracks, heard, film, fade, true);
        return tracks.isEmpty() ? null : new Composition.Builder(tracks).build();
    }

    /** Das Tippen zu allen Texten mit Schreibmaschine. */
    private static List<Project.Sound> typing(Project p) {
        List<Project.Sound> out = new ArrayList<>();
        for (Project.Text t : p.texts) {
            if (t.effect != Project.Text.TYPE || t.clatter <= 0 || t.text.trim().isEmpty()) continue;
            java.io.File f = Pcm.typing(t);
            if (f == null) continue;
            Project.Sound s = new Project.Sound();
            s.uri = Uri.fromFile(f).toString();
            s.name = "Tippen";
            s.sourceMs = Typing.lengthMs(f);
            s.startMs = Typing.LEAD;
            s.atMs = t.atMs;
            s.durationMs = Math.min(t.durationMs, s.sourceMs - s.startMs);
            s.volume = t.clatter;
            s.fadeOut = 60;
            out.add(s);
            android.util.Log.i("videoschnitt", "Tippen ab " + t.atMs + " ms, " + s.durationMs + " ms");
        }
        return out;
    }

    /** Verteilt die Toene auf moeglichst wenige Spuren, in denen sich nichts ueberschneidet; Luecken bleiben still. */
    private static void addSounds(List<EditedMediaItemSequence> tracks, List<Project.Sound> sounds, long filmMs, long fade, boolean export) {
        sounds.sort((x, y) -> Long.compare(x.atMs, y.atMs));
        List<EditedMediaItemSequence.Builder> rows = new ArrayList<>();
        List<Long> ends = new ArrayList<>();
        for (Project.Sound s : sounds) {
            long length = s.length(filmMs);
            if (s.volume <= 0 || length < 50) continue;
            int row = 0;
            while (row < rows.size() && ends.get(row) > s.atMs) row++;
            if (row == rows.size()) { rows.add(new EditedMediaItemSequence.Builder(Collections.singleton(C.TRACK_TYPE_AUDIO))); ends.add(0L); }
            EditedMediaItemSequence.Builder b = rows.get(row);
            long gap = s.atMs - ends.get(row), done = 0;
            java.io.File exact = Pcm.get(s.uri);
            String uri = exact == null ? s.uri : Uri.fromFile(exact).toString();
            long source = exact == null ? s.sourceMs : Pcm.durationMs(exact);
            // Der Encoder schiebt den Ton im fertigen Film etwas nach hinten; ein Lied setzt deshalb entsprechend spaeter ein
            long start = Math.max(0, Math.min(s.startMs + (export && s.beats != null && s.startMs > 0 ? ENCODER : 0), source - 200));
            if (exact != null) start = Grains.round(start);
            if (gap > 0) b.addGap(gap * 1000);
            long end = s.loops() && start < s.loopTo ? Math.min(source, s.loopTo) : source, again = end < source ? s.loopFrom : 0;
            while (done < length) {
                // Ist das Original zu kurz, beginnt es wieder von vorn, nach einem Taktschnitt auf einer Eins
                long part = Math.min(length - done, (long) ((end - start) / s.speed));
                if (part < 1) break;
                List<AudioProcessor> audio = new ArrayList<>();
                EditedMediaItem.Builder e = new EditedMediaItem.Builder(item(uri, start, Math.min(end, start + Math.round(part * (double) s.speed)))).setRemoveVideo(true).setDurationUs(source * 1000);
                if (s.speed != 1) {
                    if (export) { SonicAudioProcessor sonic = new SonicAudioProcessor(); sonic.setSpeed(s.speed); audio.add(sonic); } else e.setSpeed(new Speed(s.speed));
                }
                audio.add(new GainProcessor(new Volume(s.volume, done, length, s.fadeIn, s.fadeOut, export ? 0 : Math.round(start / (double) s.speed), !export).until(filmMs - s.atMs, fade).along(s.levels)));
                b.addItem(e.setEffects(new Effects(audio, Collections.emptyList())).build());
                done += part;
                start = again;
            }
            ends.set(row, s.atMs + done);
        }
        for (EditedMediaItemSequence.Builder b : rows) tracks.add(b.build());
    }

    /**
     * Quellen fuer Vorschau und Export. Bei MP3 mit wechselnder Bitrate ist die Lage einer Zeit in der Datei nur geschaetzt;
     * damit ein mitten im Stueck beginnendes Lied im Takt liegt, wird dort genau gezaehlt.
     */
    static androidx.media3.exoplayer.source.MediaSource.Factory sources(android.content.Context c) {
        return new androidx.media3.exoplayer.source.DefaultMediaSourceFactory(c, new Grains(new androidx.media3.extractor.DefaultExtractorsFactory()
                .setMp3ExtractorFlags(androidx.media3.extractor.mp3.Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)));
    }

    private static MediaItem item(String uri, long startMs, long endMs) {
        return new MediaItem.Builder().setUri(Uri.parse(uri)).setClippingConfiguration(
                new MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs).setEndPositionMs(endMs).build()).build();
    }

    /** Alle Stellen, an denen eine Aufnahme in einem Uebergang weiterlaeuft. */
    static List<Tail> tails(Project p, int shortSide, boolean export) {
        List<Tail> out = new ArrayList<>();
        int[] size = size(p, shortSide);
        for (int i = 0; i + 1 < p.clips.size(); i++) {
            Tail t = TransitionEffect.mixes(p.clips.get(i + 1).transition) ? tail(p, i, size, export) : null;
            if (t != null) out.add(t);
        }
        return out;
    }

    /** Was nach dem Clip im Original kommt, damit er im Uebergang weiterlaeuft; null, wenn da nichts ist oder es gesperrt wurde. */
    private static Tail tail(Project p, int i, int[] size, boolean export) {
        Project.Clip c = p.clips.get(i), next = p.clips.get(i + 1);
        long until = c.sourceMs;
        for (Project.Mark m : p.marks) if (!m.wanted && m.uri.equals(c.uri) && m.to > c.endMs) until = Math.min(until, Math.max(c.endMs, m.from));
        // Kurz danach beginnt schon der naechste Clip: nicht zeigen, was gleich noch einmal kommt
        if (next.uri.equals(c.uri) && next.startMs >= c.endMs) until = Math.min(until, next.startMs);
        if (until - c.endMs < 100 * c.speed) return null;
        Steady steady = Steadies.get(p, c);
        return new Tail(c.uri, c.endMs * 1000, (until - c.endMs) * 1000, c.speed, steady == null ? null : new SteadyEffect(steady, 0, 0, 1, size[0], size[1], Steadies.fov(p, c), c.edge, aspect(p), new float[] {1, 1}),
                c.grade.neutral() ? null : new GradeEffect(c.grade.copy(), false, true), p.fill, size[0], size[1], export);
    }

    private static EditedMediaItem video(Project.Clip c, int in, int out, long startUs, int[] size, boolean fill, int maxFps, boolean export, Steady steady, double fov, double aspect, float[] wide, boolean live, List<Project.Text> texts, long[] beats, TransitionEffect.Handoff enter, TransitionEffect.Handoff leave, EndingEffect ending, long[] fade) {
        long endUs = startUs + c.durationMs() * 1000;
        List<AudioProcessor> audio = new ArrayList<>();
        List<Effect> video = new ArrayList<>();
        EditedMediaItem.Builder b = new EditedMediaItem.Builder(item(c.uri, c.startMs, c.endMs)).setDurationUs(c.sourceMs * 1000);
        // Vor der Tempoaenderung stehen beim Export noch die Zeiten des Originals, in der Vorschau schon die des Films
        if (steady != null) video.add(new SteadyEffect(steady, startUs, c.startMs, export ? 1 : c.speed, size[0], size[1], fov, c.edge, aspect, wide));
        if (c.speed != 1) {
            if (export) {
                // setSpeed() rechnet beim Export den Versatz spaeterer Clips mit um, dieser hier nicht
                video.add(new SpeedChangeEffect(c.speed));
            } else b.setSpeed(new Speed(c.speed));
        }
        if (export) b.setRemoveAudio(true);
        else if (c.volume < 100 || ending != null) audio.add(new GainProcessor(new Volume(c.volume, 0, 0, 0, 0, Math.round(c.startMs / (double) c.speed), false).until(fade[1] - fade[0], fade[2])));
        if (export && c.fps * c.speed > maxFps * 1.2f) video.add(FrameDropEffect.createDefaultFrameDropEffect(maxFps));
        if (steady == null) video.add(Presentation.createForWidthAndHeight(size[0], size[1], fill ? Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP : Presentation.LAYOUT_SCALE_TO_FIT));
        // In der Vorschau hat der gewaehlte Clip den Schritt immer, damit die Regler ohne Neuladen wirken
        if (live || !c.grade.neutral()) video.add(new GradeEffect(export ? c.grade.copy() : c.grade, !export, wide[1] <= 1));
        if (in != Project.CUT || TransitionEffect.leads(out) || leave != null) video.add(new TransitionEffect(startUs, endUs, in, out, enter, leave));
        if (wide[1] <= 1) for (Project.Text t : texts)
            if (!t.text.trim().isEmpty() && t.atMs * 1000 < endUs && (t.atMs + t.durationMs) * 1000 > startUs) video.add(new TextEffect(t, beats, size[0], size[1]));
        if (ending != null && wide[1] <= 1) video.add(ending);
        return b.setEffects(new Effects(audio, video)).build();
    }

    private static final class Speed implements SpeedProvider {
        private final float speed;
        Speed(float speed) { this.speed = speed; }
        @Override public float getSpeed(long timeUs) { return speed; }
        @Override public long getNextSpeedChangeTimeUs(long timeUs) { return C.TIME_UNSET; }
    }

    /** Lautstaerke mit Ein- und Ausblenden; length 0 bedeutet durchgehend gleich. */
    private static final class Volume implements GainProcessor.GainProvider {
        private final float gain;
        private final long from, length, skipped;
        private final int in, out;
        private boolean note;
        private float film, fade;
        private double[][] levels = {};

        Volume along(List<double[]> points) { levels = points.toArray(new double[0][]); return this; }

        /** Mit dem Bild ausklingen: Der Film endet nach film ms, gerechnet ab dem Anfang dieses Tons, und wird in den letzten fade ms leiser. */
        Volume until(long film, long fade) { this.film = film; this.fade = fade; return this; }
        /** from: so viel des Tons lief schon vor diesem Stueck. skipped: Der Player der Vorschau zaehlt ab dem Anfang der Datei, der Export ab dem ersten gespielten Ton. */
        Volume(int percent, long from, long length, int in, int out, long skipped, boolean note) { this.skipped = skipped; this.note = note; gain = Math.min(0.999f, percent / 100f); this.from = from; this.length = length; this.in = in; this.out = out; }
        @Override public float getGainFactorAtSamplePosition(long position, int rate) {
            float t = Math.max(0, from + (float) (position * 1000.0 / rate - skipped)), g = fade > 0 ? Math.max(0, Math.min(1, (film - t) / fade)) : 1;
            if (length == 0) return gain * g;
            if (in > 0) g = Math.min(g, t / Math.min(in, length / 2f));
            if (out > 0) g = Math.min(g, (length - t) / Math.min(out, length / 2f));
            if (note) { note = false; android.util.Log.i("videoschnitt", "Ton ab " + Math.round(t) + " ms, uebersprungen " + skipped + ", Pegel " + Math.round(100 * Math.max(0, Math.min(1, g)))); }
            return Math.min(0.999f, gain * (levels.length == 0 ? 1 : (float) Curve.at(levels, t) / 100)) * Math.max(0, Math.min(1, g));
        }
        @Override public long isUnityUntil(long position, int rate) { return C.TIME_UNSET; } // nie genau 1
    }
}
