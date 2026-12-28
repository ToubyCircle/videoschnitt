package de.videoschnitt;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.Arrays;

/** Farben eines Clips: LUT, eigene Regler und darueber ein Filter. Reines Java; GradeEffect rechnet auf der Grafikeinheit dasselbe. */
final class Grade {
    static final int EXPOSURE = 0, CONTRAST = 1, HIGHLIGHTS = 2, SHADOWS = 3, BLACK = 4, WHITE = 5, TEMPERATURE = 6, TINT = 7, SATURATION = 8, VIBRANCE = 9,
        SHADOW_HUE = 10, SHADOW_COLOUR = 11, LIGHT_HUE = 12, LIGHT_COLOUR = 13, SHARPNESS = 14, CLARITY = 15, VIGNETTE = 16, GRAIN = 17, COUNT = 18;
    static final String[] TONES = {"Rot", "Gelb", "Grün", "Türkis", "Blau", "Magenta"};

    /** Name und Werte in der Reihenfolge der Konstanten oben; die ersten sieben stehen so in alten Projekten. */
    private static final Object[][] TABLE = {
        {"Original"},
        {"Kräftig", CONTRAST, 30, SATURATION, 30, VIBRANCE, 10},
        {"Warm", TEMPERATURE, 35, SATURATION, 8, CONTRAST, 8},
        {"Kühl", TEMPERATURE, -35, SATURATION, 4, CONTRAST, 8},
        {"Kino", CONTRAST, 40, SATURATION, -12, TEMPERATURE, 6, SHADOW_HUE, 200, SHADOW_COLOUR, 25, LIGHT_HUE, 40, LIGHT_COLOUR, 20},
        {"Heller", EXPOSURE, 35, BLACK, 8},
        {"Schwarz-Weiss", SATURATION, -100, CONTRAST, 35},
        {"Türkis und Orange", CONTRAST, 25, SATURATION, 8, SHADOW_HUE, 190, SHADOW_COLOUR, 55, LIGHT_HUE, 32, LIGHT_COLOUR, 50},
        {"Goldene Stunde", TEMPERATURE, 42, EXPOSURE, 10, SATURATION, 12, LIGHT_HUE, 40, LIGHT_COLOUR, 35},
        {"Blaue Stunde", TEMPERATURE, -42, EXPOSURE, -15, SHADOW_HUE, 225, SHADOW_COLOUR, 35},
        {"Sonnenuntergang", TEMPERATURE, 38, TINT, 25, SATURATION, 20, SHADOW_HUE, 285, SHADOW_COLOUR, 30, LIGHT_HUE, 28, LIGHT_COLOUR, 45},
        {"Natur", VIBRANCE, 42, CONTRAST, 15, SHADOWS, 15},
        {"Klarer Himmel", VIBRANCE, 40, TEMPERATURE, -8, HIGHLIGHTS, -35, CONTRAST, 20, CLARITY, 25},
        {"Herbst", TEMPERATURE, 28, TINT, 12, VIBRANCE, 30, LIGHT_HUE, 30, LIGHT_COLOUR, 30},
        {"Winter", TEMPERATURE, -25, EXPOSURE, 15, SATURATION, -20},
        {"Action", CONTRAST, 45, CLARITY, 40, SATURATION, 15, SHARPNESS, 30},
        {"Neon", SATURATION, 40, CONTRAST, 40, SHADOW_HUE, 265, SHADOW_COLOUR, 55, LIGHT_HUE, 320, LIGHT_COLOUR, 30},
        {"Nacht", EXPOSURE, -35, TEMPERATURE, -38, SATURATION, -25, CONTRAST, 15, SHADOW_HUE, 220, SHADOW_COLOUR, 35},
        {"Pastell", CONTRAST, -30, SATURATION, -20, BLACK, 25, EXPOSURE, 20},
        {"Matt", BLACK, 35, CONTRAST, -5, SATURATION, -12},
        {"Verblasst", BLACK, 45, SATURATION, -35, SHADOW_HUE, 210, SHADOW_COLOUR, 20, LIGHT_HUE, 50, LIGHT_COLOUR, 20},
        {"Siebziger", TEMPERATURE, 28, SATURATION, -15, BLACK, 30, SHADOW_HUE, 160, SHADOW_COLOUR, 20, LIGHT_HUE, 45, LIGHT_COLOUR, 40, GRAIN, 20, VIGNETTE, 30},
        {"Analogfilm", CONTRAST, 20, SATURATION, -5, SHADOW_HUE, 175, SHADOW_COLOUR, 20, LIGHT_HUE, 45, LIGHT_COLOUR, 18, GRAIN, 25},
        {"Silber", SATURATION, -55, CONTRAST, 75},
        {"Sepia", SATURATION, -100, CONTRAST, 10, SHADOW_HUE, 32, SHADOW_COLOUR, 100, LIGHT_HUE, 38, LIGHT_COLOUR, 90},
        {"Schwarz-Weiss weich", SATURATION, -100, CONTRAST, -15, BLACK, 20},
        {"Film noir", SATURATION, -100, CONTRAST, 90, BLACK, -30, VIGNETTE, 45, GRAIN, 25},
        {"Flache Aufnahme (Log)", CONTRAST, 85, BLACK, -30, WHITE, 30, SATURATION, 35, VIBRANCE, 45},
    };
    static final String[] LOOKS = new String[TABLE.length];
    private static final int[][] VALUES = new int[TABLE.length][COUNT];
    static {
        for (int i = 0; i < TABLE.length; i++) {
            LOOKS[i] = (String) TABLE[i][0];
            for (int k = 1; k < TABLE[i].length; k += 2) VALUES[i][(Integer) TABLE[i][k]] = (Integer) TABLE[i][k + 1];
        }
    }

