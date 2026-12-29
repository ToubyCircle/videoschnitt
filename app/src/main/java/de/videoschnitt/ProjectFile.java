package de.videoschnitt;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.util.Log;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Ein Projekt als einzelne Datei: alle Versionen, Aufnahmen, Lieder, LUTs und Werkzeugeinstellungen. */
final class ProjectFile {
    static final String END = ".gyrocut";
    private static final int FORMAT = 1;

    /** Was in die Datei kommt. */
    static final class Contents {
        final String id;
        final Map<Integer, String> versions;
        /** Adresse und Name der Aufnahmen und Lieder. */
        final Map<String, String> media = new LinkedHashMap<>();
        final Set<String> luts = new LinkedHashSet<>(), missing = new LinkedHashSet<>();
        final Map<String, Long> sizes = new HashMap<>();
        long bytes;

        /** Oeffnet jede Datei kurz, deshalb im Hintergrund aufrufen. */
        Contents(Context c, String id) throws IOException {
            this.id = id;
            versions = Projects.texts(c, id);
            try { for (String s : versions.values()) collect(new JSONObject(s), media, luts); } catch (JSONException e) { throw new IOException("Das Projekt ist nicht lesbar.", e); }
            for (Iterator<Map.Entry<String, String>> i = media.entrySet().iterator(); i.hasNext(); ) {
                Map.Entry<String, String> m = i.next();
                long size = size(c, m.getKey());
                if (size == GONE) { missing.add(m.getValue()); i.remove(); continue; }
                sizes.put(m.getKey(), size);
                bytes += Math.max(0, size);
            }
        }
    }

    private static final long GONE = -2;

    private ProjectFile() {}

    /** Laenge in Bytes, -1 unbekannt, GONE nicht lesbar. */
    private static long size(Context c, String uri) {
        try (ParcelFileDescriptor f = c.getContentResolver().openFileDescriptor(Uri.parse(uri), "r")) { return f == null ? GONE : f.getStatSize(); }
        catch (IOException | RuntimeException e) { return GONE; }
    }

    private static boolean own(String uri) { return uri.startsWith("android.resource:"); }

    private static void collect(Object v, Map<String, String> media, Set<String> luts) throws JSONException {
        if (v instanceof JSONArray) for (int i = 0; i < ((JSONArray) v).length(); i++) collect(((JSONArray) v).get(i), media, luts);
        if (!(v instanceof JSONObject)) return;
        JSONObject o = (JSONObject) v;
        for (Iterator<String> k = o.keys(); k.hasNext(); ) {
            String key = k.next();
            Object x = o.get(key);
            if (key.equals("uri") && x instanceof String && !own((String) x)) { if (o.has("name") || !media.containsKey(x)) media.put((String) x, o.optString("name", "Datei")); }
            else if (key.equals("lut") && x instanceof String) { if (!((String) x).isEmpty()) luts.add((String) x); }
            else collect(x, media, luts);
        }
    }

    /** Setzt neue Adressen und LUT-Namen ein. */
    private static void swap(Object v, Map<String, String> media, Map<String, String> luts) throws JSONException {
        if (v instanceof JSONArray) for (int i = 0; i < ((JSONArray) v).length(); i++) swap(((JSONArray) v).get(i), media, luts);
        if (!(v instanceof JSONObject)) return;
        JSONObject o = (JSONObject) v;
        List<String> keys = new ArrayList<>();
        for (Iterator<String> k = o.keys(); k.hasNext(); ) keys.add(k.next());
        for (String key : keys) {
            Object x = o.get(key);
            if (key.equals("uri") && media.containsKey(String.valueOf(x))) o.put(key, media.get(x));
            else if (key.equals("lut") && luts.containsKey(String.valueOf(x))) o.put(key, luts.get(x));
            else swap(x, media, luts);
        }
    }

