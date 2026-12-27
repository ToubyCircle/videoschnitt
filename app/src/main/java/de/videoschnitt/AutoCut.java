package de.videoschnitt;

import java.util.ArrayList;
import java.util.List;

/** Verteilt die besten Stellen der Videos auf die Schlaege der Musik. */
final class AutoCut {
    static final int HARD = 0, SOFT = 1, STRONG = 2;

    static final class Source {
        final long fromMs, toMs;
        final Scenes scenes;
        /** Nur dieser Bereich des Originals darf verwendet werden. */
        Source(long fromMs, long toMs, Scenes scenes) { this.fromMs = fromMs; this.toMs = toMs; this.scenes = scenes; }
        long length() { return toMs - fromMs; }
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

    /**
     * @param startBeat Schlag, mit dem der Film beginnt
     * @param lengthMs gewuenschte Laenge
     * @param ramps einzelne Teile beschleunigen: auf einen Hoehepunkt zu und zu Beginn neuer Abschnitte
     * @param pace Schlaege je Einstellung in normal lauten Teilen (2, 4 oder 8)
     */
    static List<Piece> cut(Beats beats, int startBeat, long lengthMs, int pace, boolean ramps, List<Source> sources) {
        long material = 0;
        for (Source s : sources) material += s.length();
        lengthMs = Math.min(lengthMs, material);

        List<Integer> from = new ArrayList<>();
        List<Integer> accents = new ArrayList<>();
        int beat = startBeat;
        long begin = beats.times[startBeat];
        int accent = HARD;
        while (true) {
            float e = beats.energy[beat];
            int n = e > 1.2f ? pace / 2 : e < 0.7f ? pace * 2 : pace;
            n = Math.max(1, n);
            // Lange Einstellungen beginnen nur dort, wo sie wieder auf einem Taktanfang enden
            int inBar = (beat - startBeat) % 16;
            while (n > 1 && inBar % n != 0) n /= 2;
            int next = beat + n;
            if (next >= beats.times.length) break;
            if (beats.times[next] - begin > lengthMs + 40) break;
            from.add(beat);
            accents.add(accent);
            float rise = beats.energy[next] - beats.energy[Math.max(0, next - 4)];
            accent = rise > 0.3f ? STRONG : (next - startBeat) % 16 == 0 ? SOFT : HARD;
            beat = next;
        }
        from.add(beat);
        int n = accents.size();
        // Je Einstellung: Teilstuecke aus Laenge im Film und Tempo, alle Grenzen auf Schlaegen
        List<long[][]> parts = new ArrayList<>();
        long total = 0;
        for (int i = 0; i < n; i++) {
            int a = from.get(i), b = from.get(i + 1), count = b - a;
            long[][] plain = {{beats.times[b] - beats.times[a], 1}}, fast = plain;
            if (ramps && i + 1 < n && accents.get(i + 1) == STRONG && count >= 2) {
                int mid = a + count / 2;
                fast = new long[][] {{beats.times[mid] - beats.times[a], 2}, {beats.times[b] - beats.times[mid], 4}};
            } else if (ramps && accents.get(i) == SOFT && count >= 4) {
                int mid = a + count / 4;
                fast = new long[][] {{beats.times[mid] - beats.times[a], 3}, {beats.times[b] - beats.times[mid], 1}};
            }
            parts.add(fast);
            total += need(fast);
        }
        // Reicht das Material nicht, fallen die Beschleunigungen von hinten her weg
        for (int i = n - 1; i >= 0 && total > material * 0.95; i--) {
            long[][] p = parts.get(i);
            if (p.length == 1) continue;
            total -= need(p);
            parts.set(i, new long[][] {{beats.times[from.get(i + 1)] - beats.times[from.get(i)], 1}});
            total += need(parts.get(i));
        }
        List<Long> lengths = new ArrayList<>();
        for (long[][] p : parts) lengths.add(need(p));
        List<Piece> out = new ArrayList<>();
        int i = 0;
        for (Piece p : place(lengths, accents, sources, material)) {
            long at = p.startMs;
            int kind = p.accent;
            for (long[] part : parts.get(i)) {
                out.add(new Piece(p.source, at, part[0], kind, (int) part[1]));
                at += part[0] * part[1];
                kind = HARD;
            }
            i++;
        }
        return out;
    }

    private static long need(long[][] parts) {
        long sum = 0;
        for (long[] p : parts) sum += p[0] * p[1];
        return sum;
    }

    private static List<Piece> place(List<Long> lengths, List<Integer> accents, List<Source> sources, long material) {
        List<Piece> out = new ArrayList<>();
        long total = 0;
        for (long l : lengths) total += l;
        if (total == 0) return out;
        int k = 0;
        long done = 0, seen = 0;
        for (int s = 0; s < sources.size() && k < lengths.size(); s++) {
            Source src = sources.get(s);
            seen += src.length();
            // Jedes Video bekommt so viel Filmzeit, wie es Material hat; die Reihenfolge bleibt erhalten
            double share = (double) seen / material * total;
            List<Integer> mine = new ArrayList<>();
            long need = 0;
            while (k < lengths.size() && need + lengths.get(k) <= src.length()
                    && (s == sources.size() - 1 || done + lengths.get(k) / 2 < share)) {
                need += lengths.get(k); done += lengths.get(k); mine.add(k++);
            }
            long free = src.length() - need, at = src.fromMs;
            for (int m = 0; m < mine.size(); m++) {
                long d = lengths.get(mine.get(m));
                // Der freie Platz wird gleichmaessig verteilt, innerhalb davon gewinnt die beste Stelle
                long latest = src.toMs - remaining(lengths, mine, m);
                long window = Math.min(latest, at + 2 * free / mine.size());
                long best = at;
                double bestScore = Double.NEGATIVE_INFINITY;
                for (long t = at; t <= window; t += 100) {
                    double v = src.scenes.score(t, t + d);
                    if (v > bestScore + 1e-9) { bestScore = v; best = t; }
                }
                out.add(new Piece(s, best, d, accents.get(mine.get(m)), 1));
                at = best + d;
            }
        }
        return out;
    }

    private static long remaining(List<Long> lengths, List<Integer> mine, int from) {
        long sum = 0;
        for (int i = from; i < mine.size(); i++) sum += lengths.get(mine.get(i));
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
