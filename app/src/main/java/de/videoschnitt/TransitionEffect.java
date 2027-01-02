package de.videoschnitt;

import android.content.Context;
import android.graphics.Bitmap;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES30;
import android.opengl.GLUtils;
import androidx.media3.common.VideoFrameProcessingException;
import androidx.media3.common.util.GlUtil;
import androidx.media3.common.util.Size;
import androidx.media3.effect.BaseGlShaderProgram;
import androidx.media3.effect.GlEffect;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Uebergaenge mit Bewegungsunschaerfe. Schwuenge laufen vor dem Schnitt an, sind genau dort am schnellsten und danach aus.
 * Andere zeigen beide Bilder zugleich: die alte Aufnahme laeuft dafuer weiter (siehe Tail und Onward).
 */
final class TransitionEffect implements GlEffect {
    /** Dauer nach dem Schnitt, wenn beide Bilder zu sehen sind. */
    static final long BOTH_US = 600_000;
    private static final long BEFORE_US = 300_000, AFTER_US = 420_000, SHUTTER_US = 13_000;

    /** Das letzte Bild eines Clips, auf der Grafikeinheit an den naechsten weitergereicht. */
    static final class Handoff {
        private int texture;
        private boolean ready;
        private EGLContext context;
        /** Was im Original nach dem Clip kommt, oder null. */
        Tail tail;
    }

