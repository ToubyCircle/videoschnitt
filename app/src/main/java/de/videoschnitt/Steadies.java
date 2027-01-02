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

    static boolean active(Project.Clip c) { return c.fix && (c.ownLens || !c.lens.isEmpty() || !c.points.isEmpty()); }

    private static long from(Project.Clip c) { return Math.max(0, (c.startMs - MARGIN) / BLOCK * BLOCK); }
    private static long to(Project.Clip c) { return Math.min(c.sourceMs, ((c.endMs + MARGIN) / BLOCK + 1) * BLOCK); }

    /** Im Uebergang laeuft die Aufnahme noch kurz weiter. */
    private static long last(Project.Clip c) { return Math.min(c.sourceMs, c.endMs + (long) (TransitionEffect.BOTH_US / 1000 * c.speed)); }

    /**
     * Bereich, fuer den gerechnet wird. Meist die ganze Aufnahme: Dann genuegt ein Ergebnis fuer alle Clips daraus und fuer die Ansicht der
     * Aufnahmen. Ein fester Zoom richtet sich aber nach genau diesem Clip, und einen Punkt durch die ganze Aufnahme zu verfolgen, dauerte zu lange.
     */
    private static long[] range(Project.Clip c) {
        if (c.zoomMode == Steady.FIXED) return new long[] {c.startMs, last(c)};
        return c.points.isEmpty() ? new long[] {0, c.sourceMs} : new long[] {from(c), to(c)};
    }

    private static String key(Project p, Project.Clip c) {
        long a = range(c)[0], b = range(c)[1];
        return c.uri + "|" + c.sourceMs + "|" + c.motion + "|" + c.inCamera + "|" + c.lens + "|" + p.format + "|" + c.smooth + "|" + c.horizon + "|" + c.straight + "|" + c.zoomMode + "|" + c.mostZoom + "|" + c.readout + "|" + c.offset + "|" + a + "|" + b + "|" + c.centre + points(c);
    }

    private static String points(Project.Clip c) {
        StringBuilder s = new StringBuilder();
        for (double[] p : c.points) s.append('|').append(Math.round(p[0])).append(',').append((float) p[1]).append(',').append((float) p[2]).append(',').append(Math.round(p[3]));
        return s.toString();
    }

    /** Wann etwas zuletzt gebraucht wurde, zum Aufraeumen. */
    private static final Map<String, Long> USED = new ConcurrentHashMap<>();

    static Steady get(Project p, Project.Clip c) {
        if (!active(c)) return null;
        String key = key(p, c);
        Steady s = READY.get(key);
        if (s != null) USED.put(key, System.nanoTime());
        return s;
    }

    /** Alles, was noch fehlt, liegt schon fertig auf dem Geraet; es einzulesen geht schnell. */
    static boolean stored(Context context, Project p) {
        for (Project.Clip c : p.clips) if (active(c) && !READY.containsKey(key(p, c)) && !FAILED.containsKey(key(p, c)) && !Keep.has(context, "weg", key(p, c))) return false;
        return true;
    }

    private static final java.util.concurrent.locks.ReentrantLock READING = new java.util.concurrent.locks.ReentrantLock();
    private static volatile int reading;

    /** Lagedaten der ganzen Aufnahme: beim ersten Mal aus dem Video, danach aus der Ablage. null: keine; auch nach einem Abbruch. */
    static Telemetry full(Context context, String uri, IntConsumer percent, BooleanSupplier cancelled) throws IOException {
        try {
            // Zwei zugleich laesen dieselbe grosse Datei doppelt; wer wartet, sieht den Fortschritt des anderen
            while (!READING.tryLock(200, java.util.concurrent.TimeUnit.MILLISECONDS)) { if (cancelled.getAsBoolean()) return null; percent.accept(reading); }
        } catch (InterruptedException e) { return null; }
        try {
            long size = 0;
            try (ParcelFileDescriptor f = context.getContentResolver().openFileDescriptor(Uri.parse(uri), "r")) { if (f != null) size = f.getStatSize(); }
            catch (SecurityException e) { throw new IOException("Kein Zugriff mehr auf die Datei", e); }
            String key = uri + "|" + size;
            java.nio.ByteBuffer kept = Keep.load(context, "lage", key);
            if (kept != null) try { return Telemetry.unpack(kept); } catch (RuntimeException e) { Log.w("videoschnitt", "Ablage", e); Keep.drop(context, "lage", key); }
            reading = 0;
            Telemetry t = telemetry(context, uri, false, x -> { reading = x; percent.accept(x); }, cancelled);
            if (t != null && !cancelled.getAsBoolean()) Keep.save(context, "lage", key, t.pack());
            return t;
        } finally { READING.unlock(); }
    }

    private static final Map<String, Steady> PLAIN = new ConcurrentHashMap<>();

    /** Fuer die Ansicht der Aufnahmen: auch ein Clip ohne Stabilisierung zeigt, was vom Kamerabild im Film bleibt. */
    static Steady view(Project p, Project.Clip c) {
        Steady s = get(p, c);
        if (s != null) return s;
        return PLAIN.computeIfAbsent(p.format + "|" + c.ratio, k -> {
            Steady.Settings set = new Steady.Settings();
            set.straight = 0;
            return new Steady(null, Lens.plain(c.ratio), set, Film.aspect(p), 0, 1000);
        });
    }

    /** Sichtfeld dazu; ohne Stabilisierung haengt es nur davon ab, ob das Bild gefuellt oder eingepasst wird. */
    static double fov(Project p, Project.Clip c) {
        if (get(p, c) != null) return c.fov / 100.0;
        double k = Film.aspect(p) / c.ratio;
        return p.fill ? 1 : Math.max(k, 1 / k);
    }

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
        // Auch die andere Ansicht soll nach dem Wechsel noch da sein: nur das am laengsten Ungenutzte geht
        int most = Math.max(60, used.size() + 30);
        if (READY.size() > most) {
            List<String> old = new ArrayList<>(READY.keySet());
            old.removeAll(used);
            old.sort((a, b) -> Long.compare(USED.getOrDefault(a, 0L), USED.getOrDefault(b, 0L)));
            for (String k : old.subList(0, Math.min(old.size(), READY.size() - most))) { READY.remove(k); USED.remove(k); }
        }
        for (int i = 0; i < open.size() && !cancelled.getAsBoolean(); i++) {
            Project.Clip c = open.get(i);
            String key = key(p, c);
            if (READY.containsKey(key)) continue;
            int done = i;
            try {
                if (!c.uri.equals(lastUri)) {
                    last = null; lastUri = null;
                    Telemetry t = full(context, c.uri, x -> percent.accept((100 * done + x * 9 / 10) / open.size()), cancelled);
                    if (cancelled.getAsBoolean()) break;
                    last = t; lastUri = c.uri;
                }
                Telemetry data = last;
                // Schon in der Kamera beruhigt: die Lagedaten passen nicht mehr zum Bild
                if (c.inCamera && !c.points.isEmpty()) data = null;
                Lens lens = c.lens.isEmpty() ? data == null ? null : data.lens : lens(context, c.lens);
                boolean plain = lens == null && !c.points.isEmpty();
                if (plain) lens = Lens.plain(c.ratio);
                if (lens == null) throw new IOException("Objektiv fehlt");
                Steady.Settings set = new Steady.Settings();
                set.smooth = c.motion ? c.smooth : 0;
                set.horizon = c.horizon; set.straight = c.straight; set.zoom = c.zoomMode; set.most = c.mostZoom;
                set.readoutMs = c.readout < 0 ? -1 : c.readout / 10.0;
                set.offsetMs = c.offset;
                if (plain) set.straight = 0;
                set.centre = c.centre;
                String trouble = follow(context, c, data, lens, set, x -> percent.accept((100 * done + 90 + x / 10) / open.size()), cancelled);
                if (cancelled.getAsBoolean()) break;
                if (trouble != null) problem = trouble;
                long[] range = range(c);
                double aspect = Project.RATIOS[p.format][0] / (double) Project.RATIOS[p.format][1];
                Steady s = null;
                java.nio.ByteBuffer kept = Keep.load(context, "weg", key);
                if (kept != null) try { s = new Steady(data, lens, set, aspect, range[0], kept); } catch (RuntimeException e) { Log.w("videoschnitt", "Ablage", e); Keep.drop(context, "weg", key); }
                boolean again = s != null;
                if (!again) {
                    s = new Steady(data, lens, set, aspect, range[0], range[1]);
                    if (trouble == null) Keep.save(context, "weg", key, s.pack());
                }
                USED.put(key, System.nanoTime());
                READY.put(key, s);
                Log.i("videoschnitt", "Stabilisierung " + c.name + ": " + (data == null ? "nur Objektiv" : data.camera + ", " + data.times.length + " Messungen, Auslesen " + data.readoutMs + " ms") + ", " + lens.name + (again ? ", aus der Ablage" : ""));
            } catch (IOException | RuntimeException e) {
                Log.w("videoschnitt", "Stabilisierung " + c.name, e);
                FAILED.put(key, String.valueOf(e.getMessage()));
                problem = c.name + " konnte nicht stabilisiert werden: " + e.getMessage();
            }
        }
        return problem;
    }

    /** Sucht die Wege aller Punkte dieses Clips; gibt eine Meldung zurueck, wenn einer nicht zu verfolgen war. */
    private static String follow(Context context, Project.Clip c, Telemetry data, Lens lens, Steady.Settings set, IntConsumer percent, BooleanSupplier cancelled) throws IOException {
        String problem = null;
        double readout = data == null || !data.hasMotion() ? 0 : set.readoutMs >= 0 ? Math.copySign(set.readoutMs, data.readoutMs) : data.readoutMs != 0 ? data.readoutMs : lens.readoutMs;
        for (int i = 0; i < c.points.size() && !cancelled.getAsBoolean(); i++) {
            double[] p = c.points.get(i);
            if (p[1] < 0) continue;
            // Loest der naechste Punkt diesen ab, laufen beide kurz nebeneinander her
            double limit = i + 1 == c.points.size() ? Double.MAX_VALUE : c.points.get(i + 1)[0] + (c.points.get(i + 1)[1] < 0 ? 0 : c.points.get(i + 1)[3] + 100), end = Math.min(limit, to(c));
            if (end - p[0] < 100 || limit < from(c)) continue;
            String key = c.uri + "|" + c.lens + "|" + c.offset + "|" + c.readout + "|" + Math.round(p[0]) + "|" + (float) p[1] + "|" + (float) p[2];
            Tracker.Path path = PATHS.get(key);
            if (path == null) path = Paths.load(context, key);
            if (path == null || !path.lost && path.searched < end - 60) {
                int w = c.ratio >= 1 ? 480 : (int) Math.round(480 * c.ratio), h = c.ratio >= 1 ? (int) Math.round(480 / c.ratio) : 480;
                Tracker t = null;
                boolean[] state = new boolean[2];
                int at = i;
                for (int attempt = 0; ; attempt++) {
                    Tracker now = t = new Tracker(data, lens, c.offset, readout, w, h);
                    state[0] = false;
                    try {
                        Look.watch(context, c.uri, p[0], end, w, h, (luma, ms) -> {
                            percent.accept((int) ((100 * at + 100 * (ms - p[0]) / (end - p[0])) / c.points.size()));
                            if (!state[0]) { state[0] = true; return state[1] = now.begin(luma, ms, p[1], p[2]); }
                            return now.next(luma, ms);
                        }, cancelled);
                        break;
                    } catch (IOException e) {
                        // Ein Decoder faellt gelegentlich aus, dann hilft meist ein neuer
                        if (attempt == 2 || cancelled.getAsBoolean()) throw e;
                        Log.w("videoschnitt", "Punkt, neuer Versuch", e);
                    }
                }
                if (cancelled.getAsBoolean()) return null;
                if (!state[1]) { problem = "An dieser Stelle ist zu wenig zu erkennen. Tippe auf etwas mit deutlicher Struktur."; continue; }
                path = t.path();
                // Bis zum Ende des Videos gesucht, mehr gibt es nicht
                if (!path.lost && end >= c.sourceMs) path = new Tracker.Path(path.ms, path.u, path.v, c.sourceMs, false);
                PATHS.put(key, path);
                Paths.save(context, key, path);
                Log.i("videoschnitt", "Punkt verfolgt von " + Math.round(path.start()) + " bis " + Math.round(path.end()) + (path.lost ? ", dann verloren" : ""));
                if (path.lost) problem = String.format(java.util.Locale.GERMAN, "Der Punkt war nur %.1f Sekunden lang zu sehen. Setze danach bei Bedarf einen neuen.", (path.end() - path.start()) / 1000);
            }
            if (path.ms.length < 3) continue;
            set.aims.add(path.until(limit));
            set.ramps.add(p[3]);
            set.releases.add(i + 1 < c.points.size() && c.points.get(i + 1)[1] < 0 ? c.points.get(i + 1)[3] : Steady.RAMP);
        }
        return problem;
    }

    private static final Map<String, Tracker.Path> PATHS = new ConcurrentHashMap<>();

    /** Bewahrt verfolgte Wege auf, damit sie beim naechsten Start nicht neu gesucht werden. */
    private static final class Paths {
        private static java.io.File file(Context c, String key) {
            java.io.File dir = new java.io.File(c.getCacheDir(), "punkte");
            dir.mkdirs();
            return new java.io.File(dir, java.util.UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString());
        }

        static Tracker.Path load(Context c, String key) {
            java.io.File f = file(c, key);
            if (!f.exists()) return null;
            try (java.io.DataInputStream in = new java.io.DataInputStream(new java.io.BufferedInputStream(new FileInputStream(f)))) {
                int n = in.readInt();
                double searched = in.readDouble();
                boolean lost = in.readBoolean();
                double[] ms = new double[n];
                float[] u = new float[n], v = new float[n];
                for (int i = 0; i < n; i++) { ms[i] = in.readDouble(); u[i] = in.readFloat(); v[i] = in.readFloat(); }
                Tracker.Path p = new Tracker.Path(ms, u, v, searched, lost);
                PATHS.put(key, p);
                return p;
            } catch (IOException | RuntimeException e) { return null; }
        }

        static void save(Context c, String key, Tracker.Path p) {
            try (java.io.DataOutputStream o = new java.io.DataOutputStream(new java.io.BufferedOutputStream(new java.io.FileOutputStream(file(c, key))))) {
                o.writeInt(p.ms.length); o.writeDouble(p.searched); o.writeBoolean(p.lost);
                for (int i = 0; i < p.ms.length; i++) { o.writeDouble(p.ms[i]); o.writeFloat(p.u[i]); o.writeFloat(p.v[i]); }
            } catch (IOException e) { Log.w("videoschnitt", "Punkt", e); }
        }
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
