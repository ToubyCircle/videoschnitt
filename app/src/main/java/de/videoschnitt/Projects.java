package de.videoschnitt;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Alle Projekte des Nutzers, je eines pro Datei; eines davon ist geoeffnet. */
final class Projects {
    static final class Entry {
        final String id, name;
        final long changed;
        Entry(String id, String name, long changed) { this.id = id; this.name = name; this.changed = changed; }
    }

    private Projects() {}

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("projekte", Context.MODE_PRIVATE); }

    private static File folder(Context c) {
        File f = new File(c.getFilesDir(), "projekte");
        if (!f.exists() && !f.mkdirs()) Log.w("videoschnitt", "Projektordner fehlt");
        return f;
    }

    private static File file(Context c, String id) { return new File(folder(c), id + ".json"); }

    private static File broken(Context c, String id) { return new File(folder(c), id + ".defekt"); }

    static synchronized String current(Context c) {
        String id = prefs(c).getString("current", null);
        if (id != null && file(c, id).exists()) return id;
        // Bis Version 1.5 gab es nur einen Film
        File old = new File(c.getFilesDir(), "projekt.json");
        List<Entry> all = list(c);
        if (id == null && old.exists()) {
            id = create(c, "Mein erster Film");
            if (!old.renameTo(file(c, id))) Log.w("videoschnitt", "Alter Film nicht uebernommen");
        } else if (!all.isEmpty()) id = all.get(0).id;
        else id = create(c, suggestion());
        open(c, id);
        return id;
    }

    static String suggestion() { return "Film vom " + new SimpleDateFormat("d. MMMM", Locale.GERMAN).format(new Date()); }

    /** Ein anderes Projekt mit diesem Namen oder null; Gross- und Kleinschreibung zaehlt nicht. */
    static Entry named(Context c, String name, String except) {
        for (Entry e : list(c)) if (!e.id.equals(except) && e.name.trim().equalsIgnoreCase(name.trim())) return e;
        return null;
    }

    /** Der Name selbst, wenn er frei ist, sonst mit der naechsten freien Nummer: Name (2), Name (3) und so weiter. */
    static String free(Context c, String name, String except) {
        List<String> have = new ArrayList<>();
        for (Entry e : list(c)) if (!e.id.equals(except)) have.add(e.name);
        return free(name, have);
    }

    static String free(String name, List<String> have) {
        java.util.Set<String> taken = new java.util.HashSet<>();
        for (String h : have) taken.add(h.trim().toLowerCase(Locale.ROOT));
        if (!taken.contains(name.trim().toLowerCase(Locale.ROOT))) return name;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(.*\\S) \\((\\d{1,6})\\)").matcher(name.trim());
        String base = m.matches() ? m.group(1) : name.trim();
        int n = m.matches() ? Math.max(2, Integer.parseInt(m.group(2)) + 1) : 2;
        while (taken.contains((base + " (" + n + ")").toLowerCase(Locale.ROOT))) n++;
        return base + " (" + n + ")";
    }

    static void open(Context c, String id) { prefs(c).edit().putString("current", id).apply(); }

    static String create(Context c, String name) {
        String id = Long.toString(System.currentTimeMillis(), 36);
        while (file(c, id).exists()) id += "x";
        prefs(c).edit().putString("name " + id, name).apply();
        write(c, id, new Project().write());
        return id;
    }

    static String name(Context c, String id) { return prefs(c).getString("name " + id, "Film"); }

    static void rename(Context c, String id, String name) { prefs(c).edit().putString("name " + id, name).apply(); }

    static SharedPreferences kit(Context c, String id) { return c.getSharedPreferences("werkzeuge_" + id, Context.MODE_PRIVATE); }

    // ---------- Versionen ----------
    // Die geoeffnete Version steht in der Datei des Projekts, die uebrigen liegen unter ihrer Nummer im Ordner daneben.

    static final class Version {
        final int number;
        final String name;
        final long changed;
        final boolean open;
        final Project project;
        Version(Project p, long changed, boolean open) { number = p.version; name = p.versionTitle(); this.changed = changed; this.open = open; project = p; }
    }

    private static File slots(Context c, String id) { return new File(folder(c), id + ".versionen"); }
    private static File slot(Context c, String id, int number) { return new File(slots(c, id), number + ".json"); }

    static int active(Context c, String id) { return read(c, id).version; }

    /** Neueste Nummer zuerst. */
    static List<Version> versions(Context c, String id) {
        List<Version> out = new ArrayList<>();
        Project now = read(c, id);
        out.add(new Version(now, file(c, id).lastModified(), true));
        File[] files = slots(c, id).listFiles((d, n) -> n.endsWith(".json"));
        if (files != null) for (File f : files) {
            try {
                Project p = Project.read(text(f));
                if (p.version != now.version) out.add(new Version(p, f.lastModified(), false));
            } catch (org.json.JSONException e) { Log.w("videoschnitt", "Version", e); }
        }
        out.sort((a, b) -> b.number - a.number);
        return out;
    }

    /** Nummer und Inhalt aller Versionen. */
    static java.util.TreeMap<Integer, String> texts(Context c, String id) {
        java.util.TreeMap<Integer, String> out = new java.util.TreeMap<>();
        for (Version v : versions(c, id)) out.put(v.number, v.project.write());
        return out;
    }

    /** Haelt den jetzigen Stand fest und arbeitet in einer Kopie mit der naechsten Nummer weiter. */
    static void newVersion(Context c, String id, String name) throws IOException {
        int most = 0;
        for (Version v : versions(c, id)) most = Math.max(most, v.number);
        put(c, id);
        Project p = read(c, id);
        p.version = most + 1;
        p.versionName = name;
        if (!write(c, id, p.write())) throw new IOException("Kein Platz zum Speichern.");
    }

    static int nextVersion(Context c, String id) { return versions(c, id).get(0).number + 1; }

    /** Oeffnet eine andere Version; die bisherige bleibt, wie sie ist. */
    static void openVersion(Context c, String id, int number) throws IOException {
        if (number == active(c, id)) return;
        File from = slot(c, id, number);
        String json = text(from);
        try { Project.read(json); } catch (org.json.JSONException e) { throw new IOException("Diese Version ist nicht lesbar.", e); }
        put(c, id);
        if (!write(c, id, json)) throw new IOException("Kein Platz zum Speichern.");
        if (active(c, id) == number && !from.delete()) Log.w("videoschnitt", "Version doppelt");
    }

    /** Legt die geoeffnete Version zu den uebrigen. */
    private static void put(Context c, String id) throws IOException {
        String now = text(c, id);
        if (now.isEmpty()) throw new IOException("Das Projekt ist nicht lesbar.");
        slots(c, id).mkdirs();
        long changed = file(c, id).lastModified();
        File to = slot(c, id, active(c, id));
        if (!write(to, now)) throw new IOException("Kein Platz zum Speichern.");
        to.setLastModified(changed);
    }

    static void deleteVersion(Context c, String id, int number) { if (number != active(c, id) && !slot(c, id, number).delete()) Log.w("videoschnitt", "Version nicht geloescht"); }

    static void renameVersion(Context c, String id, int number, String name) {
        boolean open = number == active(c, id);
        File f = open ? file(c, id) : slot(c, id, number);
        long changed = f.lastModified();
        try { Project p = Project.read(text(f)); p.versionName = name; write(f, p.write()); f.setLastModified(changed); }
        catch (org.json.JSONException e) { Log.w("videoschnitt", "Version", e); }
    }

    /** Name in der zuletzt geoeffneten Projektdatei; war er vergeben, traegt das Projekt eine Nummer. */
    static volatile String wished = "";

    /** Projekt aus einer Datei. */
    static String adopt(Context c, String name, java.util.TreeMap<Integer, String> versions, int active) throws IOException {
        String id = create(c, free(c, name, null));
        wished = name;
        slots(c, id).mkdirs();
        for (java.util.Map.Entry<Integer, String> v : versions.entrySet()) if (!write(v.getKey() == active ? file(c, id) : slot(c, id, v.getKey()), v.getValue())) { delete(c, id); throw new IOException("Kein Platz zum Speichern."); }
        return id;
    }

    /** Aufnahmen und Lieder aus geoeffneten Projektdateien. */
    static File media(Context c) { return new File(c.getFilesDir(), "projektmedien"); }

    /** Aus dem Internet geladene Lieder. */
    static File songs(Context c) { return new File(c.getFilesDir(), "musik"); }

    static String copy(Context c, String id) {
        String made = create(c, free(c, name(c, id) + " (Kopie)", null));
        write(c, made, read(c, id).write());
        for (Version v : versions(c, id)) if (!v.open) { slots(c, made).mkdirs(); write(slot(c, made, v.number), v.project.write()); }
        SharedPreferences.Editor e = kit(c, made).edit();
        for (java.util.Map.Entry<String, ?> x : kit(c, id).getAll().entrySet()) {
            if (x.getValue() instanceof Integer) e.putInt(x.getKey(), (Integer) x.getValue());
            else if (x.getValue() instanceof Float) e.putFloat(x.getKey(), (Float) x.getValue());
            else e.putString(x.getKey(), String.valueOf(x.getValue()));
        }
        e.apply();
        return made;
    }

    static void delete(Context c, String id) {
        if (!file(c, id).delete()) Log.w("videoschnitt", "Projekt nicht geloescht");
        File[] old = slots(c, id).listFiles();
        if (old != null) for (File f : old) f.delete();
        slots(c, id).delete();
        broken(c, id).delete();
        prefs(c).edit().remove("name " + id).apply();
        c.deleteSharedPreferences("werkzeuge_" + id);
        // Zugriff auf Dateien zurueckgeben, die kein Projekt mehr braucht; Android erlaubt nur eine begrenzte Zahl
        StringBuilder rest = new StringBuilder();
        gather(folder(c), rest);
        File[] sets = media(c).listFiles();
        if (sets != null) for (File d : sets) {
            File[] in = d.listFiles();
            if (in != null) for (File f : in) if (rest.indexOf(android.net.Uri.fromFile(f).toString()) < 0) f.delete();
            d.delete(); // gelingt nur, wenn er leer ist
        }
        // Geladene Lieder; frische bleiben, denn im offenen Projekt kann Rueckgaengig sie noch zurueckholen
        File[] songs = songs(c).listFiles();
        if (songs != null) for (File f : songs) if (System.currentTimeMillis() - f.lastModified() > 86_400_000 && rest.indexOf(android.net.Uri.fromFile(f).toString()) < 0) f.delete();
        Library.tidy(c, rest.toString());
        for (UriPermission p : c.getContentResolver().getPersistedUriPermissions())
            if (rest.indexOf(p.getUri().toString()) < 0) c.getContentResolver().releasePersistableUriPermission(p.getUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    /** Text aller Projekte, um zu sehen, welche Dateien sie noch brauchen. */
    static String everything(Context c) { StringBuilder all = new StringBuilder(); gather(folder(c), all); return all.toString(); }

    /** Rohtext aller Projekte und Versionen, auch der gerade nicht lesbaren: Was darin vorkommt, wird noch gebraucht. */
    private static void gather(File from, StringBuilder into) {
        File[] files = from.listFiles();
        if (files != null) for (File f : files) if (f.isDirectory()) gather(f, into); else into.append(text(f).replace("\\/", "/"));
    }

    /** Zuletzt bearbeitete zuerst. */
    static List<Entry> list(Context c) {
        List<Entry> out = new ArrayList<>();
        File[] files = folder(c).listFiles((d, n) -> n.endsWith(".json"));
        if (files != null) for (File f : files) { String id = f.getName().replace(".json", ""); out.add(new Entry(id, name(c, id), f.lastModified())); }
        out.sort((a, b) -> Long.compare(b.changed, a.changed));
        return out;
    }

    static boolean write(Context c, String id, String json) { return write(file(c, id), json); }

    private static boolean write(File to, String json) {
        File part = new File(to.getPath() + ".neu");
        try (FileOutputStream out = new FileOutputStream(part)) { out.write(json.getBytes(StandardCharsets.UTF_8)); }
        catch (IOException e) { Log.w("videoschnitt", "Speichern", e); part.delete(); return false; }
        if (part.renameTo(to)) return true;
        Log.w("videoschnitt", "Speichern: Umbenennen fehlgeschlagen");
        return false;
    }

    private static String text(Context c, String id) { return text(file(c, id)); }

    private static String text(File f) {
        try { return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); }
        catch (IOException e) { Log.w("videoschnitt", "Laden", e); return ""; }
    }

    static Project read(Context c, String id) {
        String json = text(c, id);
        try { return Project.read(json); }
        catch (org.json.JSONException e) {
            Log.w("videoschnitt", "Laden", e);
            // Das leere Projekt wird spaeter darueber gespeichert, der alte Inhalt soll dabei nicht verloren gehen
            if (!json.isEmpty() && !broken(c, id).exists()) write(broken(c, id), json);
            return new Project();
        }
    }
}
