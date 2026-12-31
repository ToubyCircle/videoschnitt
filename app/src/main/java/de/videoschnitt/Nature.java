package de.videoschnitt;

import java.util.ArrayList;
import java.util.List;

/**
 * Echte Naturaufnahmen aus den Klangarchiven des US National Park Service. Laut www.nps.gov/subjects/sound/gallery.htm und den
 * Archiven der Parks sind sie gemeinfrei. Sie liegen nicht in der App, sondern kommen auf Wunsch in die Soundsammlung.
 */
final class Nature {
    private static final String FILES = "https://www.nps.gov/nps-audiovideo/", PAGES = "https://www.nps.gov/";
    private static final String WEATHER = "romo/learn/photosmultimedia/sounds-ambient-soundscapes.htm", LAKE = "yell/learn/photosmultimedia/sounds-soundscapes.htm";
    private static final String ROCKY = "legacy/mp3/imr/avElement/romo-", YELL = "legacy/mp3/imr/avElement/yell-", NRI = "legacy/mp3/nri/avElement/nri-";

    /** Name, Aufnahmeort, Urheber, Datei, Seite. */
    private static final String[][] ALL = {
        {"Meeresbrandung", "Olympic", "NPS", NRI + "OceanOlympicNP", "subjects/sound/sounds-ocean.htm"},
        {"Bach im Wald", "Muir Woods", "NPS", NRI + "StreamMUWO", "subjects/sound/sounds-stream.htm"},
        {"Kleiner Gebirgsbach", "Rocky Mountain", "NPS/J. Job", ROCKY + "StreamAmbientROMO52516BlackCanyonTrailFinal1", WEATHER},
        {"Wasser plätschert am Seeufer", "Yellowstone", "NPS & MSU Acoustic Atlas/Jennifer Jerrett", YELL + "YELLLakeSoundscape20160913T01ms", LAKE},
        {"Wasser und Dampf am Geysir", "Yellowstone", "NPS/Peter Comley", YELL + "030401GeyserHillStreamOffBoardwalkBackgroundGeyserRumblesAndWindBinaural0101", LAKE},
        {"Vögel, Morgenkonzert", "Yellowstone", "NPS/Jennifer Jerrett", YELL + "YELLDawnChorus", "yell/learn/photosmultimedia/sounds-dawnchorus.htm"},
        {"Vögel, Morgen auf der Wiese", "Rocky Mountain", "NPS/J. Job", ROCKY + "DawnAmbientROMO6816BigMeadowsFinal1", WEATHER},
        {"Vögel, Morgen am Fluss", "Rocky Mountain", "NPS/J. Job", ROCKY + "DawnAmbientROMO6916SunValleyTrailFinal1", WEATHER},
        {"Vögel im Feuchtgebiet", "Rocky Mountain", "NPS/J. Job", ROCKY + "MoraineWetlandAmbientROMO51816Final1", WEATHER},
        {"Vögel im Sumpf", "Yellowstone", "NPS & MSU Acoustic Atlas/Jennifer Jerrett", YELL + "YELLSORAVIRAWISN20150617T42", "yell/learn/photosmultimedia/sounds-birdchorus.htm"},
        {"Vögel und Frösche am Abend", "Rocky Mountain", "NPS/J. Job", ROCKY + "MoraineParkAmbient51916Final1", WEATHER},
        {"Vögel und Enten am See", "Yellowstone", "NPS & MSU Acoustic Atlas/Jennifer Jerrett", YELL + "YELLLakeSoundscape20160914T06ms", LAKE},
        {"Bergsee am Morgen", "Rocky Mountain", "NPS/J. Job", ROCKY + "FinchLakeAmbientROMO62016Final1", WEATHER},
        {"Gänse nachts am See", "Yellowstone", "NPS & MSU Acoustic Atlas/Jennifer Jerrett", YELL + "YELLLakeSoundscape20160914T14ms", LAKE},
        {"Möwen", "Golden Gate", "NPS", "audiovideo/588a7add-3839-4eb9-86f1-66cfd867224a", "subjects/sound/sounds-western-gull.htm"},
        {"Rabe", "Grand Teton", "NPS", NRI + "CommonRavenGRTE", "subjects/sound/sounds-common-raven.htm"},
        {"Eule", "Yosemite", "NPS", NRI + "SpottedOwlYOSE", "subjects/sound/sounds-spotted-owl.htm"},
        {"Grillen", "Mojave", "NPS", NRI + "Cricket", "subjects/sound/sounds-crickets.htm"},
        {"Hirsche röhren", "Yellowstone", "NPS & MSU Acoustic Atlas/Jennifer Jerrett", YELL + "YELLLakeElkRut20160913T004ms", LAKE},
        {"Wind am Berg", "Rocky Mountain", "NPS/J. Job", ROCKY + "WindAmbientGemLakeROMO52516Final1", WEATHER},
        {"Starker Wind in Bäumen", "Yellowstone", "NPS/Peter Comley", YELL + "040201LowerGeyserBasinWindInTreesBinaural01011", LAKE},
        {"Regentropfen und Gewitter", "Rocky Mountain", "NPS/J. Job", ROCKY + "ThunderstormAmbientROMO6716SunriseSite2Final", WEATHER},
        {"Regen und Hagel auf dem Zelt", "Rocky Mountain", "NPS/J. Job", ROCKY + "ThunderstormAmbientROMO6716SunriseSiteFinalwav", WEATHER},
        {"Donner", "National Park Service", "NPS", NRI + "Thunder", "subjects/sound/sounds-thunder.htm"},
        {"Holzfeuer im Ofen", "Yellowstone", "NPS & MSU Acoustic Atlas", YELL + "YELLPealeCabinWoodstove20160914T15ms", LAKE},
    };

    private Nature() {}

    static List<Openverse.Song> songs() {
        List<Openverse.Song> out = new ArrayList<>();
        for (String[] a : ALL) {
            Openverse.Song s = new Openverse.Song();
            s.effect = true;
            s.title = a[0]; s.source = a[1]; s.artist = a[2]; s.url = FILES + a[3] + ".mp3"; s.page = PAGES + a[4];
            s.id = "nps-" + a[3].substring(a[3].lastIndexOf('/') + 1).replaceAll("[^A-Za-z0-9-]", "");
            s.license = "gemeinfrei"; s.licenseUrl = ""; s.type = "mp3";
            out.add(s);
        }
        return out;
    }
}