    private static final String VERTEX = "#version 300 es\nout vec2 pos;\n"
            + "void main() { vec2 p = vec2(gl_VertexID & 1, gl_VertexID >> 1) * 2.0 - 1.0; pos = p; gl_Position = vec4(p, 0.0, 1.0); }\n";
    private static final String FRAGMENT = "#version 300 es\nprecision highp float;\nprecision highp int;\n"
            + "in vec2 pos;\nout vec4 colour;\nuniform sampler2D film;\nuniform sampler2D old;\nuniform float aspect;\nuniform int kind;\n"
            + "uniform vec2 when;\n"  // Fortschritt am Anfang und Ende der Belichtung, fuer Uebergaenge mit beiden Bildern
            + "uniform vec4 pose0;\nuniform vec4 pose1;\n" // Vergroesserung, Winkel, Verschiebung
            + "uniform vec4 bend;\n"  // Strudel am Anfang und Ende der Belichtung, Kaestchengroesse, Unschaerfe
            + "uniform vec4 light;\nuniform vec3 torn;\nuniform vec3 gain;\nuniform vec3 lift;\n" // Licht; zerrissene Zeilen, Zufallszahl, Farbversatz
            + "float hash(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }\n"
            + "vec2 fold(vec2 p) { return 1.0 - abs(mod(p * 0.5 + 0.5, 2.0) - 1.0); }\n"
            + "vec3 A(vec2 p) { return clamp(texture(old, fold(p)).rgb * (1.0 + gain) + lift, 0.0, 1.0); }\n"
            + "vec3 B(vec2 p) { return texture(film, fold(p)).rgb; }\n"
            + "vec2 turn(vec2 p, float zoom, float angle) { p.x *= aspect; float c = cos(angle), s = sin(angle); p = mat2(c, s, -s, c) * p / zoom; p.x /= aspect; return p; }\n"
            + "float ease(float x) { x = pow(clamp(x, 0.0, 1.0), 0.72); return x * x * x * (x * (x * 6.0 - 15.0) + 10.0); }\n" // rasch los, weich aus
            + "float inside(vec2 p, float soft) { vec2 d = smoothstep(vec2(1.0 + soft), vec2(1.0 - soft), abs(p)); return d.x * d.y; }\n"
            + "float noise(vec2 p) { vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);\n"
            + "  return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x), mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y); }\n"
            // Seite eines Wuerfels: Mitte und Richtung in der Ebene, Ergebnis Ort auf der Flaeche und Entfernung
            + "vec3 face(vec2 centre, vec2 along) { float x = pos.x * 0.5, u = (centre.y * x - centre.x) / (along.x - along.y * x), z = centre.y + u * along.y; return vec3(u, pos.y * 0.5 * z, z); }\n"
            + "vec3 both(float t) {\n"
            + "  float e = ease(t);\n"
            + "  if (kind == 3 || kind == 26) {\n" // das alte Bild zieht an der Kamera vorbei, das neue kommt aus der Tiefe
            + "    float u = clamp(t / 0.85, 0.0, 1.0), rest = pow(1.0 - u, 3.0), spin = kind == 26 ? 1.3 : 0.0;\n"
            + "    vec2 b = turn(pos, exp(-1.15 * rest), -spin * rest);\n"
            + "    float seen = max(inside(b, 0.02 + 0.45 * rest), smoothstep(0.75, 1.0, u)) * smoothstep(0.0, 0.16, t);\n"
            + "    return mix(A(turn(pos, 2.4 * exp(3.2 * min(t, 0.4)), spin * (1.0 + 4.0 * min(t, 0.4)))), B(b), seen);\n"
            + "  }\n"
            + "  if (kind == 14) {\n" // das neue Bild ist zuerst ganz nah und faellt zurueck
            + "    float rest = pow(1.0 - clamp(t / 0.9, 0.0, 1.0), 3.0);\n"
            + "    return mix(A(turn(pos, exp(-0.5 * t), 0.0)), B(turn(pos, exp(0.75 * rest), 0.0)), smoothstep(0.0, 0.22, t));\n"
            + "  }\n"
            + "  if (kind == 11) return mix(A(pos), B(pos), smoothstep(0.0, 1.0, t));\n"
            + "  if (kind == 12) {\n" // Hineindrehen
            + "    float k = 1.0 - pow(1.0 - t, 3.0), s = max(0.02, k);\n"
            + "    vec2 b = turn(pos, s, -5.2 * (1.0 - k)), shade = turn(pos + vec2(-0.02, 0.03), s, -5.2 * (1.0 - k));\n"
            + "    vec3 back = A(turn(pos, 1.0 + 0.7 * k, 1.1 * k)) * (1.0 - 0.55 * k) * (1.0 - 0.5 * inside(shade, 0.12));\n"
            + "    return mix(back, B(b), inside(b, 0.008 / s));\n"
            + "  }\n"
            + "  if (kind == 13) {\n" // durch das alte Bild hindurch
            + "    float z = pow(9.0, e);\n"
            + "    return mix(A(turn(pos, z, 0.0)), B(turn(pos, 0.55 + 0.45 * (1.0 - pow(1.0 - t, 3.0)), 0.0)), smoothstep(0.2, 0.62, t));\n"
            + "  }\n"
            + "  if (kind == 16) { float x = pos.x + 2.0 * e; return x < 1.0 ? A(vec2(x, pos.y)) : B(vec2(x - 2.0, pos.y)); }\n"
            + "  if (kind == 17) {\n" // Wuerfel
            + "    float a = e * 1.5707963, c = cos(a), s = sin(a), away = 0.55 * sin(3.14159 * e);\n"
            + "    vec2 m = vec2(0.0, 3.0 + away);\n"
            + "    vec3 f = face(m + vec2(-s, -c), vec2(c, -s)), g = face(m + vec2(c, -s), vec2(s, c));\n"
            + "    bool okA = abs(f.x) <= 1.0 && abs(f.y) <= 1.0 && f.z > 0.0 && c > 0.001, okB = abs(g.x) <= 1.0 && abs(g.y) <= 1.0 && g.z > 0.0 && s > 0.001;\n"
            + "    if (okA && (!okB || f.z < g.z)) return A(f.xy) * (0.45 + 0.55 * c);\n"
            + "    return okB ? B(g.xy) * (0.45 + 0.55 * s) : vec3(0.02);\n"
            + "  }\n"
            + "  if (kind == 18) { float r = length(pos * vec2(aspect, 1.0)), g = 1.15 * length(vec2(aspect, 1.0)) * e, w = 0.05;\n"
            + "    return mix(A(turn(pos, 1.0 + 0.25 * e, 0.0)), B(turn(pos, 1.25 - 0.25 * e, 0.0)), smoothstep(g + w, g - w, r) * step(0.001, e)); }\n"
            + "  if (kind == 19) { float x = abs(pos.x) - e * 1.02; vec3 b = B(turn(pos, 1.3 - 0.3 * e, 0.0)) * (0.35 + 0.65 * e);\n"
            + "    return x > 0.0 ? A(vec2(sign(pos.x) * x, pos.y)) * (1.0 - 0.25 * e) : b; }\n"
            + "  if (kind == 20) { float row = floor((pos.y * 0.5 + 0.5) * 9.0), k = ease(clamp(t * 1.7 - row / 9.0 * 0.7, 0.0, 1.0)), way = mod(row, 2.0) * 2.0 - 1.0, x = pos.x * way + 2.0 * k;\n"
            + "    return x < 1.0 ? A(vec2(x * way, pos.y)) : B(vec2((x - 2.0) * way, pos.y)); }\n"
            + "  if (kind == 21) {\n" // Kacheln drehen sich einzeln um
            + "    vec2 n = vec2(floor(8.0 * max(1.0, aspect * 0.6)), 6.0), g = (pos * 0.5 + 0.5) * n, c = floor(g), q = fract(g) * 2.0 - 1.0;\n"
            + "    float k = ease(clamp(t * 1.9 - (c.x / n.x * 0.6 + 0.3 * hash(c)), 0.0, 1.0)), flat_ = abs(cos(k * 3.14159));\n"
            + "    if (abs(q.x) > flat_) return vec3(0.02);\n"
            + "    vec2 p = ((c + 0.5 + 0.5 * vec2(q.x / max(flat_, 0.01), q.y)) / n) * 2.0 - 1.0;\n"
            + "    return (k < 0.5 ? A(p) : B(p)) * (0.4 + 0.6 * flat_);\n"
            + "  }\n"
            + "  if (kind == 22) { float d = (pos.x * aspect + pos.y * 0.6) / (aspect + 0.6), edge = -1.15 + 2.3 * e, m = smoothstep(edge + 0.03, edge - 0.03, d), line = smoothstep(0.05, 0.0, abs(d - edge)) * step(0.001, t) * step(t, 0.999);\n"
            + "    return mix(A(pos + vec2(0.25 * e, 0.0)), B(pos - vec2(0.25 * (1.0 - e), 0.0)), m) + 0.5 * line; }\n"
            + "  if (kind == 23) { vec2 q = pos * vec2(aspect, 1.0); float n = 0.55 * noise(q * 2.2 + 3.0) + 0.3 * noise(q * 5.0) + 0.15 * noise(q * 11.0), k = -0.1 + 1.15 * smoothstep(0.0, 1.0, t);\n"
            + "    float m = smoothstep(k + 0.05, k - 0.05, n), glow = smoothstep(0.09, 0.0, abs(n - k)) * (1.0 - t);\n"
            + "    return mix(A(pos), B(pos), m) + glow * vec3(0.9, 0.45, 0.12); }\n"
            + "  return B(pos);\n"
            + "}\n"
            + "void main() {\n"
            + "  float grain = hash(gl_FragCoord.xy);\n"
            + "  vec3 sum = vec3(0.0);\n"
            + "  if (when.y >= 0.0) {\n"
            + "    int n = kind == 11 || kind == 23 ? 1 : kind == 3 || kind == 26 || kind == 14 ? 16 : 8;\n"
            + "    for (int i = 0; i < n; i++) sum += both(mix(when.x, when.y, (float(i) + grain) / float(n)));\n"
            + "    colour = vec4(sum / float(n), 1.0);\n"
            + "    return;\n"
            + "  }\n"
            + "  vec2 start = pos;\n"
            + "  if (torn.x > 0.0) { float row = floor(pos.y * 11.0 + torn.y), n = fract(sin(row * 12.99 + torn.y * 7.3) * 43758.5) - 0.5; start.x += n * torn.x * step(0.18, abs(n)); }\n"
            + "  if (bend.z > 0.0) { vec2 cell = vec2(bend.z / aspect, bend.z); start = (floor(start / cell) + 0.5) * cell; }\n"
            + "  int n = pose0 == pose1 && bend.x == bend.y && bend.w <= 0.0 ? 1 : 18;\n"
            + "  for (int i = 0; i < n; i++) {\n"
            + "    float t = n == 1 ? 0.0 : (float(i) + grain) / float(n);\n"
            + "    vec4 g = mix(pose0, pose1, t);\n"
            + "    float whirl = mix(bend.x, bend.y, t), r = length(pos * vec2(aspect, 1.0)) / length(vec2(aspect, 1.0));\n"
            + "    vec2 q = turn(start, g.x, g.y + whirl * (1.0 - r) * (1.0 - r)) + g.zw;\n"
            + "    if (bend.w > 0.0) { float a = 2.39996 * float(i) + grain * 6.28, d = bend.w * sqrt(t); q += vec2(cos(a) / aspect, sin(a)) * d; }\n"
            + "    vec2 split = vec2(torn.z, 0.0);\n"
            + "    sum += torn.z > 0.0 ? vec3(B(q + split).r, B(q).g, B(q - split).b) : B(q);\n"
            + "  }\n"
            + "  vec3 seen = sum / float(n);\n"
            + "  if (light.g > 0.5 && light.g < 0.9) {\n" // warmes Licht: ein schraeger Schein zieht durchs Bild, das darunter sichtbar bleibt
            + "    float d = pos.x + 0.35 * pos.y + sign(light.r) * 1.7 * (1.0 - light.a), wave = 0.12 * sin(pos.y * 2.3 + 1.0);\n"
            + "    float wide = exp(-pow((d + wave) / 0.62, 2.0)), core = exp(-pow((d - wave) / 0.2, 2.0)), a = smoothstep(0.0, 0.35, light.a);\n"
            + "    vec3 shine = a * (vec3(0.62, 0.24, 0.05) * wide + vec3(0.3, 0.3, 0.17) * core) + light.b * vec3(0.4, 0.27, 0.14);\n"
            + "    colour = vec4(1.0 - (1.0 - seen) * (1.0 - min(shine, 1.0)), 1.0);\n"
            + "    return;\n"
            + "  }\n"
            + "  colour = vec4(mix(seen, light.rgb, clamp(light.a, 0.0, 1.0)), 1.0);\n"
            + "}\n";

