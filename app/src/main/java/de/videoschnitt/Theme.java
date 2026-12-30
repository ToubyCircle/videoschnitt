package de.videoschnitt;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Ein Stil fuer Uebergaenge, Titel und Filmende, damit im ganzen Film alles zusammenpasst; mitgeliefert oder vom Nutzer erstellt. Unveraenderlich. */
final class Theme {
    // Uebergaenge: bei Hoehepunkten, bei neuen Abschnitten, dazwischen alle zwei Takte.
    // Projekte merken sich die Nummer: Neues nur hinten anfuegen
    static final Theme[] GIVEN = {
            new Theme("Action", "Schnelle Schwenks, Drehzooms und Blitze", new int[] {Project.SPIN_ZOOM, Project.FLASH, Project.ZOOM}, new int[] {Project.WHIP, Project.ROLL, Project.WHIP_UP}, new int[] {Project.ZOOM, Project.WHIP, Project.SHAKE}, Project.Text.ZOOM_IN, 1, 0, 1, EndingEffect.ZOOM, 1200),
            new Theme("Schwung", "Drehungen und weiche Zooms", new int[] {Project.TURN_IN, Project.SPIN_ZOOM}, new int[] {Project.SPIN, Project.SWIRL, Project.ZOOM_OUT}, new int[] {Project.ZOOM, Project.SPIN}, Project.Text.FLY, 2, 0, 0, EndingEffect.AWAY, 1200),
            new Theme("Kino", "Abblenden, Überblenden und warmes Licht", new int[] {Project.LIGHT, Project.BLACK}, new int[] {Project.BLACK, Project.FADE}, new int[] {Project.FADE, Project.CUT}, Project.Text.CUTOUT, 3, 1, 1, EndingEffect.BLACK, 2500),
            new Theme("Störung", "Bildstörungen, Pixel und Farbversatz", new int[] {Project.GLITCH, Project.FLASH}, new int[] {Project.PIXELS, Project.GLITCH, Project.STRIPES}, new int[] {Project.GLITCH, Project.SHAKE}, Project.Text.GLITCH, 4, 7, 0, EndingEffect.GLITCH, 1200),
            new Theme("Show", "Würfel, Kacheln und Tore", new int[] {Project.CUBE, Project.TURN_IN}, new int[] {Project.DOORS, Project.TILES, Project.CIRCLE}, new int[] {Project.PUSH, Project.DIAGONAL, Project.STRIPES}, Project.Text.POP, 1, 2, 0, EndingEffect.IRIS, 1200),
            new Theme("Reise", "Durch das Bild hindurch in die nächste Szene", new int[] {Project.THROUGH, Project.LIGHT}, new int[] {Project.THROUGH, Project.CIRCLE}, new int[] {Project.ZOOM, Project.DIAGONAL}, Project.Text.CUTOUT, 1, 1, 1, EndingEffect.ZOOM, 2000),
            new Theme("Traum", "Unschärfe, Zerfliessen und Licht", new int[] {Project.LIGHT, Project.MELT}, new int[] {Project.BLUR, Project.MELT, Project.SWIRL}, new int[] {Project.FADE, Project.BLUR}, Project.Text.FADE, 5, 0, 0, EndingEffect.BLUR, 2500),
            new Theme("Schlicht", "Harte Schnitte, nur bei Höhepunkten ein Blitz", new int[] {Project.FLASH}, new int[] {Project.CUT}, new int[] {Project.CUT}, Project.Text.POP, 0, 0, 0, EndingEffect.BLACK, 1200),
            new Theme("Nur harte Schnitte", "Keine Übergänge", new int[] {Project.CUT}, new int[] {Project.CUT}, new int[] {Project.CUT}, Project.Text.PLAIN, 0, 0, 0, EndingEffect.BLACK, 1000),
            new Theme("Rennen", "Reissschwenks, Tempo und Erschütterung", new int[] {Project.WHIP, Project.SPIN_ZOOM}, new int[] {Project.WHIP, Project.WHIP_UP, Project.THROUGH}, new int[] {Project.SHAKE, Project.WHIP, Project.ZOOM}, Project.Text.FLY, 2, 3, 0, EndingEffect.ZOOM, 1000),
            new Theme("Freestyle", "Rollen, Loopings und Strudel", new int[] {Project.ROLL, Project.TURN_IN}, new int[] {Project.SWIRL, Project.ROLL, Project.SPIN}, new int[] {Project.SPIN, Project.ZOOM_OUT, Project.ZOOM}, Project.Text.ZOOM_IN, 1, 0, 1, EndingEffect.AWAY, 1200),
            new Theme("Tiefflug", "Hinein, hindurch und darüber hinweg", new int[] {Project.THROUGH, Project.ZOOM}, new int[] {Project.WHIP_UP, Project.THROUGH, Project.ZOOM_OUT}, new int[] {Project.ZOOM, Project.ZOOM_OUT}, Project.Text.FLY, 1, 7, 0, EndingEffect.ZOOM, 1500),
            new Theme("Beat", "Jeder Akzent sitzt: Blitze, Stösse und Rütteln", new int[] {Project.FLASH, Project.SPIN_ZOOM}, new int[] {Project.FLASH, Project.ZOOM, Project.SHAKE}, new int[] {Project.SHAKE, Project.ZOOM, Project.ZOOM_OUT}, Project.Text.PULSE, 1, 2, 0, EndingEffect.BLACK, 800),
            new Theme("Trailer", "Schwarzblenden und harte Schläge wie im Kino", new int[] {Project.FLASH, Project.SHAKE}, new int[] {Project.BLACK}, new int[] {Project.BLACK, Project.CUT}, Project.Text.ZOOM_OUT, 2, 0, 1, EndingEffect.BARS, 1500),
            new Theme("Neon", "Licht, Streifen und Störungen bei Nacht", new int[] {Project.LIGHT, Project.GLITCH}, new int[] {Project.STRIPES, Project.GLITCH, Project.FLASH}, new int[] {Project.DIAGONAL, Project.LIGHT}, Project.Text.GLITCH, 2, 5, 0, EndingEffect.GLITCH, 1500),
            new Theme("Retro", "Grobe Pixel und Schieber wie im alten Videospiel", new int[] {Project.PIXELS, Project.FLASH}, new int[] {Project.PIXELS, Project.TILES}, new int[] {Project.PUSH, Project.STRIPES}, Project.Text.TYPE, 4, 8, 0, EndingEffect.TUBE, 1200),
            new Theme("Sonnenuntergang", "Warmes Licht und sanftes Verschwimmen", new int[] {Project.LIGHT}, new int[] {Project.LIGHT, Project.BLUR}, new int[] {Project.FADE, Project.LIGHT}, Project.Text.FADE, 3, 3, 0, EndingEffect.BLUR, 2500),
            new Theme("Eis", "Klare Kanten und kühle Unschärfe", new int[] {Project.FLASH, Project.BLUR}, new int[] {Project.DIAGONAL, Project.BLUR}, new int[] {Project.FADE, Project.DIAGONAL}, Project.Text.FADE, 2, 7, 0, EndingEffect.WHITE, 2000),
            new Theme("Natur", "Ruhige Blenden und runde Öffnungen", new int[] {Project.LIGHT, Project.CIRCLE}, new int[] {Project.CIRCLE, Project.FADE}, new int[] {Project.FADE, Project.CUT}, Project.Text.FADE, 3, 8, 0, EndingEffect.IRIS, 2000),
            new Theme("Dokumentation", "Sachlich, nur Blenden an neuen Abschnitten", new int[] {Project.FADE}, new int[] {Project.BLACK, Project.FADE}, new int[] {Project.CUT}, Project.Text.TYPE, 4, 0, 0, EndingEffect.BLACK, 2000),
            new Theme("Reisetagebuch", "Umblättern und Aufklappen wie im Album", new int[] {Project.DOORS, Project.PUSH}, new int[] {Project.PUSH, Project.TILES}, new int[] {Project.PUSH, Project.FADE}, Project.Text.TYPE, 4, 0, 0, EndingEffect.FADED, 2500),
            new Theme("Geometrie", "Würfel, Kreise, Kacheln und Diagonalen", new int[] {Project.CUBE, Project.CIRCLE}, new int[] {Project.TILES, Project.DIAGONAL, Project.DOORS}, new int[] {Project.DIAGONAL, Project.CIRCLE, Project.STRIPES}, Project.Text.POP, 2, 7, 0, EndingEffect.IRIS, 1500),
            new Theme("Wirbelsturm", "Alles dreht sich", new int[] {Project.SWIRL, Project.SPIN_ZOOM}, new int[] {Project.SPIN, Project.ROLL, Project.TURN_IN}, new int[] {Project.SWIRL, Project.SPIN}, Project.Text.FLY, 1, 6, 0, EndingEffect.AWAY, 1500),
            new Theme("Albtraum", "Zerfliessen, Dunkelheit und Aussetzer", new int[] {Project.GLITCH, Project.BLACK}, new int[] {Project.MELT, Project.BLACK}, new int[] {Project.MELT, Project.GLITCH, Project.CUT}, Project.Text.GLITCH, 3, 4, 0, EndingEffect.GLITCH, 2000),
            new Theme("Sanft", "Nur weiches Überblenden", new int[] {Project.FADE}, new int[] {Project.FADE}, new int[] {Project.FADE}, Project.Text.FADE, 0, 0, 0, EndingEffect.BLACK, 3000)};
    /** Reihenfolge in der Auswahl: die schlichten zuletzt. */
    private static final int[] LAST = {7, 8};

