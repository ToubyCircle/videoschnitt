package de.videoschnitt;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Der Film: eine Reihe von Clips und ein Lied darunter. */
final class Project {
    static final String[] FORMATS = {"Quer 16:9", "Hoch 9:16", "Quadrat 1:1", "Klassisch 4:3"};
    static final int[][] RATIOS = {{16, 9}, {9, 16}, {1, 1}, {4, 3}};
    static final String[] FILTERS = {"Original", "Kräftig", "Warm", "Kühl", "Kino", "Heller", "Schwarz-Weiss"};
    static final String[] TRANSITIONS = {"Harter Schnitt", "Blitz", "Über Schwarz", "Zoom", "Drehung", "Schwenk seitlich", "Schwenk nach oben", "Bildstörung", "Rütteln", "Warmes Licht", "Unschärfe"};
    static final int CUT = 0, FLASH = 1, BLACK = 2, ZOOM = 3, SPIN = 4, WHIP = 5, WHIP_UP = 6, GLITCH = 7, SHAKE = 8, LIGHT = 9, BLUR = 10;
    static final String[] PLACES = {"Unten", "Mitte", "Oben"};

    static final class Clip {
        String uri, name;
        /** Laenge des Originals; start und end begrenzen den verwendeten Teil. */
        long sourceMs, startMs, endMs;
        float speed = 1, fps = 30;
        /** Lautstaerke des Originaltons in Prozent. */
        int volume = 100;
        int filter, transition;
        /** Vom Taktschnitt erzeugt, das Material dazu steht in Project.material. */
        boolean auto;
        /** Stabilisieren und Entzerren eingeschaltet, dazu die Einstellungen (siehe Steady.Settings). */
        boolean fix;
        int smooth = 50, horizon, straight = 100, zoomMode, mostZoom = 190, fov = 100, edge;
        /** Auslesedauer in Zehntelmillisekunden (-1: laut Kamera) und Zeitversatz in Millisekunden. */
        int readout = -1, offset;
        /** Leer, wenn das Objektiv aus dem Video kommt. */
        String lens = "", camera = "";
        /** Was die Datei mitbringt: Lagedaten, Objektivdaten, schon in der Kamera stabilisiert. */
        boolean motion, ownLens, inCamera, upright;
        double ratio = 16 / 9.0;

        long durationMs() { return Math.max(1, Math.round((endMs - startMs) / (double) speed)); }

        Clip copy() {
            try { return read(write()); } catch (JSONException e) { throw new IllegalStateException(e); }
        }

        JSONObject write() throws JSONException {
            return new JSONObject().put("uri", uri).put("name", name).put("source", sourceMs).put("start", startMs).put("end", endMs)
                    .put("speed", speed).put("fps", fps).put("volume", volume).put("filter", filter).put("transition", transition).put("auto", auto)
                    .put("fix", fix).put("smooth", smooth).put("horizon", horizon).put("straight", straight).put("zoomMode", zoomMode).put("mostZoom", mostZoom)
                    .put("fov", fov).put("edge", edge).put("readout", readout).put("offset", offset).put("upright", upright).put("lens", lens).put("camera", camera)
                    .put("motion", motion).put("ownLens", ownLens).put("inCamera", inCamera).put("ratio", ratio);
        }

        static Clip read(JSONObject o) throws JSONException {
            Clip c = new Clip();
            c.uri = o.getString("uri"); c.name = o.getString("name");
            c.sourceMs = o.getLong("source"); c.startMs = o.getLong("start"); c.endMs = o.getLong("end");
            c.speed = (float) o.getDouble("speed"); c.fps = (float) o.getDouble("fps"); c.volume = o.getInt("volume");
            c.filter = o.getInt("filter"); c.transition = o.getInt("transition");
            c.auto = o.getBoolean("auto");
            // Bis Version 1.4 gab es nur Stufen
            int level = o.optInt("steady"), look = o.optInt("look");
            c.fix = o.optBoolean("fix", level > 0 || look > 0);
            c.smooth = o.optInt("smooth", o.has("steady") ? new int[] {0, 25, 50, 80}[Math.max(0, Math.min(3, level))] : 50);
            c.straight = o.optInt("straight", o.has("look") ? new int[] {0, 100, 60}[Math.max(0, Math.min(2, look))] : 100);
            c.horizon = o.optInt("horizon"); c.zoomMode = o.optInt("zoomMode"); c.mostZoom = o.optInt("mostZoom", 190); c.fov = o.optInt("fov", 100);
            c.edge = o.optInt("edge"); c.readout = o.optInt("readout", -1); c.offset = o.optInt("offset"); c.upright = o.optBoolean("upright", o.optString("camera").startsWith("DJI"));
            c.lens = o.optString("lens"); c.camera = o.optString("camera");
            c.motion = o.optBoolean("motion"); c.ownLens = o.optBoolean("ownLens"); c.inCamera = o.optBoolean("inCamera"); c.ratio = o.optDouble("ratio", 16 / 9.0);
            return c;
        }
    }

