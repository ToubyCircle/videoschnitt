package de.videoschnitt;


/** Ein Stil fuer Uebergaenge und Titel, damit im ganzen Film alles zusammenpasst. */
enum Theme {
    // Uebergaenge: bei Hoehepunkten, bei neuen Abschnitten, dazwischen alle zwei Takte
    ACTION("Action", "Schnelle Schwenks, Drehzooms und Blitze", new int[] {Project.SPIN_ZOOM, Project.FLASH, Project.ZOOM}, new int[] {Project.WHIP, Project.ROLL, Project.WHIP_UP}, new int[] {Project.ZOOM, Project.WHIP, Project.SHAKE},
            Project.Text.ZOOM_IN, 1, 0, 1),
    FLOW("Schwung", "Drehungen und weiche Zooms", new int[] {Project.TURN_IN, Project.SPIN_ZOOM}, new int[] {Project.SPIN, Project.SWIRL, Project.ZOOM_OUT}, new int[] {Project.ZOOM, Project.SPIN},
            Project.Text.FLY, 2, 0, 0),
    CINEMA("Kino", "Abblenden, Überblenden und warmes Licht", new int[] {Project.LIGHT, Project.BLACK}, new int[] {Project.BLACK, Project.FADE}, new int[] {Project.FADE, Project.CUT},
            Project.Text.CUTOUT, 3, 1, 1),
    GLITCH("Störung", "Bildstörungen, Pixel und Farbversatz", new int[] {Project.GLITCH, Project.FLASH}, new int[] {Project.PIXELS, Project.GLITCH, Project.STRIPES}, new int[] {Project.GLITCH, Project.SHAKE},
            Project.Text.GLITCH, 4, 7, 0),
    SHOW("Show", "Würfel, Kacheln und Tore", new int[] {Project.CUBE, Project.TURN_IN}, new int[] {Project.DOORS, Project.TILES, Project.CIRCLE}, new int[] {Project.PUSH, Project.DIAGONAL, Project.STRIPES},
            Project.Text.POP, 1, 2, 0),
    TRAVEL("Reise", "Durch das Bild hindurch in die nächste Szene", new int[] {Project.THROUGH, Project.LIGHT}, new int[] {Project.THROUGH, Project.CIRCLE}, new int[] {Project.ZOOM, Project.DIAGONAL},
            Project.Text.CUTOUT, 1, 1, 1),
    DREAM("Traum", "Unschärfe, Zerfliessen und Licht", new int[] {Project.LIGHT, Project.MELT}, new int[] {Project.BLUR, Project.MELT, Project.SWIRL}, new int[] {Project.FADE, Project.BLUR},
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

    /** Alle Uebergaenge dieses Themes, fuer die Vorschau. */
    int[] all() {
        java.util.LinkedHashSet<Integer> out = new java.util.LinkedHashSet<>();
        for (int[] list : new int[][] {strong, section, bar}) for (int t : list) if (t != Project.CUT) out.add(t);
        if (out.isEmpty()) out.add(Project.CUT);
        return out.stream().mapToInt(i -> i).toArray();
    }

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