    /** Kennung eines eigenen Themes, sonst null. */
    final String id;
    final String title, about;
    final int[] strong, section, bar;
    final int effect, font, colour;
    /** Wie der Film ausklingt, siehe EndingEffect, und wie lange in ms. */
    final int end, endMs;
    /** 1: der Titel steht auf einer Farbflaeche und gibt das Video frei. */
    private final int opener;

    private Theme(String title, String about, int[] strong, int[] section, int[] bar, int effect, int font, int colour, int opener, int end, int endMs) {
        this.end = end; this.endMs = endMs;
        this.id = null;
        this.title = title; this.about = about; this.strong = strong; this.section = section; this.bar = bar;
        this.effect = effect; this.font = font; this.colour = opener == 1 ? 1 : colour; this.opener = opener;
    }

    /** Eigenes Theme; eine leere Liste bedeutet harte Schnitte. */
    Theme(String id, String title, int[] strong, int[] section, int[] bar, int effect, int font, int colour, int end, int endMs) {
        this.end = clamp(end, EndingEffect.NAMES.length); this.endMs = Math.max(EndingEffect.LEAST, Math.min(EndingEffect.MOST, endMs));
        this.id = id; this.title = title;
        this.strong = usable(strong); this.section = usable(section); this.bar = usable(bar);
        this.effect = clamp(effect, Project.Text.EFFECTS.length); this.font = clamp(font, Project.Text.FONTS.length); this.colour = clamp(colour, Project.Text.COLOURS.length);
        opener = this.effect >= Project.Text.CUTOUT ? 1 : 0;
        int n = 0;
        for (int t : all()) if (t != Project.CUT) n++;
        about = "Eigenes Theme, " + (n == 0 ? "nur harte Schnitte" : n == 1 ? "ein Übergang" : n + " Übergänge");
    }

