package de.videoschnitt;

import android.content.Context;
import android.net.Uri;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Soundsammlung fuer alle Projekte: eigene Kopien von Liedern und Geraeuschen, auch ohne Internet da. */
final class Library {
    static final int MUSIC = 0, NOISE = 1;
    /** Ab dieser Laenge gilt eine Datei erst einmal als Lied. */
    private static final long SONG = 45_000;

    static final class Entry {
        String file, name, credit = "";
        long durationMs;
        int kind;

        Uri uri(Context c) { return Uri.fromFile(new File(folder(c), file)); }

        JSONObject write() throws JSONException { return new JSONObject().put("file", file).put("name", name).put("credit", credit).put("length", durationMs).put("kind", kind); }

        static Entry read(JSONObject o) throws JSONException {
            Entry e = new Entry();
            e.file = o.getString("file"); e.name = o.getString("name"); e.credit = o.optString("credit"); e.durationMs = Math.max(0, o.optLong("length")); e.kind = o.optInt("kind") == NOISE ? NOISE : MUSIC;
            return e;
        }
    }

    private Library() {}

    static File folder(Context c) { return new File(c.getFilesDir(), "sammlung"); }

    private static File index(Context c) { return new File(c.getFilesDir(), "sammlung.json"); }

    /** Nach Namen geordnet; was keine Datei mehr hat, fehlt. */
    static synchronized List<Entry> list(Context c) {
        List<Entry> out = new ArrayList<>();
        if (!index(c).exists()) return out;
        try {
            JSONArray a = new JSONArray(new String(Files.readAllBytes(index(c).toPath()), StandardCharsets.UTF_8));
            for (int i = 0; i < a.length(); i++) { Entry e = Entry.read(a.getJSONObject(i)); if (new File(folder(c), e.file).exists()) out.add(e); }
        } catch (IOException | JSONException x) {
            // Verzeichnis beschaedigt: Die Dateien selbst sind noch da und sollen nicht verloren gehen
            Log.w("videoschnitt", "Sammlung", x);
            out.clear();
            File[] files = folder(c).listFiles((d, n) -> !n.endsWith(".teil"));
            if (files != null) for (File f : files) { Entry e = new Entry(); e.file = e.name = f.getName(); out.add(e); }
        }
        out.sort((a, b) -> Project.natural(a.name, b.name));
        return out;
    }

    private static void write(Context c, List<Entry> all) throws IOException {
        JSONArray a = new JSONArray();
        try { for (Entry e : all) a.put(e.write()); } catch (JSONException e) { throw new IOException(e); }
        File part = new File(index(c).getPath() + ".neu");
        try (FileOutputStream out = new FileOutputStream(part)) { out.write(a.toString().getBytes(StandardCharsets.UTF_8)); }
        if (!part.renameTo(index(c))) throw new IOException("Kein Platz zum Speichern");
    }

    /** Neuer Eintrag oder geaenderter mit derselben Datei. */
    static synchronized void keep(Context c, Entry e) throws IOException {
        List<Entry> all = list(c);
        all.removeIf(x -> x.file.equals(e.file));
        all.add(e);
        write(c, all);
    }

    /** Ist dieser Ton schon in der Sammlung? */
    static boolean has(Context c, Project.Sound s) {
        for (Entry e : list(c)) if (e.uri(c).toString().equals(s.uri) || !s.credit.isEmpty() && e.credit.equals(s.credit)) return true;
        return false;
    }

    /** Laedt einen Fund aus dem Internet in die Sammlung. */
    static Entry load(Context c, Openverse.Song s, String test, IntConsumer percent, BooleanSupplier stop) throws IOException {
        File f = Openverse.load(s, folder(c), test, percent, stop);
        Entry e = new Entry();
        e.file = f.getName(); e.name = s.title; e.credit = s.credit(); e.durationMs = s.durationMs; e.kind = s.effect ? NOISE : MUSIC;
        if (e.durationMs <= 0) {
            try { e.durationMs = Media.sound(c, Uri.fromFile(f)).sourceMs; }
            catch (IOException | RuntimeException x) { f.delete(); throw new IOException("Die Datei ist kein lesbarer Ton", x); }
        }
        keep(c, e);
        return e;
    }

    /** Der Fund, falls er schon in der Sammlung liegt, sonst null. */
    static Entry find(Context c, Openverse.Song s) {
        for (Entry e : list(c)) if (e.credit.equals(s.credit())) return e;
        return null;
    }

    /** Kopiert eine Datei hinein; das Original darf danach verschwinden. from: schon gelesene Angaben. */
    static Entry copy(Context c, Project.Sound from, BooleanSupplier stop) throws IOException {
        folder(c).mkdirs();
        Uri source = Uri.parse(from.uri);
        String shown = "file".equals(source.getScheme()) ? String.valueOf(source.getLastPathSegment()) : Media.name(c, source);
        String end = shown.contains(".") ? shown.substring(shown.lastIndexOf('.') + 1).replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT) : "";
        String id = Long.toString(System.currentTimeMillis(), 36);
        while (new File(folder(c), id + "." + end).exists()) id += "x";
        File out = new File(folder(c), end.isEmpty() ? id : id + "." + end), part = new File(folder(c), id + ".teil");
        try (InputStream in = c.getContentResolver().openInputStream(source); FileOutputStream to = new FileOutputStream(part)) {
            if (in == null) throw new IOException("Datei nicht lesbar");
            byte[] some = new byte[65536];
            for (int n; (n = in.read(some)) > 0; ) { if (stop.getAsBoolean()) throw new IOException("Abgebrochen"); to.write(some, 0, n); }
        } catch (IOException | SecurityException e) { part.delete(); throw new IOException("Die Datei liess sich nicht in die Sammlung kopieren", e); }
        if (!part.renameTo(out)) { part.delete(); throw new IOException("Kein Platz zum Speichern"); }
        Entry e = new Entry();
        e.file = out.getName(); e.credit = from.credit; e.durationMs = from.sourceMs; e.kind = from.beats != null || from.sourceMs >= SONG ? MUSIC : NOISE;
        e.name = from.name.equals(shown) && shown.lastIndexOf('.') > 0 ? shown.substring(0, shown.lastIndexOf('.')) : from.name;
        keep(c, e);
        return e;
    }

    /** Nimmt den Eintrag heraus. Die Datei bleibt, solange used (Text aller Projekte) sie noch nennt. */
    static synchronized void remove(Context c, Entry e, String used) throws IOException {
        List<Entry> all = list(c);
        all.removeIf(x -> x.file.equals(e.file));
        write(c, all);
        tidy(c, used);
    }

    /** Loescht Dateien, die weder in der Sammlung stehen noch in einem Projekt vorkommen. */
    static synchronized void tidy(Context c, String used) {
        File[] files = folder(c).listFiles();
        if (files == null) return;
        List<Entry> all = list(c);
        for (File f : files) {
            boolean needed = used.contains(Uri.fromFile(f).toString()) || System.currentTimeMillis() - f.lastModified() < 60_000 && f.getName().endsWith(".teil");
            for (Entry e : all) needed |= e.file.equals(f.getName());
            if (!needed && !f.delete()) Log.w("videoschnitt", "Sammlung: nicht geloescht");
        }
    }
}
