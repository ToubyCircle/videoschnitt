package de.videoschnitt;

import android.net.Uri;

/** Mitgelieferte Musik, erzeugt mit tools/musik.py. Tempo und Taktanfang sind genau bekannt. */
enum Tracks {
    STURZFLUG("Sturzflug", "Drum and Bass, 174 Schläge, treibend", 174, R.raw.sturzflug),
    ABENDLICHT("Abendlicht", "House, 124 Schläge, warm", 124, R.raw.abendlicht),
    NEONKURVE("Neonkurve", "Synthwave, 100 Schläge, melodisch", 100, R.raw.neonkurve),
    NACHTFLUG("Nachtflug", "Trap, 140 Schläge, dunkel", 140, R.raw.nachtflug),
    GIPFEL("Gipfel", "Filmmusik, 90 Schläge, steigert sich", 90, R.raw.gipfel),
    SONNTAG("Sonntag", "Lo-Fi, 84 Schläge, entspannt", 84, R.raw.sonntag);

    private static final String BASE = "android.resource://de.videoschnitt/raw/";
    final String title, about;
    final double bpm;
    final int resource;

    Tracks(String title, String about, double bpm, int resource) { this.title = title; this.about = about; this.bpm = bpm; this.resource = resource; }

    Uri uri() { return Uri.parse(BASE + name().toLowerCase(java.util.Locale.ROOT)); }

    static Tracks of(String uri) {
        for (Tracks t : values()) if (t.uri().toString().equals(uri)) return t;
        return null;
    }
}