    private static int clamp(int v, int count) { return Math.max(0, Math.min(count - 1, v)); }

    private static int[] usable(int[] in) {
        int[] out = java.util.Arrays.stream(in).filter(t -> t >= 0 && t < Project.TRANSITIONS.length).distinct().toArray();
        return out.length == 0 ? new int[] {Project.CUT} : out;
    }

    /** Mitgelieferte in der Reihenfolge der Auswahl. */
    static List<Theme> given() {
        List<Theme> out = new ArrayList<>(java.util.Arrays.asList(GIVEN));
        for (int i : LAST) { out.remove(GIVEN[i]); out.add(GIVEN[i]); }
        return out;
    }

    /** Dasselbe Theme, auch wenn ein eigenes inzwischen geaendert wurde. */
    boolean same(Theme o) { return this == o || id != null && id.equals(o.id); }

    JSONObject write() throws JSONException {
        return new JSONObject().put("id", id).put("title", title).put("strong", list(strong)).put("section", list(section)).put("bar", list(bar)).put("effect", effect).put("font", font).put("colour", colour).put("end", end).put("endMs", endMs);
    }

    static Theme read(JSONObject o) throws JSONException {
        return new Theme(o.getString("id"), o.getString("title"), list(o.getJSONArray("strong")), list(o.getJSONArray("section")), list(o.getJSONArray("bar")), o.getInt("effect"), o.getInt("font"), o.getInt("colour"), o.optInt("end", EndingEffect.BLACK), o.optInt("endMs", 1500));
    }

    private static JSONArray list(int[] in) { JSONArray a = new JSONArray(); for (int v : in) a.put(v); return a; }
    private static int[] list(JSONArray a) throws JSONException { int[] out = new int[a.length()]; for (int i = 0; i < out.length; i++) out[i] = a.getInt(i); return out; }

