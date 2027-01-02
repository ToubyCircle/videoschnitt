package de.videoschnitt;

import java.util.ArrayList;
import java.util.List;

/** Verteilt die besten Stellen der Videos auf die Schlaege der Musik. */
final class AutoCut {
    /** Ab so vielen Schlaegen je Einstellung gilt der Schnitt als ruhig. */
    static final int CALM = 8;
    static final int HARD = 0, SOFT = 1, STRONG = 2;

    static final class Source {
        final long fromMs, toMs;
        final Scenes scenes;
        /** Nur dieser Bereich des Originals darf verwendet werden. */
        Source(long fromMs, long toMs, Scenes scenes) { this.fromMs = fromMs; this.toMs = toMs; this.scenes = scenes; }
        long length() { return toMs - fromMs; }

        /** Gesperrte Bereiche und solche, die vollstaendig vorkommen muessen; Sperren gehen vor. */
        final List<long[]> banned = new ArrayList<>(), wanted = new ArrayList<>();
    }

    /** Zusammenhaengendes Stueck eines Videos zwischen zwei Sperren, unterteilt in freie und gewuenschte Teile. */
    private static final class Region {
        final int source;
        final long from, to, low, high; // low und high: Grenzen des zusammenhaengenden Stuecks
        final boolean wanted;
        Region(int source, long from, long to, long low, long high, boolean wanted) { this.source = source; this.from = from; this.to = to; this.low = low; this.high = high; this.wanted = wanted; }
        long length() { return to - from; }
        /** So viel Film wird fuer einen gewuenschten Bereich freigehalten: mindestens least und Luft bis zum naechsten Taktanfang, soweit Video da ist. */
        long shown(long least, Beats beats) { return Math.max(length(), Math.min(Math.max(least, length()) + Math.round(240_000 / beats.bpm), high - low)); }
    }

    static final class Result {
        final List<Piece> pieces = new ArrayList<>();
        /** Gewuenschte Bereiche, die nicht oder nicht ganz untergebracht wurden. */
        int missed;
        long durationMs;
        /** Einstellungen: erster und letzter Schlag, erstes Stueck und Zahl der Stuecke. */
        private final List<int[]> shots = new ArrayList<>();

        /** Filmzeiten, zu denen eine neue Einstellung beginnt, ohne die erste; dazu 1, wenn dort dieselbe Aufnahme ohne Sprung weiterlaeuft. */
        List<long[]> cuts() {
            java.util.Set<Integer> first = new java.util.HashSet<>();
            for (int[] s : shots) first.add(s[2]);
            List<long[]> out = new ArrayList<>();
            long at = 0;
            for (int i = 0; i < pieces.size(); i++) {
                Piece p = pieces.get(i), last = i == 0 ? null : pieces.get(i - 1);
                if (last != null && first.contains(i)) out.add(new long[] {at, last.source == p.source && Math.abs(last.startMs + last.sourceMs() - p.startMs) < 5 ? 1 : 0});
                at += p.durationMs;
            }
            return out;
        }
    }

    static final class Piece {
        final int source;
        final long startMs, durationMs;
        /** Wie stark die Musik beim Beginn dieses Stuecks einsetzt. */
        final int accent;
        /** Tempo; durationMs ist die Laenge im Film, im Original wird entsprechend mehr verbraucht. */
        final int speed;
        Piece(int source, long startMs, long durationMs, int accent, int speed) {
            this.source = source; this.startMs = startMs; this.durationMs = durationMs; this.accent = accent; this.speed = speed;
        }
        long sourceMs() { return durationMs * speed; }
    }

    /** Vom Nutzer im Lied markierte Schnittstellen. */
    static final class Marks {
        /** Das Raster, in dem die naechsten Schlaege genau auf den Stellen liegen. */
        final Beats beats;
        /** true bei jedem Schlag, der eine Stelle ist. */
        final boolean[] at;
        /** Nur dort schneiden; sonst darf die Automatik dazwischen auch. */
        final boolean only;
        /** So viele Stellen sind untergekommen. */
        final int count;

