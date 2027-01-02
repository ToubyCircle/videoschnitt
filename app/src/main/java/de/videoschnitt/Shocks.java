package de.videoschnitt;

import android.content.Context;
import android.util.Log;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Starke Erschuetterungen je Aufnahme, siehe Shock. Gelesen wird im Hintergrund, das Ergebnis bleibt im Cache. */
final class Shocks {
    private static final Map<String, List<int[]>> known = new ConcurrentHashMap<>();
    private static final Set<String> asked = new HashSet<>();
    private static final ExecutorService reader = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "Erschuetterungen"); t.setPriority(Thread.MIN_PRIORITY); return t; });

    private Shocks() {}

    /** Was schon bekannt ist; sonst wird gelesen und danach ready im Hauptfaden gerufen. Nur aus dem Hauptfaden aufrufen. */
    static List<int[]> get(Context c, Project.Clip clip, Runnable ready) {
        if (!clip.motion) return Collections.emptyList();
        List<int[]> have = known.get(clip.uri);
        if (have != null) return have;
        if (!asked.add(clip.uri)) return Collections.emptyList();
        Context app = c.getApplicationContext();
        String uri = clip.uri, name = clip.name;
        long length = clip.sourceMs;
        reader.execute(() -> {
            List<int[]> made;
            try { made = read(app, uri, length); }
            catch (IOException | RuntimeException | OutOfMemoryError e) { Log.w("videoschnitt", "Erschuetterungen", e); made = Collections.emptyList(); }
            known.put(uri, made);
            StringBuilder all = new StringBuilder();
            for (int[] r : made) all.append(' ').append(r[0]).append('-').append(r[1]).append('/').append(r[2]);
            Log.i("videoschnitt", "Erschuetterungen in " + name + ": " + made.size() + all);
            new android.os.Handler(android.os.Looper.getMainLooper()).post(ready);
        });
        return Collections.emptyList();
    }

    private static List<int[]> read(Context c, String uri, long length) throws IOException {
        File folder = new File(c.getCacheDir(), "erschuetterungen"), kept = new File(folder, UUID.nameUUIDFromBytes(("1|" + uri + '|' + length).getBytes(StandardCharsets.UTF_8)).toString());
        List<int[]> out = new ArrayList<>();
        if (kept.length() >= 4) {
            try (DataInputStream in = new DataInputStream(new FileInputStream(kept))) {
                for (int n = in.readInt(); n > 0; n--) out.add(new int[] {in.readInt(), in.readInt(), in.readInt()});
                return out;
            } catch (IOException e) { out.clear(); }
        }
        Telemetry t = Steadies.telemetry(c, uri, false, p -> { }, () -> false);
        if (t != null && t.hasMotion()) out.addAll(Shock.find(t.times, t.quats));
        folder.mkdirs();
        try (DataOutputStream o = new DataOutputStream(new FileOutputStream(kept))) {
            o.writeInt(out.size());
            for (int[] r : out) for (int v : r) o.writeInt(v);
        } catch (IOException e) { kept.delete(); }
        return out;
    }
}