    private final long startUs, endUs;
    private final int in, out;
    private final Handoff enter, leave;

    /** enter: letztes Bild des vorigen Clips, leave: hier das eigene letzte Bild ablegen; beide duerfen null sein. */
    TransitionEffect(long startUs, long endUs, int in, int out, Handoff enter, Handoff leave) {
        this.startUs = startUs; this.endUs = endUs; this.in = in; this.out = out; this.enter = enter; this.leave = leave;
    }

    /** Zeigt beide Bilder zugleich. */
    static boolean mixes(int t) { return t == Project.ZOOM || t == Project.ZOOM_OUT || t == Project.SPIN_ZOOM || t >= 11 && t <= 13 || t >= 16 && t <= 23; }

    /** Beginnt schon vor dem Schnitt. */
    static boolean leads(int t) { return t != Project.CUT && t != Project.FLASH && t != Project.SHAKE && (!mixes(t) || t == Project.ZOOM || t == Project.SPIN_ZOOM); }

    private static final int SCALE = 0, ANGLE = 1, X = 2, Y = 3, SWIRL = 4, PIXEL = 5, BLUR = 6, LIGHT = 7, TORN = 11, SPLIT = 12;

    /** Lage und Wirkung eines Bildes; k ist 1 am Schnitt und 0 weit davon weg, side -1 davor und 1 danach. */
    private static float[] pose(int type, float x, int side, long t) {
        float k = x * x * x, soft = x * x * (3 - 2 * x); // k ist am Schnitt am schnellsten, damit der Schwung hindurchlaeuft
        float[] v = new float[13];
        v[SCALE] = 1;
        switch (type) {
            case Project.FLASH: v[SCALE] = 1 + 0.08f * k; light(v, 1, 1, 1, 0.85f * (float) Math.pow(x, 6)); break; // ein Aufleuchten, keine weisse Flaeche
            case Project.BLACK: light(v, 0, 0, 0, (float) Math.pow(x, 3.5)); break; // ganz schwarz nur am Schnitt selbst
            case Project.LIGHT: v[SCALE] = 1 + 0.1f * k; v[BLUR] = 0.02f * k; light(v, side, 0.7f, (float) Math.pow(x, 6), soft); break; // Seite, Kennzahl fuer warm, Aufleuchten am Schnitt, Weg
            case Project.ZOOM: v[SCALE] = (float) Math.pow(2.4, k); break; // danach uebernimmt der Teil mit beiden Bildern
            case Project.SPIN: v[ANGLE] = -side * 1.5708f * k; v[SCALE] = 1 + 0.2f * soft; break;
            case Project.ROLL: v[ANGLE] = -side * 3.14159f * k; v[SCALE] = 1 + 0.15f * soft; break;
            case Project.SPIN_ZOOM: v[ANGLE] = 1.3f * k; v[SCALE] = (float) Math.pow(2.4, k); break;
            case Project.WHIP: v[X] = -side * 2.2f * k; break;
            case Project.WHIP_UP: v[Y] = side * 1.5f * k * x; break;
            case Project.SWIRL: v[SWIRL] = -side * 5.5f * k; v[SCALE] = 1 + 0.3f * soft; break;
            case Project.PIXELS: v[PIXEL] = x <= 0.02f ? 0 : 0.012f * (float) Math.pow(2, Math.floor(4.4 * x)); break;
            case Project.BLUR: v[BLUR] = 0.1f * k; v[SCALE] = 1 + 0.08f * soft; break;
            case Project.SHAKE: v[SCALE] = 1 + 0.14f * soft; v[X] = 0.13f * soft * (float) Math.sin(t / 13_000.0); v[Y] = 0.11f * soft * (float) Math.cos(t / 10_000.0); v[ANGLE] = 0.05f * soft * (float) Math.sin(t / 17_000.0); break;
            case Project.GLITCH: v[TORN] = 0.8f * soft; v[SPLIT] = 0.05f * soft; v[SCALE] = 1 + 0.06f * soft; break;
            default: break;
        }
        return v;
    }

