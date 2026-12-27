package de.videoschnitt;

import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.util.Log;
import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/** Berechnet Stabilisierungen im Voraus und haelt sie bereit, dazu die Liste der Objektive. */
final class Steadies {
    static final String[] LEVELS = {"Aus", "Leicht", "Mittel", "Stark"};
    static final String[] LOOKS = {"Verzerrung lassen", "Gerade Linien", "Natürlich, Rand weniger gestreckt"};
    private static final double[] STRAIGHT = {0.01, 1, 0.6};
    private static final Map<String, Steady> READY = new ConcurrentHashMap<>();
    private static final Map<String, String> FAILED = new ConcurrentHashMap<>();
    private static List<String> lenses;

    private Steadies() {}

    static boolean active(Project.Clip c) { return c.steady > 0 && c.motion || c.look > 0; }

    private static String key(Project p, Project.Clip c) { return c.uri + "|" + c.steady + "|" + c.look + "|" + c.lens + "|" + p.format; }

    static Steady get(Project p, Project.Clip c) { return active(c) ? READY.get(key(p, c)) : null; }

    static boolean missing(Project p) {
        for (Project.Clip c : p.clips) if (active(c) && !READY.containsKey(key(p, c)) && !FAILED.containsKey(key(p, c))) return true;
        return false;
    }

    /** Gibt eine Meldung zurueck, wenn ein Clip nicht stabilisiert werden konnte, sonst null. */
    static String prepare(Context context, Project p, IntConsumer percent, BooleanSupplier cancelled) {
        String problem = null;
        Telemetry data = null;
        String from = null;
        List<Project.Clip> open = new ArrayList<>();
        for (Project.Clip c : p.clips) if (active(c) && !READY.containsKey(key(p, c))) open.add(c);
        for (int i = 0; i < open.size() && !cancelled.getAsBoolean(); i++) {
            Project.Clip c = open.get(i);
            String key = key(p, c);
            if (READY.containsKey(key)) continue;
            int done = i;
            try {
                if (!c.uri.equals(from)) {
                    data = telemetry(context, c.uri, false, x -> percent.accept((100 * done + x * 9 / 10) / open.size()), cancelled);
                    from = c.uri;
                }
                if (cancelled.getAsBoolean()) break;
                Lens lens = c.lens.isEmpty() ? data == null ? null : data.lens : lens(context, c.lens);
                if (lens == null) throw new IOException("Objektiv fehlt");
                double[] ratio = {Project.RATIOS[p.format][0], Project.RATIOS[p.format][1]};
                READY.put(key, new Steady(data, lens, c.steady, STRAIGHT[c.look], ratio[0] / ratio[1], c.sourceMs));
                Log.i("videoschnitt", "Stabilisierung " + c.name + ": " + (data == null ? "nur Objektiv" : data.camera + ", " + data.times.length + " Messungen, Auslesen " + data.readoutMs + " ms") + ", " + lens.name);
            } catch (IOException | RuntimeException e) {
                Log.w("videoschnitt", "Stabilisierung " + c.name, e);
                FAILED.put(key, String.valueOf(e.getMessage()));
                problem = c.name + " konnte nicht stabilisiert werden: " + e.getMessage();
            }
        }
        return problem;
    }

    static Telemetry telemetry(Context context, String uri, boolean headOnly, IntConsumer percent, BooleanSupplier cancelled) throws IOException {
        try (ParcelFileDescriptor f = context.getContentResolver().openFileDescriptor(Uri.parse(uri), "r")) {
            if (f == null) throw new IOException("Datei nicht lesbar");
            try (FileInputStream in = new FileInputStream(f.getFileDescriptor())) { return Telemetry.read(in.getChannel(), headOnly, percent, cancelled); }
        } catch (SecurityException e) { throw new IOException("Kein Zugriff mehr auf die Datei", e); }
    }

    static synchronized List<String> lenses(Context c) throws IOException {
        if (lenses != null) return lenses;
        List<String> all = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getAssets().open("objektive.tsv"), StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null;) all.add(line);
        }
        return lenses = all;
    }

    /** Anzeigename einer Zeile, zugleich ihr Schluessel im Projekt. */
    static String lensName(String line) { int a = line.indexOf('\t'); return line.substring(0, a) + ", " + line.substring(a + 1, line.indexOf('\t', a + 1)); }

    static double lensRatio(String line) { return Double.parseDouble(line.split("\t", 4)[2]); }

    private static Lens lens(Context c, String name) throws IOException {
        for (String line : lenses(c)) if (lensName(line).equals(name)) return Lens.parse(line);
        return null;
    }
}
