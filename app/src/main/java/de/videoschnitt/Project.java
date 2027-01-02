package de.videoschnitt;

import android.content.Context;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Der Film: eine Reihe von Clips und ein Lied darunter. */
final class Project {
    static final String[] FORMATS = {"Quer 16:9", "Hoch 9:16", "Quadrat 1:1", "Klassisch 4:3", "Hoch 4:5", "Kino 21:9"};
    static final int[][] RATIOS = {{16, 9}, {9, 16}, {1, 1}, {4, 3}, {4, 5}, {21, 9}};
    static final String[] TRANSITIONS = {"Harter Schnitt", "Blitz", "Über Schwarz", "Hineinzoomen", "Drehung", "Schwenk seitlich", "Schwenk nach oben", "Bildstörung", "Rütteln",
        "Warmes Licht", "Unschärfe", "Überblenden", "Hineindrehen", "Durch das Bild", "Herauszoomen", "Rolle", "Schieben", "Würfel", "Kreis", "Tor", "Streifen", "Kacheln", "Diagonale",
        "Zerfliessen", "Strudel", "Verpixeln", "Drehzoom"};
    static final int CUT = 0, FLASH = 1, BLACK = 2, ZOOM = 3, SPIN = 4, WHIP = 5, WHIP_UP = 6, GLITCH = 7, SHAKE = 8, LIGHT = 9, BLUR = 10, FADE = 11, TURN_IN = 12, THROUGH = 13,
        ZOOM_OUT = 14, ROLL = 15, PUSH = 16, CUBE = 17, CIRCLE = 18, DOORS = 19, STRIPES = 20, TILES = 21, DIAGONAL = 22, MELT = 23, SWIRL = 24, PIXELS = 25, SPIN_ZOOM = 26;
    static final String[] PLACES = {"Unten", "Mitte", "Oben"};

    static final class Clip {
        String uri, name;
        /** Laenge des Originals; start und end begrenzen den verwendeten Teil. */
        long sourceMs, startMs, endMs;
        float speed = 1, fps = 30;
        /** Lautstaerke des Originaltons in Prozent. */
        int volume = 100;
        int transition;
        final Grade grade = new Grade();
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
        boolean motion, ownLens, inCamera, upright, flat;
        double ratio = 16 / 9.0;
        /** Punkte, die das Bild festhalten soll, nach Zeit geordnet: Zeit im Original in ms, x und y im Bild (0 bis 1), Dauer des Schwenks dorthin in ms; x unter 0 laesst los. */
        List<double[]> points = new ArrayList<>();
        /** Die Punkte in die Bildmitte holen. */
        boolean centre;

        /** Der Eintrag, der zu dieser Zeit des Originals gilt, oder -1. */
        int pointAt(double ms) { int i = points.size() - 1; while (i >= 0 && points.get(i)[0] > ms + 1) i--; return i; }

        /** Setzt einen Punkt; einer unmittelbar daneben wird ersetzt. */
        void aim(double ms, double x, double y, double ramp) {
            points.removeIf(p -> Math.abs(p[0] - ms) < 150);
            points.add(pointAt(ms) + 1, new double[] {ms, x, y, ramp});
        }

        /** So lange wird der Punkt mit dieser Nummer festgehalten, in ms des Originals; -1: bis zum naechsten Punkt oder zum Ende. */
        double holds(int i) { return i + 1 < points.size() && points.get(i + 1)[1] < 0 ? points.get(i + 1)[0] - points.get(i)[0] : -1; }

        /** Haelt den Punkt nur so lange fest; negativ: bis zum naechsten Punkt oder zum Ende. */
        void hold(int i, double ms) {
            double ramp = Steady.RAMP;
            if (holds(i) >= 0) ramp = points.remove(i + 1)[3];
            if (ms >= 0) points.add(i + 1, new double[] {points.get(i)[0] + ms, -1, -1, ramp});
        }

        List<double[]> copyPoints() { List<double[]> l = new ArrayList<>(); for (double[] p : points) l.add(p.clone()); return l; }

        long durationMs() { return Math.max(1, Math.round((endMs - startMs) / (double) speed)); }

        /** Nur, was vom Original abweicht; null laesst put() den Eintrag weg. */
        private static JSONObject colours(Grade g) throws JSONException {
            if (g.plain() && g.mix == 100 && g.lut.isEmpty()) return null;
            JSONArray v = new JSONArray(), t = new JSONArray();
            for (int i : g.values) v.put(i);
            for (int i : g.tones) t.put(i);
            return new JSONObject().put("staerke", g.mix).put("werte", v).put("einzeln", t).put("lut", g.lut).put("lutStaerke", g.lutMix);
        }

        private static void colours(JSONObject o, Grade g) {
            if (o == null) return;
            g.mix = o.optInt("staerke", 100); g.lut = o.optString("lut"); g.lutMix = o.optInt("lutStaerke", 100);
            JSONArray v = o.optJSONArray("werte"), t = o.optJSONArray("einzeln");
            for (int i = 0; v != null && i < Math.min(v.length(), g.values.length); i++) g.values[i] = v.optInt(i);
            for (int i = 0; t != null && i < Math.min(t.length(), g.tones.length); i++) g.tones[i] = t.optInt(i);
        }

        Clip copy() {
            try { return read(write()); } catch (JSONException e) { throw new IllegalStateException(e); }
        }

