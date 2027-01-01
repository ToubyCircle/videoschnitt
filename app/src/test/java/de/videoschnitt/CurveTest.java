package de.videoschnitt;

import static org.junit.Assert.*;
import java.util.*;
import org.junit.Test;

public class CurveTest {
    @Test public void linienZwischenPunkten() {
        List<double[]> p = new ArrayList<>();
        assertEquals(100, Curve.at(p, 500), 0);
        assertEquals(0, Curve.add(p, 1000));
        assertEquals(100, Curve.at(p, 0), 0); // ein neuer Punkt aendert nichts
        assertEquals(1, Curve.add(p, 2000));
        assertEquals(1, Curve.add(p, 2010));
        Curve.move(p, 1, 2000, 0, 5000, 100);
        assertEquals(50, Curve.at(p, 1500), 1e-9);
        assertEquals(0, Curve.at(p, 9000), 0);
        Curve.move(p, 1, 200, 500, 5000, 100); // nicht am Nachbarn vorbei und nicht ueber das Mass
        assertEquals(1000 + Curve.GAP, p.get(1)[0], 0);
        assertEquals(100, p.get(1)[1], 0);
        assertEquals(-500, Curve.shifted(p, -1500).get(0)[0], 0);
    }

    @Test public void absenken() {
        List<double[]> p = new ArrayList<>();
        Curve.duck(p, 2000, 10_000);
        assertEquals(100, Curve.at(p, 1900), 0);
        assertEquals(30, Curve.at(p, 3500), 1e-9);
        assertEquals(100, Curve.at(p, 5000), 0);
        Curve.duck(p, 9900, 10_000); // am Ende
        for (int i = 1; i < p.size(); i++) assertTrue(p.get(i)[0] > p.get(i - 1)[0]);
        assertTrue(p.get(p.size() - 1)[0] <= 10_000);
    }
}
