package de.videoschnitt;

import static org.junit.Assert.*;

import java.util.Random;
import org.junit.Test;

/** Keine Stelle darf durch das Ausrichten zweimal im Film landen. */
public class OverlapTest {
    private static Project.Clip clip(String uri, long from, long to, float speed) {
        Project.Clip c = new Project.Clip();
        c.uri = uri; c.name = uri; c.sourceMs = 60_000; c.startMs = from; c.endMs = to; c.speed = speed;
        return c;
    }

    private static Beats beats(double bpm) {
        long[] t = new long[200];
        for (int i = 0; i < t.length; i++) t[i] = Math.round(i * 60_000 / bpm);
        return new Beats(t, new float[200], 0, bpm);
    }

    @Test public void ausrichtenZeigtNichtsDoppelt() {
        Random r = new Random(3);
        int moved = 0;
        for (int round = 0; round < 300; round++) {
            Project p = new Project();
            long at = 0;
            for (int i = 0; i < 8 && at < 50_000; i++) {
                long from = at + (r.nextBoolean() ? 0 : r.nextInt(2500)), to = Math.min(59_000, from + 900 + r.nextInt(5000));
                p.clips.add(clip("a", from, to, r.nextInt(4) == 0 ? 2 : 1));
                at = to;
            }
            Project.Clip last = p.clips.get(p.clips.size() - 1);
            if (last.endMs < 58_000) p.marks.add(new Project.Mark("a", last.endMs + 100, last.endMs + 1000, false));
            long[] before = p.clips.stream().mapToLong(c -> c.endMs).toArray();
            p.music = new Project.Sound();
            p.music.beats = beats(90 + r.nextInt(80));
            p.alignToMusic();
            for (int i = 0; i < p.clips.size(); i++) {
                Project.Clip c = p.clips.get(i);
                if (c.endMs != before[i]) moved++;
                assertTrue("noch da", c.durationMs() >= 150);
                if (i > 0) assertTrue("doppelt: " + p.clips.get(i - 1).endMs + " > " + c.startMs, p.clips.get(i - 1).endMs <= c.startMs);
                for (Project.Mark m : p.marks) assertTrue("gesperrt", c.endMs <= m.from + 1 || c.startMs >= m.to);
            }
        }
        assertTrue(moved > 500);
    }

    @Test public void erkenntDieselbeAufnahme() {
        Project.Clip a = clip("content://media/1", 0, 5000, 1), b = clip("content://dokumente/7", 0, 5000, 1);
        a.name = b.name = "DJI_0001.MP4";
        assertTrue(Project.sameRecording(a, b));
        b.sourceMs++;
        assertFalse(Project.sameRecording(a, b));
    }
}