    /** Ein Text auf seiner eigenen Spur; Zeiten in Filmzeit. */
    static final class Text {
        static final String[] EFFECTS = {"Ohne", "Einblenden", "Schreibmaschine", "Aufspringen", "Durchfliegen", "Im Takt pulsieren", "Störbild",
            "Video im Text", "In den Buchstaben zoomen", "Aus dem Buchstaben zoomen"};
        static final int PLAIN = 0, FADE = 1, TYPE = 2, POP = 3, FLY = 4, PULSE = 5, GLITCH = 6, CUTOUT = 7, ZOOM_IN = 8, ZOOM_OUT = 9;
        static final String[] FONTS = {"Normal", "Fett", "Schmal", "Mit Serifen", "Schreibmaschine", "Handschrift"};
        static final String[] COLOUR_NAMES = {"Weiss", "Schwarz", "Gelb", "Orange", "Rot", "Pink", "Blau", "Türkis", "Grün"};
        static final int[] COLOURS = {0xFFFFFF, 0x000000, 0xFFD23F, 0xFF8A1F, 0xE5322D, 0xFF4FA3, 0x2F6BFF, 0x35D0C0, 0x4CC552};
        String text = "";
        long atMs, durationMs = 3000;
        /** Folgt dem Theme des Films; title: vom Taktschnitt gesetzt. */
        boolean themed = true, title;
        int effect = FADE, place, font, colour, size = 100, letter;

        /** Das Video ist nur in den Buchstaben zu sehen, die Farbe fuellt den Rest. */
        boolean cutout() { return effect >= CUTOUT; }

        JSONObject write() throws JSONException {
            return new JSONObject().put("text", text).put("at", atMs).put("length", durationMs).put("effect", effect).put("place", place)
                    .put("font", font).put("colour", colour).put("size", size).put("letter", letter).put("themed", themed).put("title", title);
        }

        static Text read(JSONObject o) throws JSONException {
            Text t = new Text();
            t.text = o.getString("text"); t.atMs = o.getLong("at"); t.durationMs = o.getLong("length");
            t.effect = o.optInt("effect"); t.place = o.optInt("place"); t.font = o.optInt("font");
            t.colour = Math.max(0, Math.min(COLOURS.length - 1, o.optInt("colour"))); t.size = o.optInt("size", 100); t.letter = o.optInt("letter");
            t.themed = o.optBoolean("themed"); t.title = o.optBoolean("title");
            return t;
        }
    }

    /** Markierter Bereich eines Originalvideos: muss in den Taktschnitt oder ist dafuer gesperrt. */
    static final class Mark {
        final String uri;
        final long from, to;
        final boolean wanted;
        Mark(String uri, long from, long to, boolean wanted) { this.uri = uri; this.from = from; this.to = to; this.wanted = wanted; }
    }

    /** Musik oder ein anderer Ton auf eigener Spur. */
    static final class Sound {
        String uri, name;
        /** Laenge des Originals und Stelle darin, ab der gespielt wird. */
        long sourceMs, startMs;
        /** Beginn im Film und Dauer; -1: bis zum Ende des Films, bei Bedarf von vorn. */
        long atMs, durationMs = -1;
        int volume = 100, fadeIn, fadeOut = 2000;
        float speed = 1;
        /** null, solange der Takt noch nicht gesucht wurde. */
        Beats beats;