        /** ms: die Stellen in der Zeit von beats. Sehr dicht beieinander zaehlt nur die erste. */
        Marks(Beats beats, List<Long> ms, boolean only) {
            long[] t = beats.times.clone();
            at = new boolean[t.length];
            int last = 0, n = 0;
            List<Long> sorted = new ArrayList<>(ms);
            java.util.Collections.sort(sorted);
            for (long m : sorted) {
                int i = Math.max(last + 1, beats.nearest(m));
                if (i >= t.length - 1 || m - t[i - 1] < 80 || t[i + 1] - m < 40) continue;
                t[i] = m;
                at[i] = true;
                last = i;
                n++;
            }
            this.beats = new Beats(t, beats.energy, beats.firstDownbeat, beats.bpm);
            this.only = only;
            count = n;
        }

        /** Naechste Stelle hinter diesem Schlag oder -1. */
        private int after(int b) { while (++b < at.length) if (at[b]) return b; return -1; }
    }

    private static List<Region> regions(List<Source> sources) {
        List<Region> out = new ArrayList<>();
        for (int s = 0; s < sources.size(); s++) {
            Source src = sources.get(s);
            for (long[] open : without(src.fromMs, src.toMs, merge(src.banned))) {
                long at = open[0];
                for (long[] w : merge(src.wanted)) {
                    long a = Math.max(open[0], w[0]), b = Math.min(open[1], w[1]);
                    if (b - a < 40) continue;
                    if (a > at) out.add(new Region(s, at, a, open[0], open[1], false));
                    out.add(new Region(s, a, b, open[0], open[1], true));
                    at = b;
                }
                if (open[1] > at) out.add(new Region(s, at, open[1], open[0], open[1], false));
            }
        }
        return out;
    }

    /** Sortiert Bereiche und fasst ueberlappende zusammen. */
    static List<long[]> merge(List<long[]> in) {
        List<long[]> sorted = new ArrayList<>(in), out = new ArrayList<>();
        sorted.sort((x, y) -> Long.compare(x[0], y[0]));
        for (long[] r : sorted) {
            if (r[1] <= r[0]) continue;
            long[] last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (last != null && r[0] <= last[1]) last[1] = Math.max(last[1], r[1]); else out.add(r.clone());
        }
        return out;
    }

    /** Zieht die (sortierten) Bereiche von from bis to ab. */
    static List<long[]> without(long from, long to, List<long[]> ranges) {
        List<long[]> out = new ArrayList<>();
        for (long[] r : ranges) {
            if (r[1] <= from || r[0] >= to) continue;
            if (r[0] > from) out.add(new long[] {from, r[0]});
            from = r[1];
        }
        if (to > from) out.add(new long[] {from, to});
        return out;
    }

    /**
     * @param startBeat Schlag, mit dem der Film beginnt
     * @param lengthMs gewuenschte Laenge; gewuenschte Bereiche duerfen sie ueberschreiten
     * @param pace Schlaege je Einstellung (2 bis 128); bis 4 folgt die Laenge zusaetzlich der Lautstaerke, ab 8 bleibt es durchgehend ruhig
     * @param leastMs so lang ist jede Einstellung mindestens, 0: egal. Kuerzer bleibt nur, was zwischen Videoenden und Sperren nicht mehr Platz hat
     * @param fastest bis zu diesem Tempo einzelne Teile beschleunigen: auf einen Hoehepunkt zu und zu Beginn neuer Abschnitte; 1: gar nicht
     */
    static Result cut(Beats beats, int startBeat, long lengthMs, int pace, long leastMs, int fastest, List<Source> sources) {
        return cut(beats, startBeat, lengthMs, pace, leastMs, fastest, sources, -1, -1, null, null);
    }

