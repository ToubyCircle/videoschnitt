package de.videoschnitt;

import android.content.Context;
import android.net.Uri;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Geladene LUTs; die App bewahrt eine eigene Kopie auf, damit sie auch ohne die Datei weiter gelten. */
final class Luts {
    private static final Map<String, Grade.Lut> READY = new ConcurrentHashMap<>();

    private Luts() {}

    private static File folder(Context c) { File f = new File(c.getFilesDir(), "luts"); f.mkdirs(); return f; }

    static File file(Context c, String name) { return new File(folder(c), name.replaceAll("[/\\\\]", "_") + ".cube"); }

    static String[] names(Context c) {
        String[] n = folder(c).list((d, s) -> s.endsWith(".cube"));
        if (n == null) return new String[0];
        for (int i = 0; i < n.length; i++) n[i] = n[i].substring(0, n[i].length() - 5);
        Arrays.sort(n, String.CASE_INSENSITIVE_ORDER);
        return n;
    }

    /** null, wenn es sie nicht (mehr) gibt. */
    static Grade.Lut get(Context c, String name) {
        if (name.isEmpty()) return null;
        Grade.Lut l = READY.get(name);
        if (l != null) return l;
        try (InputStreamReader in = new InputStreamReader(new FileInputStream(new File(folder(c), name + ".cube")), StandardCharsets.UTF_8)) {
            l = Grade.Lut.read(in);
            READY.put(name, l);
            return l;
        } catch (IOException e) { Log.w("videoschnitt", "LUT", e); return null; }
    }

    /** Uebernimmt eine LUT aus einer Projektdatei; gibt es unter dem Namen schon eine andere, bekommt sie einen neuen. Liefert ihren Namen. */
    static String adopt(Context c, String wanted, byte[] data) throws IOException {
        String base = wanted.replaceAll("[^\\p{L}\\p{N} ._()-]", "_").trim(), name;
        if (base.isEmpty() || base.startsWith(".")) base = "LUT " + base;
        name = base;
        for (int n = 2; file(c, name).exists(); n++) {
            if (Arrays.equals(java.nio.file.Files.readAllBytes(file(c, name).toPath()), data)) return name;
            name = base + " " + n;
        }
        Grade.Lut l = Grade.Lut.read(new StringReader(new String(data, StandardCharsets.UTF_8)));
        try (FileOutputStream out = new FileOutputStream(file(c, name))) { out.write(data); }
        READY.put(name, l);
        return name;
    }

    static String add(Context c, Uri uri) throws IOException {
        String name = Media.name(c, uri).replaceAll("(?i)\\.cube$", "").replaceAll("[^\\p{L}\\p{N} ._()-]", "_").trim();
        if (name.isEmpty() || name.startsWith(".")) name = "LUT " + name;
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException("Datei nicht lesbar");
            byte[] part = new byte[65536];
            for (int n; (n = in.read(part)) > 0; ) { all.write(part, 0, n); if (all.size() > 80_000_000) throw new IOException("Diese Datei ist zu gross für eine LUT."); }
        }
        Grade.Lut l = Grade.Lut.read(new StringReader(new String(all.toByteArray(), StandardCharsets.UTF_8)));
        try (FileOutputStream out = new FileOutputStream(new File(folder(c), name + ".cube"))) { all.writeTo(out); }
        READY.put(name, l);
        return name;
    }
}
