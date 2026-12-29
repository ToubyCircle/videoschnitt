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
}