    /** Im Projekt steht ein eigenes Theme vollstaendig, damit es auch nach dem Loeschen aus der Liste noch gilt. */
    void into(JSONObject project) throws JSONException {
        project.put("theme", Math.max(0, java.util.Arrays.asList(GIVEN).indexOf(this)));
        if (id != null) project.put("ownTheme", write());
    }

    static Theme from(JSONObject project) throws JSONException {
        JSONObject own = project.optJSONObject("ownTheme");
        return own != null ? read(own) : GIVEN[clamp(project.optInt("theme"), GIVEN.length)];
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("themes", Context.MODE_PRIVATE); }

    /** Eigene Themes, das neueste zuerst. */
    static List<Theme> own(Context c) {
        List<Theme> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("eigene", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(read(a.getJSONObject(i)));
        } catch (JSONException e) { Log.w("videoschnitt", "Eigene Themes", e); }
        return out;
    }

    /** Fuegt es hinzu oder ersetzt das mit derselben Kennung. */
    void keep(Context c) {
        List<Theme> all = own(c);
        int at = 0;
        while (at < all.size() && !same(all.get(at))) at++;
        if (at < all.size()) all.set(at, this); else all.add(0, this);
        store(c, all);
    }

    void delete(Context c) {
        List<Theme> all = own(c);
        all.removeIf(this::same);
        store(c, all);
    }

    private static void store(Context c, List<Theme> all) {
        JSONArray a = new JSONArray();
        try { for (Theme t : all) a.put(t.write()); } catch (JSONException e) { throw new IllegalStateException(e); }
        prefs(c).edit().putString("eigene", a.toString()).apply();
    }

    void style(Project.Text t) { t.effect = effect; t.font = font; t.colour = colour; if (opener == 1) t.place = 1; }

    /** Alle Uebergaenge dieses Themes, fuer die Vorschau. */
    int[] all() {
        java.util.LinkedHashSet<Integer> out = new java.util.LinkedHashSet<>();
        for (int[] list : new int[][] {strong, section, bar}) for (int t : list) if (t != Project.CUT) out.add(t);
        if (out.isEmpty()) out.add(Project.CUT);
        return out.stream().mapToInt(i -> i).toArray();
    }

    /** Waehlt fuer jeden Schnitt den Uebergang nach dem, was die Musik an dieser Stelle tut. */
    void apply(Project p) {
        Beats beats = p.music == null || p.music.beats == null || !p.music.beats.found() ? null : p.music.grid();
        long at = 0, shift = beats == null ? 0 : p.music.shift();
        int onset = beats != null && p.music.late() ? p.music.beats.lead(p.music.atMs) : -1;
        int a = 0, b = 0, c = 0, first = beats == null ? 0 : beats.nearest(shift);
        for (int i = 0; i < p.clips.size(); i++) {
            Project.Clip clip = p.clips.get(i);
            clip.transition = Project.CUT;
            Project.Clip before = i == 0 ? null : p.clips.get(i - 1);
            // Laeuft dieselbe Aufnahme weiter (Tempowechsel), soll nichts dazwischenkommen
            boolean goesOn = before != null && before.uri.equals(clip.uri) && Math.abs(before.endMs - clip.startMs) < 40;
            if (before != null && !goesOn) {
                int accent = i % 6 == 0 ? AutoCut.STRONG : i % 3 == 0 ? AutoCut.SOFT : AutoCut.HARD;
                boolean two = i % 2 == 0;
                if (beats != null) {
                    int n = beats.nearest(at + shift);
                    boolean on = Math.abs(beats.times[n] - (at + shift)) < 70;
                    accent = !on ? AutoCut.HARD : n == onset ? AutoCut.STRONG : beats.energy[n] - beats.energy[Math.max(0, n - 4)] > 0.3f ? AutoCut.STRONG : (n - first) % 16 == 0 ? AutoCut.SOFT : AutoCut.HARD;
                    two = on && (n - first) % 8 == 0;
                }
                if (accent == AutoCut.STRONG) clip.transition = strong[a++ % strong.length];
                else if (accent == AutoCut.SOFT) clip.transition = section[b++ % section.length];
                else if (two) clip.transition = bar[c++ % bar.length];
            }
            at += clip.durationMs();
        }
        for (Project.Text t : p.texts) if (t.themed) {
            boolean typed = t.effect == Project.Text.TYPE;
            style(t);
            if (!typed) t.fit(p.durationMs() - t.atMs);
        }
    }

}
