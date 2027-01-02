package de.videoschnitt;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class CarryTest {
    private static Project.Clip clip(String uri, long from, long to) { Project.Clip c = new Project.Clip(); c.uri = c.name = uri; c.sourceMs = 60_000; c.startMs = from; c.endMs = to; return c; }

    /** Clips a (0-10 s), b (10-15 s), c (15-25 s); Text bei 17 s, also 2 s in c. */
    private static Project film() {
        Project p = new Project();
        p.clips.add(clip("a", 5000, 15_000)); p.clips.add(clip("b", 0, 5000)); p.clips.add(clip("c", 20_000, 30_000));
        return p;
    }
    private static Project.Text text(Project p, long at) { Project.Text t = new Project.Text(); t.atMs = at; t.durationMs = 2000; p.texts.add(t); return t; }
    private static Project.Sound sound(Project p, long at, long length) { Project.Sound s = new Project.Sound(); s.atMs = at; s.durationMs = length; p.sounds.add(s); return s; }

    @Test public void loeschenUndVerschieben() {
        Project p = film();
        Project.Text t = text(p, 17_000);
        Project.Sound s = sound(p, 15_000, 10_000);
        p.clips.remove(1);
        assertEquals(2, p.carry(film()));
        assertEquals(12_000, t.atMs);
        assertEquals(10_000, s.atMs);
        Project q = film();
        Project.Text u = text(q, 2000);
        q.clips.add(q.clips.remove(0));
        q.carry(film());
        assertEquals(17_000, u.atMs);
    }

    @Test public void kuerzenTempoUndTeilen() {
        Project p = film();
        Project.Text t = text(p, 17_000), cut = text(p, 500);
        p.clips.get(0).startMs = 6000;
        p.clips.get(2).speed = 2;
        p.carry(film());
        assertEquals(15_000, t.atMs); // 14 s Vorlauf, dann 2 s in doppeltem Tempo
        assertEquals(0, cut.atMs);
        Project q = film();
        Project.Text u = text(q, 17_000);
        Project.Clip rest = q.clips.get(2).copy();
        q.clips.get(2).endMs = rest.startMs = 21_000;
        q.clips.add(rest);
        assertEquals(0, q.carry(film()));
        assertEquals(17_000, u.atMs);
    }

    @Test public void geloeschteSzeneUndKopie() {
        Project p = film();
        Project.Text t = text(p, 12_000);
        p.clips.remove(1);
        p.carry(film());
        assertEquals(10_000, t.atMs); // dort beginnt jetzt die naechste
        Project q = film();
        Project.Text u = text(q, 2000), v = text(q, 12_000);
        q.clips.add(1, q.clips.get(0).copy());
        q.carry(film());
        assertEquals(2000, u.atMs);
        assertEquals(22_000, v.atMs);
    }

    @Test public void wasZumGanzenFilmGehoertBleibt() {
        Project p = film();
        Project.Text title = text(p, 0);
        title.title = true;
        Project.Sound through = sound(p, 0, 25_000), own = sound(p, 0, 10_000);
        p.clips.add(p.clips.remove(0));
        p.carry(film());
        assertEquals(0, title.atMs);
        assertEquals(0, through.atMs);
        assertEquals(15_000, own.atMs);
    }
}