        JSONObject write() throws JSONException {
            JSONArray spots = new JSONArray();
            for (double[] p : points) spots.put(new JSONArray().put(p[0]).put(p[1]).put(p[2]).put(p[3]));
            return new JSONObject().put("uri", uri).put("name", name).put("source", sourceMs).put("start", startMs).put("end", endMs)
                    .put("speed", speed).put("fps", fps).put("volume", volume).put("filter", grade.look).put("farben", colours(grade)).put("transition", transition).put("auto", auto)
                    .put("fix", fix).put("smooth", smooth).put("horizon", horizon).put("straight", straight).put("zoomMode", zoomMode).put("mostZoom", mostZoom)
                    .put("fov", fov).put("edge", edge).put("readout", readout).put("offset", offset).put("upright", upright).put("lens", lens).put("camera", camera)
                    .put("motion", motion).put("ownLens", ownLens).put("inCamera", inCamera).put("ratio", ratio).put("points", spots).put("centre", centre).put("flat", flat);
        }

        /** Werte ausserhalb des Erlaubten, etwa aus einer neueren Version, werden auf das naechste Erlaubte gesetzt. */
        static Clip read(JSONObject o) throws JSONException {
            Clip c = new Clip();
            c.uri = o.getString("uri"); c.name = o.getString("name");
            c.sourceMs = Math.max(1, o.getLong("source")); c.startMs = Math.max(0, o.getLong("start")); c.endMs = Math.max(c.startMs + 1, o.getLong("end"));
            c.speed = pace(o.getDouble("speed")); c.fps = (float) o.getDouble("fps"); c.volume = within(o.getInt("volume"), 0, 100);
            c.grade.look = Math.max(0, Math.min(Grade.LOOKS.length - 1, o.getInt("filter"))); colours(o.optJSONObject("farben"), c.grade); c.transition = Math.max(0, Math.min(TRANSITIONS.length - 1, o.getInt("transition")));
            c.auto = o.getBoolean("auto");
            // Bis Version 1.4 gab es nur Stufen
            int level = o.optInt("steady"), look = o.optInt("look");
            c.fix = o.optBoolean("fix", level > 0 || look > 0);
            c.smooth = o.optInt("smooth", o.has("steady") ? new int[] {0, 25, 50, 80}[Math.max(0, Math.min(3, level))] : 50);
            c.straight = o.optInt("straight", o.has("look") ? new int[] {0, 100, 60}[Math.max(0, Math.min(2, look))] : 100);
            c.smooth = within(c.smooth, 0, 100); c.straight = within(c.straight, 0, 100);
            c.horizon = within(o.optInt("horizon"), 0, 100); c.zoomMode = within(o.optInt("zoomMode"), 0, Steadies.ZOOMS.length - 1); c.mostZoom = within(o.optInt("mostZoom", 190), 100, 1000); c.fov = within(o.optInt("fov", 100), 10, 500);
            c.edge = within(o.optInt("edge"), 0, Steadies.EDGES.length - 1); c.readout = o.optInt("readout", -1); c.offset = o.optInt("offset"); c.upright = o.optBoolean("upright", o.optString("camera").startsWith("DJI"));
            c.lens = o.optString("lens"); c.camera = o.optString("camera");
            c.motion = o.optBoolean("motion"); c.ownLens = o.optBoolean("ownLens"); c.inCamera = o.optBoolean("inCamera"); c.ratio = Math.max(0.05, Math.min(20, o.optDouble("ratio", 16 / 9.0)));
            c.centre = o.optBoolean("centre"); c.flat = o.optBoolean("flat");
            JSONArray spots = o.optJSONArray("points");
            for (int i = 0; spots != null && i < spots.length(); i++) { JSONArray p = spots.getJSONArray(i); double ramp = p.optDouble(3, Steady.RAMP); c.points.add(new double[] {p.getDouble(0), p.getDouble(1), p.getDouble(2), ramp == 0 && p.getDouble(1) < 0 ? Steady.RAMP : ramp}); } // das Loslassen schrieb bis 1.41 eine 0, gemeint war das Uebliche
            return c;
        }
    }

    /** Ein Text auf seiner eigenen Spur; Zeiten in Filmzeit. */
    static final class Text {
        static final String[] EFFECTS = {"Ohne", "Einblenden", "Schreibmaschine", "Aufspringen", "Durchfliegen", "Im Takt pulsieren", "Störbild",
            "Video im Text", "In den Buchstaben zoomen", "Aus dem Buchstaben zoomen"};
        static final int PLAIN = 0, FADE = 1, TYPE = 2, POP = 3, FLY = 4, PULSE = 5, GLITCH = 6, CUTOUT = 7, ZOOM_IN = 8, ZOOM_OUT = 9;
        static final String[] FONTS = {"Normal", "Fett", "Schmal", "Mit Serifen", "Schreibmaschine", "Handschrift", "Computer"};
        static final int TYPEWRITER = 4;
        static final String[] COLOUR_NAMES = {"Weiss", "Schwarz", "Gelb", "Orange", "Rot", "Pink", "Blau", "Türkis", "Grün"};
        static final int[] COLOURS = {0xFFFFFF, 0x000000, 0xFFD23F, 0xFF8A1F, 0xE5322D, 0xFF4FA3, 0x2F6BFF, 0x35D0C0, 0x4CC552};
        String text = "";
        long atMs, durationMs = 3000;
        /** Folgt dem Theme des Films; title: vom Taktschnitt gesetzt. */
        boolean themed = true, title;
        int effect = FADE, place, font, colour, size = 100, letter;

