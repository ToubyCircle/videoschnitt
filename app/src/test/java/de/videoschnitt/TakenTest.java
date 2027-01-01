package de.videoschnitt;

import static org.junit.Assert.*;
import java.util.*;
import org.junit.Test;

public class TakenTest {
    private static String order(Object[]... videos) {
        List<String> in = new ArrayList<>();
        Map<String, long[]> times = new HashMap<>();
        Map<String, String> names = new HashMap<>();
        for (Object[] v : videos) { String n = (String) v[0]; in.add(n); names.put(n, n); times.put(n, Taken.of((String) v[1], n, (Long) v[2])); }
        return String.join(" ", Taken.sorted(in, times, names));
    }

    private static Object[] v(String name, String date, long file) { return new Object[] {name, date, file}; }

    @Test public void nachDerAngabeImVideo() {
        assertEquals("b a c", order(v("a", "20270101T101500.000Z", 1), v("b", "20261231T235959.000Z", 9), v("c", "20270101T101501.000Z", 5)));
    }

    @Test public void kameraOhneUhr() {
        // Keine Zeit im Video: der Dateiname hilft, sonst das Datum der Datei
        assertEquals("DJI_20270101093015_0002_D.MP4 DJI_20270101094500_0001_D.MP4", order(v("DJI_20270101094500_0001_D.MP4", "19040101T000000.000Z", 1), v("DJI_20270101093015_0002_D.MP4", null, 2)));
        assertEquals("y x", order(v("x", "20000101T000000.000Z", 20), v("y", null, 10)));
    }

    @Test public void geteilteAufnahmenFolgenDemNamen() {
        assertEquals("GH010012.MP4 GH020012.MP4 GH100012.MP4", order(v("GH100012.MP4", "20270101T100000.000Z", 0), v("GH020012.MP4", "20270101T100000.000Z", 0), v("GH010012.MP4", "20270101T100000.000Z", 0)));
        assertEquals("clip2 clip10", order(v("clip10", null, 0), v("clip2", null, 0)));
    }

    @Test public void eineGemeinsameAngabeGehtVor() {
        // Nur eines hat eine Zeit im Video, aber alle eine im Namen
        assertEquals("VID_20270101_080000.mp4 VID_20270101_090000.mp4", order(v("VID_20270101_090000.mp4", "20261231T200000.000Z", 0), v("VID_20270101_080000.mp4", null, 0)));
        assertEquals("a ohne", order(v("ohne", null, 0), v("a", "20270101T100000.000Z", 0)));
        assertEquals(0, Taken.of(null, "1000123456789012345.mp4", 0)[Taken.NAME]);
        assertEquals(0, Taken.of(null, "20271399_999999.mp4", 0)[Taken.NAME]);
    }
}
