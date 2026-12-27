package de.videoschnitt;

import android.content.Context;
import android.opengl.GLES30;
import androidx.media3.common.VideoFrameProcessingException;
import androidx.media3.common.util.GlUtil;
import androidx.media3.common.util.Size;
import androidx.media3.effect.BaseGlShaderProgram;
import androidx.media3.effect.GlEffect;

/** Bewegung, Unschaerfe und Licht am Anfang und Ende eines Clips. Was ueber den Bildrand hinausgeht, wird gespiegelt. */
final class TransitionEffect implements GlEffect {
    private static final String VERTEX = "#version 300 es\nout vec2 pos;\n"
            + "void main() { vec2 p = vec2(gl_VertexID & 1, gl_VertexID >> 1) * 2.0 - 1.0; pos = p; gl_Position = vec4(p, 0.0, 1.0); }\n";
    private static final String FRAGMENT = "#version 300 es\nprecision highp float;\n"
            + "in vec2 pos;\nout vec4 colour;\nuniform sampler2D film;\nuniform float aspect;\n"
            + "uniform vec4 geo;\n"   // Vergroesserung, Winkel, Verschiebung
            + "uniform vec4 smear;\n" // Verwischen quer, hoch, vom Mittelpunkt weg; Farbversatz
            + "uniform vec4 light;\n" // Farbe und Anteil
            + "uniform vec2 torn;\n"  // zerrissene Zeilen, Zufallszahl
            + "vec3 at(vec2 p) { vec2 u = p * 0.5 + 0.5; return texture(film, 1.0 - abs(mod(u, 2.0) - 1.0)).rgb; }\n"
            + "void main() {\n"
            + "  vec2 p = pos;\n"
            + "  if (torn.x > 0.0) { float row = floor(pos.y * 11.0 + torn.y), n = fract(sin(row * 12.99 + torn.y * 7.3) * 43758.5) - 0.5; p.x += n * torn.x * step(0.18, abs(n)); }\n"
            + "  p.x *= aspect;\n"
            + "  float c = cos(geo.y), s = sin(geo.y);\n"
            + "  p = mat2(c, s, -s, c) * p / geo.x;\n"
            + "  p.x /= aspect;\n"
            + "  p += geo.zw;\n"
            + "  vec2 way = smear.xy + pos * smear.z, split = vec2(smear.w, 0.0);\n"
            + "  vec3 sum = vec3(0.0);\n"
            + "  if (dot(way, way) < 0.000001) sum = vec3(at(p + split).r, at(p).g, at(p - split).b);\n"
            + "  else { for (int i = 0; i < 16; i++) { vec2 q = p + way * (float(i) / 15.0 - 0.5); sum += vec3(at(q + split).r, at(q).g, at(q - split).b); } sum /= 16.0; }\n"
            + "  float glow = light.a * (light.r > light.b + 0.1 ? 0.65 + 0.35 * pos.x : 1.0);\n" // warmes Licht kommt von der Seite
            + "  colour = vec4(mix(sum, light.rgb, clamp(glow, 0.0, 1.0)), 1.0);\n"
            + "}\n";

    private final long startUs, endUs;
    private final int in, out;

    TransitionEffect(long startUs, long endUs, int in, int out) { this.startUs = startUs; this.endUs = endUs; this.in = in; this.out = out; }

    /** Hart geschnitten wird immer genau auf dem Schlag; diese Uebergaenge beginnen schon davor. */
    static boolean leads(int t) { return t == Project.BLACK || t == Project.ZOOM || t == Project.SPIN || t == Project.WHIP || t == Project.WHIP_UP || t == Project.BLUR || t == Project.LIGHT || t == Project.GLITCH; }

    /** 1 direkt am Schnitt, 0 ab der angegebenen Entfernung; hoechstens ein Drittel des Clips. */
    private static float near(long distanceUs, long rangeUs, long clipUs) {
        float x = Math.max(0, Math.min(1, 1 - distanceUs / Math.min(rangeUs, clipUs / 3f)));
        return x * x * (3 - 2 * x);
    }