        /** Schreibmaschine: Anschlaege je Sekunde und Lautstaerke des Tippens in Prozent. */
        int pace = Typing.USUAL, clatter = 80, machine;

        /** Gibt der Schreibmaschine genug Zeit; most: so lang darf der Text hoechstens werden. */
        void fit(long most) { if (effect == TYPE) durationMs = Math.max(300, Math.min(most, Math.max(2000, Typing.needed(text, pace)))); }

        /** Das Video ist nur in den Buchstaben zu sehen, die Farbe fuellt den Rest. */
        boolean cutout() { return effect >= CUTOUT; }

        JSONObject write() throws JSONException {
            return new JSONObject().put("text", text).put("at", atMs).put("length", durationMs).put("effect", effect).put("place", place)
                    .put("font", font).put("colour", colour).put("size", size).put("letter", letter).put("themed", themed).put("title", title).put("pace", pace).put("clatter", clatter).put("machine", machine);
        }

        static Text read(JSONObject o) throws JSONException {
            Text t = new Text();
            t.text = o.getString("text"); t.atMs = Math.max(0, o.getLong("at")); t.durationMs = Math.max(1, o.getLong("length"));
            t.effect = within(o.optInt("effect"), 0, EFFECTS.length - 1); t.place = within(o.optInt("place"), 0, PLACES.length - 1); t.font = within(o.optInt("font"), 0, FONTS.length - 1);
            t.colour = Math.max(0, Math.min(COLOURS.length - 1, o.optInt("colour"))); t.size = within(o.optInt("size", 100), 10, 1000); t.letter = Math.max(0, o.optInt("letter"));
            t.themed = o.optBoolean("themed"); t.title = o.optBoolean("title");
            t.pace = within(o.optInt("pace", Typing.USUAL), Typing.SLOWEST, Typing.FASTEST); t.clatter = within(o.optInt("clatter", 80), 0, 100);
            t.machine = Math.max(0, Math.min(Typing.MACHINES.length - 1, o.optInt("machine", 0)));
            return t;
        }
    }

    /** Markierter Bereich eines Originalvideos: muss in den Taktschnitt oder ist dafuer gesperrt. */
    static final class Mark {
        final String uri;
        long from, to;
        boolean wanted;
        /** Startszene: Damit beginnt der Taktschnitt. Hoechstens eine im Projekt, und sie ist immer auch gewuenscht. */
        boolean first;
        Mark(String uri, long from, long to, boolean wanted) { this.uri = uri; this.from = from; this.to = to; this.wanted = wanted; }
    }

    /** Womit zum Takt geschnitten wurde, damit es sich mit einem Druck wiederholen laesst. */
    static final class CutPlan {
        /** leastMs: Mindestlaenge jeder Einstellung, 0: egal. */
        long lengthMs, leastMs;
        int pace;
        boolean strong, mute, ramps;
        /** Szenen gemischt statt in der Reihenfolge der Aufnahmen. */
        boolean mixed;
        /** Nur an den markierten Stellen im Lied schneiden; sonst auch dazwischen. Ohne Markierungen bedeutungslos. */
        boolean only = true;
        /** So lange laeuft der Film schon, bevor die Musik einsetzt. */
        long leadMs;
        /** So viel schneller duerfen einzelne Teile hoechstens laufen. */
        int fastest = 4;
        /** Gewaehlter Beginn im Lied, gilt nur fuer den naechsten Schnitt; danach zaehlt music.startMs. */
        long fromMs = -1;
        String title = "";
        JSONObject write() throws JSONException { return new JSONObject().put("length", lengthMs).put("pace", pace).put("least", leastMs).put("strong", strong).put("mute", mute).put("ramps", ramps).put("fastest", fastest).put("mixed", mixed).put("lead", leadMs).put("only", only).put("title", title); }
        static CutPlan read(JSONObject o) throws JSONException {
            CutPlan p = new CutPlan();
            p.lengthMs = o.getLong("length"); p.pace = within(o.getInt("pace"), 1, 256); p.leastMs = Math.max(0, o.optLong("least")); p.strong = o.getBoolean("strong"); p.mute = o.getBoolean("mute"); p.ramps = o.getBoolean("ramps"); p.fastest = within(o.optInt("fastest", 4), 1, 16); p.title = o.getString("title");
            p.only = o.optBoolean("only", true); p.mixed = o.optBoolean("mixed"); p.leadMs = Math.max(0, Math.min(600_000, o.optLong("lead")));
            return p;
        }
    }

    /** Musik oder ein anderer Ton auf eigener Spur. */
    static final class Sound {
        String uri, name;
        /** Nennung des Urhebers bei Musik aus dem Internet, sonst leer. */
        String credit = "";
        /** Laenge des Originals und Stelle darin, ab der gespielt wird. */
        long sourceMs, startMs;
        /** Beginn im Film und Dauer; -1: bis zum Ende des Films, bei Bedarf von vorn. */
        long atMs, durationMs = -1;
        int volume = 100, fadeIn, fadeOut = 2000;
        float speed = 1;
        /** Verlauf der Lautstaerke, siehe Curve; leer: gleichbleibend. Gilt zusaetzlich zu volume. */
        List<double[]> levels = new ArrayList<>();
        /** Stellen im Original, an denen der automatische Schnitt schneiden soll; aufsteigend. */
        final List<Long> cuts = new ArrayList<>();