    /** Filter und seine Staerke in Prozent. */
    int look, mix = 100;
    /** Eigene Regler, -100 bis 100, Farbtoene in Grad. */
    int[] values = new int[COUNT];
    /** Je Einzelfarbe Farbton, Saettigung, Helligkeit. */
    int[] tones = new int[3 * TONES.length];
    /** Name einer geladenen LUT oder leer. */
    String lut = "";
    int lutMix = 100;

    Grade copy() {
        Grade g = new Grade();
        g.look = look; g.mix = mix; g.values = values.clone(); g.tones = tones.clone(); g.lut = lut; g.lutMix = lutMix;
        return g;
    }

    /** Uebernimmt alles in dieses Objekt; die Vorschau haelt es fest und zeigt die neuen Werte sofort. */
    void set(Grade g) {
        look = g.look; mix = g.mix; lut = g.lut; lutMix = g.lutMix;
        System.arraycopy(g.values, 0, values, 0, COUNT);
        System.arraycopy(g.tones, 0, tones, 0, tones.length);
    }

    boolean plain() {
        for (int i = 0; i < COUNT; i++) if (values[i] != 0 && i != SHADOW_HUE && i != LIGHT_HUE) return false;
        for (int t : tones) if (t != 0) return false;
        return lut.isEmpty() || lutMix == 0;
    }

    boolean neutral() { return (look == 0 || mix == 0) && plain(); }

    /** Werte fuer die Rechnung, 1 entspricht dem Vollausschlag; Farbtoene in Sechsteln des Farbkreises. */
    static float[] scaled(int[] v) {
        float[] f = new float[COUNT];
        for (int i = 0; i < COUNT; i++) f[i] = i == SHADOW_HUE || i == LIGHT_HUE ? v[i] / 60f : v[i] / 100f;
        return f;
    }
    float[] own() { return scaled(values); }
    float[] filter() { return scaled(VALUES[look]); }
    float[] tint() { float[] f = new float[tones.length]; for (int i = 0; i < f.length; i++) f[i] = tones[i] / 100f; return f; }