    /**
     * @param onset Schlag, mit dem die Musik einsetzt, falls der Film schon frueher beginnt; sonst -1. Dort wird moeglichst geschnitten
     * @param first Video der Startszene, opening ihr Bereich: Damit beginnt der Film. opening null: keine
     * @param order null: Reihenfolge der Videos; sonst werden gleich lange Einstellungen damit gemischt, die Startszene ausgenommen
     */
    static Result cut(Beats beats, int startBeat, long lengthMs, int pace, long leastMs, int fastest, List<Source> sources, int onset, int first, long[] opening, java.util.Random order) {
        return cut(beats, startBeat, lengthMs, pace, leastMs, fastest, sources, onset, first, opening, order, null);
    }

    /** marks: Schnittstellen des Nutzers oder null; beats muss dann ihr Raster sein. */
    static Result cut(Beats beats, int startBeat, long lengthMs, int pace, long leastMs, int fastest, List<Source> sources, int onset, int first, long[] opening, java.util.Random order, Marks marks) {
        if (marks == null || !marks.only) return cut(beats, startBeat, lengthMs, pace, leastMs, fastest, sources, onset, first, opening, order, marks, Long.MAX_VALUE);
        // Eine Einstellung kann nicht laenger sein als das laengste Stueck Video; reicht es damit noch nicht, wird oefter zusaetzlich geschnitten
        long longest = 0;
        for (Region r : regions(sources)) longest = Math.max(longest, r.high - r.low);
        Result best = null;
        double cap = longest;
        for (int k = 0; k < 6; k++, cap *= 0.65) {
            Result r = cut(beats, startBeat, lengthMs, Math.max(pace, CALM), 0, fastest, sources, -1, first, opening, order, marks, Math.max(1, (long) cap));
            if (best == null || r.missed < best.missed || r.missed == best.missed && r.durationMs > best.durationMs * 1.02) best = r;
            if (r.durationMs >= Math.min(lengthMs, 0.9 * longest) * 0.93 && r.missed == 0 && r.durationMs >= lengthMs * 0.9) break;
        }
        return best;
    }

    private static Result cut(Beats beats, int startBeat, long lengthMs, int pace, long leastMs, int fastest, List<Source> sources, int onset, int first, long[] opening, java.util.Random order, Marks marks, long cap) {
        Result begin = null;
        if (opening != null) {
            Region scene = null;
            Source src = sources.get(first);
            for (long[] open : without(src.fromMs, src.toMs, merge(src.banned))) {
                long a = Math.max(open[0], opening[0]), b = Math.min(open[1], opening[1]);
                if (b - a >= 40 && (scene == null || b - a > scene.length())) scene = new Region(first, a, b, open[0], open[1], true);
            }
            if (scene != null) {
                Walk w = new Walk(beats, startBeat, startBeat, onset, Math.max(lengthMs, scene.length()), pace, leastMs, 1, sources, new ArrayList<>(), 0, 0, 1, marks, cap);
                w.want(scene, scene.from, scene.low, true);
                if (!w.out.pieces.isEmpty()) {
                    begin = w.out;
                    begin.durationMs = w.span(startBeat, w.beat);
                    // Was schon zu sehen war, kommt nicht noch einmal
                    Piece p = begin.pieces.get(0);
                    Source rest = new Source(src.fromMs, src.toMs, src.scenes);
                    rest.banned.addAll(src.banned);
                    rest.banned.add(new long[] {p.startMs, p.startMs + p.sourceMs()});
                    rest.wanted.addAll(src.wanted);
                    sources = new ArrayList<>(sources);
                    sources.set(first, rest);
                }
            }
        }
        Result out = rest(beats, startBeat, onset, lengthMs, pace, leastMs, fastest, sources, begin, marks, cap);
        if (begin != null) {
            for (int[] s : out.shots) s[2]++;
            out.pieces.add(0, begin.pieces.get(0));
            out.shots.add(0, begin.shots.get(0));
            out.missed += begin.missed;
        } else if (opening != null) out.missed++;
        if (order != null) mix(beats, onset, out, begin == null ? 0 : 1, order, marks != null);
        makeRoom(out, sources);
        return out;
    }

    /** So viel Video soll nach einer Einstellung noch da sein, damit sie im Uebergang weiterlaufen kann. */
    private static final long ROOM = 620;

