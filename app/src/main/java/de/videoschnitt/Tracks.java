package de.videoschnitt;

import android.net.Uri;

/** Mitgelieferte Musik, erzeugt mit tools/musik.py und tools/musik_mehr.py. Tempo und Taktanfang sind genau bekannt. */
enum Tracks {
    STURZFLUG("Sturzflug", "Drum and Bass, treibend", Group.ELECTRO, 174, 16, R.raw.sturzflug),
    LUFTSCHACHT("Luftschacht", "Drum and Bass, fliessend", Group.ELECTRO, 174, 16, R.raw.luftschacht),
    VOLLGAS("Vollgas", "Drum and Bass, hart und dunkel", Group.ELECTRO, 176, 16, R.raw.vollgas),
    ERDRUTSCH("Erdrutsch", "Dubstep, wuchtig", Group.ELECTRO, 140, 16, R.raw.erdrutsch),
    GROSSES_FELD("Grosses Feld", "Future Bass, hell", Group.ELECTRO, 150, 16, R.raw.grosses_feld),
    HORIZONT("Horizont", "Trance, weit", Group.ELECTRO, 138, 16, R.raw.horizont),
    AUFSTIEG("Aufstieg", "Trance, steigert sich", Group.ELECTRO, 136, 24, R.raw.aufstieg),
    MITTERNACHT("Mitternacht", "Techno, hypnotisch", Group.ELECTRO, 128, 16, R.raw.mitternacht),
    KONTROLLRAUM("Kontrollraum", "Acid Techno", Group.ELECTRO, 132, 16, R.raw.kontrollraum),
    ARCADE("Arcade", "Spielhalle, 8 Bit", Group.ELECTRO, 125, 0, R.raw.arcade),
    ABENDLICHT("Abendlicht", "House, warm", Group.CHILL, 124, 8, R.raw.abendlicht),
    GOLDENE_STUNDE("Goldene Stunde", "Deep House, sanft", Group.CHILL, 122, 16, R.raw.goldene_stunde),
    STRANDBAR("Strandbar", "Tropical House", Group.CHILL, 112, 12, R.raw.strandbar),
    NEONKURVE("Neonkurve", "Synthwave, melodisch", Group.CHILL, 100, 8, R.raw.neonkurve),
    NACHTFAHRT("Nachtfahrt", "Synthwave, fahrend", Group.CHILL, 110, 12, R.raw.nachtfahrt),
    SONNTAG("Sonntag", "Lo-Fi, entspannt", Group.CHILL, 84, 8, R.raw.sonntag),
    REGENTAG("Regentag", "Lo-Fi, verträumt", Group.CHILL, 78, 12, R.raw.regentag),
    KARNEVAL("Karneval", "Reggaeton", Group.CHILL, 98, 0, R.raw.karneval),
    SONNENDECK("Sonnendeck", "Funk mit Slapbass", Group.CHILL, 108, 0, R.raw.sonnendeck),
    NACHTFLUG("Nachtflug", "Trap, dunkel", Group.HIPHOP, 140, 8, R.raw.nachtflug),
    GOLDKETTE("Goldkette", "Trap mit Bläsern", Group.HIPHOP, 145, 12, R.raw.goldkette),
    DRIFT("Drift", "Phonk mit Kuhglocke", Group.HIPHOP, 130, 0, R.raw.drift),
    HINTERHOF("Hinterhof", "Boom Bap, Klavier", Group.HIPHOP, 92, 12, R.raw.hinterhof),
    ASPHALT("Asphalt", "Rock, verzerrte Gitarren", Group.BAND, 140, 12, R.raw.asphalt),
    VOLLDAMPF("Volldampf", "Punkrock, schnell", Group.BAND, 168, 0, R.raw.volldampf),
    LAGERFEUER("Lagerfeuer", "Akustikgitarre, ruhig", Group.BAND, 104, 12, R.raw.lagerfeuer),
    WANDERLUST("Wanderlust", "Folk zum Mitklatschen", Group.BAND, 116, 12, R.raw.wanderlust),
    GIPFEL("Gipfel", "Filmmusik, steigert sich", Group.FILM, 90, 16, R.raw.gipfel),
    TITANEN("Titanen", "Filmmusik, episch", Group.FILM, 120, 24, R.raw.titanen),
    COUNTDOWN("Countdown", "Filmmusik, spannend", Group.FILM, 100, 24, R.raw.countdown),
    WEITE("Weite", "Klavier und Streicher, ruhig", Group.FILM, 76, 12, R.raw.weite);

    enum Group {
        ELECTRO("Elektronisch"), CHILL("Locker"), HIPHOP("Hip-Hop"), BAND("Rock und Akustik"), FILM("Filmmusik");
        final String title;
        Group(String title) { this.title = title; }
    }

    private static final String BASE = "android.resource://de.videoschnitt/raw/";
    final String title, about;
    final Group group;
    final double bpm;
    /** Takt, in dem das Stueck erstmals voll einsetzt; dort beginnt das Vorhoeren. */
    final int peak;
    final int resource;

    Tracks(String title, String about, Group group, double bpm, int peak, int resource) {
        this.title = title; this.about = about; this.group = group; this.bpm = bpm; this.peak = peak; this.resource = resource;
    }

    Uri uri() { return Uri.parse(BASE + name().toLowerCase(java.util.Locale.ROOT)); }

    static Tracks of(String uri) {
        for (Tracks t : values()) if (t.uri().toString().equals(uri)) return t;
        return null;
    }
}
