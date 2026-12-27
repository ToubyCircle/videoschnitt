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
    static final String[] TRANSITIONS = {"Harter Schnitt", "Blitz", "Über Schwarz", "Zoom", "Drehung"};
    static final int CUT = 0, FLASH = 1, BLACK = 2, ZOOM = 3, SPIN = 4;
    static final String[] PLACES = {"Unten", "Mitte", "Oben"};

    static final class Clip {
        String uri, name;
        /** Laenge des Originals; start und end begrenzen den verwendeten Teil. */
        long sourceMs, startMs, endMs;
        float speed = 1, fps = 30;
        /** Lautstaerke des Originaltons in Prozent. */
        int volume = 100;
        int filter, transition, place;
        String text = "";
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
                    .put("speed", speed).put("fps", fps).put("volume", volume).put("filter", filter).put("transition", transition)
                    .put("place", place).put("text", text).put("auto", auto)
                    .put("fix", fix).put("smooth", smooth).put("horizon", horizon).put("straight", straight).put("zoomMode", zoomMode).put("mostZoom", mostZoom)
                    .put("fov", fov).put("edge", edge).put("readout", readout).put("offset", offset).put("upright", upright).put("lens", lens).put("camera", camera)
                    .put("motion", motion).put("ownLens", ownLens).put("inCamera", inCamera).put("ratio", ratio);
        }

        static Clip read(JSONObject o) throws JSONException {
            Clip c = new Clip();
            c.uri = o.getString("uri"); c.name = o.getString("name");
            c.sourceMs = o.getLong("source"); c.startMs = o.getLong("start"); c.endMs = o.getLong("end");
            c.speed = (float) o.getDouble("speed"); c.fps = (float) o.getDouble("fps"); c.volume = o.getInt("volume");
            c.filter = o.getInt("filter"); c.transition = o.getInt("transition"); c.place = o.getInt("place");
            c.text = o.getString("text"); c.auto = o.getBoolean("auto");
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

    static final class Music {
        String uri, name;
        long sourceMs, startMs;
        int volume = 100;
        /** null, solange der Takt noch nicht gesucht wurde. */
        Beats beats;
    }

    final List<Clip> clips = new ArrayList<>();
    final List<Clip> material = new ArrayList<>();
    Music music;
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
            if (music != null) {
                JSONObject m = new JSONObject().put("uri", music.uri).put("name", music.name).put("source", music.sourceMs)
                        .put("start", music.startMs).put("volume", music.volume);
                if (music.beats != null) {
                    JSONArray times = new JSONArray(), energy = new JSONArray();
                    for (long t : music.beats.times) times.put(t);
                    for (float e : music.beats.energy) energy.put(Math.round(e * 100));
                    m.put("times", times).put("energy", energy).put("one", music.beats.firstDownbeat).put("bpm", music.beats.bpm);
                }
                o.put("music", m);
            }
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
        if (m != null) {
            Music music = p.music = new Music();
            music.uri = m.getString("uri"); music.name = m.getString("name");
            music.sourceMs = m.getLong("source"); music.startMs = m.getLong("start"); music.volume = m.getInt("volume");
            JSONArray t = m.optJSONArray("times");
            if (t != null) {
                long[] times = new long[t.length()];
                float[] energy = new float[t.length()];
                for (int i = 0; i < times.length; i++) { times[i] = t.getLong(i); energy[i] = m.getJSONArray("energy").getInt(i) / 100f; }
                music.beats = new Beats(times, energy, m.getInt("one"), m.getDouble("bpm"));
            }
        }
        return p;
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
