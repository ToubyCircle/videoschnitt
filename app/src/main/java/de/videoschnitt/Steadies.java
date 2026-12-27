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
    static final String[] ZOOMS = {"Passt sich laufend an", "Fest für den ganzen Clip", "Aus, schwarze Ränder"};
    static final String[] EDGES = {"Schwarz", "Gestreckt", "Gespiegelt"};
    /** Berechnet wird in Abschnitten, damit kleines Kuerzen nicht alles neu ausloest. */
    private static final long BLOCK = 10_000, MARGIN = 4000;
    private static final Map<String, Steady> READY = new ConcurrentHashMap<>();
    private static final Map<String, String> FAILED = new ConcurrentHashMap<>();
    private static List<String> lenses;
    // Zuletzt gelesene Lagedaten, damit das Verstellen eines Reglers schnell geht
    private static String lastUri;
    private static Telemetry last;

    private Steadies() {}

    static boolean active(Project.Clip c) { return c.fix && (c.ownLens || !c.lens.isEmpty()); }

    private static long from(Project.Clip c) { return Math.max(0, (c.startMs - MARGIN) / BLOCK * BLOCK); }
    private static long to(Project.Clip c) { return Math.min(c.sourceMs, ((c.endMs + MARGIN) / BLOCK + 1) * BLOCK); }

    private static String key(Project p, Project.Clip c) {
        // Ein fester Zoom richtet sich nach genau diesem Clip
        long a = c.zoomMode == Steady.FIXED ? c.startMs : from(c), b = c.zoomMode == Steady.FIXED ? c.endMs : to(c);
        return c.uri + "|" + c.lens + "|" + p.format + "|" + c.smooth + "|" + c.horizon + "|" + c.straight + "|" + c.zoomMode + "|" + c.mostZoom + "|" + c.readout + "|" + c.offset + "|" + a + "|" + b;
    }

    static Steady get(Project p, Project.Clip c) { return active(c) ? READY.get(key(p, c)) : null; }

    static boolean missing(Project p) {
        for (Project.Clip c : p.clips) if (active(c) && !READY.containsKey(key(p, c)) && !FAILED.containsKey(key(p, c))) return true;
        return false;
    }

    /** Gibt eine Meldung zurueck, wenn ein Clip nicht stabilisiert werden konnte, sonst null. */
    static synchronized String prepare(Context context, Project p, IntConsumer percent, BooleanSupplier cancelled) {
        String problem = null;
        List<Project.Clip> open = new ArrayList<>();
        java.util.Set<String> used = new java.util.HashSet<>();
        for (Project.Clip c : p.clips) if (active(c)) { used.add(key(p, c)); if (!READY.containsKey(key(p, c))) open.add(c); }
        if (READY.size() > 40) READY.keySet().retainAll(used);
        for (int i = 0; i < open.size() && !cancelled.getAsBoolean(); i++) {
            Project.Clip c = open.get(i);
            String key = key(p, c);
            if (READY.containsKey(key)) continue;
            int done = i;
            try {
                if (!c.uri.equals(lastUri)) {
                    last = null; lastUri = null;
                    Telemetry t = telemetry(context, c.uri, false, x -> percent.accept((100 * done + x * 9 / 10) / open.size()), cancelled);
                    if (cancelled.getAsBoolean()) break;
                    last = t; lastUri = c.uri;
                }
                Telemetry data = last;
                Lens lens = c.lens.isEmpty() ? data == null ? null : data.lens : lens(context, c.lens);
                if (lens == null) throw new IOException("Objektiv fehlt");
                Steady.Settings set = new Steady.Settings();
                set.smooth = c.motion ? c.smooth : 0;
                set.horizon = c.horizon; set.straight = c.straight; set.zoom = c.zoomMode; set.most = c.mostZoom;
                set.readoutMs = c.readout < 0 ? -1 : c.readout / 10.0;
                set.offsetMs = c.offset;
                boolean fixed = c.zoomMode == Steady.FIXED;
                Steady s = new Steady(data, lens, set, Project.RATIOS[p.format][0] / (double) Project.RATIOS[p.format][1], fixed ? c.startMs : from(c), fixed ? c.endMs : to(c));
                READY.put(key, s);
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
