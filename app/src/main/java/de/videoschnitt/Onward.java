package de.videoschnitt;

/**
 * Wie die alte Aufnahme im Uebergang weiterlaeuft, auch wenn nach dem Clip im Original nicht mehr genug kommt: zuerst etwas
 * langsamer, und wo auch das nicht reicht, vom letzten moeglichen Bild aus wieder zurueck. Stehen bleibt sie nie. Reines Java mit Tests.
 */
final class Onward {
    /** Langsamer als so wirkt es wie ein Standbild. */
    static final double SLOWEST = 0.6;

    /** Im Original ab dem Ende des Clips: bis forwardUs geht es vorwaerts, danach zurueck, hoechstens bis backUs vor das Ende. */
    final long forwardUs, backUs;
    /** Verbrauch des Originals je Filmzeit. */
    final double rate;

    /** spareUs: so viel Original ist nach dem Clip da; clipUs: so lang ist der Clip im Original. */
    Onward(long spareUs, long clipUs, double speed, long filmUs) {
        double whole = filmUs * speed;
        rate = speed * Math.max(SLOWEST, Math.min(1, spareUs / whole));
        long need = (long) Math.ceil(filmUs * rate);
        forwardUs = Math.max(0, Math.min(spareUs, need));
        backUs = Math.max(0, Math.min(clipUs, need - 2 * forwardUs));
    }

    /** Stelle im Original, bezogen auf das Ende des Clips, afterUs (Filmzeit) nach dem Schnitt. */
    long at(long afterUs) {
        long way = (long) (Math.max(0, afterUs) * rate);
        return way <= forwardUs ? way : Math.max(-backUs, 2 * forwardUs - way);
    }
}
