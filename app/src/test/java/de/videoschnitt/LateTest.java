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

    @Test public void erschuetterungenSperren() {
        Project p = new Project();
        Project.Clip c = new Project.Clip(); c.uri = "a"; c.sourceMs = c.endMs = 20_000;
        p.marks.add(new Project.Mark("a", 9000, 10_000, true));
        p.marks.add(new Project.Mark("a", 4000, 5000, false));
        java.util.List<int[]> spots = java.util.Arrays.asList(new int[] {100, 200, 99}, new int[] {4200, 4400, 99}, new int[] {5200, 5400, 99}, new int[] {9900, 10_200, 99}, new int[] {9400, 9500, 99});
        assertEquals(3, p.ban(c, spots)); // zwei liegen schon in Markierungen
        StringBuilder all = new StringBuilder();
        for (Project.Mark m : p.marks) all.append(m.wanted ? "+" : "-").append(m.from).append('-').append(m.to).append(' ');
        assertEquals("+9000-10000 -0-500 -4000-5700 -10000-10500 ", all.toString());
        assertEquals(0, p.ban(c, spots));
    }
}
