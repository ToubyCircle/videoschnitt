package de.videoschnitt;

import static org.junit.Assert.*;

import java.util.*;
import org.junit.Test;

public class ThemeTest {
    @Test public void mitgelieferteSindVollstaendig() {
        Set<String> names = new HashSet<>();
        Set<Integer> used = new HashSet<>();
        for (Theme t : Theme.GIVEN) {
            assertTrue(t.title, names.add(t.title));
            for (int[] list : new int[][] {t.strong, t.section, t.bar}) {
                assertTrue(list.length > 0);
                for (int x : list) { assertTrue(x >= 0 && x < Project.TRANSITIONS.length); used.add(x); }
            }
            assertTrue(t.effect < Project.Text.EFFECTS.length && t.font < Project.Text.FONTS.length && t.colour < Project.Text.COLOURS.length);
        }
        assertEquals("jeder Uebergang kommt vor", Project.TRANSITIONS.length, used.size());
        // Alte Projekte speichern nur die Nummer
        assertEquals("Action", Theme.GIVEN[0].title);
        assertEquals("Nur harte Schnitte", Theme.GIVEN[8].title);
        assertEquals(Theme.GIVEN.length, new HashSet<>(Theme.given()).size());
        assertSame(Theme.GIVEN[8], Theme.given().get(Theme.GIVEN.length - 1));
    }

    @Test public void eigenesTheme() {
        Theme t = new Theme("a", "Meins", new int[] {Project.CUBE, Project.CUBE, 99}, new int[0], new int[] {Project.CUT}, 99, -1, 2);
        assertArrayEquals(new int[] {Project.CUBE}, t.strong);
        assertArrayEquals(new int[] {Project.CUT}, t.section);
        assertEquals("Eigenes Theme, ein Übergang", t.about);
        assertTrue(t.same(new Theme("a", "Anders", t.strong, t.section, t.bar, 0, 0, 0)));
        assertFalse(t.same(Theme.GIVEN[0]));
        Project p = new Project();
        for (int i = 0; i < 13; i++) { Project.Clip c = new Project.Clip(); c.uri = "v" + i; c.sourceMs = c.endMs = 1000; p.clips.add(c); }
        t.apply(p);
        assertEquals(Project.CUT, p.clips.get(0).transition);
        assertEquals(Project.CUBE, p.clips.get(6).transition);
        assertEquals(Project.CUT, p.clips.get(3).transition);
    }
}
