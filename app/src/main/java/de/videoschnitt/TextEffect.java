package de.videoschnitt;

import android.content.Context;
import android.opengl.GLES30;
import androidx.media3.common.VideoFrameProcessingException;
import androidx.media3.common.util.GlUtil;
import androidx.media3.common.util.Size;
import androidx.media3.effect.BaseGlShaderProgram;
import androidx.media3.effect.GlEffect;

/** Zeichnet einen Text samt Bewegung ueber das Bild oder laesst das Bild nur durch die Buchstaben sehen. */
final class TextEffect implements GlEffect {
    private static final String VERTEX = "#version 300 es\nout vec2 pos;\n"
            + "void main() { vec2 p = vec2(gl_VertexID & 1, gl_VertexID >> 1) * 2.0 - 1.0; pos = p; gl_Position = vec4(p, 0.0, 1.0); }\n";
    private static final String FRAGMENT = "#version 300 es\nprecision highp float;\n"
            + "in vec2 pos;\nout vec4 colour;\nuniform sampler2D film;\nuniform sampler2D ink;\n"
            + "uniform vec4 rect;\n"   // Mitte und Groesse des Textes, Einheit Bildhoehe
            + "uniform vec4 move;\n"   // Fixpunkt im Text und wo er im Bild liegt
            + "uniform vec4 look;\n"   // Massstab, Deckkraft, sichtbarer Anteil der Buchstaben, Stoerung
            + "uniform vec4 paint;\n"  // Farbe, 1 fuer Video im Text
            + "uniform float aspect;\n"
            // Die Verkleinerungsstufe kommt immer aus gx und gy. Ueberliesse man sie texture(), waere sie am Rand des Textfelds
            // auf vielen Grafikchips unbestimmt, und dort erschiene ein feiner Rahmen.
            + "vec2 gx, gy;\n"
            + "vec4 at(vec2 m) { vec2 e = smoothstep(vec2(0.0), vec2(0.004), m) * smoothstep(vec2(1.0), vec2(0.996), m);\n"
            + "  return textureGrad(ink, clamp(m, 0.0, 1.0), gx, gy) * e.x * e.y; }\n"
            + "void main() {\n"
            + "  vec4 video = texture(film, pos * 0.5 + 0.5);\n"
            + "  colour = vec4(video.rgb, 1.0);\n"
            + "  vec2 s = vec2(pos.x * aspect, -pos.y) * 0.5;\n"
            + "  vec2 m = ((s - move.zw) / look.x + move.xy - rect.xy) / rect.zw + 0.5;\n"
            + "  gx = dFdx(m); gy = dFdy(m);\n"
            + "  if (look.y <= 0.0) return;\n"
            + "  if (paint.a > 0.5) {\n"
            // Das Abstandsfeld steigt je Bildpunkt der Textur um 0.5 / 32, daraus folgt die Breite der Kante
            + "    float d = at(m).a - 0.5, w = max(length(vec2(gx.x, gy.x)) * float(textureSize(ink, 0).x) * 0.011, 0.0005);\n"
            + "    vec3 cut = mix(paint.rgb, video.rgb, smoothstep(-w, w, d));\n"
            + "    colour.rgb = mix(video.rgb, cut, look.y);\n"
            + "    return;\n"
            + "  }\n"
            + "  if (look.w > 0.0) {\n" // Zeilen springen, Farben laufen auseinander
            + "    float row = floor(m.y * 14.0), n = fract(sin(row * 12.99 + look.w * 78.2) * 43758.5) - 0.5;\n"
            + "    m.x += n * 0.05 * step(0.28, abs(n));\n"
            + "    float r = at(m + vec2(0.006, 0.0)).r, g = at(m).r, b = at(m - vec2(0.006, 0.0)).r;\n"
            + "    colour.rgb = mix(colour.rgb, paint.rgb * vec3(r, g, b), max(r, max(g, b)) * look.y);\n"
            + "    return;\n"
            + "  }\n"
            + "  vec4 t = at(m);\n"
            + "  float shown = look.z >= 1.0 ? 1.0 : clamp((look.z - t.g) * 12.0 + 1.0, 0.0, 1.0) * step(0.001, t.g);\n"
            + "  if (look.w < 0.0) shown = step(t.g, look.z) * step(0.001, t.g);\n"
            + "  colour.rgb = mix(colour.rgb, vec3(0.0), t.b * 0.65 * look.y * shown);\n"
            + "  colour.rgb = mix(colour.rgb, paint.rgb, t.r * look.y * shown);\n"
            + "}\n";

    private final Project.Text text;
    private final Lettering ink;
    private final long[] beats;
    private final int width, height;
    /** Zeiten der Anschlaege, nur fuer die Schreibmaschine. */
    private final double[] keys;

    /** beats: Schlaege der Musik in Filmzeit (Millisekunden) oder leer. */
    TextEffect(Project.Text text, long[] beats, int width, int height) {
        this.text = text; this.beats = beats; this.width = width; this.height = height;
        ink = Lettering.of(text, width, height);
        keys = text.effect == Project.Text.TYPE ? new Typing(text.text, text.pace, text.durationMs).letters() : null;
    }

    @Override public BaseGlShaderProgram toGlShaderProgram(Context context, boolean useHdr) throws VideoFrameProcessingException { return new Program(useHdr); }

