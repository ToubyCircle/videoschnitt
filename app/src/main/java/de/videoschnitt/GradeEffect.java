package de.videoschnitt;

import android.content.Context;
import android.opengl.GLES30;
import androidx.media3.common.VideoFrameProcessingException;
import androidx.media3.common.util.GlUtil;
import androidx.media3.common.util.Size;
import androidx.media3.effect.BaseGlShaderProgram;
import androidx.media3.effect.GlEffect;
import java.nio.ByteBuffer;

/** Wendet die Farben eines Clips an. Liest das Objekt bei jedem Bild neu, damit Regler in der Vorschau sofort wirken. */
final class GradeEffect implements GlEffect {
    /** Zeigt in der Vorschau zum Vergleich das unveraenderte Bild. */
    static volatile boolean before;

    private static final String VERTEX = "#version 300 es\nout vec2 uv;\n"
            + "void main() { vec2 p = vec2(gl_VertexID & 1, gl_VertexID >> 1); uv = p; gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0); }\n";
    // Gleiche Rechnung wie Grade.colour()
    private static final String FRAGMENT = "#version 300 es\nprecision highp float;\nprecision highp int;\n"
            + "in vec2 uv;\nout vec4 colour;\nuniform sampler2D tex;\nuniform highp sampler2D lut;\nuniform float own[18];\nuniform float look[18];\nuniform vec3 tone[6];\n"
            + "uniform vec4 mixes;\nuniform vec4 size;\nuniform vec2 board;\n" // board: Ebenen der LUT neben- und uebereinander; mixes: LUT, Filter, Kantenlaenge der LUT, Einzelfarben an; size: Breite, Hoehe, Zeit, Vignette erlaubt
            + "float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }\n"
            + "vec3 hue(float h) { return clamp(abs(mod(h + vec3(0.0, 4.0, 2.0), 6.0) - 3.0) - 1.0, 0.0, 1.0); }\n"
            + "vec3 grade(vec3 c, float v[18], bool tones) {\n"
            + "  c *= vec3(1.0 + 0.25 * v[6] + 0.06 * v[7], 1.0 - 0.14 * v[7], 1.0 - 0.25 * v[6] + 0.06 * v[7]);\n"
            + "  float gain = exp2(v[0] * 1.5 / 2.2), lift = max(0.0, v[4]) * 0.2, crush = max(0.0, -v[4]) * 0.14;\n"
            + "  c = clamp(c, 0.0, 1.0);\n"
            + "  c = gain > 1.0 ? gain * c / (1.0 + (gain - 1.0) * c) : gain * c;\n"
            + "  c *= 1.0 + 0.3 * v[5];\n"
            + "  c = clamp((c - crush) / (1.0 - crush), 0.0, 1.0) * (1.0 - lift) + lift;\n"
            + "  c += 1.6 * v[1] * (c - 0.5) * c * (1.0 - c);\n"
            + "  float l = luma(c), d = 1.0 - l;\n"
            + "  float change = v[3] * (v[3] > 0.0 ? 2.2 : 0.95) * l * d * d * d + v[2] * (v[2] > 0.0 ? 0.95 : 2.2) * l * l * l * d;\n"
            + "  c = clamp(c * (l + change) / max(l, 0.001), 0.0, 1.0);\n"
            + "  float hi = max(c.r, max(c.g, c.b)), lo = min(c.r, min(c.g, c.b)), range = hi - lo;\n"
            + "  if (tones && range > 0.0001) {\n"
            + "    float h = hi == c.r ? (c.g - c.b) / range : hi == c.g ? 2.0 + (c.b - c.r) / range : 4.0 + (c.r - c.g) / range;\n"
            + "    if (h < 0.0) h += 6.0;\n"
            + "    int a = min(5, int(h)), b = (a + 1) % 6;\n"
            + "    float w = clamp((range - 0.02) / 0.15, 0.0, 1.0);\n"
            + "    vec3 t = mix(tone[a], tone[b], h - float(a));\n"
            + "    float s = clamp(range / hi * (1.0 + t.y), 0.0, 1.0), top = hi * (1.0 + 0.6 * t.z * w);\n"
            + "    c = clamp(top * (1.0 - s * (1.0 - hue(h + 0.6 * t.x * w))), 0.0, 1.0);\n"
            + "    hi = max(c.r, max(c.g, c.b)); lo = min(c.r, min(c.g, c.b)); range = hi - lo;\n"
            + "  }\n"
            + "  l = luma(c);\n"
            + "  c = l + (c - l) * (1.0 + v[8]) * (1.0 + v[9] * (1.0 - range));\n"
            + "  vec3 x = hue(v[10]), y = hue(v[12]);\n"
            + "  c += (1.0 - l) * (1.0 - l) * v[11] * 0.35 * (x - luma(x)) + l * l * v[13] * 0.35 * (y - luma(y));\n"
            + "  return clamp(c, 0.0, 1.0);\n"
            + "}\n"
            // Die Ebenen gleichen Blauwerts liegen wie Kacheln in einer flachen Textur; 3D-Texturen kommen nicht auf jedem Geraet an
            + "vec3 layer(vec3 c, float b) { vec2 cell = vec2(mod(b, board.x), floor(b / board.x)); return textureLod(lut, (cell + (c.rg * (mixes.z - 1.0) + 0.5) / mixes.z) / board, 0.0).rgb; }\n"
            + "vec3 table(vec3 c) { float b = c.b * (mixes.z - 1.0), l = min(floor(b + 0.0001), mixes.z - 2.0); return mix(layer(c, l), layer(c, l + 1.0), b - l); }\n"
            + "float noise(vec2 p) { vec3 q = fract(vec3(p.xyx) * 0.1031); q += dot(q, q.yzx + 33.33); return fract((q.x + q.y) * q.z); }\n"
            + "void main() {\n"
            + "  vec3 c = textureLod(tex, uv, 0.0).rgb;\n"
            + "  float sharp = own[14] + mixes.y * look[14], clear = own[15] + mixes.y * look[15], dark = (own[16] + mixes.y * look[16]) * size.w, grain = own[17] + mixes.y * look[17];\n"
            + "  if (sharp != 0.0) {\n"
            + "    vec2 e = vec2(size.y / size.x, 1.0) * max(1.0 / 1080.0, 1.0 / size.y);\n"
            + "    vec3 s = textureLod(tex, uv + vec2(e.x, 0.0), 0.0).rgb + textureLod(tex, uv - vec2(e.x, 0.0), 0.0).rgb + textureLod(tex, uv + vec2(0.0, e.y), 0.0).rgb + textureLod(tex, uv - vec2(0.0, e.y), 0.0).rgb;\n"
            + "    c += clamp(luma(c - s * 0.25) * sharp * 1.6, -0.16, 0.16);\n"
            + "  }\n"
            + "  if (clear != 0.0) {\n"
            + "    float s = 0.0;\n"
            + "    for (int i = 0; i < 16; i++) { float a = float(i) * 2.39996, r = 0.028 * sqrt((float(i) + 0.5) / 16.0); s += luma(textureLod(tex, uv + vec2(cos(a) * size.y / size.x, sin(a)) * r, 0.0).rgb); }\n"
            + "    float l = luma(c);\n"
            + "    c += (l - s / 16.0) * clear * 0.7 * (1.0 - abs(2.0 * l - 1.0));\n"
            + "  }\n"
            + "  c = clamp(c, 0.0, 1.0);\n"
            + "  if (mixes.x > 0.0) c = mix(c, table(c), mixes.x);\n"
            + "  c = grade(c, own, mixes.w > 0.5);\n"
            + "  if (mixes.y > 0.0) c = mix(c, grade(c, look, false), mixes.y);\n"
            + "  if (dark != 0.0) {\n"
            + "    vec2 p = (uv * 2.0 - 1.0) * vec2(0.8, 0.8);\n"
            + "    float f = smoothstep(0.25, 1.15, length(p));\n"
            + "    c = dark > 0.0 ? c * (1.0 - 0.85 * dark * f) : c + (1.0 - c) * -dark * 0.7 * f;\n"
            + "  }\n"
            + "  if (grain != 0.0) {\n"
            + "    vec2 cell = floor(uv * vec2(size.x / size.y, 1.0) * 720.0);\n"
            + "    float n = noise(cell + size.z * vec2(37.0, 17.0)) + noise(cell + 91.0 + size.z * vec2(13.0, 53.0)) - 1.0, l = luma(c);\n"
            + "    c += n * grain * 0.22 * (0.35 + 2.6 * l * (1.0 - l));\n"
            + "  }\n"
            + "  colour = vec4(clamp(c, 0.0, 1.0), 1.0);\n"
            + "}\n";