    /** Einstellungen, die ganz am Ende einer Aufnahme oder direkt vor einer Sperre aufhoeren, ruecken etwas nach vorn, soweit davor noch etwas frei ist. */
    private static void makeRoom(Result r, List<Source> sources) {
        for (int i = 0; i + 1 < r.shots.size(); i++) {
            int[] s = r.shots.get(i);
            Piece last = r.pieces.get(s[2] + s[3] - 1);
            long end = last.startMs + last.sourceMs(), until = sources.get(last.source).toMs;
            for (long[] b : sources.get(last.source).banned) if (b[1] > end) until = Math.min(until, Math.max(end, b[0]));
            long lacks = ROOM * last.speed - (until - end);
            if (lacks > 0) push(r, sources, i, lacks);
        }
    }

    /** Schiebt eine Einstellung im Original um hoechstens ms nach vorn und die davor wenn noetig mit; gibt zurueck, wie weit es ging. */
    private static long push(Result r, List<Source> sources, int shot, long ms) {
        int[] s = r.shots.get(shot);
        Piece head = r.pieces.get(s[2]), last = r.pieces.get(s[2] + s[3] - 1);
        Source src = sources.get(head.source);
        long from = head.startMs, end = last.startMs + last.sourceMs(), low = src.fromMs;
        // Was hinein muss, bleibt ganz im Bild
        for (long[] w : src.wanted) if (w[0] < end && w[1] > from) ms = Math.min(ms, end - w[1]);
        for (long[] b : src.banned) if (b[1] <= from + 25) low = Math.max(low, b[1]);
        int before = -1;
        long edge = Long.MIN_VALUE;
        for (int i = 0; i < r.shots.size(); i++) {
            int[] o = r.shots.get(i);
            Piece p = r.pieces.get(o[2] + o[3] - 1);
            long e = p.startMs + p.sourceMs();
            if (i != shot && p.source == head.source && r.pieces.get(o[2]).startMs < from && e > edge) { edge = e; before = i; }
        }
        if (ms <= 0) return 0;
        if (before >= 0 && edge > low) {
            long gap = Math.max(0, from - edge);
            if (gap < ms) gap += push(r, sources, before, ms - gap);
            ms = Math.min(ms, gap);
        } else ms = Math.min(ms, from - low);
        if (ms <= 0) return 0;
        for (int k = 0; k < s[3]; k++) { Piece p = r.pieces.get(s[2] + k); r.pieces.set(s[2] + k, new Piece(p.source, p.startMs - ms, p.durationMs, p.accent, p.speed)); }
        return ms;
    }

    /** Vertauscht die Aufnahmen gleich langer Einstellungen; Schnitte, Laengen und Tempo bleiben, wo die Musik sie verlangt. */
    private static void mix(Beats beats, int onset, Result r, int from, java.util.Random order, boolean moved) {
        java.util.Map<String, List<Integer>> alike = new java.util.TreeMap<>();
        for (int i = from; i < r.shots.size(); i++) {
            int[] s = r.shots.get(i);
            StringBuilder key = new StringBuilder().append(s[1] - s[0]).append(s[0] >= onset ? "" : s[1] <= onset ? " davor" : " quer");
            if (moved) key.append(' ').append((beats.times[s[1]] - beats.times[s[0]]) / 20); // verschobene Schlaege: gleich viele sind nicht gleich lang
            for (int k = 0; k < s[3]; k++) key.append(' ').append(r.pieces.get(s[2] + k).speed);
            alike.computeIfAbsent(key.toString(), x -> new ArrayList<>()).add(i);
        }
        int n = r.shots.size();
        int[] best = null;
        int least = Integer.MAX_VALUE;
        for (int attempt = 0; attempt < 30; attempt++) {
            int[] take = new int[n];
            for (int i = 0; i < n; i++) take[i] = i;
            for (List<Integer> group : alike.values()) {
                List<Integer> mixed = new ArrayList<>(group);
                java.util.Collections.shuffle(mixed, order);
                for (int k = 0; k < mixed.size(); k++) take[group.get(k)] = mixed.get(k);
            }
            // Je seltener zwei Einstellungen noch in der alten Folge stehen, desto besser gemischt
            int follow = 0;
            for (int i = from; i + 1 < n; i++) if (take[i + 1] == take[i] + 1) follow++;
            if (follow < least) { least = follow; best = take; }
        }
        List<Piece> old = new ArrayList<>(r.pieces);
        for (int i = from; i < n; i++) {
            int[] slot = r.shots.get(i), film = r.shots.get(best[i]);
            long need = 0, had = 0;
            for (int k = 0; k < slot[3]; k++) { need += old.get(slot[2] + k).sourceMs(); had += old.get(film[2] + k).sourceMs(); }
            Piece source = old.get(film[2]);
            // Schlaege sind auf die Millisekunde gerundet: hinten nicht ueber das hinaus, was ausgesucht war
            long at = Math.max(0, source.startMs - Math.max(0, need - had));
            for (int k = 0; k < slot[3]; k++) {
                Piece p = old.get(slot[2] + k);
                r.pieces.set(slot[2] + k, new Piece(source.source, at, p.durationMs, p.accent, p.speed));
                at += p.sourceMs();
            }
        }
    }

