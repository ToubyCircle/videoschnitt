package de.videoschnitt;

import static org.junit.Assert.*;

import org.json.JSONObject;
import org.junit.Test;

/** Ein Projekt aus einer neueren oder beschaedigten Datei darf die App nicht abstuerzen lassen. */
public class ProjectTest {
    private static Project film() {
        Project p = new Project();
        Project.Clip c = new Project.Clip();
        c.uri = "content://a"; c.name = "a.mp4"; c.sourceMs = 10_000; c.startMs = 1000; c.endMs = 5000; c.speed = 2;
        p.material.add(c);
        p.clips.add(c.copy());
        Project.Text t = new Project.Text();
        t.text = "Hallo"; t.durationMs = 2000; t.effect = Project.Text.TYPE; t.font = Project.Text.TYPEWRITER;
        p.texts.add(t);
        return p;
    }

    @Test public void gueltigesBleibt() throws Exception {
        String once = film().write();
        assertEquals(new JSONObject(once).toString(), new JSONObject(Project.read(once).write()).toString());
        assertEquals(2000, Project.read(once).durationMs());
    }

    @Test public void unbekannteWerteWerdenBegrenzt() throws Exception {
        for (int wrong : new int[] {999, -999}) {
            JSONObject o = new JSONObject(film().write());
            o.put("format", wrong).put("end", wrong).put("endMs", wrong);
            JSONObject c = o.getJSONArray("clips").getJSONObject(0);
            for (String k : new String[] {"transition", "filter", "zoomMode", "edge", "volume", "smooth", "fov", "mostZoom"}) c.put(k, wrong);
            c.put("speed", wrong < 0 ? 0 : 1e9).put("start", 9000).put("end", 100);
            JSONObject t = o.getJSONArray("texts").getJSONObject(0);
            for (String k : new String[] {"effect", "place", "font", "colour", "size", "letter", "pace", "clatter", "machine"}) t.put(k, wrong);
            Project p = Project.read(o.toString());
            assertNotNull(Project.FORMATS[p.format]);
            assertNotNull(Project.RATIOS[p.format]);
            assertTrue(p.endKind >= -1 && p.endKind < EndingEffect.NAMES.length);
            assertTrue(p.endMs >= EndingEffect.LEAST && p.endMs <= EndingEffect.MOST);
            Project.Clip x = p.clips.get(0);
            assertTrue(x.speed > 0 && x.endMs > x.startMs && x.durationMs() >= 0);
            assertNotNull(Project.TRANSITIONS[x.transition] + Steadies.ZOOMS[x.zoomMode] + Steadies.EDGES[x.edge]);
            Project.Text y = p.texts.get(0);
            assertNotNull(Project.Text.EFFECTS[y.effect] + Project.Text.FONTS[y.font] + Project.PLACES[y.place] + Typing.MACHINES[y.machine]);
            assertTrue(y.size > 0 && y.letter >= 0 && y.pace >= Typing.SLOWEST && y.pace <= Typing.FASTEST);
        }
    }

    @Test public void startszeneBleibtEineEinzige() throws Exception {
        Project p = film();
        Project r = p.recordings();
        r.mark(0, 1500, true);      // Aufnahme 1000 bis 4000 bei doppeltem Tempo
        r.markOpening(500, 1000);   // 2000 bis 3000
        Project.Mark m = p.opening();
        assertEquals("2000-3000", m.from + "-" + m.to);
        assertEquals(3, p.marks.size());
        r.markOpening(0, 250);
        int first = 0;
        for (Project.Mark x : p.marks) if (x.first) first++;
        assertEquals(1, first);
        assertEquals(1000, p.opening().from);
        r.mark(0, 100, false);      // sperrt den Anfang der Startszene
        assertEquals("1200-1500", p.opening().from + "-" + p.opening().to);
        p.plan = new Project.CutPlan();
        p.plan.leadMs = 4500; p.plan.mixed = true;
        Project q = Project.read(p.write());
        assertEquals(1200, q.opening().from);
        assertEquals(4500, q.plan.leadMs);
        assertTrue(q.plan.mixed);
    }

    @Test public void neueReihenfolgeVerlangtNeuenTaktschnitt() throws Exception {
        Project p = film();
        Project.Clip b = p.material.get(0).copy();
        b.uri = "content://b"; b.name = "b.mp4";
        p.material.add(b);
        p.clips.get(0).auto = true;
        Project before = Project.read(p.write());
        p.follow(before);
        assertFalse(p.stale);
        java.util.Collections.reverse(p.material);
        p.follow(before);
        assertTrue(p.stale);
    }