    /** geo, smear, light, torn hintereinander. */
    private float[] values(long t) {
        float[] v = {1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        long clip = endUs - startUs;
        float a = in == Project.CUT ? 0 : near(t - startUs, in == Project.FLASH || in == Project.BLACK ? 350_000 : in == Project.LIGHT || in == Project.BLUR ? 450_000 : 300_000, clip);
        float b = leads(out) ? near(endUs - t, out == Project.BLACK || out == Project.LIGHT || out == Project.BLUR ? 350_000 : 200_000, clip) : 0;
        boolean head = a >= b;
        float k = head ? a : b, side = head ? 1 : -1;
        if (k <= 0) return v;
        float beat = (t / 33_000) % 1000;
        switch (head ? in : out) {
            case Project.FLASH: v[0] = 1 + 0.06f * k; light(v, 1, 1, 1, 0.92f * k); break;
            case Project.BLACK: light(v, 0, 0, 0, k); break;
            case Project.LIGHT: light(v, 1, 0.72f, 0.38f, 1.25f * k); v[6] = 0.05f * k; break;
            case Project.ZOOM: v[0] = 1 + 0.55f * k; v[6] = 0.22f * k; break;
            case Project.SPIN: v[0] = 1 + 0.35f * k; v[1] = side * 0.6f * k; v[6] = 0.1f * k; break;
            case Project.WHIP: v[2] = -side * 1.5f * k * k; v[4] = 0.75f * k; break;
            case Project.WHIP_UP: v[3] = side * 1.5f * k * k; v[5] = 0.75f * k; break;
            case Project.BLUR: v[0] = 1 + 0.08f * k; v[4] = 0.16f * k; v[5] = 0.16f * k; v[6] = 0.25f * k; light(v, 1, 1, 1, 0.25f * k); break;
            case Project.SHAKE: v[0] = 1 + 0.12f * k; v[2] = 0.09f * k * (float) Math.sin(t / 14_000.0); v[3] = 0.09f * k * (float) Math.cos(t / 11_000.0); v[4] = 0.05f * k; break;
            case Project.GLITCH: v[7] = 0.05f * k; v[12] = 0.7f * k; v[13] = beat; v[0] = 1 + 0.05f * k; break;
            default: break;
        }
        return v;
    }

    private static void light(float[] v, float r, float g, float b, float amount) { v[8] = r; v[9] = g; v[10] = b; v[11] = amount; }

    @Override public BaseGlShaderProgram toGlShaderProgram(Context context, boolean useHdr) throws VideoFrameProcessingException { return new Program(useHdr); }

    private final class Program extends BaseGlShaderProgram {
        private final int program;
        private int width = 1, height = 1;
        Program(boolean hdr) throws VideoFrameProcessingException { super(hdr, 1); program = SteadyEffect.link(VERTEX, FRAGMENT, "Übergang"); }

        private int at(String name) { return GLES30.glGetUniformLocation(program, name); }

        @Override public Size configure(int w, int h) { width = w; height = h; return new Size(w, h); }

        @Override public void drawFrame(int film, long timeUs) throws VideoFrameProcessingException {
            float[] v = values(timeUs);
            GLES30.glUseProgram(program);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, film);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
            GLES30.glUniform1i(at("film"), 0);
            GLES30.glUniform1f(at("aspect"), width / (float) height);
            GLES30.glUniform4fv(at("geo"), 1, v, 0);
            GLES30.glUniform4fv(at("smear"), 1, v, 4);
            GLES30.glUniform4fv(at("light"), 1, v, 8);
            GLES30.glUniform2fv(at("torn"), 1, v, 12);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0);
            try { GlUtil.checkGlError(); } catch (GlUtil.GlException e) { throw new VideoFrameProcessingException(e, timeUs); }
        }

        @Override public void release() throws VideoFrameProcessingException { super.release(); GLES30.glDeleteProgram(program); }
    }
}
