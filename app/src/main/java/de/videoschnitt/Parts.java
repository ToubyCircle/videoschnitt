package de.videoschnitt;

import java.util.ArrayList;
import java.util.List;

/** Teilt eine Aufnahme an ihren Markierungen und zieht Clips nach, wenn sich Markierungen aendern. Reines Java mit Tests. */
final class Parts {
    static final int FREE = 0, WANTED = 1, BANNED = 2;
    private static final long NEAR = 3, LEAST = 100;

    static final class Part {
        final long from, to;
        final int kind;
        Part(long from, long to, int kind) { this.from = from; this.to = to; this.kind = kind; }
    }

    private Parts() {}

    /** Teile der Aufnahme von from bis to in ihrer Reihenfolge; Sperren gehen vor. */
    static List<Part> split(long from, long to, List<long[]> wanted, List<long[]> banned) {
        List<Part> out = new ArrayList<>();
        List<long[]> no = AutoCut.merge(banned), yes = AutoCut.merge(wanted);
        long at = from;
        for (long[] open : AutoCut.without(from, to, no)) {
            if (open[0] > at) out.add(new Part(at, open[0], BANNED));
            long p = open[0];
            for (long[] w : yes) {
                long a = Math.max(open[0], w[0]), b = Math.min(open[1], w[1]);
                if (b <= a) continue;
                if (a > p) out.add(new Part(p, a, FREE));
                out.add(new Part(a, b, WANTED));
                p = b;
            }
            if (open[1] > p) out.add(new Part(p, open[1], FREE));
            at = open[1];
        }
        if (to > at) out.add(new Part(at, to, BANNED));
        return out;
    }

    private static long overlap(Part a, Part b) { return Math.min(a.to, b.to) - Math.max(a.from, b.from); }

    /** Der alte Teil, aus dem ein neuer hervorging: gleiche Art zuerst, dann die groesste Ueberdeckung. */
    private static int origin(Part now, List<Part> before) {
        int best = -1;
        long score = 0;
        for (int i = 0; i < before.size(); i++) {
            long o = overlap(now, before.get(i));
            if (o <= 0) continue;
            if (before.get(i).kind == now.kind) o += 1L << 40;
            if (o > score) { score = o; best = i; }
        }
        return best;
    }

    /**
     * Bereiche, die ein Clip von a bis b nach der Aenderung der Markierungen zeigt; leer, wenn nichts von ihm uebrig bleibt.
     * Ganze Teile folgen ihrem Teil, selbst gekuerzte Clips behalten ihre eigenen Grenzen und meiden nur neue Sperren.
     */
    static List<long[]> follow(long a, long b, List<Part> before, List<Part> after) {
        List<long[]> out = new ArrayList<>();
        int first = -1, last = -1;
        for (int i = 0; i < before.size(); i++) {
            if (Math.abs(before.get(i).from - a) <= NEAR) first = i;
            if (Math.abs(before.get(i).to - b) <= NEAR) last = i;
        }
        if (first >= 0 && first == last) {
            for (Part p : after) if (p.kind != BANNED && p.to - p.from >= LEAST && origin(p, before) == first) out.add(new long[] {p.from, p.to});
            return out;
        }
        // Nur der Rand, der auf einer Markierung lag, wandert mit ihr
        if (first >= 0) for (Part p : after) if (origin(p, before) == first && p.kind == before.get(first).kind && p.from < b) { a = p.from; break; }
        if (last >= 0) for (int i = after.size() - 1; i >= 0; i--) { Part p = after.get(i); if (origin(p, before) == last && p.kind == before.get(last).kind && p.to > a) { b = p.to; break; } }
        List<long[]> no = new ArrayList<>();
        for (Part p : after) if (p.kind == BANNED) no.add(new long[] {p.from, p.to});
        for (long[] r : AutoCut.without(a, b, no)) if (r[1] - r[0] >= LEAST) out.add(r);
        return out;
    }
}
