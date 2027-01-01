package de.videoschnitt;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class LateTest {
    private static Project film(long ms) {
        Project p = new Project();
        if (ms > 0) { Project.Clip c = new Project.Clip(); c.uri = "a"; c.sourceMs = c.endMs = ms; p.clips.add(c); }
        Project.Text t = new Project.Text(); t.atMs = 11_000; t.durationMs = 2000; p.texts.add(t);
        Project.Sound s = new Project.Sound(); s.atMs = 9000; p.sounds.add(s);
        return p;
    }

    @Test public void spaetesRuecktHerein() {
        Project p = film(5000);
        p.pullIn();
        assertEquals(3000, p.texts.get(0).atMs);
        assertEquals(4000, p.sounds.get(0).atMs);
    }

    @Test public void passendesUndLeererFilmBleiben() {
        Project p = film(20_000);
        p.pullIn();
        assertEquals(11_000, p.texts.get(0).atMs);
        Project none = film(0);
        none.pullIn();
        assertEquals(11_000, none.texts.get(0).atMs);
        assertEquals(9000, none.sounds.get(0).atMs);
    }
}