    private static String ending(String name, String uri) {
        for (String s : new String[] {name, String.valueOf(Uri.parse(uri).getLastPathSegment())}) {
            String e = s.substring(s.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
            if (s.indexOf('.') >= 0 && e.matches("[a-z0-9]{1,5}")) return e;
        }
        return "bin";
    }

    static void save(Context c, Contents all, Uri target, IntConsumer percent, BooleanSupplier stop) throws IOException {
        boolean done = false;
        try {
            JSONObject head = new JSONObject();
            JSONArray files = new JSONArray(), luts = new JSONArray(), numbers = new JSONArray();
            List<String> uris = new ArrayList<>(all.media.keySet()), names = new ArrayList<>(all.luts);
            try {
                for (int n : all.versions.keySet()) numbers.put(n);
                for (String u : uris) files.put(new JSONObject().put("from", u).put("name", all.media.get(u)).put("end", ending(all.media.get(u), u)).put("size", all.sizes.get(u)));
                for (String n : names) luts.put(n);
                JSONObject kit = new JSONObject();
                for (Map.Entry<String, ?> x : Projects.kit(c, all.id).getAll().entrySet()) {
                    String kind = x.getValue() instanceof Integer ? "i" : x.getValue() instanceof Float ? "f" : "s";
                    kit.put(x.getKey(), new JSONArray().put(kind).put(String.valueOf(x.getValue())));
                }
                head.put("format", FORMAT).put("name", Projects.name(c, all.id)).put("active", Projects.active(c, all.id)).put("versions", numbers).put("files", files).put("luts", luts).put("kit", kit);
            } catch (JSONException e) { throw new IOException(e); }
            long[] written = {0};
            try (Pack.Out out = new Pack.Out(new BufferedOutputStream(open(c, target), 1 << 18))) {
                out.put("projekt.json", head.toString().getBytes(StandardCharsets.UTF_8));
                for (Map.Entry<Integer, String> v : all.versions.entrySet()) out.put("version/" + v.getKey(), v.getValue().getBytes(StandardCharsets.UTF_8));
                for (int i = 0; i < names.size(); i++) {
                    File f = Luts.file(c, names.get(i));
                    if (f.exists()) try (InputStream in = new FileInputStream(f)) { out.put("lut/" + i, in, n -> { }, stop); }
                }
                for (int i = 0; i < uris.size(); i++) try (InputStream in = c.getContentResolver().openInputStream(Uri.parse(uris.get(i)))) {
                    if (in == null) throw new IOException("„" + all.media.get(uris.get(i)) + "“ ist nicht lesbar.");
                    out.put("medien/" + i, in, n -> { written[0] += n; percent.accept((int) Math.min(100, 100 * written[0] / Math.max(1, all.bytes))); }, stop);
                }
                out.end();
            }
            done = true;
            Log.i("videoschnitt", "Projektdatei geschrieben, " + written[0] + " Bytes Medien, " + all.versions.size() + " Versionen");
        } catch (SecurityException e) { throw new IOException("Kein Zugriff auf eine Datei", e); }
        finally {
            // Eine halbe Datei soll niemand fuer eine ganze halten
            if (!done) try { DocumentsContract.deleteDocument(c.getContentResolver(), target); } catch (Exception e) { Log.w("videoschnitt", "Rest nicht geloescht", e); }
        }
    }

    private static OutputStream open(Context c, Uri target) throws IOException {
        OutputStream out;
        try { out = c.getContentResolver().openOutputStream(target, "wt"); } // kuerzt eine vorhandene Datei
        catch (IOException | RuntimeException e) { out = c.getContentResolver().openOutputStream(target, "w"); }
        if (out == null) throw new IOException("Der Speicherort ist nicht beschreibbar.");
        return out;
    }

    /** Legt daraus ein neues Projekt an und liefert seine Kennung. */
    static String load(Context c, Uri from, IntConsumer percent, BooleanSupplier stop) throws IOException {
        File root = new File(Projects.media(c), Long.toString(System.currentTimeMillis(), 36));
        boolean done = false;
        try (InputStream raw = c.getContentResolver().openInputStream(from)) {
            if (raw == null) throw new IOException("Datei nicht lesbar");
            Pack.In in = new Pack.In(new BufferedInputStream(raw, 1 << 18));
            if (!"projekt.json".equals(in.next())) throw new IOException("Die Projektdatei ist beschädigt.");
            JSONObject head = new JSONObject(new String(in.bytes(20_000_000), StandardCharsets.UTF_8));
            if (head.getInt("format") > FORMAT) throw new IOException("Diese Datei stammt aus einer neueren Gyrocut-Version. Bitte aktualisiere die App.");
            JSONArray files = head.getJSONArray("files"), luts = head.getJSONArray("luts");
            Map<String, String> media = new HashMap<>(), looks = new HashMap<>();
            Set<Integer> copy = new LinkedHashSet<>();
            long total = 0, need = 0;
            for (int i = 0; i < files.length(); i++) {
                JSONObject f = files.getJSONObject(i);
                long size = Math.max(0, f.optLong("size"));
                total += size;
                // Auf demselben Geraet genuegt das Original, falls die App es noch lesen darf
                if (still(c, f.getString("from"), size)) continue;
                copy.add(i);
                need += size;
            }
            if (!root.mkdirs()) throw new IOException("Kein Platz für die Aufnahmen.");
            long free = root.getUsableSpace();
            if (need + 50_000_000 > free) throw new IOException("Zu wenig Speicher: gebraucht werden " + bytes(need) + ", frei sind " + bytes(free) + ".");
            TreeMap<Integer, String> versions = new TreeMap<>();
            long[] seen = {0};
            long all = Math.max(1, total);
            for (String name; (name = in.next()) != null; ) {
                int slash = name.indexOf('/');
                if (slash < 0) continue;
                int n;
                try { n = Integer.parseInt(name.substring(slash + 1)); } catch (NumberFormatException e) { continue; }
                if (name.startsWith("version/")) versions.put(n, new String(in.bytes(100_000_000), StandardCharsets.UTF_8));
                else if (name.startsWith("lut/") && n >= 0 && n < luts.length()) looks.put(luts.getString(n), Luts.adopt(c, luts.getString(n), in.bytes(80_000_000)));
                else if (name.startsWith("medien/") && n >= 0 && n < files.length()) {
                    java.util.function.LongConsumer count = b -> { seen[0] += b; percent.accept((int) Math.min(100, 100 * seen[0] / all)); };
                    if (!copy.contains(n)) { in.copy(null, count, stop); continue; }
                    String end = files.getJSONObject(n).optString("end", "bin");
                    File to = new File(root, n + "." + (end.matches("[a-z0-9]{1,5}") ? end : "bin"));
                    try (OutputStream o = new FileOutputStream(to)) { in.copy(o, count, stop); }
                    media.put(files.getJSONObject(n).getString("from"), Uri.fromFile(to).toString());
                }
            }
            if (versions.isEmpty()) throw new IOException("Die Projektdatei ist beschädigt.");
            for (Map.Entry<Integer, String> v : versions.entrySet()) {
                JSONObject o = new JSONObject(v.getValue());
                swap(o, media, looks);
                v.setValue(o.toString());
                Project.read(v.getValue()); // muss sich oeffnen lassen, bevor es in der Liste steht
            }
            int active = versions.containsKey(head.optInt("active")) ? head.optInt("active") : versions.lastKey();
            if (stop.getAsBoolean()) throw new IOException("Abgebrochen");
            String id = Projects.adopt(c, head.optString("name", "Film"), versions, active);
            SharedPreferences.Editor e = Projects.kit(c, id).edit();
            JSONObject kit = head.optJSONObject("kit");
            if (kit != null) for (Iterator<String> k = kit.keys(); k.hasNext(); ) {
                String key = k.next();
                JSONArray x = kit.getJSONArray(key);
                if (x.getString(0).equals("i")) e.putInt(key, Integer.parseInt(x.getString(1)));
                else if (x.getString(0).equals("f")) e.putFloat(key, Float.parseFloat(x.getString(1)));
                else e.putString(key, x.getString(1));
            }
            e.apply();
            done = true;
            Log.i("videoschnitt", "Projektdatei geoeffnet, " + media.size() + " Dateien kopiert, " + versions.size() + " Versionen");
            return id;
        } catch (JSONException | IllegalStateException | NumberFormatException e) { throw new IOException("Die Projektdatei ist beschädigt.", e); }
        catch (SecurityException e) { throw new IOException("Kein Zugriff auf die Datei", e); }
        finally {
            String[] kept = root.list();
            if (!done && kept != null) for (String f : kept) new File(root, f).delete();
            if (!done || kept == null || kept.length == 0) root.delete();
        }
    }

    private static boolean still(Context c, String uri, long size) {
        if (size <= 0) return false;
        for (UriPermission p : c.getContentResolver().getPersistedUriPermissions()) if (p.isReadPermission() && p.getUri().toString().equals(uri)) return size(c, uri) == size;
        return false;
    }

    static String bytes(long n) { return n >= 1_000_000_000 ? String.format(Locale.GERMAN, "%.1f GB", n / 1e9) : Math.max(1, Math.round(n / 1e6)) + " MB"; }
}
