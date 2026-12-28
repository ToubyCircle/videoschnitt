package de.videoschnitt;

import static org.junit.Assert.*;

import org.junit.Test;

public class HoldTest {
    @Test public void dauerEinesPunkts() {
        Project.Clip c = new Project.Clip();
        c.aim(1000, 0.5, 0.5, 700);
        c.aim(5000, 0.4, 0.4, 0);
        assertEquals(-1, c.holds(0), 0);
        c.hold(0, 1500);
        assertEquals(3, c.points.size());
        assertEquals(1500, c.holds(0), 0);
        assertEquals(1, c.pointAt(2600));
        c.points.get(1)[3] = 200;
        c.hold(0, 2000);
        assertEquals(3, c.points.size());
        assertEquals(2000, c.holds(0), 0);
        assertEquals("der Schwenk bleibt", 200, c.points.get(1)[3], 0);
        c.hold(0, -1);
        assertEquals(2, c.points.size());
        c.hold(1, 800);
        assertEquals(800, c.holds(1), 0);
    }
}
