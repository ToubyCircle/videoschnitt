package de.videoschnitt;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Macht aus eigenen Suchbegriffen Anfragen, die der Dienst versteht: Er kennt nur Englisch und will alle Woerter zugleich finden. */
final class SearchWords {
    /** Deutsch, dann Englisch. Beugungen wie ruhige oder ruhiges findet english() selbst. */
    private static final String[] PAIRS = {
        "ruhig calm", "ruhe calm", "sanft gentle", "leise quiet", "entspannt relaxing", "entspannung relaxing", "entspannend relaxing", "gemütlich chill", "langsam slow", "schnell fast", "rasant fast", "laut loud", "hart hard", "weich soft",
        "fröhlich happy", "froh happy", "glücklich happy", "lustig funny", "witzig funny", "heiter cheerful", "traurig sad", "melancholisch melancholic", "düster dark", "dunkel dark", "hell bright", "unheimlich creepy", "gruselig creepy", "spannend suspense", "spannung suspense", "dramatisch dramatic", "episch epic", "heroisch heroic", "held hero", "aggressiv aggressive", "wild wild", "energisch energetic", "energiegeladen energetic", "energie energy", "kraftvoll powerful", "mächtig powerful", "stark powerful", "motivierend motivational", "motivation motivational", "inspirierend inspiring", "emotional emotional", "gefühlvoll emotional", "romantisch romantic", "liebe love", "verträumt dreamy", "traum dream", "träume dream", "schön beautiful", "cool cool", "lässig cool", "positiv positive", "hoffnung hope", "abenteuer adventure", "abenteuerlich adventure", "reise travel", "reisen travel", "urlaub vacation", "freiheit freedom", "frei free",
        "fliegen flying", "flug flight", "drohne drone", "drohnen drone", "himmel sky", "wolken clouds", "luft air", "wind wind", "rennen race", "geschwindigkeit speed", "tempo speed", "auto car", "autos car", "motorrad motorcycle", "fahrrad bike", "fahren driving", "strasse road", "straße road", "stadt city", "sport sport", "ski ski", "surfen surf", "action action", "kampf battle", "schlacht battle",
        "sommer summer", "winter winter", "frühling spring", "herbst autumn", "weihnachten christmas", "weihnachtlich christmas", "sonne sun", "sonnig sunny", "sonnenuntergang sunset", "sonnenaufgang sunrise", "nacht night", "nächte night", "morgen morning", "abend evening", "regen rain", "schnee snow", "sturm storm", "meer ocean", "ozean ocean", "wasser water", "wellen waves", "strand beach", "insel island", "berg mountain", "berge mountains", "wald forest", "natur nature", "wüste desert", "feuer fire", "stern star", "sterne stars", "weltraum space", "weltall space", "mond moon",
        "klavier piano", "gitarre guitar", "geige violin", "schlagzeug drums", "trommel drum", "trommeln drums", "bass bass", "flöte flute", "trompete trumpet", "saxophon saxophone", "saxofon saxophone", "orgel organ", "harfe harp", "orchester orchestra", "orchestral orchestral", "streicher strings", "chor choir", "gesang vocal", "stimme voice", "akustisch acoustic", "elektronisch electronic", "elektro electro", "klassik classical", "klassisch classical", "filmmusik soundtrack", "film film", "kino cinematic", "filmisch cinematic", "hintergrund background", "hintergrundmusik background", "tanz dance", "tanzen dance", "tanzbar dance", "volksmusik folk", "marsch march", "walzer waltz", "blasmusik brass", "metall metal", "rockig rock", "jazzig jazz", "funkig funk", "mittelalter medieval", "mittelalterlich medieval", "modern modern", "alt old", "retro retro", "irisch irish", "keltisch celtic", "spanisch spanish", "asiatisch asian", "japanisch japanese", "indisch indian", "afrikanisch african", "lateinamerikanisch latin", "party party", "feier party", "kinder children", "spiel game", "spiele game", "videospiel videogame", "instrumental instrumental", "takt beat", "zukunft future", "futuristisch futuristic", "technik technology", "hochzeit wedding", "geburtstag birthday", "neuseeland zealand",
        "knall bang", "explosion explosion", "donner thunder", "blitz lightning", "motor engine", "propeller propeller", "klick click", "applaus applause", "jubel cheering", "schritte footsteps", "vogel bird", "vögel birds", "sirene siren", "glocke bell", "tür door", "hupe horn", "bremse brake", "reifen tire", "zug train", "flugzeug airplane", "hubschrauber helicopter", "hund dog", "katze cat", "schuss gunshot", "schlag hit", "aufprall impact", "übergang transition", "zischen whoosh", "vorbeiflug flyby", "herzschlag heartbeat", "uhr clock", "countdown countdown", "kamera camera", "tastatur keyboard", "lachen laughter"};
    /** Tragen nichts bei; der Dienst faende sonst nur Lieder, in deren Text sie woertlich stehen. */
    private static final Set<String> EMPTY = new HashSet<>(Arrays.asList("musik music lied lieder song songs track tracks sound titel für fuer und mit ohne der die das den dem des ein eine einen einem einer eines zum zur im in am von the a an of for with sehr etwas bisschen kostenlos lizenzfrei royalty geräusch geräusche soundeffekt soundeffekte".split(" ")));
    private static final Set<String> SMALL = new HashSet<>(Arrays.asList("and", "or", "to", "on", "by", "n", "hop", "lo", "fi"));
    private static final Map<String, String> ENGLISH = new HashMap<>();
    static {
        for (String p : PAIRS) {
            int gap = p.indexOf(' ');
            ENGLISH.put(p.substring(0, gap), p.substring(gap + 1));
            ENGLISH.put(plain(p.substring(0, gap)), p.substring(gap + 1));
        }
    }

