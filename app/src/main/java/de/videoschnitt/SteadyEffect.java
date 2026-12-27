package de.videoschnitt;

import android.content.Context;
import android.opengl.GLES30;
import androidx.media3.common.VideoFrameProcessingException;
import androidx.media3.common.util.GlUtil;
import androidx.media3.common.util.Size;
import androidx.media3.effect.BaseGlShaderProgram;
import androidx.media3.effect.GlEffect;

/** Richtet jedes Bild auf der Grafikeinheit gerade: Entzerrung, Drehung und Rolling-Shutter-Ausgleich in einem Schritt. */
final class SteadyEffect implements GlEffect {
    private static final String VERTEX = "#version 300 es\nout vec2 pos;\n"
            + "void main() { vec2 p = vec2(gl_VertexID & 1, gl_VertexID >> 1) * 2.0 - 1.0; pos = p; gl_Position = vec4(p, 0.0, 1.0); }\n";
    // Gleiche Rechnung wie Steady.map()
    private static final String FRAGMENT = "#version 300 es\nprecision highp float;\nprecision highp int;\n"
            + "in vec2 pos;\nout vec4 colour;\nuniform sampler2D tex;\nuniform mat3 rows[17];\n"
            + "uniform vec4 bend;\nuniform vec4 lens;\nuniform vec4 view;\nuniform vec4 show;\nuniform vec2 wide;\n" // lens: fx fy cx cy; view: Seitenverhaeltnis, Brennweite, Geradheit, Grenzwinkel
            + "vec2 project(vec3 v) {\n"
            + "  float r = length(v.xy), a = atan(r, v.z), q = a * a;\n"
            + "  if (a > view.w) return vec2(-9.0);\n"
            + "  float s = r < 1e-6 ? 1.0 : a * (1.0 + q * (bend.x + q * (bend.y + q * (bend.z + q * bend.w)))) / r;\n"
            + "  return v.xy * s * lens.xy + lens.zw;\n"
            + "}\n"
            + "void main() {\n"
            + "  vec2 at2 = pos * wide;\n" // wide: so viel mehr als der Film ist zu sehen; show: Uebersicht, Rand, Linienbreite quer und hoch
            + "  vec2 p = vec2(at2.x * view.x, -at2.y) / view.y;\n"
            + "  float r = length(p), a = atan(view.z * r) / view.z;\n"
            + "  vec3 d = vec3(p * (r < 1e-6 ? 1.0 : sin(a) / r), cos(a));\n"
            + "  vec2 uv = vec2(0.5);\n"
            + "  for (int k = 0; k < 3; k++) {\n"
            + "    float at = clamp(uv.y, 0.0, 1.0) * 16.0;\n"
            + "    int i = min(int(at), 15);\n"
            + "    uv = project(mix(rows[i] * d, rows[i + 1] * d, at - float(i)));\n"
            + "  }\n"
            + "  uv.y = 1.0 - uv.y;\n"
            + "  vec2 x = clamp(dFdx(uv), -0.02, 0.02) * 0.25, y = clamp(dFdy(uv), -0.02, 0.02) * 0.25;\n" // vor jeder Verzweigung, sonst am Rand unbestimmt
            + "  vec2 cut = abs(at2);\n"
            + "  bool inside = cut.x <= 1.0 && cut.y <= 1.0, over = show.x > 0.5;\n"
            + "  if (over && !inside && cut.x < 1.0 + show.z && cut.y < 1.0 + show.w) { colour = vec4(1.0, 0.76, 0.29, 1.0); return; }\n"
            + "  if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) {\n"
            + "    if (over || show.y < 0.5 || uv.x < -8.0) { colour = vec4(vec3(over ? 0.09 : 0.0), 1.0); return; }\n"
            + "    uv = show.y < 1.5 ? clamp(uv, 0.001, 0.999) : 1.0 - abs(mod(uv, 2.0) - 1.0);\n" // strecken oder spiegeln
            + "  }\n"
            // vier Proben je Punkt gegen Flimmern beim Verkleinern
            + "  colour = 0.25 * (texture(tex, uv + x + y) + texture(tex, uv + x - y) + texture(tex, uv - x + y) + texture(tex, uv - x - y));\n"
            + "  if (over && !inside) colour.rgb *= 0.45;\n"
            + "  colour.a = 1.0;\n"
            + "}\n";