    private static Result rest(Beats beats, int startBeat, int onset, long lengthMs, int pace, long leastMs, int fastest, List<Source> sources, Result begin, Marks marks, long cap) {
        long shown = begin == null ? 0 : begin.durationMs;
        int from = begin == null ? startBeat : begin.shots.get(0)[1];
        List<Region> regions = regions(sources);
        long free = 0, wanted = 0, all = 0;
        for (Region r : regions) { all += r.length(); if (r.wanted) wanted += r.shown(leastMs, beats); else free += r.length(); }
        long goal = Math.min(lengthMs, all + shown);
        Result best = null;
        double share = 1;
        // Kurze Reststuecke lassen sich nicht immer fuellen; dann bekommen die uebrigen im naechsten Anlauf mehr
        for (int attempt = 0; attempt < 6; attempt++) {
            Result r = new Walk(beats, startBeat, from, onset, goal, pace, leastMs, free > 1.4 * Math.max(0, goal - shown - wanted) ? fastest : 1, sources, regions, free, wanted, share, marks, cap).run();
            if (best == null || r.missed < best.missed || r.missed == best.missed && r.durationMs > best.durationMs) best = r;
            if (r.durationMs >= goal * 0.93 || r.durationMs == 0 && attempt > 2) break;
            share *= Math.min(3, Math.max(1.15, goal / (double) Math.max(1, r.durationMs)));
        }
        return best;
    }

    private static final class Walk {
        private final Beats beats;
        private final int start, onset, pace, fastest;
        private final long goal, free, least;
        private long wantedLeft;
        private final List<Source> sources;
        private final List<Region> regions;
        private final double freeGoal;
        private final Result out = new Result();
        private int beat;
        private final Marks marks;
        private final long cap;

        /** from: Hier geht es weiter, davor ist der Film schon gefuellt. */
        Walk(Beats beats, int start, int from, int onset, long goal, int pace, long least, int fastest, List<Source> sources, List<Region> regions, long free, long wanted, double share, Marks marks, long cap) {
            this.marks = marks; this.cap = cap;
            this.beats = beats; this.least = least; this.start = start; this.beat = from; this.onset = onset; this.goal = goal; this.pace = pace; this.fastest = fastest; this.sources = sources; this.regions = regions; this.free = free;
            wantedLeft = wanted;
            freeGoal = Math.max(0, goal - span(start, from) - wanted) * share;
        }

        private int accent(int b) {
            if (b == start) return HARD;
            return beats.energy[b] - beats.energy[Math.max(0, b - 4)] > 0.3f ? STRONG : (b - start) % 16 == 0 ? SOFT : HARD;
        }

        private long span(int a, int b) { return beats.times[b] - beats.times[a]; }