        /** Diese Stellen, wie sie nacheinander zu hoeren sind, wenn das Lied bei to nach from springt (to 0: gar nicht); bis until. Zeiten wie in heard(). */
        List<Long> cutsHeard(long from, long to, long until) {
            List<Long> out = new ArrayList<>();
            for (long c : cuts) {
                if (to <= from) { if (c <= until) out.add(c); continue; }
                if (c >= to) continue;
                out.add(c);
                if (c >= from) for (long x = c + to - from; x <= until; x += to - from) out.add(x);
            }
            java.util.Collections.sort(out);
            return out;
        }

        /** null, solange der Takt noch nicht gesucht wurde. */
        Beats beats;

        /** Reicht das Lied nicht, springt es bei loopTo nach loopFrom zurueck (Stellen im Original); loopTo 0: vom Ende an den Anfang. */
        long loopFrom, loopTo;
        /** So weit hinter loopTo sind die Schlaege der Wiederholungen bekannt; der Taktschnitt verlaengert es fuer laengere Filme. */
        long loopMs = 1_200_000;
        private Beats known, told;
        private long toldFrom, toldTo, toldMs;

        boolean loops() { return loopTo > loopFrom + 1000 && startMs < loopTo && loopTo <= sourceMs; }

        /** Die Schlaege in der Folge, in der sie zu hoeren sind, also mit Wiederholungen. Zeiten wie im Original, danach einfach weiter. */
        Beats heard() {
            if (beats == null || !beats.found() || !loops()) return beats;
            if (known != beats || toldFrom != loopFrom || toldTo != loopTo || toldMs != loopMs) {
                int a = beats.nearest(loopFrom), b = beats.nearest(loopTo);
                told = b > a ? beats.repeated(a, b, loopTo + loopMs) : beats;
                known = beats; toldFrom = loopFrom; toldTo = loopTo; toldMs = loopMs;
            }
            return told;
        }

        /** Setzt das Lied erst nach dem Anfang des Films auf einem Schlag ein? Dann zaehlen davor gedachte Schlaege. */
        boolean late() { return atMs > 0 && beats != null && beats.found() && Math.abs(beats.times[beats.nearest(startMs)] - startMs) < 50; }

        /** Raster fuer Schnitte und Uebergaenge: Schlag b liegt im Film bei times[b] - shift(). */
        Beats grid() { return late() ? heard().after(beats.nearest(startMs), atMs) : heard(); }

        long shift() { return late() ? 0 : startMs - atMs; }

        /** Stelle im Original, die t ms nach dem Beginn im Film zu hoeren ist; zu kurze Lieder wiederholen sich wie in Film. */
        long original(double t) {
            long end = loops() ? loopTo : sourceMs, again = loops() ? loopFrom : 0, at = startMs + (long) (t * speed);
            return at < end ? at : again + (at - end) % Math.max(1, end - again);
        }

        /** Lautstaerke von 0 bis 1 zu dieser Zeit ab dem Beginn im Film, samt Ein- und Ausblenden. */
        double loud(double t, double length) {
            double g = 1;
            if (fadeIn > 0) g = Math.min(g, t / Math.min(fadeIn, length / 2));
            if (fadeOut > 0) g = Math.min(g, (length - t) / Math.min(fadeOut, length / 2));
            return Math.min(1, volume / 100.0 * Curve.at(levels, t) / 100) * Math.max(0, Math.min(1, g));
        }

        long length(long film) { return Math.max(0, durationMs < 0 ? film - atMs : Math.min(durationMs, film - atMs)); }