    private final Steady steady;
    private final long startUs, clipMs;
    private final double speed;
    private final int width, height, edge;
    private final float fov;
    private final double aspect;
    private final float[] wide;

    /** aspect: Seitenverhaeltnis des Films; wide: sichtbarer Bereich in Vielfachen davon, quer und hoch. speed: Tempo, falls die Zeitstempel hier schon in Filmzeit umgerechnet sind, sonst 1. */
    SteadyEffect(Steady steady, long startUs, long clipMs, double speed, int width, int height, double fov, int edge, double aspect, float[] wide) {
        this.fov = (float) fov; this.edge = edge; this.aspect = aspect; this.wide = wide;
        this.steady = steady; this.startUs = startUs; this.clipMs = clipMs; this.speed = speed; this.width = width; this.height = height;
    }

    @Override public BaseGlShaderProgram toGlShaderProgram(Context context, boolean useHdr) throws VideoFrameProcessingException { return new Program(useHdr); }

    static int link(String vertex, String fragment, String name) throws VideoFrameProcessingException {
        int program = GLES30.glCreateProgram();
        int[] ok = {0};
        for (int i = 0; i < 2; i++) {
            int s = GLES30.glCreateShader(i == 0 ? GLES30.GL_VERTEX_SHADER : GLES30.GL_FRAGMENT_SHADER);
            GLES30.glShaderSource(s, i == 0 ? vertex : fragment);
            GLES30.glCompileShader(s);
            GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0);
            if (ok[0] == 0) throw new VideoFrameProcessingException(name + ": " + GLES30.glGetShaderInfoLog(s));
            GLES30.glAttachShader(program, s);
            GLES30.glDeleteShader(s);
        }
        GLES30.glLinkProgram(program);
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new VideoFrameProcessingException(name + ": " + GLES30.glGetProgramInfoLog(program));
        return program;
    }

    private final class Program extends BaseGlShaderProgram {
        private final int program;
        Program(boolean hdr) throws VideoFrameProcessingException {
            super(hdr, 1);
            program = link(VERTEX, FRAGMENT, "Stabilisierung");
        }

        private int at(String name) { return GLES30.glGetUniformLocation(program, name); }

        @Override public Size configure(int w, int h) { return new Size(width, height); }

        @Override public void drawFrame(int texture, long timeUs) throws VideoFrameProcessingException {
            double ms = clipMs + (timeUs - startUs) * speed / 1000;
            Lens l = steady.lens;
            GLES30.glUseProgram(program);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
            GLES30.glUniform1i(at("tex"), 0);
            GLES30.glUniformMatrix3fv(at("rows"), Steady.ROWS, false, steady.matrices(ms), 0);
            GLES30.glUniform4f(at("bend"), (float) l.k[0], (float) l.k[1], (float) l.k[2], (float) l.k[3]);
            GLES30.glUniform4f(at("lens"), (float) l.fx, (float) l.fy, (float) l.cx, (float) l.cy);
            GLES30.glUniform4f(at("view"), (float) aspect, steady.focal(ms) / fov, (float) steady.straight, (float) l.limit);
            GLES30.glUniform4f(at("show"), wide[1] > 1 ? 1 : 0, edge, 5f / width * wide[0], 5f / height * wide[1]);
            GLES30.glUniform2f(at("wide"), wide[0], wide[1]);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0);
            try { GlUtil.checkGlError(); } catch (GlUtil.GlException e) { throw new VideoFrameProcessingException(e, timeUs); }
        }

        @Override public void release() throws VideoFrameProcessingException {
            super.release();
            GLES30.glDeleteProgram(program);
        }
    }
}
