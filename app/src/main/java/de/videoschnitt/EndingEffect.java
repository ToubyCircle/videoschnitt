package de.videoschnitt;

import android.content.Context;
import android.opengl.GLES30;
import androidx.media3.common.VideoFrameProcessingException;
import androidx.media3.common.util.GlUtil;
import androidx.media3.common.util.Size;
import androidx.media3.effect.BaseGlShaderProgram;
import androidx.media3.effect.GlEffect;

/** Laesst den Film ausklingen, statt ihn abzubrechen. Liegt ueber Bild und Text. */
final class EndingEffect implements GlEffect {
    static final String[] NAMES = {"Harter Schluss", "Ins Schwarze", "Ins Weisse", "Unscharf ausblenden", "Hineinzoomen", "Kreis schliesst sich", "Kinobalken schliessen", "Röhrenfernseher aus", "Bildstörung", "Farben verblassen", "Davonfliegen"};
    static final int HARD = 0, BLACK = 1, WHITE = 2, BLUR = 3, ZOOM = 4, IRIS = 5, BARS = 6, TUBE = 7, GLITCH = 8, FADED = 9, AWAY = 10;
    static final int LEAST = 300, MOST = 5000;

    private static final String VERTEX = "#version 300 es\nout vec2 pos;\n"
            + "void main() { vec2 p = vec2(gl_VertexID & 1, gl_VertexID >> 1) * 2.0 - 1.0; pos = p; gl_Position = vec4(p, 0.0, 1.0); }\n";
    private static final String FRAGMENT = "#version 300 es\nprecision highp float;\nprecision highp int;\n"
            + "in vec2 pos; uniform sampler2D film; uniform int kind; uniform float done; uniform float aspect; uniform float tick; out vec4 o;\n"
            + "float rnd(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }\n"
            + "vec3 see(vec2 p) { return texture(film, p * 0.5 + 0.5).rgb; }\n"
            + "vec3 inside(vec2 p) { return abs(p.x) <= 1.0 && abs(p.y) <= 1.0 ? see(p) : vec3(0.0); }\n"
            + "void main() {\n"
            + "  float s = done * done * (3.0 - 2.0 * done), late = smoothstep(0.3, 1.0, done); vec2 p = pos; vec3 c;\n"
            + "  if (kind == 2) c = mix(see(p), vec3(1.0), s);\n"
            + "  else if (kind == 3) {\n"
            + "    c = vec3(0.0); float turn = rnd(gl_FragCoord.xy) * 6.2832;\n"
            + "    for (int i = 0; i < 32; i++) { float r = sqrt((float(i) + 0.5) / 32.0) * 0.16 * s, a = float(i) * 2.39996 + turn; c += see(p + r * vec2(cos(a) / aspect, sin(a)) * 2.0); }\n"
            + "    c = c / 32.0 * (1.0 - late);\n"
            + "  } else if (kind == 4) {\n"
            + "    c = vec3(0.0); float speed = 0.05 * done;\n"
            + "    for (int i = 0; i < 8; i++) c += see(p / (1.0 + 0.6 * done * done + speed * float(i) / 8.0));\n"
            + "    c = c / 8.0 * (1.0 - late);\n"
            + "  } else if (kind == 5) {\n"
            + "    float d = length(p * vec2(aspect, 1.0)) / length(vec2(aspect, 1.0)), r = 1.03 * (1.0 - s);\n"
            + "    c = see(p) * (1.0 - smoothstep(r - 0.012, r, d));\n"
            + "  } else if (kind == 6) c = see(p) * (1.0 - smoothstep(-0.008, 0.0, abs(p.y) - 1.008 * (1.0 - s)));\n"
            + "  else if (kind == 7) {\n"
            + "    float a = smoothstep(0.0, 0.55, done), b = smoothstep(0.55, 0.92, done);\n"
            + "    vec2 q = p / vec2(max(0.002, 1.0 - b), mix(1.0, 0.007, a));\n"
            + "    c = mix(inside(q), abs(q.x) <= 1.0 && abs(q.y) <= 1.0 ? vec3(0.92, 0.97, 1.0) : vec3(0.0), a * a * 0.9);\n"
            + "    float glow = exp(-abs(p.y) * 26.0) * a * step(abs(p.x), 1.0 - b + 0.02);\n"
            + "    c = (c + vec3(0.35, 0.5, 0.7) * glow * 0.6) * (1.0 - smoothstep(0.88, 1.0, done));\n"
            + "  } else if (kind == 8) {\n"
            + "    float row = floor(p.y * 18.0), hit = step(1.0 - 0.85 * s, rnd(vec2(row, tick))); p.x += hit * (rnd(vec2(tick, row)) - 0.5) * 0.9 * s;\n"
            + "    float split = 0.05 * s; c = vec3(see(p + vec2(split, 0.0)).r, see(p).g, see(p - vec2(split, 0.0)).b);\n"
            + "    float snow = rnd(floor((pos * 0.5 + 0.5) * vec2(320.0 * aspect / 1.78, 180.0)) + tick); c = mix(c, vec3(snow), 0.55 * s * s);\n"
            + "    c *= 1.0 - 0.9 * step(1.0 - 0.45 * s, rnd(vec2(tick, 3.7))); c *= 1.0 - smoothstep(0.82, 1.0, done);\n"
            + "  } else if (kind == 9) {\n"
            + "    c = see(p); float grey = dot(c, vec3(0.2126, 0.7152, 0.0722)); c = mix(c, vec3(grey) * vec3(1.02, 1.0, 0.96), smoothstep(0.0, 0.6, done)) * (1.0 - smoothstep(0.5, 1.0, done));\n"
            + "  } else if (kind == 10) {\n"
            + "    float k = done * done, a = 0.9 * k, z = max(0.001, 1.0 - k); vec2 q = p * vec2(aspect, 1.0); q = vec2(cos(a) * q.x - sin(a) * q.y, sin(a) * q.x + cos(a) * q.y) / z;\n"
            + "    c = inside(q / vec2(aspect, 1.0)) * (1.0 - 0.5 * k);\n"
            + "    if (done >= 1.0) c = vec3(0.0);\n"
            + "  } else c = see(p) * (1.0 - s);\n"
            + "  o = vec4(clamp(c, 0.0, 1.0), 1.0); }\n";

