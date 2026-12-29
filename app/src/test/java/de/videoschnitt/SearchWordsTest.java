package de.videoschnitt;

import static org.junit.Assert.*;

import java.util.Arrays;
import org.junit.Test;

public class SearchWordsTest {
    @Test public void uebersetztUndWeitet() {
        assertEquals(Arrays.asList("calm drone", "ruhige drohne", "calm", "drone"), SearchWords.plan(" Ruhige Drohne "));
        assertEquals(Arrays.asList("happy", "fröhliche"), SearchWords.plan("Fröhliche Musik"));
        assertEquals("happy", SearchWords.plan("froehlich").get(0));
        assertEquals("road", SearchWords.plan("Strasse").get(0));
        assertEquals("epic flight sky", SearchWords.plan("epischer Flug für den Himmel").get(0));
    }

    @Test public void laesstEnglischStehen() {
        assertEquals(Arrays.asList("drum and bass", "drum", "bass"), SearchWords.plan("Drum and Bass"));
        assertEquals(Arrays.asList("hip hop", "hip"), SearchWords.plan("hip-hop"));
        assertEquals(Arrays.asList("synthwave"), SearchWords.plan("synthwave"));
        assertEquals(Arrays.asList("rock"), SearchWords.plan("-rock | \"("));
    }

    @Test public void leeresUndFuellwoerter() {
        assertTrue(SearchWords.plan("  ").isEmpty());
        assertTrue(SearchWords.plan("!?").isEmpty());
        assertEquals(Arrays.asList("music"), SearchWords.plan("Musik"));
        for (String q : SearchWords.plan(new String(new char[60]).replace("\0", "wort "))) assertTrue(q.length() <= 190);
    }
}
