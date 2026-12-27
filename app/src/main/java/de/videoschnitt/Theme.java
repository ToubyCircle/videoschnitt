package de.videoschnitt;


/** Ein Stil fuer Uebergaenge und Titel, damit im ganzen Film alles zusammenpasst. */
enum Theme {
    // Uebergaenge: bei Hoehepunkten, bei neuen Abschnitten, dazwischen alle zwei Takte
    ACTION("Action", "Blitze, Schwenks und Zooms", new int[] {Project.FLASH, Project.ZOOM}, new int[] {Project.WHIP, Project.WHIP_UP, Project.ZOOM}, new int[] {Project.SHAKE, Project.WHIP},
            Project.Text.ZOOM_IN, 1, 0, 1),
    FLOW("Schwung", "Drehungen und weiche Zooms", new int[] {Project.SPIN, Project.ZOOM}, new int[] {Project.ZOOM, Project.SPIN, Project.WHIP}, new int[] {Project.ZOOM, Project.CUT},
            Project.Text.FLY, 2, 0, 0),
    CINEMA("Kino", "Abblenden und warmes Licht", new int[] {Project.LIGHT, Project.BLACK}, new int[] {Project.BLACK, Project.LIGHT}, new int[] {Project.CUT},
            Project.Text.CUTOUT, 3, 1, 1),
    GLITCH("Störung", "Bildstörungen und Farbversatz", new int[] {Project.GLITCH, Project.FLASH}, new int[] {Project.GLITCH, Project.SHAKE}, new int[] {Project.GLITCH, Project.CUT},
            Project.Text.GLITCH, 4, 7, 0),
    DREAM("Traum", "Unschärfe und Licht", new int[] {Project.LIGHT, Project.BLUR}, new int[] {Project.BLUR, Project.LIGHT}, new int[] {Project.BLUR, Project.CUT},
            Project.Text.FADE, 5, 0, 0),
    CLEAN("Schlicht", "Harte Schnitte, nur bei Höhepunkten ein Blitz", new int[] {Project.FLASH}, new int[] {Project.CUT}, new int[] {Project.CUT},
            Project.Text.POP, 0, 0, 0),
    HARD("Nur harte Schnitte", "Keine Übergänge", new int[] {Project.CUT}, new int[] {Project.CUT}, new int[] {Project.CUT},
            Project.Text.PLAIN, 0, 0, 0);

    final String title, about;
    private final int[] strong, section, bar;
    private final int effect, font, colour;
    /** 1: der Titel steht auf Schwarz und gibt das Video frei. */
    final int opener;

    Theme(String title, String about, int[] strong, int[] section, int[] bar, int effect, int font, int colour, int opener) {
        this.title = title; this.about = about; this.strong = strong; this.section = section; this.bar = bar;
        this.effect = effect; this.font = font; this.colour = opener == 1 ? 1 : colour; this.opener = opener;
    }

    void style(Project.Text t) { t.effect = effect; t.font = font; t.colour = colour; if (opener == 1) t.place = 1; }

    static Theme of(int i) { return values()[Math.max(0, Math.min(values().length - 1, i))]; }

    /** Waehlt fuer jeden Schnitt den Uebergang nach dem, was die Musik an dieser Stelle tut. */
    void apply(Project p) {
        Beats beats = p.music == null || p.music.beats == null || !p.music.beats.found() ? null : p.music.beats;
        long at = 0;
        int a = 0, b = 0, c = 0, first = beats == null ? 0 : beats.nearest(p.music.startMs - p.music.atMs);
        for (int i = 0; i < p.clips.size(); i++) {
            Project.Clip clip = p.clips.get(i);
            clip.transition = Project.CUT;
            Project.Clip before = i == 0 ? null : p.clips.get(i - 1);
            // Laeuft dieselbe Aufnahme weiter (Tempowechsel), soll nichts dazwischenkommen
            boolean goesOn = before != null && before.uri.equals(clip.uri) && Math.abs(before.endMs - clip.startMs) < 40;
            if (before != null && !goesOn) {
                int accent = i % 6 == 0 ? AutoCut.STRONG : i % 3 == 0 ? AutoCut.SOFT : AutoCut.HARD;
                boolean two = i % 2 == 0;
                if (beats != null) {
                    int n = beats.nearest(at + p.music.startMs - p.music.atMs);
                    boolean on = Math.abs(beats.times[n] - (at + p.music.startMs - p.music.atMs)) < 70;
                    accent = !on ? AutoCut.HARD : beats.energy[n] - beats.energy[Math.max(0, n - 4)] > 0.3f ? AutoCut.STRONG : (n - first) % 16 == 0 ? AutoCut.SOFT : AutoCut.HARD;
                    two = on && (n - first) % 8 == 0;
                }
                if (accent == AutoCut.STRONG) clip.transition = strong[a++ % strong.length];
                else if (accent == AutoCut.SOFT) clip.transition = section[b++ % section.length];
                else if (two) clip.transition = bar[c++ % bar.length];
            }
            at += clip.durationMs();
        }
        for (Project.Text t : p.texts) if (t.themed) style(t);
    }

}