    private final long startUs, endUs;
    private final int kind;

    /** startUs bis endUs: Zeit im Film, in der er ausklingt. */
    EndingEffect(int kind, long startUs, long endUs) { this.kind = kind; this.startUs = startUs; this.endUs = endUs; }

    static int program() throws VideoFrameProcessingException { return SteadyEffect.link(VERTEX, FRAGMENT, "Filmende"); }

    /** done: 0 unveraendert bis 1 vorbei. */
    static void draw(int program, int film, int kind, float done, float aspect, long t) {
        GLES30.glUseProgram(program);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, film);
        for (int[] p : new int[][] {{GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR}, {GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR}, {GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE}, {GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE}})
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, p[0], p[1]);
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "film"), 0);
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "kind"), kind);
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "done"), Math.max(0, Math.min(1, done)));
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "aspect"), aspect);
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "tick"), t / 45_000 % 100);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0);
    }

    @Override public BaseGlShaderProgram toGlShaderProgram(Context context, boolean useHdr) throws VideoFrameProcessingException { return new Program(useHdr); }

    private final class Program extends BaseGlShaderProgram {
        private final int program;
        private float aspect = 1;
        Program(boolean hdr) throws VideoFrameProcessingException { super(hdr, 1); program = program(); }

        @Override public Size configure(int w, int h) { aspect = w / (float) h; return new Size(w, h); }

        @Override public void drawFrame(int film, long t) throws VideoFrameProcessingException {
            // Das letzte Bild beginnt schon vor dem Ende und soll fertig sein; vorher bleibt alles unveraendert
            float done = t <= startUs ? 0 : (t - startUs) / (float) Math.max(1, endUs - startUs - 45_000);
            draw(program, film, done <= 0 ? BLACK : kind, done, aspect, t);
            try { GlUtil.checkGlError(); } catch (GlUtil.GlException e) { throw new VideoFrameProcessingException(e, t); }
        }

        @Override public void release() throws VideoFrameProcessingException { super.release(); GLES30.glDeleteProgram(program); }
    }
}