    // ---------- Rechnung, gleich wie im Shader ----------

    private static float clamp(float x) { return x < 0 ? 0 : x > 1 ? 1 : x; }
    private static float luma(float[] c) { return 0.2126f * c[0] + 0.7152f * c[1] + 0.0722f * c[2]; }

    /** Reine Farbe zu einem Ort auf dem Farbkreis (0 Rot, 2 Gruen, 4 Blau). */
    private static float hue(float h, int channel) {
        float x = h + (channel == 0 ? 0 : channel == 1 ? 4 : 2);
        x -= 6 * (float) Math.floor(x / 6);
        return clamp(Math.abs(x - 3) - 1);
    }

    /** tone darf null sein. */
    static void colour(float[] c, float[] v, float[] tone) {
        c[0] *= 1 + 0.25f * v[TEMPERATURE] + 0.06f * v[TINT];
        c[1] *= 1 - 0.14f * v[TINT];
        c[2] *= 1 - 0.25f * v[TEMPERATURE] + 0.06f * v[TINT];
        float gain = (float) Math.pow(2, v[EXPOSURE] * 1.5 / 2.2), lift = Math.max(0, v[BLACK]) * 0.2f, crush = Math.max(0, -v[BLACK]) * 0.14f;
        for (int i = 0; i < 3; i++) {
            float x = clamp(c[i]);
            x = gain > 1 ? gain * x / (1 + (gain - 1) * x) : gain * x; // heller, ohne dass Weiss ausreisst
            x = x * (1 + 0.3f * v[WHITE]);
            x = clamp((x - crush) / (1 - crush)) * (1 - lift) + lift;
            c[i] = x + 1.6f * v[CONTRAST] * (x - 0.5f) * x * (1 - x);
        }
        float l = luma(c), d = 1 - l;
        float change = v[SHADOWS] * (v[SHADOWS] > 0 ? 2.2f : 0.95f) * l * d * d * d + v[HIGHLIGHTS] * (v[HIGHLIGHTS] > 0 ? 0.95f : 2.2f) * l * l * l * d, scale = (l + change) / Math.max(l, 0.001f);
        for (int i = 0; i < 3; i++) c[i] = clamp(c[i] * scale);
        float hi = Math.max(c[0], Math.max(c[1], c[2])), lo = Math.min(c[0], Math.min(c[1], c[2])), range = hi - lo;
        if (tone != null && range > 0.0001f) {
            float h = hi == c[0] ? (c[1] - c[2]) / range : hi == c[1] ? 2 + (c[2] - c[0]) / range : 4 + (c[0] - c[1]) / range;
            if (h < 0) h += 6;
            int a = Math.min(5, (int) h), b = (a + 1) % 6;
            float f = h - a, w = clamp((range - 0.02f) / 0.15f);
            float dh = tone[3 * a] * (1 - f) + tone[3 * b] * f, ds = tone[3 * a + 1] * (1 - f) + tone[3 * b + 1] * f, dl = tone[3 * a + 2] * (1 - f) + tone[3 * b + 2] * f;
            float s = clamp(range / hi * (1 + ds)), top = hi * (1 + 0.6f * dl * w);
            for (int i = 0; i < 3; i++) c[i] = clamp(top * (1 - s * (1 - hue(h + 0.6f * dh * w, i))));
            hi = Math.max(c[0], Math.max(c[1], c[2])); lo = Math.min(c[0], Math.min(c[1], c[2])); range = hi - lo;
        }
        l = luma(c);
        float s = (1 + v[SATURATION]) * (1 + v[VIBRANCE] * (1 - range));
        for (int i = 0; i < 3; i++) c[i] = l + (c[i] - l) * s;
        float dark = (1 - l) * (1 - l) * v[SHADOW_COLOUR] * 0.35f, light = l * l * v[LIGHT_COLOUR] * 0.35f;
        float[] x = {hue(v[SHADOW_HUE], 0), hue(v[SHADOW_HUE], 1), hue(v[SHADOW_HUE], 2)}, y = {hue(v[LIGHT_HUE], 0), hue(v[LIGHT_HUE], 1), hue(v[LIGHT_HUE], 2)};
        float lx = luma(x), ly = luma(y);
        for (int i = 0; i < 3; i++) c[i] = clamp(c[i] + dark * (x[i] - lx) + light * (y[i] - ly));
    }