    private static float ease(float x) { x = Math.max(0, Math.min(1, x)); return x * x * (3 - 2 * x); }

    /** Fixpunkt x, y, Zielpunkt x, y, Massstab, Deckkraft, Anteil, Stoerung zum Zeitpunkt ms. */
    private float[] pose(double ms) {
        float t = (float) (ms - text.atMs), left = text.durationMs - t, all = text.durationMs;
        float[] p = {ink.cx, ink.cy, ink.cx, ink.cy, 1, 1, 1, 0};
        if (t < 0 || left <= 0) { p[5] = 0; return p; }
        float in = Math.min(450, all / 3), out = Math.min(350, all / 4), show = ease(t / in), hide = ease(left / out);
        switch (text.effect) {
            case Project.Text.FADE: p[5] = Math.min(show, hide); break;
            case Project.Text.TYPE: {
                int typed = 0;
                while (keys != null && typed < keys.length && keys[typed] <= t) typed++;
                p[6] = typed >= ink.letters ? 1.1f : (typed + 0.5f) / ink.letters;
                p[7] = -1; // jeder Buchstabe steht auf einen Schlag da
                p[5] = hide;
                break;
            }
            case Project.Text.POP: {
                float x = Math.min(1, t / in);
                p[4] = Math.max(0.01f, 1 + 2.7f * (x - 1) * (x - 1) * (x - 1) + 1.7f * (x - 1) * (x - 1)) * (0.6f + 0.4f * hide); // schwingt leicht ueber
                p[5] = Math.min(ease(3 * x), hide);
                break;
            }
            case Project.Text.FLY: {
                float away = width / (float) height * 0.5f + ink.w;
                p[2] += -away * (1 - show) * (1 - show) + away * (1 - hide) * (1 - hide);
                break;
            }
            case Project.Text.PULSE: {
                p[5] = Math.min(show, hide);
                double since = 1e9;
                for (long b : beats) if (ms >= b) since = ms - b; else break;
                p[4] = 1 + 0.16f * (float) Math.exp(-since / 130);
                break;
            }
            case Project.Text.GLITCH: {
                boolean wild = t < 500 || left < 350 || t % 1300 < 170;
                p[7] = wild ? 1 + (int) (t / 60) % 97 : 0;
                p[5] = t < 60 ? 0 : 1;
                break;
            }
            case Project.Text.CUTOUT: p[5] = Math.min(show, hide); break;
            case Project.Text.ZOOM_IN: case Project.Text.ZOOM_OUT: {
                // Der Zoom nimmt das letzte (oder erste) Stueck ein, davor steht der Text still
                float run = Math.min(1800, all * 0.65f);
                float k = text.effect == Project.Text.ZOOM_IN ? 1 - left / run : 1 - t / run;
                k = Math.max(0, Math.min(1, k));
                double full = 0.56 * Math.hypot(width / (double) height, 1) / (ink.depth * 0.92);
                float eased = k * k * (1.6f - 0.6f * k);
                p[4] = (float) Math.pow(Math.max(1.5, full), eased);
                float centre = ease(k * 1.4f);
                p[0] = ink.fx; p[1] = ink.fy;
                p[2] = ink.fx * (1 - centre); p[3] = ink.fy * (1 - centre);
                p[5] = text.effect == Project.Text.ZOOM_IN ? k >= 1 ? 0 : show : k >= 1 ? 0 : hide;
                break;
            }
            default: break;
        }
        return p;
    }

    private final class Program extends BaseGlShaderProgram {
        private final int program, texture;
        Program(boolean hdr) throws VideoFrameProcessingException {
            super(hdr, 1);
            program = SteadyEffect.link(VERTEX, FRAGMENT, "Text");
            int[] id = {0};
            GLES30.glGenTextures(1, id, 0);
            texture = id[0];
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture);
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, ink.width, ink.height, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, ink.pixels.duplicate());
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0);
        }

        private int at(String name) { return GLES30.glGetUniformLocation(program, name); }

        @Override public Size configure(int w, int h) { return new Size(w, h); }

        @Override public void drawFrame(int film, long timeUs) throws VideoFrameProcessingException {
            float[] p = pose(timeUs / 1000.0);
            int c = Project.Text.COLOURS[text.colour];
            GLES30.glUseProgram(program);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, film);
            GLES30.glUniform1i(at("film"), 0);
            GLES30.glUniform1i(at("ink"), 1);
            GLES30.glUniform4f(at("rect"), ink.cx, ink.cy, ink.w, ink.h);
            GLES30.glUniform4f(at("move"), p[0], p[1], p[2], p[3]);
            GLES30.glUniform4f(at("look"), p[4], p[5], p[6], p[7]);
            GLES30.glUniform4f(at("paint"), (c >> 16 & 255) / 255f, (c >> 8 & 255) / 255f, (c & 255) / 255f, text.cutout() ? 1 : 0);
            GLES30.glUniform1f(at("aspect"), width / (float) height);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0);
            try { GlUtil.checkGlError(); } catch (GlUtil.GlException e) { throw new VideoFrameProcessingException(e, timeUs); }
        }

        @Override public void release() throws VideoFrameProcessingException {
            super.release();
            GLES30.glDeleteTextures(1, new int[] {texture}, 0);
            GLES30.glDeleteProgram(program);
        }
    }
}