        long length(long film) { return Math.max(0, durationMs < 0 ? film - atMs : Math.min(durationMs, film - atMs)); }

        JSONObject write() throws JSONException {
            JSONObject m = new JSONObject().put("uri", uri).put("name", name).put("source", sourceMs).put("start", startMs).put("volume", volume)
                    .put("at", atMs).put("length", durationMs).put("in", fadeIn).put("out", fadeOut).put("speed", speed);
            if (beats != null) {
                JSONArray times = new JSONArray(), energy = new JSONArray();
                for (long t : beats.times) times.put(t);
                for (float e : beats.energy) energy.put(Math.round(e * 100));
                m.put("times", times).put("energy", energy).put("one", beats.firstDownbeat).put("bpm", beats.bpm);
            }
            return m;
        }

        static Sound read(JSONObject m) throws JSONException {
            Sound s = new Sound();
            s.uri = m.getString("uri"); s.name = m.getString("name");
            s.sourceMs = m.getLong("source"); s.startMs = m.getLong("start"); s.volume = m.getInt("volume");
            s.atMs = m.optLong("at"); s.durationMs = m.optLong("length", -1); s.fadeIn = m.optInt("in"); s.fadeOut = m.optInt("out", 2000);
            s.speed = (float) m.optDouble("speed", 1);
            JSONArray t = m.optJSONArray("times");
            if (t != null) {
                long[] times = new long[t.length()];
                float[] energy = new float[t.length()];
                for (int i = 0; i < times.length; i++) { times[i] = t.getLong(i); energy[i] = m.getJSONArray("energy").getInt(i) / 100f; }
                s.beats = new Beats(times, energy, m.getInt("one"), m.getDouble("bpm"));
            }
            return s;
        }
    }

    final List<Clip> clips = new ArrayList<>();
    final List<Clip> material = new ArrayList<>();
    final List<Mark> marks = new ArrayList<>();
    /** Theme fuer Uebergaenge und Titel, siehe Theme. */
    int theme;
    final List<Text> texts = new ArrayList<>();
    /** Weitere Toene; die Musik mit dem Takt steht getrennt davon. */
    final List<Sound> sounds = new ArrayList<>();
    Sound music;
    int format;
    /** true: Rand abschneiden, damit das Bild gefuellt ist; false: schwarze Balken. */
    boolean fill = true;

    long durationMs() {
        long sum = 0;
        for (Clip c : clips) sum += c.durationMs();
        return sum;
    }

    long startOf(int index) {
        long sum = 0;
        for (int i = 0; i < index; i++) sum += clips.get(i).durationMs();
        return sum;
    }

    int clipAt(long ms) {
        long at = 0;
        for (int i = 0; i < clips.size(); i++) {
            at += clips.get(i).durationMs();
            if (ms < at) return i;
        }
        return clips.size() - 1;
    }

    String write() {
        try {
            JSONObject o = new JSONObject().put("clips", list(clips)).put("material", list(material)).put("format", format).put("fill", fill);
            JSONArray t = new JSONArray(), n = new JSONArray();
            for (Text x : texts) t.put(x.write());
            for (Sound x : sounds) n.put(x.write());
            JSONArray k = new JSONArray();
            for (Mark x : marks) k.put(new JSONObject().put("uri", x.uri).put("from", x.from).put("to", x.to).put("wanted", x.wanted));
            o.put("marks", k).put("theme", theme).put("texts", t).put("sounds", n);
            if (music != null) o.put("music", music.write());
            return o.toString();
        } catch (JSONException e) { throw new IllegalStateException(e); }
    }

    private static JSONArray list(List<Clip> clips) throws JSONException {
        JSONArray a = new JSONArray();
        for (Clip c : clips) a.put(c.write());
        return a;
    }