    /** Alles, was nur von der Farbe des einzelnen Bildpunkts abhaengt. */
    void apply(float[] c, Lut table) {
        if (table != null && lutMix > 0) {
            float[] t = table.at(c);
            for (int i = 0; i < 3; i++) c[i] += (t[i] - c[i]) * lutMix / 100f;
        }
        colour(c, own(), tint());
        if (look == 0) return;
        float[] f = c.clone();
        colour(f, filter(), null);
        for (int i = 0; i < 3; i++) c[i] += (f[i] - c[i]) * mix / 100f;
    }

    /** Fuer die kleinen Vorschaubilder; Bildpunkte als ARGB. */
    int[] picture(int[] in, Lut table) {
        int[] out = new int[in.length];
        float[] c = new float[3], f = new float[3], own = own(), filter = filter(), tint = tint();
        boolean plain = plain();
        for (int k = 0; k < in.length; k++) {
            for (int i = 0; i < 3; i++) c[i] = (in[k] >> (16 - 8 * i) & 255) / 255f;
            if (!plain) {
                if (table != null && lutMix > 0) { float[] t = table.at(c); for (int i = 0; i < 3; i++) c[i] += (t[i] - c[i]) * lutMix / 100f; }
                colour(c, own, tint);
            }
            if (look != 0) {
                System.arraycopy(c, 0, f, 0, 3);
                colour(f, filter, null);
                for (int i = 0; i < 3; i++) c[i] += (f[i] - c[i]) * mix / 100f;
            }
            out[k] = 0xFF000000 | Math.round(clamp(c[0]) * 255) << 16 | Math.round(clamp(c[1]) * 255) << 8 | Math.round(clamp(c[2]) * 255);
        }
        return out;
    }

    /** Stellt Licht und Weissabgleich nach dem Bild ein; Farbtoene, Effekte und LUT bleiben. */
    void automatic(int[] pixels, Lut table) {
        for (int i : new int[] {EXPOSURE, CONTRAST, HIGHLIGHTS, SHADOWS, BLACK, WHITE, TEMPERATURE, TINT, SATURATION, VIBRANCE}) values[i] = 0;
        float[] l = new float[pixels.length], c = new float[3];
        double[] sum = new double[3];
        for (int k = 0; k < pixels.length; k++) {
            for (int i = 0; i < 3; i++) c[i] = (pixels[k] >> (16 - 8 * i) & 255) / 255f;
            if (table != null && lutMix > 0) { float[] t = table.at(c); for (int i = 0; i < 3; i++) c[i] += (t[i] - c[i]) * lutMix / 100f; }
            l[k] = luma(c);
            for (int i = 0; i < 3; i++) sum[i] += c[i];
        }
        Arrays.sort(l);
        // Farbstich nur teilweise ausgleichen: Wald darf gruen und Himmel blau bleiben
        double red = sum[0] + 1, green = sum[1] + 1, blue = sum[2] + 1;
        values[TEMPERATURE] = limit(100 * 0.65 * (blue - red) / (blue + red) / 0.25, 35);
        values[TINT] = limit(100 * 0.65 * (2 * green / (red + blue) - 1) / 0.2, 30);
        float low = l[l.length / 50], high = l[l.length - 1 - l.length / 50], mid = l[l.length / 2];
        double crush = Math.max(0, Math.min(0.14, low - 0.03));
        values[BLACK] = -limit(100 * crush / 0.14, 100);
        double top = Math.max(0.2, high);
        values[WHITE] = limit(100 * Math.min(1, Math.max(0, 0.94 / top - 1) / 0.3), 100);
        double m = Math.max(0.03, Math.min(0.97, (mid * (1 + 0.3 * values[WHITE] / 100.0) - crush) / (1 - crush))), want = 0.5 * m + 0.5 * 0.45;
        double gain = want > m ? want * (1 - m) / (m * (1 - want)) : want / m;
        values[EXPOSURE] = limit(100 * Math.log(gain) / Math.log(2) * 2.2 / 1.5, 60);
        values[CONTRAST] = limit(100 * (0.9 - (high - low)) * 0.5, 40);
        values[VIBRANCE] = 12;
    }