    private static void light(float[] v, float r, float g, float b, float amount) { v[LIGHT] = r; v[LIGHT + 1] = g; v[LIGHT + 2] = b; v[LIGHT + 3] = amount; }

    /** Ausserhalb der Uebergaenge sind beide Anteile 0. Negativ duerfen sie nicht werden: Sonst wirkte der Uebergang am Ende schon ab der Mitte des Clips. */
    static float[] at(long t, long start, long end, int in, int out) {
        long third = Math.max(1, (end - start) / 3);
        float head = in == Project.CUT || mixes(in) ? 0 : Math.max(0, 1 - Math.max(0, t - start) / (float) Math.min(AFTER_US, third));
        float tail = !leads(out) ? 0 : Math.max(0, 1 - Math.max(0, end - t) / (float) Math.min(BEFORE_US, third));
        return head >= tail ? pose(head > 0 ? in : Project.CUT, Math.min(1, head), 1, t) : pose(out, Math.min(1, tail), -1, t);
    }

    static int program() throws VideoFrameProcessingException { return SteadyEffect.link(VERTEX, FRAGMENT, "Übergang"); }

    /** Zeichnet film (und old) zum Zeitpunkt t in den gerade gebundenen Bildspeicher. */
    private static void draw(int program, int film, int old, float aspect, long t, long start, long end, int in, int out) {
        // Belichtung vor und nach dem Zeitpunkt, aber nie ueber den Schnitt hinweg
        long t0 = Math.max(start, t - SHUTTER_US), t1 = Math.min(end, t + SHUTTER_US);
        float[] a = at(t0, start, end, in, out), b = at(t1, start, end, in, out), m = at(t, start, end, in, out);
        if (m[TORN] > 0 || m[PIXEL] > 0) { a = m; b = m; }
        long both = Math.min(BOTH_US, (end - start) * 2 / 3);
        boolean mixing = mixes(in) && old != 0 && t < start + both;
        GLES30.glUseProgram(program);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, old != 0 ? old : film);
        smooth();
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, film);
        smooth();
        GLES30.glUniform1i(place(program, "film"), 0);
        GLES30.glUniform1i(place(program, "old"), 1);
        GLES30.glUniform1f(place(program, "aspect"), aspect);
        GLES30.glUniform1i(place(program, "kind"), in);
        GLES30.glUniform2f(place(program, "when"), mixing ? (t0 - start) / (float) both : -1, mixing ? Math.min(1, (t1 - start) / (float) both) : -1);
        GLES30.glUniform4fv(place(program, "pose0"), 1, a, SCALE);
        GLES30.glUniform4fv(place(program, "pose1"), 1, b, SCALE);
        GLES30.glUniform4f(place(program, "bend"), a[SWIRL], b[SWIRL], m[PIXEL], m[BLUR]);
        GLES30.glUniform4fv(place(program, "light"), 1, m, LIGHT);
        GLES30.glUniform3f(place(program, "torn"), m[TORN], t / 45_000 % 1000, m[SPLIT]);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0);
    }

    private static int place(int program, String name) { return GLES30.glGetUniformLocation(program, name); }

    private static void smooth() {
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
    }

    @Override public BaseGlShaderProgram toGlShaderProgram(Context context, boolean useHdr) throws VideoFrameProcessingException { return new Program(context, useHdr); }

    private final class Program extends BaseGlShaderProgram {
        private final int program;
        private final Context context;
        private Tail.Run run;
        private boolean matched;
        private final float[] gain = new float[3], lift = new float[3];
        private int width = 1, height = 1;
        Program(Context context, boolean hdr) throws VideoFrameProcessingException { super(hdr, 1); this.context = context; program = program(); }

        @Override public Size configure(int w, int h) { width = w; height = h; return new Size(w, h); }

        @Override public void drawFrame(int film, long t) throws VideoFrameProcessingException {
            float aspect = width / (float) height;
            EGLContext here = EGL14.eglGetCurrentContext();
            if (leave != null && t > endUs - 400_000) {
                // Unveraendertes Bild zeichnen und fuer den naechsten Clip aufheben
                draw(program, film, 0, aspect, 0, -9_000_000, 9_000_000, Project.CUT, Project.CUT);
                if (leave.texture == 0 || !here.equals(leave.context)) {
                    int[] id = {0};
                    GLES30.glGenTextures(1, id, 0);
                    leave.texture = id[0];
                    leave.context = here;
                }
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, leave.texture);
                GLES30.glCopyTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, 0, 0, width, height, 0);
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0);
                leave.ready = true;
            }
            int old = enter != null && enter.ready && here.equals(enter.context) ? enter.texture : 0;
            if (mixes(in) && enter != null && enter.tail != null) {
                if (t < startUs + BOTH_US) {
                    if (run == null) run = enter.tail.start(context);
                    int moving = run.at(t - startUs);
                    if (moving != 0) {
                        if (!matched && run.hdr() && old != 0 && t - startUs < 150_000) match(old, moving);
                        matched = true;
                        old = moving;
                    }
                } else if (run != null) { run.close(); run = null; }
            }
            GLES30.glUseProgram(program);
            GLES30.glUniform3fv(place(program, "gain"), 1, gain, 0);
            GLES30.glUniform3fv(place(program, "lift"), 1, lift, 0);
            draw(program, film, old, aspect, t, startUs, endUs, in, out);
            try { GlUtil.checkGlError(); } catch (GlUtil.GlException e) { throw new VideoFrameProcessingException(e, t); }
        }

        /** Gleicht das nachgelesene Bild an das letzte aus dem Film an, falls Helligkeit oder Farbe abweichen, etwa bei HDR. */
        private void match(int film, int read) {
            double[] a = measure(film), b = measure(read);
            double off = 0;
            for (int i = 0; i < 3; i++) off = Math.max(off, Math.max(Math.abs(a[i] - b[i]), Math.abs(a[i + 3] - b[i + 3])));
            if (GLES30.glGetError() != GLES30.GL_NO_ERROR || off < 0.04) return;
            for (int i = 0; i < 3; i++) {
                double k = Math.max(0.5, Math.min(2, a[i + 3] / Math.max(0.01, b[i + 3])));
                gain[i] = (float) (k - 1);
                lift[i] = (float) (a[i] - k * b[i]);
            }
            android.util.Log.i("videoschnitt", "Nachlauf angeglichen um " + Math.round(off * 100) + " %");
        }

        /** Mittel und Streuung je Farbe. */
        private double[] measure(int texture) {
            final int n = 32;
            int[] before = {0}, small = {0}, buffers = {0, 0};
            GLES30.glGetIntegerv(GLES30.GL_FRAMEBUFFER_BINDING, before, 0);
            GLES30.glGenTextures(1, small, 0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, small[0]);
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, n, n, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0);
            GLES30.glGenFramebuffers(2, buffers, 0);
            GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, buffers[0]);
            GLES30.glFramebufferTexture2D(GLES30.GL_READ_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texture, 0);
            GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, buffers[1]);
            GLES30.glFramebufferTexture2D(GLES30.GL_DRAW_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, small[0], 0);
            GLES30.glBlitFramebuffer(0, 0, width, height, 0, 0, n, n, GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_LINEAR);
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, buffers[1]);
            ByteBuffer pixels = ByteBuffer.allocateDirect(4 * n * n).order(ByteOrder.nativeOrder());
            GLES30.glReadPixels(0, 0, n, n, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels);
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, before[0]);
            GLES30.glDeleteFramebuffers(2, buffers, 0);
            GLES30.glDeleteTextures(1, small, 0);
            double[] out = new double[6];
            for (int c = 0; c < 3; c++) {
                double sum = 0, squares = 0;
                for (int i = 0; i < n * n; i++) { double v = (pixels.get(4 * i + c) & 255) / 255.0; sum += v; squares += v * v; }
                out[c] = sum / (n * n);
                out[c + 3] = Math.sqrt(Math.max(0, squares / (n * n) - out[c] * out[c]));
            }
            return out;
        }

        @Override public void release() throws VideoFrameProcessingException {
            super.release();
            GLES30.glDeleteProgram(program);
            if (run != null) { run.close(); run = null; }
            if (enter != null && enter.texture != 0 && EGL14.eglGetCurrentContext().equals(enter.context)) {
                GLES30.glDeleteTextures(1, new int[] {enter.texture}, 0);
                enter.texture = 0;
                enter.ready = false;
            }
        }
    }

    // ---------- Kleine Vorschauen fuer die Auswahl ----------

    static final int FRAMES = 15;
    static final long CLIP_US = 4_000_000;

    /** Zeitpunkt von Vorschaubild i, der Schnitt liegt bei 0. */
    static long moment(int i) { return -BEFORE_US + (BEFORE_US + BOTH_US) * i / (FRAMES - 1); }

    /** Rechnet alle Uebergaenge mit denselben Formeln wie im Film, dahinter die Filmenden aus EndingEffect; Aufruf im Hintergrund. */
    static Bitmap[][] previews(Bitmap before, Bitmap after, int w, int h, int count) throws VideoFrameProcessingException {
        EGLDisplay display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] n = {0, 0};
        EGL14.eglInitialize(display, n, 0, n, 1);
        EGLConfig[] config = {null};
        EGL14.eglChooseConfig(display, new int[] {EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_RENDERABLE_TYPE, 0x40, EGL14.EGL_NONE}, 0, config, 0, 1, n, 0);
        if (config[0] == null) throw new VideoFrameProcessingException("Keine Vorschau möglich");
        EGLContext context = EGL14.eglCreateContext(display, config[0], EGL14.EGL_NO_CONTEXT, new int[] {EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE}, 0);
        EGLSurface surface = EGL14.eglCreatePbufferSurface(display, config[0], new int[] {EGL14.EGL_WIDTH, w, EGL14.EGL_HEIGHT, h, EGL14.EGL_NONE}, 0);
        if (!EGL14.eglMakeCurrent(display, surface, surface, context)) throw new VideoFrameProcessingException("Keine Vorschau möglich");
        try {
            int program = program();
            int[] ids = new int[2];
            GLES30.glGenTextures(2, ids, 0);
            for (int i = 0; i < 2; i++) {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[i]);
                GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, fit(i == 0 ? before : after, w, h), 0);
            }
            GLES30.glViewport(0, 0, w, h);
            ByteBuffer pixels = ByteBuffer.allocateDirect(4 * w * h).order(ByteOrder.nativeOrder());
            Bitmap full = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            int ending = EndingEffect.program();
            Bitmap[][] out = new Bitmap[count + EndingEffect.NAMES.length][FRAMES];
            for (int type = 0; type < out.length; type++) for (int i = 0; i < FRAMES; i++) {
                long t = moment(i);
                if (type >= count) EndingEffect.draw(ending, ids[1], type - count == 0 ? EndingEffect.BLACK : type - count, type - count == 0 ? 0 : (i - 1) / (FRAMES - 3f), w / (float) h, i * 60_000);
                else if (t < 0) draw(program, ids[0], 0, w / (float) h, t, -CLIP_US, 0, Project.CUT, type);
                else draw(program, ids[1], ids[0], w / (float) h, t, 0, CLIP_US, type, Project.CUT);
                pixels.clear();
                GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels);
                pixels.rewind();
                full.copyPixelsFromBuffer(pixels);
                out[type][i] = full.copy(Bitmap.Config.RGB_565, false);
            }
            return out;
        } finally {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            EGL14.eglDestroySurface(display, surface);
            EGL14.eglDestroyContext(display, context);
        }
    }

    /** Fuellend zugeschnitten und auf dem Kopf, wie Bilder auf der Grafikeinheit liegen; gelesen wird ebenso, das hebt sich auf. */
    private static Bitmap fit(Bitmap b, int w, int h) {
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c = new android.graphics.Canvas(out);
        float s = Math.max(w / (float) b.getWidth(), h / (float) b.getHeight());
        android.graphics.Matrix m = new android.graphics.Matrix();
        m.setTranslate(-b.getWidth() / 2f, -b.getHeight() / 2f);
        m.postScale(s, s);
        m.postTranslate(w / 2f, h / 2f);
        c.drawBitmap(b, m, new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
        return out;
    }
}