    private SearchWords() {}

    private static String plain(String w) { return w.replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss"); }

    static String english(String word) {
        String found = ENGLISH.get(word);
        for (String end : new String[] {"es", "er", "en", "em", "e", "s", "n"}) {
            if (found != null) break;
            if (word.length() - end.length() >= 4 && word.endsWith(end)) found = ENGLISH.get(word.substring(0, word.length() - end.length()));
        }
        return found == null ? word : found;
    }

    /** Anfragen von genau nach weit: alles zusammen, die Begriffe wie eingegeben, dann jedes Wort fuer sich. */
    static List<String> plan(String typed) {
        // Satzzeichen haetten beim Dienst eine eigene Bedeutung, ein Minus etwa schloesse Lieder aus
        String[] words = typed.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}']+", " ").trim().split(" ");
        List<String> own = new ArrayList<>(), good = new ArrayList<>();
        for (String w : words) if (!w.isEmpty() && !EMPTY.contains(w)) { own.add(w); good.add(english(w)); }
        Set<String> out = new LinkedHashSet<>();
        if (own.isEmpty()) { if (words[0].isEmpty()) return new ArrayList<>(); out.add("music"); }
        else {
            out.add(cut(String.join(" ", new LinkedHashSet<>(good))));
            // Danach jedes Wort fuer sich, auch das selbst geschriebene, in einer einzigen Anfrage: der Dienst zaehlt jede
            Set<String> any = new LinkedHashSet<>();
            for (List<String> some : java.util.Arrays.asList(good, own)) for (String w : some) if (w.length() > 1 && !SMALL.contains(w)) any.add(w);
            StringBuilder or = new StringBuilder();
            for (String w : any) if (or.length() + w.length() < 190) or.append(or.length() == 0 ? "" : "|").append(w.replace(' ', '|'));
            if (or.length() > 0) out.add(or.toString());
        }
        return new ArrayList<>(out);
    }

    private static String cut(String s) { return s.length() > 190 ? s.substring(0, 190).trim() : s; }
}