        private int step(int b) {
            int mark = marks == null ? -1 : marks.after(b);
            if (marks != null && marks.only) {
                int end = mark;
                if (end < 0) { end = b + 1; while (end + 1 < beats.times.length && span(start, end + 1) <= goal + 40) end++; }
                if (end >= beats.times.length || span(b, end) <= cap) return end - b;
                // So viel Video gibt es nirgends am Stueck: gleichmaessig teilen, moeglichst auf Taktanfaengen
                long part = span(b, end) / ((span(b, end) + cap - 1) / cap);
                int cut = b + 1, bar = -1;
                while (cut + 1 < end && span(b, cut + 1) <= part) { cut++; if ((cut - start) % 4 == 0) bar = cut; }
                return (bar > b && span(b, bar) > part / 2 ? bar : cut) - b;
            }
            int n = free(b);
            // Bis zur markierten Stelle, und kurz davor kein Schnipsel
            return mark > 0 && (b + n > mark || b + n < mark && span(b + n, mark) < 120_000 / beats.bpm) ? mark - b : n;
        }

        private int free(int b) {
            int n = usual(b);
            // Mit der Musik beginnt eine neue Einstellung, und im letzten Takt davor bleibt es ruhig
            if (b < onset && (b + n > onset || span(b, onset) < 250_000 / beats.bpm)) return onset - b;
            return n;
        }

        private int usual(int b) {
            // Ruhig: immer die volle Laenge, nur bis auf den naechsten Taktanfang gekuerzt
            if (pace >= CALM) return pace - (b - start) % 4;
            // Endete das vorige Stueck neben der Eins, geht es zuerst dorthin zurueck
            int off = (b - start) % 4;
            if (pace >= 4 && off != 0) return off == 3 ? 5 : 4 - off;
            float e = beats.energy[b];
            int n = Math.max(1, e > 1.2f ? pace / 2 : e < 0.7f ? pace * 2 : pace);
            // Lange Einstellungen beginnen nur dort, wo sie wieder auf einem Taktanfang enden
            while (n > 1 && (b - start) % 16 % n != 0) n /= 2;
            return n;
        }

        /** Passt eine lange Einstellung nicht mehr ganz hinein, wird sie kuerzer, aber nicht zu einem Schnipsel; -1: gar nicht. */
        private int shorten(int next, long room, boolean only) {
            int full = next - beat, end = Math.min(next, beats.times.length - 1);
            while (end > beat && (span(beat, end) > room || (end - start) % 4 != 0)) end--;
            int count = end - beat;
            return count >= full || count >= (only ? 4 : Math.min(full / 2, 16)) ? end : -1;
        }

        /** Erster Schlag, mit dem die Einstellung lang genug ist; dahinter gibt es keinen: Zahl der Schlaege. */
        private int enough() {
            int end = beat + 1;
            while (end < beats.times.length && span(beat, end) < least) end++;
            return end;
        }

        /** Naechster Taktanfang ab diesem Schlag. */
        private int bar(int b) { return b + (4 - (b - start) % 4) % 4; }

        /** Verlaengert auf die Mindestlaenge und weiter bis zur Eins; ganz kurze Einstellungen duerfen auch auf der Drei enden. */
        private int stretch(int next) {
            if (next < beats.times.length && span(beat, next) >= least) return next;
            int end = enough();
            return pace >= 4 || end - beat >= 3 ? bar(end) : end + (end - start) % 2;
        }

        /**
         * Was noch geht, wenn die vorgesehene Laenge nicht passt; -1: nichts.
         * @param room Platz im Video, left Platz im Film
         */
        private int squeeze(Region r, long room, long left, boolean only) {
            int last = beats.times.length - 1, end = enough();
            if (bar(end) <= last && span(beat, bar(end)) <= Math.min(room, left)) return bar(end);
            if (only && end <= last && span(beat, end) <= Math.min(room, left)) return end;
            // Kuerzer nur, wenn zwischen den Sperren nicht mehr Video da ist (dann so viel davon wie moeglich) oder sonst gar kein Film entsteht
            boolean small = end > last || span(beat, end) > r.high - r.low;
            // Neben einem gewuenschten Bereich entsteht kein Schnipsel, dieser nimmt den Platz selbst
            if (!only || !small && beat != start || r.length() < r.high - r.low) return -1;
            end = beat;
            while (end < last && span(beat, end + 1) <= room) end++;
            if (span(beat, end) > left) {
                if (beat != start) return -1;
                while (end > beat && span(beat, end) > left) end--;
            }
            // Lieber etwas weniger davon als ein Wechsel neben der Eins
            int one = end - (end - start) % 4;
            if (one - beat >= 4) end = one;
            return end - beat >= (pace >= CALM ? 4 : 1) ? end : -1;
        }