    private final Grade grade;
    private final boolean preview, vignette;

    /** vignette: false, wenn mehr als der Film zu sehen ist und der Rand deshalb woanders liegt. */
    GradeEffect(Grade grade, boolean preview, boolean vignette) { this.grade = grade; this.preview = preview; this.vignette = vignette; }

    @Override public BaseGlShaderProgram toGlShaderProgram(Context context, boolean useHdr) throws VideoFrameProcessingException { return new Program(context.getApplicationContext(), useHdr); }

    private final class Program extends BaseGlShaderProgram {
        private final Context context;
        private final int program;
        private final int[] table = new int[1];
        private String loaded = "";
        private int edge, across, down, width, height;

        Program(Context context, boolean hdr) throws VideoFrameProcessingException {
            super(hdr, 1);
            this.context = context;
            program = SteadyEffect.link(VERTEX, FRAGMENT, "Farben");
            // Der Shader verlangt immer eine Tabelle, auch wenn keine LUT gewaehlt ist
            upload(new Grade.Lut(2, new float[] {0, 0, 0, 1, 0, 0, 0, 1, 0, 1, 1, 0, 0, 0, 1, 1, 0, 1, 0, 1, 1, 1, 1, 1}));
        }

        private int at(String name) { return GLES30.glGetUniformLocation(program, name); }