        JSONObject write() throws JSONException {
            JSONObject m = new JSONObject().put("uri", uri).put("name", name).put("source", sourceMs).put("start", startMs).put("volume", volume)
                    .put("at", atMs).put("length", durationMs).put("in", fadeIn).put("out", fadeOut).put("speed", speed);
            if (loopTo > 0) m.put("loopFrom", loopFrom).put("loopTo", loopTo).put("loopMs", loopMs);
            if (!credit.isEmpty()) m.put("credit", credit);
            if (!cuts.isEmpty()) { JSONArray c = new JSONArray(); for (long x : cuts) c.put(x); m.put("cuts", c); }
            if (!levels.isEmpty()) { JSONArray l = new JSONArray(); for (double[] p : levels) l.put(Math.round(p[0])).put(Math.round(p[1] * 10) / 10.0); m.put("levels", l); }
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
            s.sourceMs = Math.max(1, m.getLong("source")); s.startMs = Math.max(0, m.getLong("start")); s.volume = within(m.getInt("volume"), 0, 100);
            s.atMs = Math.max(0, m.optLong("at")); s.durationMs = m.optLong("length", -1); s.fadeIn = m.optInt("in"); s.fadeOut = m.optInt("out", 2000);
            s.speed = pace(m.optDouble("speed", 1));
            s.loopFrom = Math.max(0, m.optLong("loopFrom")); s.loopTo = Math.max(0, m.optLong("loopTo")); s.loopMs = Math.max(0, Math.min(86_400_000, m.optLong("loopMs", s.loopMs)));
            s.credit = m.optString("credit");
            JSONArray cut = m.optJSONArray("cuts");
            for (int i = 0; cut != null && i < cut.length(); i++) s.cuts.add(Math.max(0, cut.getLong(i)));
            java.util.Collections.sort(s.cuts);
            JSONArray l = m.optJSONArray("levels");
            for (int i = 0; l != null && i + 1 < l.length(); i += 2) s.levels.add(new double[] {l.getDouble(i), Math.max(0, Math.min(10_000, l.getDouble(i + 1)))});
            s.levels.sort((a, b) -> Double.compare(a[0], b[0]));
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

    final List<Clip> clips;
    /** Die Aufnahmen, aus denen geschnitten wird, jede in voller Laenge. */
    final List<Clip> material = new ArrayList<>();
    final List<Mark> marks;
    /** Aufnahmen oder Markierungen haben sich seit dem letzten Taktschnitt geaendert. */
    boolean stale;
    /** Einstellungen des letzten Taktschnitts oder null. */
    CutPlan plan;

    Project() { clips = new ArrayList<>(); marks = new ArrayList<>(); }

    private Project(List<Clip> clips, List<Mark> marks) { this.clips = clips; this.marks = marks; }

    /** Sicht auf die Aufnahmen: dieselben Listen, aber wie ein Film aus allen Aufnahmen hintereinander. */
    Project recordings() { Project p = new Project(material, marks); p.format = format; p.fill = fill; p.endKind = EndingEffect.HARD; return p; }
    /** Theme fuer Uebergaenge und Titel, siehe Theme. */
    Theme theme = Theme.GIVEN[0];
    /** Eigenes Filmende, siehe EndingEffect; -1: wie im Theme. endMs gilt nur fuer ein eigenes. */
    int endKind = -1, endMs = 1500;

    int end() { return endKind < 0 ? theme.end : endKind; }

    /** So viele Millisekunden vor Schluss beginnt der Film auszuklingen; 0: gar nicht. */
    long endingMs() { return end() == EndingEffect.HARD ? 0 : Math.min(endKind < 0 ? theme.endMs : endMs, durationMs() / 2); }

    final List<Text> texts = new ArrayList<>();
    /** Weitere Toene; die Musik mit dem Takt steht getrennt davon. */
    final List<Sound> sounds = new ArrayList<>();
    Sound music;
    int format;
    /** Nummer und Name der Version, siehe Projects. */
    int version = 1;
    String versionName = "";
    /** true: Rand abschneiden, damit das Bild gefuellt ist; false: schwarze Balken. */
    boolean fill = true;

    long durationMs() {
        long sum = 0;
        for (Clip c : clips) sum += c.durationMs();
        return sum;
    }

    /**
     * Texte und Toene wandern mit der Szene, auf der sie im Film before beginnen. Der Titel, die Musik und Toene, die ab dem Anfang
     * ueber mehrere Clips laufen, gehoeren zum ganzen Film und bleiben stehen. Gibt zurueck, wie viele sich verschoben haben.
     */
    int carry(Project before) {
        boolean same = clips.size() == before.clips.size();
        for (int i = 0; same && i < clips.size(); i++) {
            Clip a = clips.get(i), b = before.clips.get(i);
            same = a.uri.equals(b.uri) && a.startMs == b.startMs && a.endMs == b.endMs && a.speed == b.speed;
        }
        if (same || clips.isEmpty() || before.clips.isEmpty()) return 0;
        int moved = 0;
        long first = before.clips.get(0).durationMs();
        for (Text t : texts) {
            if (t.title) continue;
            long at = follow(before, t.atMs);
            if (at != t.atMs) { t.atMs = at; moved++; }
        }
        for (Sound s : sounds) {
            if (s.atMs < 50 && s.atMs + s.durationMs > first + 500) continue;
            long at = follow(before, s.atMs);
            if (at != s.atMs) { s.atMs = at; moved++; }
        }
        return moved;
    }

    /** Wo das, was im Film before bei ms zu sehen war, jetzt liegt. Ist die Szene weg, zaehlt die naechste, die es noch gibt. */
    private long follow(Project before, long ms) {
        if (ms >= before.durationMs()) return ms;
        int i = before.clipAt(ms);
        long from = before.startOf(i);
        Clip c = before.clips.get(i);
        long at = find(c, c.startMs + (ms - from) * (double) c.speed, ms);
        while (at < 0 && ++i < before.clips.size()) { c = before.clips.get(i); at = find(c, c.startMs, before.startOf(i)); }
        return at < 0 ? durationMs() : at;
    }

    /** Stelle dieses Originals im Film, bei mehreren die naechste zu near; ist nur sie weggeschnitten, der Rand des Clips. -1: nicht mehr da. */
    private long find(Clip old, double sourceMs, long near) {
        long at = 0, hit = -1, edge = -1;
        for (Clip c : clips) {
            if (c.uri.equals(old.uri)) {
                long here = at + Math.max(0, Math.min(c.durationMs() - 1, Math.round((sourceMs - c.startMs) / c.speed)));
                if (sourceMs >= c.startMs - 0.5 && sourceMs < c.endMs) { if (hit < 0 || Math.abs(here - near) < Math.abs(hit - near)) hit = here; }
                else if (c.startMs < old.endMs && c.endMs > old.startMs && (edge < 0 || Math.abs(here - near) < Math.abs(edge - near))) edge = here;
            }
            at += c.durationMs();
        }
        return hit >= 0 ? hit : edge;
    }

    /** Texte und Toene, die nach dem Kuerzen ganz hinter dem Filmende laegen, ruecken an den Schluss; sonst waeren sie weder zu sehen noch zu erreichen. */
    void pullIn() {
        long film = durationMs();
        if (film == 0) return; // ohne Schnitt bleibt alles fuer den naechsten, wo es war
        for (Text t : texts) if (t.atMs > film - 300) t.atMs = Math.max(0, film - Math.max(300, t.durationMs));
        for (Sound x : sounds) if (x.atMs > film - 300) x.atMs = Math.max(0, film - 1000);
        if (music != null && music.atMs > film - 300) music.atMs = Math.max(0, film - 1000);
    }

    long startOf(int index) {
        long sum = 0;
        for (int i = 0; i < index; i++) sum += clips.get(i).durationMs();
        return sum;
    }

    /** Wo unter den Aufnahmen diese Stelle des Clips liegt; -1: die Aufnahme ist nicht mehr dabei. */
    long spot(Clip c, double sourceMs) {
        long at = 0, near = -1;
        for (Clip m : material) {
            if (sameRecording(m, c)) {
                long here = at + Math.max(0, Math.min(m.durationMs() - 1, Math.round((sourceMs - m.startMs) / m.speed)));
                if (sourceMs >= m.startMs && sourceMs < m.endMs) return here;
                if (near < 0) near = here;
            }
            at += m.durationMs();
        }
        return near;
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
            JSONObject o = new JSONObject().put("clips", list(clips)).put("material", list(material)).put("format", format).put("fill", fill).put("version", version).put("versionName", versionName);
            JSONArray t = new JSONArray(), n = new JSONArray();
            for (Text x : texts) t.put(x.write());
            for (Sound x : sounds) n.put(x.write());
            JSONArray k = new JSONArray();
            for (Mark x : marks) k.put(new JSONObject().put("uri", x.uri).put("from", x.from).put("to", x.to).put("wanted", x.wanted).put("first", x.first));
            if (plan != null) o.put("plan", plan.write());
            o.put("areas", true).put("stale", stale).put("marks", k).put("texts", t).put("sounds", n);
            theme.into(o);
            if (endKind >= 0) o.put("end", endKind).put("endMs", endMs);
            if (music != null) o.put("music", music.write());
            return o.toString();
        } catch (JSONException e) { throw new IllegalStateException(e); }
    }