    static Project read(String json) throws JSONException {
        JSONObject o = new JSONObject(json);
        Project p = new Project();
        for (int i = 0; i < o.getJSONArray("clips").length(); i++) p.clips.add(Clip.read(o.getJSONArray("clips").getJSONObject(i)));
        for (int i = 0; i < o.getJSONArray("material").length(); i++) p.material.add(Clip.read(o.getJSONArray("material").getJSONObject(i)));
        p.format = o.getInt("format");
        p.fill = o.getBoolean("fill");
        JSONObject m = o.optJSONObject("music");
        if (m != null) p.music = Sound.read(m);
        p.theme = o.optInt("theme");
        JSONArray k = o.optJSONArray("marks");
        if (k != null) for (int i = 0; i < k.length(); i++) { JSONObject x = k.getJSONObject(i); p.marks.add(new Mark(x.getString("uri"), x.getLong("from"), x.getLong("to"), x.getBoolean("wanted"))); }
        JSONArray t = o.optJSONArray("texts"), n = o.optJSONArray("sounds");
        if (t != null) for (int i = 0; i < t.length(); i++) p.texts.add(Text.read(t.getJSONObject(i)));
        if (n != null) for (int i = 0; i < n.length(); i++) p.sounds.add(Sound.read(n.getJSONObject(i)));
        // Bis Version 1.5 gehoerte der Text zum Clip
        if (t == null) for (int i = 0; i < p.clips.size(); i++) {
            JSONObject c = o.getJSONArray("clips").getJSONObject(i);
            if (c.optString("text").trim().isEmpty()) continue;
            Text x = new Text();
            x.text = c.optString("text"); x.place = c.optInt("place"); x.effect = Text.PLAIN;
            x.atMs = p.startOf(i); x.durationMs = p.clips.get(i).durationMs();
            p.texts.add(x);
        }
        return p;
    }

    /** Markiert den Filmbereich a bis b in den Originalen; wanted null loescht dort die Markierung. */
    void mark(long a, long b, Boolean wanted) {
        long at = 0;
        for (Clip c : clips) {
            long end = at + c.durationMs();
            if (end > a && at < b) {
                long from = c.startMs + Math.round(Math.max(0, a - at) * (double) c.speed), to = Math.min(c.endMs, c.startMs + Math.round((Math.min(b, end) - at) * (double) c.speed));
                List<Mark> kept = new ArrayList<>();
                List<long[]> same = new ArrayList<>();
                if (wanted != null) same.add(new long[] {from, to});
                for (Mark m : marks) {
                    if (!m.uri.equals(c.uri)) { kept.add(m); continue; }
                    List<long[]> rest = AutoCut.without(m.from, m.to, java.util.Collections.singletonList(new long[] {from, to}));
                    if (wanted != null && m.wanted == wanted) same.addAll(rest); else for (long[] r : rest) kept.add(new Mark(c.uri, r[0], r[1], m.wanted));
                }
                for (long[] r : AutoCut.merge(same)) kept.add(new Mark(c.uri, r[0], r[1], wanted));
                marks.clear();
                marks.addAll(kept);
            }
            at = end;
        }
    }

    /** Schlaege der Musik in Filmzeit. */
    long[] beatsInFilm() {
        if (music == null || music.beats == null || !music.beats.found()) return new long[0];
        long end = music.atMs + music.length(durationMs()), shift = music.atMs - music.startMs;
        java.util.stream.LongStream.Builder out = java.util.stream.LongStream.builder();
        for (long b : music.beats.times) if (b + shift >= music.atMs && b + shift < end) out.add(b + shift);
        return out.build().toArray();
    }

    private static File file(Context c) { return new File(c.getFilesDir(), "projekt.json"); }

    static void save(Context c, String json) {
        File part = new File(c.getFilesDir(), "projekt.neu");
        try (FileOutputStream out = new FileOutputStream(part)) {
            out.write(json.getBytes(StandardCharsets.UTF_8));
        } catch (java.io.IOException e) { android.util.Log.w("videoschnitt", "Speichern", e); return; }
        if (!part.renameTo(file(c))) android.util.Log.w("videoschnitt", "Speichern: Umbenennen fehlgeschlagen");
    }

    static Project load(Context c) {
        try {
            if (file(c).exists()) return read(new String(Files.readAllBytes(file(c).toPath()), StandardCharsets.UTF_8));
        } catch (Exception e) { android.util.Log.w("videoschnitt", "Laden", e); }
        return new Project();
    }
}
