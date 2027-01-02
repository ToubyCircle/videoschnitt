package de.videoschnitt;

import static org.junit.Assert.*;

import org.json.JSONException;
import org.junit.Test;

public class OpenverseTest {
    private static String song(String id, String license, String url, long ms) {
        return "{\"id\":\"" + id + "\",\"title\":\"Night Run\",\"creator\":\"Anna B\",\"foreign_landing_url\":\"https://www.jamendo.com/track/1\",\"url\":\"" + url + "\",\"license\":\"" + license
            + "\",\"license_version\":\"4.0\",\"license_url\":\"https://creativecommons.org/licenses/by/4.0/\",\"source\":\"wikimedia_audio\",\"duration\":" + ms + ",\"filetype\":null,\"filesize\":null,\"genres\":null}";
    }

    @Test public void haeltDasMassDesDienstsEin() throws Exception {
        Openverse.Pace p = new Openverse.Pace();
        for (int i = 0; i < Openverse.Pace.MOST; i++) p.take(1000 + i * 100);
        try { p.take(5000); fail(); } catch (Openverse.Busy e) { assertEquals(56_000, e.waitMs); assertTrue(e.soon()); }
        p.take(61_000);
        p.block(62_000, 30_000);
        try { p.take(70_000); fail(); } catch (Openverse.Busy e) { assertEquals(22_000, e.waitMs); }
        p.block(200_000, 3_600_000); // anderes Netz, anderes Kontingent
        p.take(200_001);
        assertEquals(60_000, Openverse.patience(null));
        assertEquals(60_000, Openverse.patience("morgen"));
        assertEquals(5000, Openverse.patience("5"));
        assertFalse(new Openverse.Busy(Openverse.patience("40000")).soon());
    }

    @Test public void naturaufnahmenSindFrei() {
        java.util.Set<String> ids = new java.util.HashSet<>(), credits = new java.util.HashSet<>();
        for (Openverse.Song s : Nature.songs()) {
            assertTrue(s.url.startsWith("https://www.nps.gov/") && s.effect && !Openverse.owed(s.credit()));
            assertTrue(ids.add(s.id) && credits.add(s.credit()));
        }
        assertEquals(24, ids.size());
    }

    @Test public void geraeuscheDuerfenKurzSein() throws JSONException {
        String all = "{\"results\":[" + song("a-1", "by", "https://x.org/a.mp3", 900) + "]}";
        assertEquals(0, Openverse.parse(all, false, false).songs.size());
        Openverse.Song s = Openverse.parse(all, false, true, false).songs.get(0);
        assertTrue(s.effect && s.credit().startsWith("Geräusch: „Night Run“ von Anna B") && Openverse.owed(s.credit()));
        assertEquals("whoosh", SearchWords.plan("Zischen").get(0));
    }

    @Test public void nimmtNurBrauchbares() throws JSONException {
        Openverse.Page p = Openverse.parse("{\"result_count\":7,\"page_count\":3,\"page_size\":20,\"page\":1,\"results\":[" + String.join(",",
            song("a-1", "by", "http://x.org/a.mp3", 90000), song("a-2", "by-nc", "https://x.org/a.mp3", 90000), song("a-3", "by-nd", "https://x.org/a.mp3", 90000), song("a-4", "by-sa", "https://x.org/a.mp3", 90000),
            song("a-5", "cc0", "https://x.org/a.mp3", 5000), song("../a", "cc0", "https://x.org/b.mp3", 90000), song("a-7", "cc0", "ftp://x.org/b.mp3", 90000)) + "]}", false, false);
        assertTrue(p.more);
        assertEquals(2, p.songs.size());
        Openverse.Song s = p.songs.get(0);
        assertEquals("https://x.org/a.mp3", s.url);
        assertEquals("", s.type);
        assertEquals("a", p.songs.get(1).id);
        assertEquals("Wikimedia", s.source);
        assertEquals("Musik: „Night Run“ von Anna B, https://www.jamendo.com/track/1, Lizenz: CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/), für den Film angepasst", s.credit());
        assertFalse(Openverse.parse("{\"results\":[]}", false, false).more);
        // Ohne Einordnung zaehlen nur Funde, die als Musik verschlagwortet sind
        String a = song("b-1", "by", "https://x.org/a.mp3", 90000), b = song("b-2", "by", "https://x.org/a.mp3", 90000).replace("\"genres\":null", "\"category\":null,\"tags\":[{\"name\":\"Calm Music\"}]"), c = song("b-3", "by", "https://x.org/a.mp3", 90000).replace("\"genres\":null", "\"category\":\"podcast\",\"tags\":[{\"name\":\"music\"}]");
        assertEquals("b-2", Openverse.parse("{\"results\":[" + a + "," + b + "," + c + "]}", true, false).songs.get(0).id);
        assertEquals(1, Openverse.parse("{\"results\":[" + a + "," + b + "," + c + "]}", true, false).songs.size());
        try { Openverse.parse("{\"detail\":\"x\"}", false, false); fail(); } catch (JSONException expected) { assertNotNull(expected); }
    }

    @Test public void nennungNurWoNoetig() throws JSONException {
        String all = "{\"results\":[" + song("a", "by", "https://x.org/a.mp3", 90000) + "," + song("b", "cc0", "https://x.org/a.mp3", 90000) + "," + song("c", "pdm", "https://x.org/a.mp3", 90000) + "]}";
        Openverse.Page p = Openverse.parse(all, false, false);
        assertTrue(Openverse.owed(p.songs.get(0).credit()));
        assertFalse(Openverse.owed(p.songs.get(1).credit()));
        assertFalse(Openverse.owed(p.songs.get(2).credit()));
        assertFalse(Openverse.owed(""));
        // Ein Titel, der wie eine Lizenz klingt, aendert nichts
        p.songs.get(0).title = "x, Lizenz: CC0";
        assertTrue(Openverse.owed(p.songs.get(0).credit()));
    }

    @org.junit.Test public void zeitpunktMitTag() {
        java.time.LocalDateTime now = java.time.LocalDateTime.of(2027, 1, 2, 18, 24, 0);
        org.junit.Assert.assertEquals("morgen, 3. Januar, etwa 18:19 Uhr", Openverse.when(now, 86_041_000));
        org.junit.Assert.assertEquals("heute, 2. Januar, etwa 20:24 Uhr", Openverse.when(now, 7_200_000));
    }
}