    private static JSONArray list(List<Clip> clips) throws JSONException {
        JSONArray a = new JSONArray();
        for (Clip c : clips) a.put(c.write());
        return a;
    }

    private static int within(int v, int low, int high) { return Math.max(low, Math.min(high, v)); }

    private static float pace(double speed) { return speed > 0 ? (float) Math.max(0.05, Math.min(100, speed)) : 1; }

    static Project read(String json) throws JSONException {
        JSONObject o = new JSONObject(json);
        Project p = new Project();
        for (int i = 0; i < o.getJSONArray("clips").length(); i++) p.clips.add(Clip.read(o.getJSONArray("clips").getJSONObject(i)));
        for (int i = 0; i < o.getJSONArray("material").length(); i++) p.material.add(Clip.read(o.getJSONArray("material").getJSONObject(i)));
        p.format = within(o.getInt("format"), 0, RATIOS.length - 1);
        p.version = Math.max(1, o.optInt("version", 1));
        p.versionName = o.optString("versionName");
        p.fill = o.getBoolean("fill");
        JSONObject m = o.optJSONObject("music");
        if (m != null) p.music = Sound.read(m);
        p.stale = o.optBoolean("stale");
        if (o.has("plan")) p.plan = CutPlan.read(o.getJSONObject("plan"));
        if (!o.has("areas")) p.collect();
        p.theme = Theme.from(o);
        p.endKind = within(o.optInt("end", -1), -1, EndingEffect.NAMES.length - 1);
        p.endMs = within(o.optInt("endMs", 1500), EndingEffect.LEAST, EndingEffect.MOST);
        JSONArray k = o.optJSONArray("marks");
        if (k != null) for (int i = 0; i < k.length(); i++) { JSONObject x = k.getJSONObject(i); Mark a = new Mark(x.getString("uri"), x.getLong("from"), x.getLong("to"), x.getBoolean("wanted")); a.first = a.wanted && x.optBoolean("first") && p.opening() == null; p.marks.add(a); }
        JSONArray t = o.optJSONArray("texts"), n = o.optJSONArray("sounds");
        if (t != null) for (int i = 0; i < t.length(); i++) {
            Text x = Text.read(t.getJSONObject(i));
            // Bis Version 1.67 tippte die Schreibmaschine zu schnell und in beliebiger Schrift
            if (x.effect == Text.TYPE && !t.getJSONObject(i).has("pace")) {
                if (x.themed || x.font == 0) x.font = Text.TYPEWRITER;
                x.fit(Math.max(x.durationMs, p.durationMs() - x.atMs));
            }
            p.texts.add(x);
        }
        if (n != null) for (int i = 0; i < n.length(); i++) p.sounds.add(Sound.read(n.getJSONObject(i)));
        // Bis Version 1.5 gehoerte der Text zum Clip
        if (t == null) for (int i = 0; i < p.clips.size(); i++) {
            JSONObject c = o.getJSONArray("clips").getJSONObject(i);
            if (c.optString("text").trim().isEmpty()) continue;
            Text x = new Text();
            x.text = c.optString("text"); x.place = within(c.optInt("place"), 0, PLACES.length - 1); x.effect = Text.PLAIN;
            x.atMs = p.startOf(i); x.durationMs = p.clips.get(i).durationMs();
            p.texts.add(x);
        }
        return p;
    }