        /** Teilstuecke einer Einstellung aus Laenge im Film und Tempo, alle Grenzen auf Schlaegen. */
        private long[][] parts(int a, int b, int fastest) {
            boolean ramps = fastest > 1;
            int count = b - a, mid;
            if (pace >= CALM) {
                // Nur auf einen Hoehepunkt zu ein kurzer Anlauf im letzten Takt
                if (ramps && accent(b) == STRONG && count >= 8) return new long[][] {{span(a, b - 4), 1}, {span(b - 4, b), Math.max(2, fastest / 2)}};
                return new long[][] {{span(a, b), 1}};
            }
            if (ramps && accent(b) == STRONG && count >= 2) {
                mid = a + count / 2;
                return new long[][] {{span(a, mid), (fastest + 1) / 2}, {span(mid, b), fastest}};
            }
            if (ramps && accent(a) == SOFT && count >= 4) {
                mid = a + count / 4;
                return new long[][] {{span(a, mid), (fastest + 2) / 2}, {span(mid, b), 1}};
            }
            return new long[][] {{span(a, b), 1}};
        }

        Result run() {
            long used = Long.MIN_VALUE; // bis hierhin ist das aktuelle Video verbraucht
            int source = -1, lastFree = -1;
            for (int i = 0; i < regions.size(); i++) if (!regions.get(i).wanted) lastFree = i;
            double target = 0, done = 0;
            for (int i = 0; i < regions.size(); i++) {
                Region r = regions.get(i);
                if (r.source != source) { source = r.source; used = Long.MIN_VALUE; }
                long from = Math.max(r.from, used);
                if (r.wanted) {
                    wantedLeft -= r.shown(least, beats);
                    if (from >= r.to - 40) continue; // schon mit dem vorigen Stueck gezeigt
                    used = want(r, from, Math.max(r.low, used), false);
                    continue;
                }
                target += freeGoal * r.length() / Math.max(1, free);
                List<Integer> begins = new ArrayList<>();
                List<long[][]> slots = new ArrayList<>();
                long need = 0;
                while (true) {
                    int next = beat + step(beat);
                    long room = r.to - from - need, left = goal + 40 - wantedLeft - span(start, beat);
                    int mark = marks == null ? -1 : marks.after(beat);
                    boolean hit = next == mark && span(beat, next) <= Math.min(room, left);
                    if (least > 0 && !hit) next = stretch(next);
                    if (marks != null && marks.only) { }
                    else if (pace >= CALM && !hit) next = shorten(next, Math.min(room, left), slots.isEmpty());
                    if (least > 0 && !hit && (next < 0 || next >= beats.times.length || span(beat, next) > Math.min(room, left) || span(beat, next) < least)) next = squeeze(r, room, left, slots.isEmpty());
                    if (next < 0) break;
                    if (mark > 0 && next > mark) next = mark;
                    if (next >= beats.times.length || span(start, next) + wantedLeft > goal + 40) break;
                    // Reicht das Video dafuer nicht, wird weniger beschleunigt
                    long[][] p = parts(beat, next, fastest);
                    for (int f = fastest - 1; f > 0 && need(p) > r.to - from - need; f--) p = parts(beat, next, f);
                    long film = span(beat, next);
                    if (need(p) > r.to - from - need || i != lastFree && done + film / 2.0 >= target) break;
                    begins.add(beat);
                    slots.add(p);
                    need += need(p);
                    done += film;
                    beat = next;
                }
                if (!slots.isEmpty()) used = fill(r, from, need, begins, slots);
            }
            out.durationMs = span(start, beat);
            return out;
        }

