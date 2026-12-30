package de.videoschnitt;

import static org.junit.Assert.*;

import org.junit.Test;

public class TransitionTest {
    /** Zwischen dem Uebergang am Anfang und dem am Ende eines Clips bleibt das Bild unveraendert, bei jeder Kombination. */
    @Test public void dazwischenIstNichtsZuSehen() {
        int n = Project.TRANSITIONS.length;
        for (long end : new long[] {2_000_000, 6_000_000, 60_000_000}) {
            float[] plain = TransitionEffect.at(end / 2, 0, end, Project.CUT, Project.CUT);
            for (int in = 0; in < n; in++) for (int out = 0; out < n; out++)
                for (long t = 430_000; t <= end - 310_000; t += 50_000)
                    assertArrayEquals(Project.TRANSITIONS[in] + " bis " + Project.TRANSITIONS[out] + " bei " + t, plain, TransitionEffect.at(t, 0, end, in, out), 0);
        }
    }

    @Test public void amSchnittWirktEr() {
        float[] plain = TransitionEffect.at(3_000_000, 0, 6_000_000, Project.CUT, Project.CUT);
        assertFalse(java.util.Arrays.equals(plain, TransitionEffect.at(5_990_000, 0, 6_000_000, Project.SPIN, Project.ZOOM)));
        assertFalse(java.util.Arrays.equals(plain, TransitionEffect.at(10_000, 0, 6_000_000, Project.SPIN, Project.ZOOM)));
    }
}