    /** Bis Version 1.12 gab es keine eigenen Aufnahmen: jede verwendete Datei wird zu einer. */
    private void collect() {
        List<Clip> all = new ArrayList<>(material);
        all.addAll(clips);
        material.clear();
        for (Clip c : all) {
            boolean known = false;
            for (Clip m : material) known |= m.uri.equals(c.uri);
            if (known) continue;
            Clip m = c.copy();
            m.startMs = 0; m.endMs = m.sourceMs; m.speed = 1; m.transition = CUT; m.auto = false;
            material.add(m);
        }
    }

    /** Vergleicht Namen so, dass clip2 vor clip10 kommt. */
    static int natural(String a, String b) {
        java.util.regex.Matcher x = java.util.regex.Pattern.compile("\\d+|\\D+").matcher(a), y = java.util.regex.Pattern.compile("\\d+|\\D+").matcher(b);
        while (true) {
            boolean more = x.find(), also = y.find();
            if (!more || !also) return more ? 1 : also ? -1 : 0;
            String s = x.group(), t = y.group();
            int c = Character.isDigit(s.charAt(0)) && Character.isDigit(t.charAt(0)) ? new java.math.BigInteger(s).compareTo(new java.math.BigInteger(t)) : s.compareToIgnoreCase(t);
            if (c != 0) return c;
        }
    }

    /** Die Startszene oder null. */
    Mark opening() {
        for (Mark m : marks) if (m.first && m.wanted) return m;
        return null;
    }

    /** Macht die Markierung zur einzigen Startszene; null: keine mehr. */
    void open(Mark mark) {
        for (Mark m : marks) m.first = m == mark;
        if (mark != null) mark.wanted = true;
    }

    private String start() { Mark m = opening(); return m == null ? "" : m.uri + '|' + m.from + '|' + m.to; }

    private List<String> order() { List<String> out = new ArrayList<>(); for (Clip c : material) out.add(c.uri); return out; }

    List<Parts.Part> parts(Clip recording) {
        List<long[]> wanted = new ArrayList<>(), banned = new ArrayList<>();
        for (Mark m : marks) if (m.uri.equals(recording.uri)) (m.wanted ? wanted : banned).add(new long[] {m.from, m.to});
        return Parts.split(0, recording.sourceMs, wanted, banned);
    }