        /** Zeigt den ganzen gewuenschten Bereich an einem Stueck, wenn moeglich bis zum naechsten Taktanfang danach; ist er zu kurz, kommt Video davor und dahinter dazu. */
        private long want(Region r, long from, long low, boolean opening) {
            int end = beat + 1;
            while (end < beats.times.length && span(beat, end) < Math.max(r.to - from - 20, Math.min(least, r.high - low))) end++;
            if (end >= beats.times.length) end = beats.times.length - 1;
            int one = bar(end), mark = marks == null ? -1 : marks.at[end] ? end : marks.after(end);
            if (mark >= 0 && (marks.only || mark < one)) one = mark;
            if (one < beats.times.length && span(beat, one) <= r.high - low && span(start, one) + wantedLeft <= goal + 40) end = one;
            while (end > beat && span(beat, end) > r.high - low) end--;
            if (end <= beat) { out.missed++; return from; }
            long length = span(beat, end);
            if (length < r.to - from - 60) out.missed++;
            // Der Ueberhang bis zum Schlag wird vorn und hinten verteilt
            long at = Math.max(low, Math.min(r.high - length, opening ? from : from - Math.max(0, length - (r.to - from)) / 2));
            out.shots.add(new int[] {beat, end, out.pieces.size(), 1});
            out.pieces.add(new Piece(r.source, at, length, accent(beat), 1));
            beat = end;
            return at + length;
        }

        /** Verteilt die Einstellungen im freien Bereich; der freie Platz geht an die besten Stellen. */
        private long fill(Region r, long at, long need, List<Integer> marks, List<long[][]> slots) {
            Scenes scenes = sources.get(r.source).scenes;
            long spare = r.to - at - need, left = need;
            for (int m = 0; m < slots.size(); m++) {
                long d = need(slots.get(m)), latest = Math.min(r.to - left, at + 2 * spare / slots.size()), best = at;
                double bestScore = Double.NEGATIVE_INFINITY;
                for (long t = at; t <= latest; t += 100) {
                    double v = scenes.score(t, t + d);
                    if (v > bestScore + 1e-9) { bestScore = v; best = t; }
                }
                int kind = accent(marks.get(m));
                long from = best;
                out.shots.add(new int[] {marks.get(m), m + 1 < marks.size() ? marks.get(m + 1) : beat, out.pieces.size(), slots.get(m).length});
                for (long[] part : slots.get(m)) {
                    out.pieces.add(new Piece(r.source, from, part[0], kind, (int) part[1]));
                    from += part[0] * part[1];
                    kind = HARD;
                }
                at = best + d;
                left -= d;
            }
            return at;
        }
    }

    private static long need(long[][] parts) {
        long sum = 0;
        for (long[] p : parts) sum += p[0] * p[1];
        return sum;
    }

    /**
     * Rueckt bestehende Schnitte auf den naechsten Schlag.
     * @param durations Filmdauer jedes Clips
     * @param limits laengste moegliche Filmdauer jedes Clips
     * @param musicStartMs Stelle im Lied, die am Anfang des Films laeuft
     */
    static long[] align(Beats beats, long musicStartMs, long[] durations, long[] limits) {
        long[] out = new long[durations.length];
        long at = 0;
        for (int i = 0; i < durations.length; i++) {
            long want = musicStartMs + at + durations[i];
            out[i] = durations[i];
            if (want <= beats.times[beats.times.length - 1] + 500) {
                int b = beats.nearest(want);
                while (b > 0 && beats.times[b] - musicStartMs - at > limits[i]) b--;
                while (b < beats.times.length - 1 && beats.times[b] - musicStartMs - at < 200) b++;
                long d = beats.times[b] - musicStartMs - at;
                if (d >= 200 && d <= limits[i]) out[i] = d;
            }
            at += out[i];
        }
        return out;
    }
}