    @Test public void vorDerMusikZaehlenGedachteSchlaege() {
        Project p = film();
        Project.Sound m = p.music = new Project.Sound();
        m.uri = "content://m"; m.name = "m"; m.sourceMs = 60_000; m.startMs = 10_000; m.atMs = 4000;
        long[] t = new long[100]; float[] e = new float[100];
        for (int i = 0; i < 100; i++) { t[i] = i * 500; e[i] = 0.5f; }
        m.beats = new Beats(t, e, 0, 120);
        assertTrue(m.late());
        assertEquals(0, m.shift());
        assertEquals(4000, m.grid().times[8]);
        assertEquals(4500, m.grid().times[9]);
        p.clips.get(0).endMs = 4100; // 1550 ms im Film, naechster Schlag bei 1500
        p.alignToMusic();
        assertEquals(1500, p.clips.get(0).durationMs());
        m.atMs = 0;
        assertSame(m.beats, m.grid());
        assertEquals(10_000, m.shift());
    }

    @Test public void namenMitZahlen() {
        assertTrue(Project.natural("clip2.mp4", "Clip10.mp4") < 0);
        assertTrue(Project.natural("DJI_0009.MP4", "DJI_0010.MP4") < 0);
        assertTrue(Project.natural("a", "a1") < 0);
        assertEquals(0, Project.natural("a1", "a1"));
    }

    @Test public void wiederholtesLiedBehaeltDasRaster() throws Exception {
        Project p = film();
        Project.Sound m = p.music = new Project.Sound();
        m.uri = "content://m"; m.name = "m"; m.sourceMs = 10_200; m.startMs = 2000; m.atMs = 4000;
        long[] t = new long[21]; float[] e = new float[21];
        for (int i = 0; i < 21; i++) { t[i] = i * 500; e[i] = 1; }
        m.beats = new Beats(t, e, 0, 120);
        assertSame(m.beats, m.heard());
        m.loopFrom = 2000; m.loopTo = 10_000;
        Project.Sound q = Project.read(p.write()).music;
        assertTrue(q.loops());
        assertEquals(60_000, q.heard().times[120]);
        assertEquals(4000 + 58_000, q.grid().times[8 + 116]);
        q.startMs = 10_100; // dahinter gibt es nichts mehr zu springen
        assertFalse(q.loops());
    }

    @Test public void findetDieStelleInDerAufnahme() {
        Project p = film();
        Project.Clip one = p.material.get(0), two = one.copy();
        one.startMs = 1000; one.endMs = 5000; one.speed = 2;
        two.uri = "content://zwei"; two.name = "zwei.mp4"; two.startMs = 0; two.endMs = 3000; two.speed = 1;
        p.material.add(two);
        assertEquals(1000, p.spot(one, 3000));
        assertEquals(2000 + 1500, p.spot(two, 1500));
        assertEquals(1999, p.spot(one, 9000)); // hinter dem gewaehlten Stueck: so nah wie moeglich
        Project.Clip gone = two.copy();
        gone.uri = "content://weg"; gone.name = "weg.mp4";
        assertEquals(-1, p.spot(gone, 0));
    }

    @Test public void verlaufDerLautstaerke() throws Exception {
        Project p = film();
        Project.Sound m = p.music = new Project.Sound();
        m.uri = "content://m"; m.name = "m"; m.sourceMs = 10_000; m.startMs = 9000; m.volume = 50; m.fadeOut = 1000;
        m.levels.add(new double[] {1000, 100}); m.levels.add(new double[] {2000, 20});
        m = Project.read(p.write()).music;
        assertEquals(2, m.levels.size());
        assertEquals(0.5, m.loud(0, 8000), 1e-9);
        assertEquals(0.3, m.loud(1500, 8000), 1e-9);
        assertEquals(0.05, m.loud(7500, 8000), 1e-9);
        assertEquals(9500, m.original(500));
        assertEquals(500, m.original(1500)); // von vorn
        m.loopFrom = 2000; m.loopTo = 9500;
        assertEquals(2500, m.original(1000));
    }

    @Test public void freierNameMitNummer() {
        java.util.List<String> have = java.util.Arrays.asList("Bach", "Meer", "meer (2)", "Berg (7)");
        assertEquals("Wald", Projects.free("Wald", have));
        assertEquals("Bach (2)", Projects.free("Bach", have));
        assertEquals("bach (2)", Projects.free("bach", have));
        assertEquals("Meer (3)", Projects.free("Meer", have));
        assertEquals("Meer (3)", Projects.free("Meer (2)", have));
        assertEquals("Berg (8)", Projects.free("Berg (7)", have));
    }
}