    /** Passt den Film an, nachdem sich Markierungen gegenueber before geaendert haben. Gibt die Zahl der betroffenen Clips zurueck. */
    int follow(Project before) {
        int touched = 0;
        boolean auto = false;
        for (Clip c : clips) auto |= c.auto;
        // Andere Startszene oder andere Reihenfolge der Aufnahmen: Der Taktschnitt faellt damit anders aus
        if (auto && (!start().equals(before.start()) || !order().equals(before.order()))) stale = true;
        for (Clip m : material) {
            List<Parts.Part> was = before.parts(m), now = parts(m);
            boolean same = was.size() == now.size();
            for (int i = 0; same && i < was.size(); i++) same = was.get(i).from == now.get(i).from && was.get(i).to == now.get(i).to && was.get(i).kind == now.get(i).kind;
            if (same) continue;
            // Clips aus dem Taktschnitt bleiben auf den Schlaegen und werden auf Wunsch neu berechnet
            if (auto) stale = true;
            for (int i = 0; i < clips.size(); i++) {
                Clip c = clips.get(i);
                if (c.auto || !c.uri.equals(m.uri)) continue;
                List<long[]> ranges = Parts.follow(c.startMs, c.endMs, was, now);
                if (ranges.size() == 1 && ranges.get(0)[0] == c.startMs && ranges.get(0)[1] == c.endMs) continue;
                touched++;
                clips.remove(i--);
                for (long[] x : ranges) {
                    Clip n = c.copy();
                    n.startMs = x[0]; n.endMs = x[1];
                    if (x != ranges.get(0)) n.transition = CUT;
                    clips.add(++i, n);
                }
            }
        }
        return touched;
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
                    // Die Startszene verschmilzt nicht mit anderen; bleibt nach dem Ueberschreiben etwas von ihr, ist es das erste Stueck
                    if (m.first) {
                        List<long[]> left = AutoCut.without(m.from, m.to, java.util.Collections.singletonList(new long[] {from, to}));
                        for (long[] r : left) { Mark n = new Mark(c.uri, r[0], r[1], true); n.first = r == left.get(0); kept.add(n); }
                        continue;
                    }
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

    /**
     * Sperrt diese Stellen {von, bis, ...} der Aufnahme mit etwas Luft davor und danach. Was hinein muss, bleibt unberuehrt.
     * Gibt die Zahl der Stellen zurueck, an denen etwas Neues gesperrt wurde.
     */
    int ban(Clip c, List<int[]> spots) {
        List<long[]> wanted = new ArrayList<>(), banned = new ArrayList<>();
        for (Mark m : marks) if (m.uri.equals(c.uri)) (m.wanted ? wanted : banned).add(new long[] {m.from, m.to});
        int n = 0;
        for (int[] r : spots) {
            List<long[]> taken = new ArrayList<>(wanted);
            taken.addAll(banned);
            // Liegt der Stoss selbst schon ganz in einer Markierung, gelten deren Grenzen
            if (AutoCut.without(r[0], r[1], AutoCut.merge(taken)).isEmpty()) continue;
            boolean fresh = false;
            for (long[] x : AutoCut.without(Math.max(0, r[0] - AIR), Math.min(c.sourceMs, r[1] + AIR), AutoCut.merge(taken))) if (x[1] - x[0] >= 40) { banned.add(x); fresh = true; }
            if (fresh) n++;
        }
        if (n == 0) return 0;
        marks.removeIf(m -> !m.wanted && m.uri.equals(c.uri));
        for (long[] x : AutoCut.merge(banned)) marks.add(new Mark(c.uri, x[0], x[1], false));
        return n;
    }

    /** Luft um eine gesperrte Erschuetterung in ms: das Bild braucht danach meist etwas, bis es wieder ruhig ist. */
    static final int AIR = 300;

    /** Macht den Filmbereich a bis b zur Startszene. Reicht er ueber mehrere Aufnahmen, zaehlt das groesste Stueck. */
    void markOpening(long a, long b) {
        long at = 0, most = 0, from = 0, to = 0;
        Clip in = null;
        for (Clip c : clips) {
            long x = Math.max(a, at), y = Math.min(b, at + c.durationMs());
            if (y - x > most) { most = y - x; in = c; from = c.startMs + Math.round((x - at) * (double) c.speed); to = Math.min(c.endMs, c.startMs + Math.round((y - at) * (double) c.speed)); }
            at += c.durationMs();
        }
        if (in == null) return;
        List<Mark> kept = new ArrayList<>();
        for (Mark m : marks) {
            if (!m.uri.equals(in.uri)) { kept.add(m); continue; }
            for (long[] r : AutoCut.without(m.from, m.to, java.util.Collections.singletonList(new long[] {from, to}))) kept.add(new Mark(m.uri, r[0], r[1], m.wanted));
        }
        Mark made = new Mark(in.uri, from, to, true);
        kept.add(made);
        marks.clear();
        marks.addAll(kept);
        open(made);
    }

    /**
     * Rueckt die Schnitte auf den Takt der Musik. Ein Clip waechst dabei nie in eine Stelle hinein, die der Film an anderer Stelle
     * schon zeigt oder die gesperrt ist. Schliesst der naechste nahtlos an, wandert die Naht: er beginnt dort, wo dieser endet.
     */
    void alignToMusic() {
        long shift = music.shift(), at = 0;
        Beats beats = music.grid();
        for (int i = 0; i < clips.size(); i++) {
            Clip c = clips.get(i), next = i + 1 < clips.size() ? clips.get(i + 1) : null;
            boolean goesOn = next != null && next.uri.equals(c.uri) && Math.abs(next.startMs - c.endMs) < 40;
            long until = goesOn ? Math.max(c.endMs, next.endMs - (long) (300 * next.speed)) : c.sourceMs;
            for (Clip o : clips) if (o != c && !(goesOn && o == next) && o.uri.equals(c.uri) && o.startMs >= c.endMs - 40) until = Math.min(until, Math.max(c.endMs, o.startMs));
            for (Mark m : marks) if (!m.wanted && m.uri.equals(c.uri) && m.from >= c.endMs - 40) until = Math.min(until, Math.max(c.endMs, m.from));
            long d = AutoCut.align(beats, shift + at, new long[] {c.durationMs()}, new long[] {(long) ((until - c.startMs) / c.speed)})[0];
            c.endMs = Math.min(c.sourceMs, c.startMs + Math.round(d * (double) c.speed));
            if (goesOn) next.startMs = c.endMs;
            at += c.durationMs();
        }
    }

    /** Zwei Eintraege derselben Aufnahme, auch wenn sie einmal ueber die Galerie und einmal ueber die Dateien gewaehlt wurde. */
    static boolean sameRecording(Clip a, Clip b) { return a.uri.equals(b.uri) || a.sourceMs == b.sourceMs && !a.name.isEmpty() && a.name.equals(b.name); }

    /** Schlaege der Musik in Filmzeit. */
    long[] beatsInFilm() {
        if (music == null || music.beats == null || !music.beats.found()) return new long[0];
        long end = music.atMs + music.length(durationMs()), shift = music.atMs - music.startMs;
        java.util.stream.LongStream.Builder out = java.util.stream.LongStream.builder();
        for (long b : music.heard().times) if (b + shift >= music.atMs && b + shift < end) out.add(b + shift);
        return out.build().toArray();
    }

    String versionTitle() { return versionName.isEmpty() ? "Version " + version : versionName; }

    static boolean save(Context c, String json) { return Projects.write(c, Projects.current(c), json); }

    static Project load(Context c) { return Projects.read(c, Projects.current(c)); }
}