    private static int limit(double v, int most) { return (int) Math.round(Math.max(-most, Math.min(most, v))); }

    /** Farbtabelle aus einer .cube-Datei. */
    static final class Lut {
        final int size;
        /** Rot laeuft am schnellsten. */
        final float[] data;
        Lut(int size, float[] data) { this.size = size; this.data = data; }

        static Lut read(Reader in) throws IOException {
            BufferedReader r = new BufferedReader(in);
            int size = 0, n = 0;
            float[] data = null;
            float[] low = {0, 0, 0}, high = {1, 1, 1};
            for (String line; (line = r.readLine()) != null; ) {
                line = line.replace("\uFEFF", "").trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] p = line.split("\\s+");
                try {
                    if (p[0].equals("LUT_1D_SIZE")) throw new IOException("Das ist eine 1D-LUT. Die App braucht eine 3D-LUT.");
                    if (p[0].equals("LUT_3D_SIZE")) {
                        size = Integer.parseInt(p[1]);
                        if (size < 2 || size > 129) throw new IOException("Diese LUT hat eine unbekannte Grösse.");
                        data = new float[3 * size * size * size];
                    } else if (p[0].equals("DOMAIN_MIN") || p[0].equals("DOMAIN_MAX")) for (int i = 0; i < 3; i++) (p[0].endsWith("MIN") ? low : high)[i] = Float.parseFloat(p[i + 1]);
                    else if (p.length >= 3 && data != null && "+-.0123456789".indexOf(p[0].charAt(0)) >= 0) {
                        if (n + 3 > data.length) throw new IOException("Diese LUT ist beschädigt.");
                        for (int i = 0; i < 3; i++) { float v = Float.parseFloat(p[i]); if (Float.isNaN(v)) throw new IOException("Diese LUT ist beschädigt."); data[n++] = clamp(v); }
                    }
                } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) { throw new IOException("Diese LUT ist beschädigt.", e); }
            }
            if (data == null) throw new IOException("Das ist keine .cube-LUT.");
            if (n < data.length) throw new IOException("Diese LUT ist unvollständig.");
            for (int i = 0; i < 3; i++) if (Math.abs(low[i]) > 0.001 || Math.abs(high[i] - 1) > 0.001) throw new IOException("Diese LUT ist für einen anderen Wertebereich gedacht.");
            return new Lut(size, data);
        }

        float[] at(float[] c) {
            int[] lo = new int[3];
            float[] f = new float[3], out = new float[3];
            for (int i = 0; i < 3; i++) { float x = clamp(c[i]) * (size - 1); lo[i] = Math.min(size - 2, (int) x); f[i] = x - lo[i]; }
            for (int k = 0; k < 8; k++) {
                int r = k & 1, g = k >> 1 & 1, b = k >> 2, at = 3 * (lo[0] + r + size * (lo[1] + g + size * (lo[2] + b)));
                float w = (r == 1 ? f[0] : 1 - f[0]) * (g == 1 ? f[1] : 1 - f[1]) * (b == 1 ? f[2] : 1 - f[2]);
                for (int i = 0; i < 3; i++) out[i] += w * data[at + i];
            }
            return out;
        }
    }
}
