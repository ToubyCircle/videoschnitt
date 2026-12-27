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

    static String copy(Context c, String id) {
        String made = create(c, name(c, id) + " (Kopie)");
        write(c, made, read(c, id).write());
        SharedPreferences.Editor e = c.getSharedPreferences("werkzeuge_" + made, Context.MODE_PRIVATE).edit();
        for (java.util.Map.Entry<String, ?> x : c.getSharedPreferences("werkzeuge_" + id, Context.MODE_PRIVATE).getAll().entrySet()) {
            if (x.getValue() instanceof Integer) e.putInt(x.getKey(), (Integer) x.getValue());
            else if (x.getValue() instanceof Float) e.putFloat(x.getKey(), (Float) x.getValue());
            else e.putString(x.getKey(), String.valueOf(x.getValue()));
        }
        e.apply();
        return made;
    }

    static void delete(Context c, String id) {
        if (!file(c, id).delete()) Log.w("videoschnitt", "Projekt nicht geloescht");
        prefs(c).edit().remove("name " + id).apply();
        c.deleteSharedPreferences("werkzeuge_" + id);
        // Zugriff auf Dateien zurueckgeben, die kein Projekt mehr braucht; Android erlaubt nur eine begrenzte Zahl
        StringBuilder rest = new StringBuilder();
        for (Entry e : list(c)) rest.append(text(c, e.id).replace("\\/", "/"));
        for (UriPermission p : c.getContentResolver().getPersistedUriPermissions())
            if (rest.indexOf(p.getUri().toString()) < 0) c.getContentResolver().releasePersistableUriPermission(p.getUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    /** Zuletzt bearbeitete zuerst. */
    static List<Entry> list(Context c) {
        List<Entry> out = new ArrayList<>();
        File[] files = folder(c).listFiles((d, n) -> n.endsWith(".json"));
        if (files != null) for (File f : files) { String id = f.getName().replace(".json", ""); out.add(new Entry(id, name(c, id), f.lastModified())); }
        out.sort((a, b) -> Long.compare(b.changed, a.changed));
        return out;
    }

    static void write(Context c, String id, String json) {
        File part = new File(folder(c), id + ".neu");
        try (FileOutputStream out = new FileOutputStream(part)) { out.write(json.getBytes(StandardCharsets.UTF_8)); }
        catch (IOException e) { Log.w("videoschnitt", "Speichern", e); return; }
        if (!part.renameTo(file(c, id))) Log.w("videoschnitt", "Speichern: Umbenennen fehlgeschlagen");
    }

    private static String text(Context c, String id) {
        try { return new String(Files.readAllBytes(file(c, id).toPath()), StandardCharsets.UTF_8); }
        catch (IOException e) { Log.w("videoschnitt", "Laden", e); return ""; }
    }

    static Project read(Context c, String id) {
        try { return Project.read(text(c, id)); }
        catch (org.json.JSONException e) { Log.w("videoschnitt", "Laden", e); return new Project(); }
    }
}