        private void upload(Grade.Lut l) {
            if (table[0] == 0) GLES30.glGenTextures(1, table, 0);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, table[0]);
            for (int p : new int[] {GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_TEXTURE_WRAP_T}) GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, p, GLES30.GL_CLAMP_TO_EDGE);
            for (int p : new int[] {GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_TEXTURE_MAG_FILTER}) GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, p, GLES30.GL_LINEAR);
            int n = l.size;
            across = (int) Math.ceil(Math.sqrt(n));
            down = (n + across - 1) / across;
            byte[] all = new byte[4 * n * across * n * down];
            for (int b = 0, k = 0; b < n; b++) for (int g = 0; g < n; g++) for (int r = 0; r < n; r++) {
                int at = 4 * ((b / across * n + g) * n * across + b % across * n + r);
                for (int i = 0; i < 3; i++) all[at + i] = (byte) Math.round(l.data[k++] * 255);
                all[at + 3] = (byte) 255;
            }
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4);
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, n * across, n * down, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, (ByteBuffer) ByteBuffer.allocateDirect(all.length).put(all).rewind());
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            edge = l.size;
        }

        @Override public Size configure(int w, int h) { width = w; height = h; return new Size(w, h); }

        @Override public void drawFrame(int texture, long timeUs) throws VideoFrameProcessingException {
            Grade g = preview && before ? new Grade() : grade.copy();
            boolean use = false;
            if (!g.lut.isEmpty()) {
                if (!g.lut.equals(loaded)) {
                    Grade.Lut l = Luts.get(context, g.lut);
                    // Lieber abbrechen als einen Film ohne die gewuenschten Farben speichern
                    if (l == null && !preview) throw new VideoFrameProcessingException("LUT fehlt: " + g.lut);
                    loaded = l == null ? "" : g.lut;
                    if (l != null) upload(l);
                }
                use = g.lut.equals(loaded);
            }
            boolean tones = false;
            for (int t : g.tones) tones |= t != 0;
            GLES30.glUseProgram(program);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, table[0]);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture);
            GLES30.glUniform1i(at("tex"), 0);
            GLES30.glUniform1i(at("lut"), 1);
            GLES30.glUniform1fv(at("own"), Grade.COUNT, g.own(), 0);
            GLES30.glUniform1fv(at("look"), Grade.COUNT, g.filter(), 0);
            GLES30.glUniform3fv(at("tone"), 6, g.tint(), 0);
            GLES30.glUniform4f(at("mixes"), use ? g.lutMix / 100f : 0, g.look == 0 ? 0 : g.mix / 100f, edge, tones ? 1 : 0);
            GLES30.glUniform2f(at("board"), across, down);
            GLES30.glUniform4f(at("size"), width, height, timeUs / 40000 % 512, vignette ? 1 : 0);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0);
            try { GlUtil.checkGlError(); } catch (GlUtil.GlException e) { throw new VideoFrameProcessingException(e, timeUs); }
        }

        @Override public void release() throws VideoFrameProcessingException {
            super.release();
            GLES30.glDeleteProgram(program);
            GLES30.glDeleteTextures(1, table, 0);
        }
    }
}
