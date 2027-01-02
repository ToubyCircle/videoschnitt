package de.videoschnitt;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Warteschlange fuer die Soundsammlung: laedt mehrere Sounds zugleich, waehrend man weiter sucht oder schneidet. Alles ausser dem Laden laeuft im Hauptfaden. */
final class Downloads {
    static final int WAITING = 0, RUNNING = 1, FAILED = 2;
    /** So viele laden zugleich. */
    private static final int MOST = 3;

    static final class Item {
        final Openverse.Song song;
        private final String test;
        int state = WAITING, percent;
        String trouble = "";
        private volatile boolean stopped;
        private Item(Openverse.Song song, String test) { this.song = song; this.test = test; }
    }

    interface Listener {
        /** Etwas an der Schlange hat sich geaendert. */
        void onQueue();
        /** Fertig (trouble null) oder gescheitert. */
        void onLoaded(Item item, String trouble);
    }

    private static final List<Item> items = new ArrayList<>();
    private static final ExecutorService pool = Executors.newFixedThreadPool(MOST, r -> { Thread t = new Thread(r, "Sammlung"); t.setPriority(Thread.MIN_PRIORITY); return t; });
    private static final Handler main = new Handler(Looper.getMainLooper());
    /** Derselbe Sound schreibt immer in dieselbe Datei; nach Abbrechen und neuem Start darf das nicht zugleich geschehen. */
    private static final Map<String, Object> locks = new ConcurrentHashMap<>();
    private static Listener listener;
    /** Fertig geworden, waehrend niemand zusah. */
    private static int unseen;

    private Downloads() {}

    static void listen(Listener l) { listener = l; }

    static int unseen() { int n = unseen; unseen = 0; return n; }

    static List<Item> all() { return new ArrayList<>(items); }

    /** Was noch laedt oder wartet. */
    static int open() { int n = 0; for (Item i : items) if (i.state != FAILED) n++; return n; }

    static Item find(Openverse.Song s) { for (Item i : items) if (i.song.credit().equals(s.credit())) return i; return null; }

    /** false: steht schon in der Schlange. Gescheitertes beginnt neu. */
    static boolean add(Context c, Openverse.Song s, String test) {
        Item old = find(s);
        if (old != null && old.state != FAILED) return false;
        if (old != null) items.remove(old);
        Item i = new Item(s, test);
        items.add(i);
        Context app = c.getApplicationContext();
        pool.execute(() -> load(app, i));
        changed();
        return true;
    }

    static void retry(Context c, Item i) { add(c, i.song, i.test); }

    static void remove(Item i) {
        i.stopped = true;
        items.remove(i);
        changed();
    }

    private static void load(Context c, Item i) {
        if (i.stopped) return;
        main.post(() -> { i.state = RUNNING; Log.i("videoschnitt", "Sammlung laedt " + i.song.title); changed(); });
        String trouble = null;
        synchronized (locks.computeIfAbsent(i.song.id, x -> new Object())) {
            for (int attempt = 0; attempt < 2 && !i.stopped; attempt++) {
                trouble = null;
                int[] last = {-5};
                try {
                    Library.load(c, i.song, i.test, p -> { if (p >= last[0] + 4) { last[0] = p; main.post(() -> { i.percent = p; changed(); }); } }, () -> i.stopped);
                    break;
                } catch (IOException | RuntimeException e) {
                    if (i.stopped) return;
                    Log.w("videoschnitt", "Sammlung: " + i.song.title, e);
                    trouble = e.getMessage() == null ? "Das hat nicht geklappt" : e.getMessage();
                    // Die Verbindung reisst etwa ab, wenn die App kurz im Hintergrund war
                    if (attempt == 0) android.os.SystemClock.sleep(2000);
                }
            }
        }
        String problem = trouble;
        main.post(() -> {
            if (i.stopped) { changed(); return; } // war beim Abbrechen gerade fertig geworden
            if (problem == null) { items.remove(i); Log.i("videoschnitt", "Sammlung: " + i.song.title); }
            else { i.state = FAILED; i.trouble = problem; }
            if (open() == 0) Log.i("videoschnitt", "Warteschlange leer, " + items.size() + " gescheitert");
            changed();
            if (listener != null) listener.onLoaded(i, problem); else if (problem == null) unseen++;
        });
    }

    private static void changed() { if (listener != null) listener.onQueue(); }
}
