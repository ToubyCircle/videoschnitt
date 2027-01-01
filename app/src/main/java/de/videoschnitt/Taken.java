package de.videoschnitt;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Wann Videos aufgenommen wurden und wie sie danach aufeinander folgen. Reines Java, deshalb ohne Handy testbar. */
final class Taken {
    /** Quellen nach Verlass: Angabe im Video, Zeit im Dateinamen, Datum der Datei. 0: unbekannt. */
    static final int VIDEO = 0, NAME = 1, FILE = 2;
    private static final Pattern STAMP = Pattern.compile("(?<!\\d)(20\\d\\d)[-_.]?(\\d\\d)[-_.]?(\\d\\d)[-_ T.]*(\\d\\d)[-_.:]?(\\d\\d)[-_.:]?(\\d\\d)");

    private Taken() {}

    /** video: wie MediaMetadataRetriever es liefert, etwa 20270101T093015.000Z. */
    static long[] of(String video, String name, long file) { return new long[] {stamp(video, ZoneOffset.UTC), stamp(name, ZoneId.systemDefault()), file > 0 ? file : 0}; }

    private static long stamp(String s, ZoneId zone) {
        Matcher m = STAMP.matcher(s == null ? "" : s);
        while (m.find()) {
            int[] v = new int[6];
            for (int i = 0; i < 6; i++) v[i] = Integer.parseInt(m.group(i + 1));
            if (v[0] < 2005) continue; // Kamera ohne gestellte Uhr
            try { return LocalDateTime.of(v[0], v[1], v[2], v[3], v[4], v[5]).atZone(zone).toInstant().toEpochMilli(); }
            catch (java.time.DateTimeException e) { /* nur eine lange Nummer */ }
        }
        return 0;
    }

    /**
     * Aelteste zuerst. Verglichen wird nach Moeglichkeit eine Angabe, die alle haben: Kameras schreiben mal Ortszeit, mal Weltzeit.
     * Gleiche Zeiten (geteilte Aufnahmen) folgen dem Dateinamen, Videos ganz ohne Zeit kommen ans Ende.
     */
    static <T> List<T> sorted(List<T> in, Map<T, long[]> times, Map<T, String> names) {
        int shared = -1;
        for (int k = FILE; k >= 0; k--) { boolean all = true; for (T t : in) all &= times.get(t)[k] > 0; if (all) shared = k; }
        Map<T, Long> at = new IdentityHashMap<>();
        for (T t : in) { long[] v = times.get(t); at.put(t, shared >= 0 ? v[shared] : v[VIDEO] > 0 ? v[VIDEO] : v[NAME] > 0 ? v[NAME] : v[FILE] > 0 ? v[FILE] : Long.MAX_VALUE); }
        List<T> out = new ArrayList<>(in);
        out.sort((a, b) -> { int c = Long.compare(at.get(a), at.get(b)); return c != 0 ? c : Project.natural(names.get(a), names.get(b)); });
        return out;
    }
}
