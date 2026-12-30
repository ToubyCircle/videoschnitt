package de.videoschnitt;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Suche nach freier Musik ueber api.openverse.org. Es gehen nur der Suchbegriff und der Abruf des Lieds hinaus. */
final class Openverse {
    /** Verlangen die Nutzungsbedingungen. */
    static final String NOTE = "Gemacht mit Openverse, aber nicht von Openverse unterstützt oder geprüft.";
    static final String AGENT = "Gyrocut (github.com/ToubyCircle/videoschnitt)";
    private static final String BASE = "https://api.openverse.org";
    private static final int MOST = 60_000_000;

    static final class Song {
        String id, title, artist, url, page, license, licenseUrl, source, type;
        long durationMs, bytes;
        /** Geraeusch statt Lied. */
        boolean effect;

        /** Fuer die Beschreibung des Films, so wie es CC BY verlangt. */
        String credit() {
            return (effect ? "Geräusch: „" : "Musik: „") + title + "“ von " + artist + (page.isEmpty() ? "" : ", " + page) + ", Lizenz: " + license + (licenseUrl.isEmpty() ? "" : " (" + licenseUrl + ")") + ", für den Film angepasst";
        }
    }

    /** Verlangt die Lizenz aus credit() eine Nennung? Bei CC0 und gemeinfreien Liedern nicht. */
    static boolean owed(String credit) {
        String mark = ", Lizenz: ", license = credit.substring(credit.lastIndexOf(mark) + 1);
        return !credit.isEmpty() && !license.startsWith(" Lizenz: CC0") && !license.startsWith(" Lizenz: gemeinfrei");
    }

    static final class Page { final List<Song> songs = new ArrayList<>(); boolean more; }

    private Openverse() {}

    /** Eine laufende Suche. Sie geht von der genauen Anfrage zu immer weiteren ueber, bis genug Lieder da sind. */
    static final class Search {
        private static final int ENOUGH = 40, CALLS = 5, DEEPEST = 12; // ohne Anmeldung gibt der Dienst hoechstens 240 Treffer je Anfrage und 20 je Abruf her
        final List<String> queries;
        private final Set<String> known = new HashSet<>();
        private final String test;
        /** Nur Lieder, bei denen niemand genannt werden muss. */
        final boolean free;
        /** Geraeusche statt Lieder. */
        final boolean effects;
        private int phase, page;

        Search(String typed, boolean free, boolean effects, String test) { queries = SearchWords.plan(typed); this.free = free; this.effects = effects; this.test = test; }

        /** Es gab zu wenig Genaues, jetzt kommt Aehnliches. */
        boolean wider() { return phase > 0; }
        boolean more() { return phase <= queries.size() && !queries.isEmpty(); }

        /** Weitere Lieder; mehrere Abrufe, damit gleich eine ordentliche Liste dasteht. */
        List<Song> next() throws IOException {
            List<Song> out = new ArrayList<>();
            for (int call = 0; call < CALLS && more() && out.size() < ENOUGH; call++) {
                // Zuletzt auch Lieder, die beim Dienst nicht als Musik eingeordnet, aber so verschlagwortet sind
                boolean loose = phase == queries.size();
                Page p;
                try { p = search(queries.get(loose ? 0 : phase), page + 1, loose, free, effects, test); }
                catch (IOException e) {
                    if (out.isEmpty()) throw e;
                    android.util.Log.w("videoschnitt", "Musiksuche nur teilweise", e);
                    break; // lieber die schon gefundenen zeigen
                }
                for (Song s : p.songs) if (!(free && owed(s.credit())) && known.add(s.id)) out.add(s);
                page++;
                if (!p.more || page >= DEEPEST) { phase++; page = 0; }
            }
            return out;
        }
    }

    /** loose: ohne Einordnung als Musik. test: Adresse eines nachgestellten Diensts oder leer. */
    private static Page search(String words, int page, boolean loose, boolean free, boolean effects, String test) throws IOException {
        // Nur Lizenzen, die auch veroeffentlichte und bearbeitete Verwendung erlauben: kein NC, kein ND, kein SA
        String query = "/v1/audio/?q=" + URLEncoder.encode(words, "UTF-8") + (free ? "&license=cc0,pdm" : "&license=by,cc0,pdm") + (loose ? effects ? "" : "&length=medium" : effects ? "&category=sound_effect" : "&category=music") + "&page_size=20&page=" + page;
        HttpURLConnection c = open((test.isEmpty() ? BASE : test) + query, test);
        try (InputStream in = c.getInputStream()) {
            java.io.ByteArrayOutputStream all = new java.io.ByteArrayOutputStream();
            copy(in, all, 4_000_000, -1, p -> { }, () -> false);
            return parse(new String(all.toByteArray(), StandardCharsets.UTF_8), loose, effects, !test.isEmpty());
        } catch (JSONException e) { throw new IOException("Die Antwort der Musiksuche ist nicht lesbar", e); }
        finally { c.disconnect(); }
    }

    /** Ist ein Fund ohne Einordnung trotzdem Musik? */
    private static boolean musical(JSONObject r) {
        String kind = text(r, "category");
        if (kind.equals("music")) return true;
        if (!kind.isEmpty()) return false;
        JSONArray tags = r.optJSONArray("tags");
        for (int i = 0; tags != null && i < tags.length(); i++) {
            JSONObject t = tags.optJSONObject(i);
            if (t != null && text(t, "name").toLowerCase(Locale.ROOT).matches(".*(music|song|melod|instrumental|soundtrack|beat|synth|techno|trance).*")) return true;
        }
        return false;
    }

    static Page parse(String json, boolean loose, boolean test) throws JSONException { return parse(json, loose, false, test); }

    static Page parse(String json, boolean loose, boolean effects, boolean test) throws JSONException {
        JSONObject o = new JSONObject(json);
        Page out = new Page();
        out.more = o.optInt("page", 1) < o.optInt("page_count", 1);
        JSONArray list = o.getJSONArray("results");
        for (int i = 0; i < list.length(); i++) {
            JSONObject r = list.optJSONObject(i);
            if (r == null || loose && (effects ? !text(r, "category").isEmpty() && !text(r, "category").equals("sound_effect") : !musical(r))) continue;
            Song s = new Song();
            s.effect = effects;
            String kind = text(r, "license").toLowerCase(Locale.ROOT), version = text(r, "license_version");
            if (kind.equals("by")) s.license = ("CC BY " + version).trim();
            else if (kind.equals("cc0")) s.license = "CC0";
            else if (kind.equals("pdm")) s.license = "gemeinfrei";
            else continue; // auch dann nicht, wenn der Dienst den Filter uebergeht
            s.id = text(r, "id").replaceAll("[^A-Za-z0-9-]", "");
            s.url = text(r, "url");
            if (!test && s.url.startsWith("http://")) s.url = "https://" + s.url.substring(7);
            s.durationMs = r.optLong("duration");
            if (s.id.isEmpty() || !s.url.startsWith(test ? "http" : "https://") || s.durationMs < (effects ? 100 : 20_000) || s.durationMs > 1_200_000) continue;
            s.title = text(r, "title").isEmpty() ? "Ohne Titel" : text(r, "title");
            s.artist = text(r, "creator").isEmpty() ? "unbekannt" : text(r, "creator");
            s.page = text(r, "foreign_landing_url");
            s.licenseUrl = text(r, "license_url");
            s.source = text(r, "source");
            s.source = s.source.equals("wikimedia_audio") ? "Wikimedia" : s.source.isEmpty() ? "Openverse" : s.source.substring(0, 1).toUpperCase(Locale.ROOT) + s.source.substring(1);
            s.type = text(r, "filetype").replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT);
            s.bytes = r.optLong("filesize");
            if (s.bytes > MOST) continue;
            out.songs.add(s);
        }
        return out;
    }

    private static String text(JSONObject o, String key) { return o.isNull(key) ? "" : o.optString(key).trim(); }

    /** Laedt das Lied; erst wenn es vollstaendig ist, steht es unter seinem Namen. */
    static File load(Song s, File folder, String test, IntConsumer percent, BooleanSupplier stop) throws IOException {
        folder.mkdirs();
        File out = new File(folder, s.id + "." + (s.type.isEmpty() ? "mp3" : s.type)), part = new File(folder, s.id + ".teil");
        if (out.exists()) { out.setLastModified(System.currentTimeMillis()); return out; }
        HttpURLConnection c = open(s.url, test);
        try (InputStream in = c.getInputStream(); FileOutputStream file = new FileOutputStream(part)) {
            long size = c.getContentLengthLong(), got = copy(in, file, MOST, size, percent, stop);
            if (size > 0 && got < size || got < (s.effect ? 500 : 10_000)) throw new IOException("Die Datei kam nicht vollständig an");
        } catch (IOException e) { part.delete(); throw e; }
        finally { c.disconnect(); }
        if (!part.renameTo(out)) throw new IOException("Kein Platz zum Speichern");
        return out;
    }

    private static long copy(InputStream in, OutputStream out, long most, long size, IntConsumer percent, BooleanSupplier stop) throws IOException {
        byte[] part = new byte[32768];
        long all = 0;
        for (int n; (n = in.read(part)) > 0; ) {
            if (stop.getAsBoolean()) throw new IOException("Abgebrochen");
            all += n;
            if (all > most) throw new IOException("Diese Datei ist zu gross");
            out.write(part, 0, n);
            percent.accept((int) (size > 0 ? 100 * all / size : 50));
        }
        return all;
    }

    private static HttpURLConnection open(String address, String test) throws IOException {
        for (int hop = 0; hop < 6; hop++) {
            if (!address.startsWith("https://") && (test.isEmpty() || !address.startsWith(test))) throw new IOException("Unsichere Adresse");
            HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
            c.setConnectTimeout(15_000);
            c.setReadTimeout(30_000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", AGENT);
            int code;
            try { code = c.getResponseCode(); }
            catch (java.net.UnknownHostException | java.net.ConnectException e) { throw new IOException("Keine Verbindung zum Internet", e); }
            catch (java.net.SocketTimeoutException e) { throw new IOException("Der Dienst antwortet nicht. Versuche es später noch einmal.", e); }
            if (code / 100 == 2) return c;
            String next = code / 100 == 3 ? c.getHeaderField("Location") : null;
            c.disconnect();
            if (next != null) { address = new URL(new URL(address), next).toString(); continue; }
            if (code == 429) throw new IOException("Zu viele Suchanfragen. Warte einen Moment.");
            if (code == 404) throw new IOException("Das Lied ist dort nicht mehr verfügbar");
            throw new IOException("Der Dienst meldet einen Fehler (" + code + ")");
        }
        throw new IOException("Das Lied ist nicht erreichbar");
    }
}
