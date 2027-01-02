package de.videoschnitt;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.SurfaceView;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.transformer.CompositionPlayer;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

public class MainActivity extends Activity implements TimelineView.Listener {
    private static final int PICK_VIDEO = 1, PICK_MUSIC = 2, PICK_SOUND = 3, PICK_LUT = 4, PICK_PROJECT = 5, SAVE_PROJECT = 6, PICK_LIBRARY = 7;
    /** Projekt, fuer das gerade ein Speicherort gewaehlt wird. */
    private String saving;
    private static final float[] SPEEDS = {0.25f, 0.5f, 0.75f, 1, 1.5f, 2, 3, 4, 8};
    private static final int[] SIDES = {720, 1080, 1440, 2160};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ArrayDeque<String> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private final Map<String, Scenes> scenes = new HashMap<>();
    private Project project;
    /** Was gerade zu sehen ist: der Film oder die Aufnahmen. */
    private Project shown;
    private boolean raw;
    private final long[] places = {0, 0};
    private String saved;
    private int selected = -1;
    private long position;
    private boolean visible, scrubbing;

    private CompositionPlayer player;
    private LinearLayout root, tools, panel;
    private ScrollView panelScroll;
    /** Ueberschrift und „Fertig“ des Einstellungsfelds; bleibt beim Scrollen stehen. */
    private LinearLayout panelHead;
    private View toolScroll;
    /** Uebersicht: auch den abgeschnittenen Rand zeigen. */
    private boolean overview;
    private boolean preparing;
    /** Gewaehlter Text oder Ton, wenn kein Clip gewaehlt ist. */
    private Object picked;
    /** Filmzeit, ab der gerade ein Bereich markiert wird, sonst -1. */
    private long markFrom = -1;
    /** Punkte zum Festhalten setzen: ein Tippen ins Bild gilt dem gewaehlten Clip an dieser Stelle. */
    private boolean aiming;
    /** Fuellt das offene Einstellungsfeld neu; null, wenn keines offen ist. */
    private Runnable panelFill;
    private boolean playNext, retried, failed;
    private android.media.MediaPlayer sample;
    private Probe probe; // Lied aus dem Internet, nur waehrend der Suche
    private Frame frame;
    private TextView time, message;
    private static final int TAKES = 0, CUT = 1, STYLE = 2, EXPORT = 3;
    private static final String[] STEPS = {"Aufnahmen", "Schnitt", "Gestalten", "Export"};
    /** Schritt des Ablaufs; nur der erste zeigt die Aufnahmen, alle anderen den Film. */
    private int step;
    private boolean thenBeat;
    private final Button[] steps = new Button[4];
    private TextView hint;
    /** Vorschau auf dem ganzen Bildschirm. */
    private boolean full;
    private LinearLayout head, fullBar;
    private TextView fullTime;
    private SeekBar fullSeek, wind;
    private android.widget.ImageButton fullPlay, grow;
    private LinearLayout cards;
    private Button renew, next, projectButton, undoButton, redoButton;
    private android.widget.ImageButton play;
    private TimelineView timeline;
    private AlertDialog exportDialog;
    private ProgressBar exportBar;

    // ---------- Aufbau ----------

    /** Haelt die Vorschau im Seitenverhaeltnis des Films. */
    private final class Frame extends FrameLayout {
        final SurfaceView surface = new SurfaceView(MainActivity.this);
        /** Zeigt, wo der verfolgte Punkt gerade im Bild steht. */
        final View ring = new View(MainActivity.this) {
            private final android.graphics.Paint pen = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(android.graphics.Canvas c) {
                float[] at = aiming ? spot() : null;
                if (at == null) return;
                float x = (at[0] + 1) / 2 * getWidth(), y = (at[1] + 1) / 2 * getHeight();
                for (int i = 0; i < 2; i++) {
                    pen.setStyle(android.graphics.Paint.Style.STROKE);
                    pen.setColor(i == 0 ? 0xA0000000 : 0xFF4FD1FF);
                    pen.setStrokeWidth(dp(i == 0 ? 5 : 2));
                    c.drawCircle(x, y, dp(20), pen);
                    c.drawLine(x - dp(28), y, x - dp(12), y, pen); c.drawLine(x + dp(12), y, x + dp(28), y, pen);
                    c.drawLine(x, y - dp(28), x, y - dp(12), pen); c.drawLine(x, y + dp(12), x, y + dp(28), pen);
                }
            }
        };
        Frame() {
            super(MainActivity.this);
            addView(surface);
            addView(ring);
            setContentDescription("Bild");
            setOnTouchListener((v, e) -> {
                if (full) {
                    if (e.getAction() == android.view.MotionEvent.ACTION_UP) {
                        v.performClick();
                        if (fullBar.getVisibility() == View.VISIBLE) fullBar.setVisibility(View.GONE); else showBar();
                    }
                    return true;
                }
                if (!aiming) return false;
                if (e.getAction() == android.view.MotionEvent.ACTION_UP) {
                    float x = (e.getX() - surface.getLeft()) / surface.getWidth() * 2 - 1, y = (e.getY() - surface.getTop()) / surface.getHeight() * 2 - 1;
                    if (Math.abs(x) <= 1 && Math.abs(y) <= 1) { v.performClick(); aimAt(x, y); }
                }
                return true;
            });
        }
        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            double ratio = Film.canvas(shown, raw);
            int w = r - l, h = b - t, sw = (int) Math.min(w, h * ratio), sh = (int) Math.min(h, w / ratio);
            surface.measure(MeasureSpec.makeMeasureSpec(sw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(sh, MeasureSpec.EXACTLY));
            surface.layout((w - sw) / 2, (h - sh) / 2, (w + sw) / 2, (h + sh) / 2);
            ring.layout(surface.getLeft(), surface.getTop(), surface.getRight(), surface.getBottom());
            message.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
            message.layout(0, 0, w, h);
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        long began = SystemClock.uptimeMillis();
        Pcm.init(this);
        Lettering.init(this);
        Tail.open(this);
        if (state != null) { saving = state.getString("saving"); collecting = state.getInt("collecting"); thenBeat = state.getBoolean("thenBeat"); }
        bind(Project.load(this));
        restoreStep();
        saved = project.write();

        root = new LinearLayout(this);
        root.setBackgroundColor(getColor(R.color.surface));
        LinearLayout view = column(), edit = column();

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        projectButton = button("", v -> showProjects());
        projectButton.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        projectButton.setTextSize(17);
        projectButton.setSingleLine();
        projectButton.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(projectButton, new LinearLayout.LayoutParams(0, dp(52), 1));
        sounds = button("", v -> showLibrary(KEEP));
        sounds.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.i_sound, 0, 0, 0);
        sounds.setContentDescription("Soundsammlung");
        bar.addView(sounds);
        undoButton = button("", v -> travel(undo, redo));
        undoButton.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.i_undo, 0, 0, 0);
        undoButton.setContentDescription("Rückgängig");
        bar.addView(undoButton);
        redoButton = button("", v -> travel(redo, undo));
        redoButton.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.i_undo, 0, 0, 0);
        redoButton.setScaleX(-1); // derselbe Pfeil, gespiegelt
        redoButton.setContentDescription("Wiederholen");
        bar.addView(redoButton);
        head = column();
        head.addView(bar);

        LinearLayout row = new LinearLayout(this);
        for (int i = 0; i < 4; i++) {
            int index = i;
            steps[i] = button("", v -> goTo(index));
            steps[i].setTextSize(13);
            steps[i].setSingleLine();
            steps[i].setPadding(0, 0, 0, 0);
            steps[i].setMinWidth(0);
            steps[i].setMinimumWidth(0);
            steps[i].setMinHeight(dp(42));
            steps[i].setMinimumHeight(dp(42));
            steps[i].setContentDescription(STEPS[i]);
            row.addView(steps[i], new LinearLayout.LayoutParams(0, dp(42), 1));
        }
        head.addView(row);
        hint = label("", 13);
        hint.setTextColor(getColor(R.color.muted));
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(dp(16), dp(6), dp(16), dp(8));
        head.addView(hint);
        view.addView(head);

        message = label("", 15);
        message.setGravity(Gravity.CENTER);
        message.setPadding(dp(24), 0, dp(24), 0);
        frame = new Frame();
        frame.addView(message);
        frame.setBackgroundColor(0xFF000000);
        view.addView(frame, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        play = icon(R.drawable.i_play, "Abspielen", this::toggle);
        controls.addView(play, new LinearLayout.LayoutParams(dp(56), dp(48)));
        time = label("", 14);
        time.setTextColor(getColor(R.color.muted));
        time.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        time.setPadding(0, 0, dp(14), 0);
        // Auch dann da, wenn Einstellungen die Zeitleiste verdecken
        wind = winder("Vor- und zurückspulen");
        controls.addView(wind, new LinearLayout.LayoutParams(0, dp(48), 1));
        controls.addView(time, new LinearLayout.LayoutParams(-2, dp(48)));
        grow = icon(R.drawable.i_full, "Vollbild", () -> showFull(true));
        controls.addView(grow, new LinearLayout.LayoutParams(dp(64), dp(48)));
        edit.addView(controls);

        cards = new LinearLayout(this);
        cards.setPadding(dp(10), 0, dp(10), 0);
        card("Automatisch", "Die App schneidet zum Takt der Musik", R.drawable.i_beat, this::askBeat);
        card("Von Hand", "Du ordnest die Teile selbst", R.drawable.i_parts, this::takeOver);
        edit.addView(cards);
        timeline = new TimelineView(this);
        timeline.setListener(this);
        timeline.zoom(kit().getFloat("zoom", 0));
        edit.addView(timeline);

        renew = button("Lied oder Aufnahmen geändert: neu berechnen", v -> { if (project.plan != null && project.music != null) renew(); else askBeat(); });
        renew.setTextColor(getColor(R.color.accent));
        edit.addView(renew, new LinearLayout.LayoutParams(-1, -2));

        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        tools = new LinearLayout(this);
        tools.setGravity(Gravity.CENTER);
        scroll.addView(tools);
        toolScroll = scroll;
        edit.addView(scroll, new LinearLayout.LayoutParams(-1, dp(70)));
        panel = column();
        panel.setPadding(dp(18), 0, dp(18), dp(16));
        panelScroll = new ScrollView(this);
        panelScroll.addView(panel);
        panelScroll.setVisibility(View.GONE);
        panelHead = column();
        panelHead.setPadding(dp(18), 0, dp(18), 0);
        edit.addView(panelHead);
        edit.addView(panelScroll, new LinearLayout.LayoutParams(-1, dp(242)));

        next = new Button(this);
        next.setAllCaps(false);
        next.setTextSize(16);
        next.setTextColor(0xFF1B1D20);
        next.setBackgroundTintList(android.content.res.ColorStateList.valueOf(getColor(R.color.accent)));
        next.setOnClickListener(v -> forward());
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(-1, dp(56));
        wide.setMargins(dp(12), dp(2), dp(12), dp(8));
        edit.addView(next, wide);

        root.addView(view);
        root.addView(edit);

        fullBar = new LinearLayout(this);
        fullBar.setClickable(true); // daneben getippt soll sie nicht verschwinden
        fullBar.setGravity(Gravity.CENTER_VERTICAL);
        fullBar.setBackgroundColor(0x99000000);
        fullBar.setPadding(dp(8), dp(4), dp(8), dp(4));
        fullPlay = icon(R.drawable.i_play, "Abspielen", () -> { toggle(); showBar(); });
        fullBar.addView(fullPlay, new LinearLayout.LayoutParams(dp(56), dp(52)));
        fullSeek = winder("Stelle im Film");
        fullBar.addView(fullSeek, new LinearLayout.LayoutParams(0, dp(48), 1));
        fullTime = label("", 13);
        fullBar.addView(fullTime);
        fullBar.addView(icon(R.drawable.i_small, "Vollbild beenden", () -> showFull(false)), new LinearLayout.LayoutParams(dp(56), dp(52)));
        fullBar.setVisibility(View.GONE);
        FrameLayout all = new FrameLayout(this);
        all.addView(root);
        all.addView(fullBar, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        setContentView(all);
        orient(getResources().getConfiguration());
        refresh();
        checkFiles();
        Log.i("videoschnitt", "Aufgebaut in " + (SystemClock.uptimeMillis() - began) + " ms");
    }

    private android.widget.ImageButton icon(int image, String name, Runnable action) {
        android.widget.ImageButton b = new android.widget.ImageButton(this, null, android.R.attr.borderlessButtonStyle);
        b.setImageResource(image);
        b.setContentDescription(name);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    /** Leiste zum Spulen durch den ganzen Film. */
    private SeekBar winder(String name) {
        SeekBar b = new SeekBar(this);
        b.setContentDescription(name);
        b.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean byUser) {
                if (!byUser) return;
                go(value);
                if (full) showBar();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        return b;
    }

    // ---------- Vollbild ----------

    /** Der Film allein auf dem Bildschirm, breite Filme quer. */
    private void showFull(boolean on) {
        if (on == full || on && shown.clips.isEmpty()) return;
        full = on;
        turn();
        head.setVisibility(on ? View.GONE : View.VISIBLE);
        root.getChildAt(1).setVisibility(on ? View.GONE : View.VISIBLE);
        root.setBackgroundColor(on ? 0xFF000000 : getColor(R.color.surface));
        hideSystem();
        if (on) { showTime(); showBar(); }
        else { handler.removeCallbacks(hideBar); fullBar.setVisibility(View.GONE); refresh(); }
    }

    /** Breite Filme im Vollbild quer, hohe hochkant. */
    private void turn() {
        double ratio = Film.canvas(shown, raw);
        // Auf aufgeklappten Geraeten und Tablets dreht Android nicht mit, sondern zeigt die App dann verkleinert mit schwarzen Raendern
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        boolean large = getResources().getConfiguration().smallestScreenWidthDp >= 600 || Math.max(m.widthPixels, m.heightPixels) < 1.5 * Math.min(m.widthPixels, m.heightPixels);
        setRequestedOrientation(!full || ratio == 1 || large ? ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED : ratio > 1 ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE : ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
    }

    @SuppressWarnings("deprecation") // gilt so fuer alle Versionen ab Android 10
    private void hideSystem() {
        // Auch neben und hinter der Kamera, sonst bliebe dort ein schwarzer Streifen
        android.view.WindowManager.LayoutParams w = getWindow().getAttributes();
        int cutout = full ? android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES : android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT;
        if (w.layoutInDisplayCutoutMode != cutout) { w.layoutInDisplayCutoutMode = cutout; getWindow().setAttributes(w); }
        getWindow().getDecorView().setSystemUiVisibility(full ? View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY : 0);
    }

    @Override public void onWindowFocusChanged(boolean has) { super.onWindowFocusChanged(has); if (has && full) hideSystem(); }

    /** Zeigt die Leiste; beim Abspielen verschwindet sie nach kurzer Zeit von selbst. */
    private void showBar() {
        fullBar.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideBar);
        handler.postDelayed(hideBar, 3000);
    }

    private final Runnable hideBar = () -> { if (player != null && player.getPlayWhenReady()) fullBar.setVisibility(View.GONE); };

    private void card(String title, String about, int icon, Runnable action) {
        Button b = button("", v -> action.run());
        b.setText(twoLines(title, about));
        b.setContentDescription(title);
        b.setTextSize(16);
        b.setCompoundDrawablesRelativeWithIntrinsicBounds(0, icon, 0, 0);
        b.setCompoundDrawablePadding(dp(6));
        android.graphics.drawable.GradientDrawable back = new android.graphics.drawable.GradientDrawable();
        back.setColor(getColor(R.color.panel));
        back.setCornerRadius(dp(12));
        b.setBackground(back);
        b.setPadding(dp(10), dp(14), dp(10), dp(12));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
        p.setMargins(dp(5), dp(4), dp(5), dp(12));
        cards.addView(b, p);
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        orient(c);
        if (full) turn(); // vielleicht wurde das Geraet gerade auf- oder zugeklappt
    }

    /** Hochkant untereinander, im breiten Querformat nebeneinander. */
    private void orient(Configuration c) {
        boolean wide = c.screenWidthDp > c.screenHeightDp && c.screenHeightDp < 600;
        root.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        View view = root.getChildAt(0), edit = root.getChildAt(1);
        ((LinearLayout) edit).setGravity(Gravity.CENTER_VERTICAL);
        view.setLayoutParams(wide ? new LinearLayout.LayoutParams(0, -1, 1) : new LinearLayout.LayoutParams(-1, 0, 1));
        edit.setLayoutParams(wide ? new LinearLayout.LayoutParams(0, -1, 1) : new LinearLayout.LayoutParams(-1, -2));
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private TextView label(String text, int sp) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(getColor(R.color.text));
        t.setGravity(Gravity.CENTER_VERTICAL);
        return t;
    }

    private Button button(String text, View.OnClickListener l) {
        Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setMinWidth(dp(48));
        b.setMinimumWidth(dp(48));
        b.setMinHeight(dp(52));
        b.setPadding(dp(12), 0, dp(12), 0);
        b.setOnClickListener(l);
        return b;
    }

    // ---------- Zustand ----------

    private void bind(Project p) {
        project = p;
        shown = raw ? p.recordings() : p;
    }

    /** Einstellungen der Werkzeuge, fuer jedes Projekt getrennt. */
    private android.content.SharedPreferences kit() { return Projects.kit(this, Projects.current(this)); }
    private void keep(String key, int value) { kit().edit().putInt(key, value).apply(); }
    private int kept(String key, int otherwise) { return kit().getInt(key, otherwise); }

    /** Oeffnet das Projekt dort, wo zuletzt daran gearbeitet wurde. */
    private void restoreStep() {
        step = project.material.isEmpty() ? TAKES : Math.max(TAKES, Math.min(EXPORT, kept("schritt", project.clips.isEmpty() ? CUT : STYLE)));
        if (project.clips.isEmpty() && step > CUT) step = CUT;
        raw = step == TAKES;
        bind(project);
        places[0] = kept("stelle0", 0);
        places[1] = kept("stelle1", 0);
        position = Math.max(0, Math.min(places[raw ? 0 : 1], shown.durationMs() - 1));
    }

    /** Wechselt den Schritt; Aufnahmen und Film merken sich je ihre Stelle. */
    private void goTo(int to) {
        if (step == to) return;
        pause();
        closePanel();
        boolean other = raw != (to == TAKES);
        step = to;
        keep("schritt", to);
        markFrom = -1;
        aiming = false;
        if (other || to == EXPORT) { selected = -1; picked = null; }
        if (other) {
            places[raw ? 0 : 1] = position;
            raw = to == TAKES;
            bind(project);
            position = Math.max(0, Math.min(places[raw ? 0 : 1], shown.durationMs() - 1));
            quiet();
        }
        refresh();
        if (other) load();
    }

    /** Der grosse Knopf unten fuehrt immer zum naechsten sinnvollen Handgriff. */
    private void forward() {
        if (project.material.isEmpty() && project.clips.isEmpty()) { goTo(TAKES); chooseVideos(); }
        else if (step == TAKES) goTo(CUT);
        else if (project.clips.isEmpty()) goTo(CUT);
        else if (step == EXPORT) askExport();
        else goTo(step + 1);
    }

    /** Was die Kamera ueber das Bild verraet. */
    private static String origin(Project.Clip c) {
        if (c.camera.isEmpty()) return "Keine Kameradaten in der Datei. Ob sie schon stabilisiert oder entzerrt ist, lässt sich nicht feststellen.";
        return c.camera + ": von der Kamera " + (c.inCamera ? "stabilisiert" : "nicht stabilisiert") + (c.flat ? " und entzerrt" : c.ownLens ? ", Objektivdaten zum Entzerren vorhanden" : "") + ".";
    }

    private void guide(boolean settings) {
        boolean takes = !project.material.isEmpty(), film = !project.clips.isEmpty();
        boolean[] done = {takes, film, film && step > STYLE, false};
        for (int i = 0; i < 4; i++) {
            boolean on = i == step;
            steps[i].setText((done[i] && !on ? "✓ " : i + 1 + "  ") + STEPS[i]);
            steps[i].setTextColor(getColor(on ? R.color.accent : R.color.muted));
            steps[i].setBackgroundColor(getColor(on ? R.color.panel : R.color.surface));
            steps[i].setSelected(on);
        }
        String text;
        if (aiming) text = clip().inCamera || clip().motion || clip().fix ? "Schiebe das Video an die gewünschte Stelle und tippe im Bild auf den Punkt. Er gilt bis zum nächsten Punkt oder bis du ihn später loslässt." : "Schiebe das Video an die gewünschte Stelle und tippe im Bild auf den Punkt. Ohne Bewegungsdaten arbeitet die App nur mit dem Bild.";
        else if (markFrom >= 0) text = "Schiebe die Zeitleiste bis ans Ende des Bereichs. Wähle dann, ob er hinein muss, gesperrt ist oder den Film eröffnet.";
        else if (!takes && !film) text = "Wähle die Videos aus, aus denen dein Film werden soll.";
        else if (step == TAKES) text = picked instanceof Project.Mark ? "Ziehe an den Griffen, um die Markierung zu ändern." : selected >= 0 ? origin(clip()) : jolt != null ? about() : !jolts().isEmpty() ? "Orange und rote Zacken zeigen starke Erschütterungen. Tippe eine an oder springe mit „Erschütterungen“ von einer zur nächsten." : "Tippe eine Aufnahme an, um sie zu stabilisieren oder zu färben. Mit „Markieren“ legst du fest, was hinein muss. Beides ist freiwillig.";
        else if (!film) text = "Wie möchtest du schneiden?";
        else if (picked instanceof Project.Sound) text = "Ziehe die gelbe Linie für die ganze Lautstärke. Tippe darauf für einen Punkt und ziehe ihn. Die weissen Ecken blenden ein und aus.";
        else if (picked != null) text = "Halte und ziehe den Balken, um ihn zu verschieben, oder kürze ihn an den Griffen.";
        else if (step == CUT) text = selected >= 0 ? "Kürze den Clip an den Griffen. Geteilt wird an der weissen Linie." : "Tippe einen Clip an, um ihn zu bearbeiten.";
        else if (step == STYLE) text = selected >= 0 ? "Gestalte diesen Clip." : "Wähle ein Theme, ergänze Text und Ton oder tippe einen Clip an.";
        else text = "Schau dir den Film an, wähle das Format und erstelle ihn.";
        hint.setText(text);
        hint.setVisibility(settings ? View.GONE : View.VISIBLE);
        cards.setVisibility(step != TAKES && takes && !film ? View.VISIBLE : View.GONE);
        next.setText(!takes && !film ? "Videos auswählen" : step == EXPORT && film ? "Film erstellen" : step == TAKES || !film ? "Weiter zum Schnitt" : step == CUT ? "Weiter zum Gestalten" : "Weiter zum Export");
        next.setVisibility(settings || markFrom >= 0 || aiming || step == CUT && !film && takes ? View.GONE : View.VISIBLE);
    }

    /** Nach jeder Aenderung: speichern, Rueckgaengig merken, Vorschau neu bauen. */
    private void changed() {
        save();
        position = Math.max(0, Math.min(position, Math.max(0, shown.durationMs() - 1)));
        refresh();
        load();
        if (lost) checkFiles(); // vielleicht ist der Clip dazu gerade weggefallen
    }

    /** Der Schnitt entsteht gerade von Grund auf neu. */
    private boolean recut;

    private void save() {
        if (raw) { shown.format = project.format; shown.fill = project.fill; }
        String now = project.write();
        if (!now.equals(saved)) {
            try {
                Project before = Project.read(saved);
                int touched = project.follow(before);
                if (touched > 0) toast(touched == 1 ? "Ein Clip im Schnitt wurde angepasst" : touched + " Clips im Schnitt wurden angepasst");
                // Nach einem ganz neuen Schnitt gibt es die alten Szenen so nicht mehr, dann bleiben die Zeiten
                int carried = recut ? 0 : project.carry(before);
                if (carried > 0) Log.i("videoschnitt", "Mitgewandert " + carried);
                if (project.durationMs() < before.durationMs()) project.pullIn();
                now = project.write();
            } catch (org.json.JSONException e) { Log.w("videoschnitt", "Markierungen", e); }
            undo.push(saved);
            redo.clear();
            if (undo.size() > 60) undo.removeLast();
            saved = now;
            recut = false;
            if (!Project.save(this, now)) toast("Dein Projekt konnte nicht gespeichert werden. Ist der Speicher voll?");
        }
    }

    /** Rueckgaengig und Wiederholen: der jetzige Stand wandert auf den anderen Stapel. */
    private void travel(ArrayDeque<String> from, ArrayDeque<String> to) {
        if (from.isEmpty()) return;
        to.push(saved);
        saved = from.pop();
        try {
            Project back = Project.read(saved);
            // Rueckgaengig gilt dem Inhalt, nicht der Version
            back.version = project.version;
            back.versionName = project.versionName;
            saved = back.write();
            bind(back);
        } catch (org.json.JSONException e) { Log.w("videoschnitt", "Rueckgaengig", e); }
        if (!Project.save(this, saved)) toast("Dein Projekt konnte nicht gespeichert werden. Ist der Speicher voll?");
        selected = -1;
        picked = null;
        markFrom = -1;
        aiming &= !shown.clips.isEmpty();
        position = Math.min(position, Math.max(0, shown.durationMs() - 1));
        refresh();
        load();
        checkFiles();
    }

    private void refresh() {
        boolean some = !shown.clips.isEmpty();
        projectButton.setText(Projects.name(this, Projects.current(this)) + (project.version > 1 || !project.versionName.isEmpty() ? " · " + project.versionTitle() : "") + " ▾");
        if (selected >= shown.clips.size()) selected = -1;
        if (aiming && !shown.clips.isEmpty()) { selected = Math.max(0, shown.clipAt(position)); picked = null; } else aiming = false;
        if (picked != null && picked != project.music && !project.texts.contains(picked) && !project.sounds.contains(picked) && !project.marks.contains(picked)) picked = null;
        if (selected < 0 && picked == null) closePanel();
        boolean settings = panelScroll.getVisibility() == View.VISIBLE;
        timeline.setVisibility(some && !settings ? View.VISIBLE : View.GONE);
        frame.surface.setVisibility(some ? View.VISIBLE : View.INVISIBLE);
        if (!some) message.setText("");
        renew.setVisibility(!raw && project.stale && !settings && step != EXPORT ? View.VISIBLE : View.GONE);
        guide(settings);
        play.setEnabled(some);
        play.setAlpha(some ? 1 : 0.4f);
        wind.setEnabled(some);
        undoButton.setEnabled(!undo.isEmpty());
        undoButton.setAlpha(undo.isEmpty() ? 0.4f : 1);
        redoButton.setVisibility(redo.isEmpty() ? View.GONE : View.VISIBLE);
        if (jolt != null && (!raw || selected >= 0 || picked != null || markFrom >= 0 || aiming || chosen(jolts()) < 0)) jolt = null;
        timeline.shocks(step <= CUT, jolt);
        timeline.show(shown, selected, picked, markFrom, raw);
        timeline.setPosition(position);
        frame.requestLayout();
        showTime();

        frame.ring.invalidate();
        tools.removeAllViews();
        if (aiming) {
            Project.Clip c = clip();
            int now = c.pointAt(source());
            boolean holding = now >= 0 && c.points.get(now)[1] >= 0;
            if (holding && source() - c.points.get(now)[0] > 200) tool("Hier loslassen", R.drawable.i_clear, () -> { c.hold(now, source() - c.points.get(now)[0]); aimed(); });
            if (holding) tool("Dauer", R.drawable.i_beat, () -> askHold(c, now));
            if (now >= 0) tool("Sanft oder abrupt", R.drawable.i_steady, () -> askRamp(c.points.get(now)));
            if (now >= 0) tool(c.points.get(now)[1] >= 0 ? "Punkt löschen" : "Ende löschen", R.drawable.i_trash, () -> { c.points.remove(now); aimed(); });
            if (!c.points.isEmpty()) tool(c.centre ? "Am Ort halten" : "Zur Bildmitte", R.drawable.i_point, () -> { c.centre = !c.centre; keep("punkt.mitte", c.centre ? 1 : 0); aimed(); });
            if (jump(-1) >= 0) tool("Voriger Punkt", R.drawable.i_left, () -> go(jump(-1)));
            if (jump(1) >= 0) tool("Nächster Punkt", R.drawable.i_right, () -> go(jump(1)));
            tool("Beenden", R.drawable.i_ok, () -> { aiming = false; refresh(); });
        } else if (markFrom >= 0) {
            tool("Muss rein", R.drawable.i_ok, () -> mark(true));
            tool("Sperren", R.drawable.i_ban, () -> mark(false));
            tool("Startszene", R.drawable.i_play, () -> markWith(() -> shown.markOpening(Math.min(markFrom, position), Math.max(markFrom, position))));
            if (!project.marks.isEmpty()) tool("Freigeben", R.drawable.i_clear, () -> mark(null));
            tool("Hier beginnen", R.drawable.i_start, () -> { markFrom = position; refresh(); });
            tool("Beenden", R.drawable.i_left, () -> { markFrom = -1; refresh(); });
        } else if (picked instanceof Project.Mark) {
            Project.Mark m = (Project.Mark) picked;
            tool(m.wanted ? "Sperren" : "Muss rein", m.wanted ? R.drawable.i_ban : R.drawable.i_ok, () -> { m.wanted = !m.wanted; m.first = false; changed(); });
            tool(m.first ? "Keine Startszene" : "Als Startszene", R.drawable.i_play, () -> { project.open(m.first ? null : m); changed(); });
            tool("Markierung löschen", R.drawable.i_trash, () -> { project.marks.remove(m); picked = null; changed(); });
        } else if (raw) {
            if (jolt != null) {
                List<Jolt> all = jolts();
                Jolt now = all.get(chosen(all));
                Project.Mark ban = ban(now);
                if (all.size() > 1) tool("Vorige", R.drawable.i_left, () -> leap(-1));
                if (all.size() > 1) tool("Nächste", R.drawable.i_right, () -> leap(1));
                if (ban == null) tool("Diese sperren", R.drawable.i_ban, () -> banJolt(now)); else tool("Sperre ändern", R.drawable.i_edit, () -> onPick(ban));
                if (all.size() > 1) tool("Alle sperren", R.drawable.i_ban, this::banShocks);
                tool("Beenden", R.drawable.i_ok, () -> { jolt = null; refresh(); });
            } else if (selected >= 0) {
                tool("Stabilisieren", R.drawable.i_steady, this::openPanel);
                tool("Punkt festhalten", R.drawable.i_point, this::startAiming);
                tool("Filter", R.drawable.i_filter, () -> openTiles(this::fillFilters, true));
                tool("Farben", R.drawable.i_colour, () -> openTiles(this::fillColours, true));
                move();
                tool("Entfernen", R.drawable.i_trash, this::removeRecording);
            } else if (some) {
                tool("Video dazu", R.drawable.i_video, this::chooseVideos);
                tool("Markieren", R.drawable.i_mark, () -> { markFrom = position; refresh(); });
                if (!jolts().isEmpty()) tool("Erschütterungen", R.drawable.i_shock, () -> leap(0));
                if (shown.clips.size() > 1) tool("Reihenfolge", R.drawable.i_order, this::askOrder);
                tool("Format", R.drawable.i_format, this::askFormat);
            }
        } else if (picked instanceof Project.Text) {
            Project.Text t = (Project.Text) picked;
            tool("Bearbeiten", R.drawable.i_edit, this::openText);
            tool("Kopieren", R.drawable.i_copy, () -> {
                Project.Text c;
                try { c = Project.Text.read(t.write()); } catch (org.json.JSONException e) { return; }
                c.atMs = Math.min(shown.durationMs() - 200, t.atMs + t.durationMs);
                c.title = false;
                project.texts.add(c);
                picked = c;
                changed();
            });
            tool("Löschen", R.drawable.i_trash, () -> { project.texts.remove(t); picked = null; changed(); });
        } else if (picked != null) {
            Project.Sound s = (Project.Sound) picked;
            int point = timeline.point();
            if (point >= 0) tool("Punkt löschen", R.drawable.i_clear, () -> { if (point < s.levels.size()) s.levels.remove(point); timeline.forgetPoint(); onMoved(); });
            tool("Bearbeiten", R.drawable.i_edit, this::openSound);
            tool("Hier leiser", R.drawable.i_sound, () -> duck(s));
            if (!s.levels.isEmpty()) tool("Wieder gleich laut", R.drawable.i_sound, () -> { s.levels.clear(); timeline.forgetPoint(); onMoved(); });
            if (s == project.music && s.beats != null && s.beats.found()) tool("Schnittstellen", R.drawable.i_mark, () -> editCuts(() -> { }));
            if (s == project.music) tool("Anderes Lied", R.drawable.i_music, this::chooseMusic); else tool("Teilen", R.drawable.i_split, this::splitSound);
            tool("Löschen", R.drawable.i_trash, () -> { if (s == project.music) project.music = null; else project.sounds.remove(s); picked = null; changed(); });
        } else if (step == CUT) {
            if (selected >= 0) {
                tool("Teilen", R.drawable.i_split, this::split);
                tool("Tempo", R.drawable.i_speed, this::askSpeed);
                tool("Zur Aufnahme", R.drawable.i_video, this::toRecording);
                tool("Kopieren", R.drawable.i_copy, () -> { shown.clips.add(selected + 1, clip().copy()); selected++; changed(); });
                move();
                tool("Löschen", R.drawable.i_trash, () -> { shown.clips.remove(selected); selected = -1; changed(); });
            } else if (some) {
                tool("Musik", R.drawable.i_music, this::music);
                tool("Zum Takt schneiden", R.drawable.i_beat, this::askBeat);
                tool("Aufnahmen einfügen", R.drawable.i_parts, this::takeOver);
                tool("Zur Aufnahme", R.drawable.i_video, this::toRecording);
            }
        } else if (step == STYLE && some) {
            if (selected >= 0) {
                if (selected > 0) tool("Übergang", R.drawable.i_transition, () -> openTiles(this::fillTransitions, false));
                tool("Filter", R.drawable.i_filter, () -> openTiles(this::fillFilters, true));
                tool("Farben", R.drawable.i_colour, () -> openTiles(this::fillColours, true));
                tool("Stabilisieren", R.drawable.i_steady, this::openPanel);
                tool("Punkt festhalten", R.drawable.i_point, this::startAiming);
                tool("Lautstärke", R.drawable.i_sound, this::askVolume);
                tool("Ton ablösen", R.drawable.i_detach, this::detach);
                tool("Zur Aufnahme", R.drawable.i_video, this::toRecording);
            } else {
                tool("Theme", R.drawable.i_theme, () -> pickTheme(project.theme, t -> { useTheme(t); changed(); }));
                tool("Musik", R.drawable.i_music, this::music);
                tool("Text dazu", R.drawable.i_text, this::newText);
                tool("Ton dazu", R.drawable.i_sound, this::chooseSound);
                tool("Filmende", R.drawable.i_end, this::askEnd);
            }
        } else if (step == EXPORT && some) {
            tool("Format", R.drawable.i_format, this::askFormat);
            if (credited()) tool("Musiknachweis", R.drawable.i_credit, this::showCredit);
        }
        grow.setVisibility(some ? View.VISIBLE : View.GONE);
        toolScroll.setVisibility(settings || tools.getChildCount() == 0 ? View.GONE : View.VISIBLE);
    }

    private void move() {
        if (selected > 0) tool("Nach links", R.drawable.i_left, () -> swap(-1));
        if (selected < shown.clips.size() - 1) tool("Nach rechts", R.drawable.i_right, () -> swap(1));
    }

    private void music() { if (project.music == null) chooseMusic(); else { picked = project.music; refresh(); openSound(); } }

    private void tool(String name, int icon, Runnable action) {
        Button b = button(name, v -> action.run());
        b.setTextSize(12);
        b.setSingleLine();
        b.setCompoundDrawablesRelativeWithIntrinsicBounds(0, icon, 0, 0);
        b.setCompoundDrawablePadding(dp(3));
        b.setPadding(dp(11), dp(7), dp(11), dp(5));
        b.setMinWidth(dp(68));
        b.setMinimumWidth(dp(68));
        tools.addView(b, new LinearLayout.LayoutParams(-2, -1));
    }

    private Project.Clip clip() { return shown.clips.get(selected); }

    private interface Change { void apply(Project.Clip c); }

    private void each(boolean all, Change change) {
        if (all) for (Project.Clip c : shown.clips) change.apply(c);
        else change.apply(clip());
        changed();
    }

    // ---------- Punkt festhalten ----------

    /** Zeit im Original an der weissen Linie. */
    private double source() { Project.Clip c = clip(); return c.startMs + (position - shown.startOf(selected)) * (double) c.speed; }

    /** Springt vom Bild im Film zur selben Stelle unter den Aufnahmen; zurueck im Schnitt geht es dort weiter, wo man war. */
    private void toRecording() {
        int i = selected >= 0 ? selected : shown.clipAt(position);
        Project.Clip c = shown.clips.get(i);
        long from = shown.startOf(i), in = Math.max(0, Math.min(c.durationMs() - 1, position - from));
        long to = project.spot(c, c.startMs + in * (double) c.speed);
        if (to < 0) { toast("Diese Aufnahme ist nicht mehr unter den Aufnahmen"); return; }
        places[0] = to;
        goTo(TAKES);
        Log.i("videoschnitt", "Aufnahme bei " + to);
    }

    private void go(long ms) { onScrub(ms); timeline.setPosition(position); }

    private void startAiming() {
        long a = shown.startOf(selected), b = shown.startOf(selected + 1);
        if (position < a || position >= b) go(a);
        aiming = true;
        refresh();
    }

    /** Stelle des naechsten oder vorigen Punkts im gewaehlten Clip, sonst -1. */
    private long jump(int by) {
        Project.Clip c = clip();
        double now = source();
        for (int k = 0; k < c.points.size(); k++) {
            double t = c.points.get(by > 0 ? k : c.points.size() - 1 - k)[0];
            if (t < c.startMs || t > c.endMs || (by > 0 ? t <= now + 60 : t >= now - 60)) continue;
            return shown.startOf(selected) + Math.round((t - c.startMs) / c.speed);
        }
        return -1;
    }

    /** x und y im Film von -1 bis 1, y nach unten. */
    private void aimAt(float x, float y) {
        if (selected < 0) return;
        pause();
        Project.Clip c = clip();
        double ms = source(), aspect = Film.aspect(shown);
        double[] p;
        Steady s = raw ? Steadies.view(shown, c) : Steadies.get(shown, c);
        if (raw) { float[] wide = Film.whole(shown, c); x *= wide[0]; y *= wide[1]; }
        if (s != null) p = s.map(x * aspect, y, s.focal(ms) / Steadies.fov(shown, c), s.matrices(ms));
        else {
            // Ohne Stabilisierung ist das Bild nur gefuellt oder eingepasst
            double k = aspect / c.ratio;
            boolean wide = shown.fill ? k > 1 : k < 1;
            p = new double[] {0.5 + x / 2 * (wide ? 1 : k), 0.5 + y / 2 * (wide ? 1 / k : 1)};
        }
        if (p == null || p[0] < 0.01 || p[0] > 0.99 || p[1] < 0.01 || p[1] > 0.99) { toast("Dort ist kein Bild. Tippe auf eine Stelle im Video."); return; }
        if (c.points.isEmpty()) c.centre = kept("punkt.mitte", 0) == 1;
        double ramp = kept("punkt.schwenk", (int) Steady.RAMP);
        for (double[] old : c.points) if (Math.abs(old[0] - ms) < 150 && old[1] >= 0) ramp = old[3]; // wird ersetzt
        c.aim(ms, p[0], p[1], ramp);
        Log.i("videoschnitt", String.format(Locale.ROOT, "Punkt gesetzt bei %.0f ms: %.4f %.4f", ms, p[0], p[1]));
        c.fix = true; // ohne Objektivdaten bleibt das Bild dabei unverzerrt
        aimed();
    }

    private static final int[] RAMPS = {0, 100, 200, 300, 500, 700, 1000, 1500, 2000, 3000, 4000};

    /** Wie lange der Punkt festgehalten wird, in Sekunden des Films. */
    private void askHold(Project.Clip c, int index) {
        double start = c.points.get(index)[0], end = c.endMs, was = c.holds(index);
        for (int i = index + 1; i < c.points.size(); i++) if (c.points.get(i)[1] >= 0) { end = Math.min(end, c.points.get(i)[0]); break; }
        double film = (end - start) / c.speed;
        int step = film > 20_000 ? 500 : 100, most = (int) Math.floor((film - 100) / step);
        if (most < 3) { toast("Bis zum nächsten Punkt oder Clipende ist es dafür zu kurz"); return; }
        LinearLayout box = column();
        box.setPadding(dp(22), dp(8), dp(22), 0);
        int first = 200 / step + 1; // kuerzer waere nur ein Zucken
        SeekBar s = slider(box, most + 1 - first, was < 0 ? most + 1 - first : (int) Math.max(0, Math.min(most - first, Math.round(was / c.speed / step) - first)),
                i -> i + first > most ? "Bis zum nächsten Punkt oder Clipende" : String.format(Locale.GERMAN, "Festhalten: %.1f Sekunden", (i + first) * step / 1000.0));
        s.setContentDescription("Haltedauer");
        new AlertDialog.Builder(this).setTitle("Wie lange festhalten?").setView(box).setNegativeButton("Abbrechen", null).setPositiveButton("Übernehmen", (d, w) -> {
            int v = s.getProgress() + first;
            c.hold(index, v > most ? -1 : v * step * (double) c.speed);
            aimed();
        }).show();
    }

    /** Wie schnell das Bild zu diesem Punkt schwenkt oder beim Loslassen zurueck; neue Punkte uebernehmen die letzte Wahl. */
    private void askRamp(double[] point) {
        int now = 0;
        boolean leaving = point[1] < 0;
        while (now < RAMPS.length - 1 && RAMPS[now] < point[3]) now++;
        LinearLayout box = column();
        box.setPadding(dp(22), dp(8), dp(22), 0);
        SeekBar s = slider(box, RAMPS.length - 1, now, i -> RAMPS[i] == 0 ? leaving ? "Springt sofort zurück" : "Springt sofort zum Punkt"
                : (i < 3 ? "Abrupt" : i < 5 ? "Zügig" : i < 7 ? "Mittel" : i < 9 ? "Sanft" : "Sehr sanft") + String.format(Locale.GERMAN, ": %.1f Sekunden", RAMPS[i] / 1000.0));
        s.setContentDescription("Schwenk");
        new AlertDialog.Builder(this).setTitle(leaving ? "Schwenk beim Loslassen" : "Schwenk zu diesem Punkt").setView(box).setNegativeButton("Abbrechen", null).setPositiveButton("Übernehmen", (d, w) -> {
            point[3] = leaving ? Math.max(1, RAMPS[s.getProgress()]) : RAMPS[s.getProgress()];
            if (!leaving) keep("punkt.schwenk", RAMPS[s.getProgress()]);
            aimed();
        }).show();
    }

    /** Punkte haben sich geaendert; sie gelten fuer jeden Clip aus demselben Video. */
    private void aimed() {
        Project.Clip c = clip();
        for (List<Project.Clip> l : java.util.Arrays.asList(project.clips, project.material)) for (Project.Clip m : l) if (m != c && m.uri.equals(c.uri)) copySteady(c, m);
        changed();
    }

    /** Beim Schieben und Abspielen: Marke nachfuehren und die Werkzeuge an die Stelle anpassen. */
    private void followAim() {
        frame.ring.invalidate();
        if (selected < 0) return;
        String now = shown.clipAt(position) + "/" + clip().pointAt(source()) + "/" + (jump(-1) >= 0) + (jump(1) >= 0) + (clip().pointAt(source() - 200) == clip().pointAt(source()));
        if (now.equals(aimState)) return;
        aimState = now;
        refresh();
    }

    private String aimState = "";

    /** Ort des Punkts im Film von -1 bis 1 oder null. */
    private float[] spot() {
        if (selected < 0 || selected >= shown.clips.size()) return null;
        Project.Clip c = clip();
        Steady s = Steadies.get(shown, c);
        double ms = source();
        double[] p = s == null ? null : s.aimed(ms, s.focal(ms) * 100 / c.fov);
        if (p == null) return null;
        float[] wide = raw ? Film.whole(shown, c) : new float[] {1, 1};
        return new float[] {(float) (p[0] / Film.aspect(shown) / wide[0]), (float) p[1] / wide[1]};
    }

    private void showTime() {
        String text = clock(position) + " / " + clock(shown.durationMs());
        time.setText(text);
        wind.setMax((int) shown.durationMs());
        wind.setProgress((int) position);
        if (!full) return;
        fullTime.setText(text);
        fullSeek.setMax((int) shown.durationMs());
        fullSeek.setProgress((int) position);
    }

    static String clock(long ms) { return String.format(Locale.GERMAN, "%d:%02d,%d", ms / 60000, ms / 1000 % 60, ms / 100 % 10); }

    private boolean lost; // eine Datei des Films fehlt

    /** Nimmt Meldungen der Vorschau zurueck; der Hinweis auf fehlende Dateien bleibt. */
    private void quiet() { message.setText(lost ? "Mindestens eine Datei dieses Films wurde gelöscht oder verschoben." : ""); }

    private void checkFiles() {
        List<String> uris = new ArrayList<>();
        for (Project.Clip c : project.clips) uris.add(c.uri);
        for (Project.Clip c : project.material) uris.add(c.uri);
        if (project.music != null) uris.add(project.music.uri);
        for (Project.Sound x : project.sounds) uris.add(x.uri);
        lost = false;
        Project asked = project;
        worker.execute(() -> {
            for (String u : new java.util.LinkedHashSet<>(uris)) if (!Media.readable(this, u)) {
                handler.post(() -> { if (isDestroyed() || asked != project) return; lost = true; quiet(); });
                return;
            }
        });
    }

    // ---------- Vorschau ----------

    /** Lieder, deren genaue Fassung schon einmal neu angelegt wurde; klappt es nicht, soll es dabei bleiben. */
    private final java.util.Set<String> tuned = new java.util.HashSet<>();
    private boolean held; // Laden bis nach dem Export aufgeschoben

    /** Gibt die Vorschau und ihre Decoder frei. Erst vergessen, dann freigeben: Dauert das zu lange, meldet der Player dabei noch einen Fehler. */
    private void drop() {
        CompositionPlayer old = player;
        player = null;
        if (old != null) try { old.release(); } catch (RuntimeException e) { Log.w("videoschnitt", "Freigeben", e); }
        playing(false);
    }

    private void playing(boolean on) {
        for (android.widget.ImageButton b : new android.widget.ImageButton[] {play, fullPlay}) {
            b.setImageResource(on ? R.drawable.i_pause : R.drawable.i_play);
            b.setContentDescription(on ? "Pause" : "Abspielen");
        }
        if (full && !on) fullBar.setVisibility(View.VISIBLE);
    }

    private void load() {
        // Waehrend des Exports keine Vorschau, sie naehme ihm die Decoder weg
        held = ExportService.state == ExportService.RUNNING;
        if (!visible || held) return;
        if (shown.clips.isEmpty()) {
            drop();
            return;
        }
        if (Steadies.missing(shown)) {
            if (preparing) return; // danach wird ohnehin neu geladen
            String[] problem = {null};
            Project now;
            try { now = Project.read(shown.write()); } catch (org.json.JSONException e) { throw new IllegalStateException(e); }
            Runnable done = () -> {
                if (problem[0] != null) toast(problem[0]);
                load();
            };
            if (panelScroll.getVisibility() != View.VISIBLE && !Steadies.stored(this, shown)) {
                quiet();
                work("Stabilisierung wird berechnet", (percent, stop) -> problem[0] = Steadies.prepare(this, now, percent, stop::get), done);
                return;
            }
            // Beim Verstellen der Regler ohne Dialog, das alte Bild bleibt solange stehen
            preparing = true;
            pause();
            worker.execute(() -> {
                problem[0] = Steadies.prepare(this, now, p -> { }, this::isDestroyed);
                runOnUiThread(() -> { preparing = false; if (!isDestroyed()) done.run(); });
            });
            return;
        }
        if (!raw && project.music != null && project.music.beats != null && project.music.beats.found()) {
            // Android raeumt den Zwischenspeicher gelegentlich leer; ohne die genaue Fassung saesse das Lied nicht mehr auf dem Takt
            String song = project.music.uri;
            if (Pcm.get(song) != null) Pcm.touch(song);
            else if (preparing) return;
            else if (tuned.add(song)) {
                preparing = true;
                pause();
                message.setText("Lied wird vorbereitet …");
                worker.execute(() -> {
                    Media.restore(this, song, this::isDestroyed);
                    runOnUiThread(() -> { preparing = false; if (!isDestroyed()) load(); });
                });
                return;
            }
        }
        List<Tail> tails = Film.tails(shown, 720, false);
        int missing = Tail.missing(tails);
        if (missing > 0) {
            if (preparing) return;
            // Wenige gehen schnell nebenbei, viele zeigen ihren Fortschritt
            if (missing > 3 && panelScroll.getVisibility() != View.VISIBLE) {
                work(PASSING, (percent, stop) -> Tail.prepare(this, tails, percent, stop::get), () -> { if (Tail.again(tails)) drop(); load(); });
                return;
            }
            preparing = true;
            pause();
            worker.execute(() -> {
                Tail.prepare(this, tails, p -> { }, this::isDestroyed);
                // Manche Geraete haben fuer Vorschau und Lesen zugleich nicht genug Decoder: dann ohne Vorschau noch einmal
                runOnUiThread(() -> { preparing = false; if (isDestroyed()) return; if (Tail.again(tails)) drop(); load(); });
            });
            return;
        }
        if (player != null && instant != colouring) drop();
        if (player == null) {
            instant = colouring;
            player = new CompositionPlayer.Builder(getApplicationContext()).setMediaSourceFactory(Film.sources(getApplicationContext())).experimentalSetEnableReplayableCache(instant)
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true).build();
            player.setVideoSurfaceView(frame.surface);
            CompositionPlayer mine = player;
            player.addListener(new Player.Listener() {
                @Override public void onPlayerError(PlaybackException e) {
                    if (player != mine) return;
                    Log.e("videoschnitt", "Vorschau", e);
                    message.setText("Vorschau nicht möglich (" + e.getErrorCodeName() + "). Der Export kann trotzdem klappen.");
                    drop();
                    // Einmal von vorn versuchen, etwa wenn ein Decoder gerade noch belegt war
                    if (!failed && visible) { failed = true; handler.postDelayed(MainActivity.this::load, 600); }
                }
                @Override public void onPlayWhenReadyChanged(boolean on, int reason) { buttons(); }
                @Override public void onPlaybackStateChanged(int state) {
                    buttons();
                    if (state == Player.STATE_READY) { failed = false; Log.i("videoschnitt", "Vorschau bereit " + shown.clips.size() + " Clips"); }
                }
            });
        }
        try {
            player.setPlayWhenReady(false);
            live = selected >= 0 ? clip() : null;
            Log.i("videoschnitt", "Vorschau laedt");
            player.setComposition(Film.build(shown, 720, 60, false, raw, overview && panelScroll.getVisibility() == View.VISIBLE && selected >= 0 ? 1.7f : 1, live), still());
            player.prepare();
            quiet();
            if (playNext) player.play();
            playNext = false;
            retried = false;
        } catch (RuntimeException e) {
            Log.e("videoschnitt", "Vorschau", e);
            // Der Player verkraftet einen Wechsel mitten im Laden nicht immer; dann hilft ein frischer
            drop();
            if (!retried) { retried = true; load(); return; }
            retried = false;
            message.setText("Vorschau nicht möglich.");
        }
    }

    private void buttons() {
        boolean on = player != null && player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_ENDED;
        playing(on);
        frame.setKeepScreenOn(on);
        handler.removeCallbacks(tick);
        movedAt = SystemClock.uptimeMillis();
        if (on) handler.post(tick);
    }

    /** Wann und wo der Film zuletzt weiterlief, und wie oft er seither neu angestossen wurde. */
    private long movedAt, movedTo;
    private int pushed;

    /** Der Player bleibt kurz vor dem Filmende manchmal stehen, obwohl er meldet, dass er spielt. Dann hilft ein Sprung an dieselbe Stelle, sonst ein neuer Anlauf. */
    private boolean freed(long at) {
        long now = SystemClock.uptimeMillis();
        if (at == movedTo && player.getPlaybackState() == Player.STATE_BUFFERING) {
            // Nach vielen Spruengen wird der Player manchmal nie mehr bereit; nach angemessener Zeit mit einem frischen weiter
            if (now - movedAt < 5000 + 4000L * pushed) return false;
            if (++pushed > 3) { pushed = 0; player.pause(); return true; }
            Log.w("videoschnitt", "Wiedergabe kommt nicht in Gang bei " + at + ", Anlauf " + pushed);
            movedAt = now;
            position = at;
            playNext = true;
            drop();
            load();
            return true;
        }
        if (at != movedTo || !player.isPlaying()) {
            if (at > movedTo) pushed = 0;
            movedTo = at;
            movedAt = now;
            return false;
        }
        if (now - movedAt < 1200) return false;
        Log.w("videoschnitt", "Wiedergabe haengt bei " + at + ", Anlauf " + (pushed + 1));
        movedAt = now;
        if (++pushed > 4) { pushed = 0; player.pause(); return true; }
        if (pushed % 2 == 1) { player.seekTo(at); return false; }
        position = Math.max(0, at - 250);
        playNext = true;
        drop();
        load();
        return true;
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (player == null) return;
            if (!scrubbing) {
                long at = player.getCurrentPosition();
                if (freed(at)) return;
                position = Math.min(at, shown.durationMs());
                timeline.setPosition(position);
                showTime();
                if (aiming) followAim();
                if (position >= shown.durationMs()) { player.pause(); return; } // der Player liefe sonst noch etwas weiter
            }
            handler.postDelayed(this, 40);
        }
    };

    private void toggle() {
        if (player == null) load();
        if (player == null) return;
        if (player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_ENDED) { player.pause(); return; }
        if (position >= shown.durationMs() - 100) { position = 0; player.seekTo(0); }
        if (hearing != null) hearing.stop();
        player.play();
        buttons();
    }

    private void pause() { if (player != null) player.pause(); }

    /** Stelle, deren Bild zu zeigen ist: hinter dem Beginn des letzten Bilds kaeme keines mehr. */
    private long still() { return Math.max(0, Math.min(position, shown.durationMs() - 70)); }

    private final Runnable seek = () -> {
        scrubbing = false;
        // Am Anschlag der Zeitleiste bleibt die Stelle gleich; viele Spruenge dorthin kurz hintereinander koennen den Player aufhaengen
        if (player != null && player.getCurrentPosition() != still()) player.seekTo(still());
    };

    @Override public void onScrub(long ms) {
        pause();
        position = Math.max(0, Math.min(ms, shown.durationMs() - 1));
        showTime();
        if (aiming) followAim();
        if (!scrubbing) { scrubbing = true; handler.postDelayed(seek, 80); } // hoechstens alle 80 ms springen
    }

    @Override public void onSelect(int index) { if (step == EXPORT || aiming) return; selected = index; picked = null; jolt = null; refresh(); }

    @Override public void onPick(Object item) { if (step == EXPORT || aiming) return; picked = item; selected = -1; refresh(); }

    @Override public void onMoved() {
        pause();
        changed();
        if (picked instanceof Project.Sound) shape((Project.Sound) picked);
    }

    @Override public void onPointed() { refresh(); }

    @Override public void onShocks() { if (raw) refresh(); }

    /** Eine starke Erschuetterung an ihrer Stelle im Film. */
    private static final class Jolt {
        final Project.Clip clip;
        final int[] spot;
        final long at;
        Jolt(Project.Clip clip, int[] spot, long at) { this.clip = clip; this.spot = spot; this.at = at; }
    }

    /** Die gewaehlte Erschuetterung oder null; gewaehlt wird durch Antippen oder Springen. */
    private int[] jolt;

    /** Alle starken Erschuetterungen der gezeigten Aufnahmen, der Reihe nach. */
    private List<Jolt> jolts() {
        List<Jolt> out = new ArrayList<>();
        long at = 0;
        for (Project.Clip c : shown.clips) {
            for (int[] r : Shocks.get(this, c, this::onShocks)) {
                if (r[1] <= c.startMs || r[0] >= c.endMs) continue;
                out.add(new Jolt(c, r, at + Math.round((Math.max(r[0], c.startMs) - c.startMs) / (double) c.speed)));
            }
            at += c.durationMs();
        }
        return out;
    }

    /** Platz der gewaehlten Erschuetterung in der Liste oder -1. */
    private int chosen(List<Jolt> all) {
        for (int i = 0; i < all.size(); i++) if (all.get(i).spot == jolt) return i;
        return -1;
    }

    @Override public void onShock(Project.Clip clip, int[] spot) {
        if (aiming) return;
        List<Jolt> all = jolts();
        for (int i = 0; i < all.size(); i++) if (all.get(i).spot == spot) choose(all, i);
    }

    private void choose(List<Jolt> all, int i) {
        selected = -1;
        picked = null;
        jolt = all.get(i).spot;
        timeline.halt();
        go(all.get(i).at);
        Log.i("videoschnitt", "Erschuetterung gewaehlt " + (i + 1) + " von " + all.size());
        refresh();
    }

    /** Springt zur naechsten (1) oder vorigen (-1) ab der weissen Linie, am Ende geht es von vorn los. 0: die naechste, auch wenn die Linie schon darauf steht. */
    private void leap(int by) {
        List<Jolt> all = jolts();
        if (all.isEmpty()) return;
        int i = by < 0 ? all.size() - 1 : 0;
        if (by < 0) { while (i >= 0 && all.get(i).at >= position - 100) i--; if (i < 0) i = all.size() - 1; }
        else { while (i < all.size() && all.get(i).at <= position + (by > 0 ? 100 : -100)) i++; if (i == all.size()) i = 0; }
        choose(all, i);
    }

    private String about() {
        List<Jolt> all = jolts();
        int i = chosen(all);
        if (i < 0) return "";
        Jolt j = all.get(i);
        return (all.size() > 1 ? "Erschütterung " + (i + 1) + " von " + all.size() : "Erschütterung") + (j.spot[2] >= Shock.FIERCE ? ", sehr stark" : ", stark")
                + (ban(j) != null ? ". Sie ist gesperrt und kommt nicht in den Film." : ". Sie ist nicht gesperrt.");
    }

    /** Die Sperre, die diese Erschuetterung ganz abdeckt, oder null. */
    private Project.Mark ban(Jolt j) {
        for (Project.Mark m : project.marks) if (!m.wanted && m.uri.equals(j.clip.uri) && m.from <= j.spot[0] && m.to >= j.spot[1]) return m;
        return null;
    }

    private void banJolt(Jolt j) {
        if (project.ban(j.clip, java.util.Collections.singletonList(j.spot)) == 0) { toast("Diese Stelle muss hinein. Ändere zuerst die Markierung."); return; }
        changed();
        Log.i("videoschnitt", "Erschuetterung gesperrt");
    }

    private void banShocks() {
        int n = 0;
        for (Project.Clip c : project.material) n += project.ban(c, Shocks.get(this, c, this::onShocks));
        if (n == 0) { toast("Alle Erschütterungen sind schon gesperrt oder müssen hinein"); return; }
        changed();
        Log.i("videoschnitt", "Erschuetterungen gesperrt " + n);
        toast(n == 1 ? "Eine Erschütterung gesperrt" : n + " Erschütterungen gesperrt");
    }

    private void shape(Project.Sound s) {
        StringBuilder points = new StringBuilder();
        for (double[] p : s.levels) points.append(' ').append(Math.round(p[0])).append('=').append(Math.round(p[1]));
        Log.i("videoschnitt", "Verlauf " + s.volume + " ein " + s.fadeIn + " aus " + s.fadeOut + ":" + points);
    }

    /** Senkt den gewaehlten Ton ab der weissen Linie fuer einen Moment ab, etwa damit man das Original hoert. */
    private void duck(Project.Sound s) {
        long length = s.durationMs < 0 ? s.length(shown.durationMs()) : s.durationMs;
        if (position < s.atMs || position > s.atMs + length - 200) { toast("Schiebe die weisse Linie an die Stelle, an der es leiser werden soll"); return; }
        Curve.duck(s.levels, position - s.atMs, length);
        timeline.forgetPoint();
        onMoved();
    }

    @Override public void onTrimmed(long ms) { pause(); position = ms; changed(); }

    @Override protected void onStart() {
        super.onStart();
        visible = true;
        Downloads.listen(queue);
        showQueue();
        int ready = Downloads.unseen();
        if (ready > 0) { toast(ready == 1 ? "Ein Sound ist inzwischen in der Sammlung" : ready + " Sounds sind inzwischen in der Sammlung"); if (libraryView != null) libraryView.run(); }
        load();
        handler.post(watchExport);
    }

    @Override protected void onStop() {
        visible = false;
        Downloads.listen(null);
        places[raw ? 0 : 1] = position;
        kit().edit().putInt("stelle0", (int) places[0]).putInt("stelle1", (int) places[1]).putFloat("zoom", timeline.zoom()).apply();
        handler.removeCallbacksAndMessages(null);
        scrubbing = false;
        silence();
        drop();
        super.onStop();
    }

    /** Ein Tippen irgendwo haelt die ausrollende Zeitleiste an, sonst verschoebe sie die Stelle nach einem Wechsel oder beim Abspielen weiter. */
    @Override public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) timeline.halt();
        return super.dispatchTouchEvent(e);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        // Waehrend eine Dateiauswahl offen ist, darf Android die App beenden
        state.putString("saving", saving);
        state.putInt("collecting", collecting);
        state.putBoolean("thenBeat", thenBeat);
    }

    @Override public void onBackPressed() {
        if (full) showFull(false);
        else if (panelScroll.getVisibility() == View.VISIBLE) { closePanel(); refresh(); }
        else if (aiming) { aiming = false; refresh(); }
        else if (selected >= 0 || picked != null || markFrom >= 0 || jolt != null) { selected = -1; picked = null; markFrom = -1; jolt = null; refresh(); }
        else super.onBackPressed();
    }

    @Override protected void onDestroy() { worker.shutdownNow(); super.onDestroy(); }

    // ---------- Dateien ----------

    /** Galerie mit Vorschau oder Dateien, etwa von der Speicherkarte. */
    private void chooseVideos() {
        pause();
        LinearLayout box = column();
        box.setPadding(dp(14), dp(8), dp(14), 0);
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Videos auswählen").setView(box).setNegativeButton("Abbrechen", null).create();
        String[][] ways = {{"Galerie", "Mit Vorschau. Tippe alle gewünschten Videos an, langes Drücken spielt eines ab."}, {"Dateien", "Zum Beispiel von der SD-Karte. Für mehrere Videos das erste lange drücken."}};
        for (int i = 0; i < ways.length; i++) {
            boolean gallery = i == 0;
            Button b = button("", v -> { d.dismiss(); if (gallery) gallery(); else pick(PICK_VIDEO); });
            b.setText(twoLines(ways[i][0], ways[i][1]));
            b.setContentDescription(ways[i][0]);
            b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            box.addView(b);
        }
        d.show();
    }

    /** Die Bildauswahl von Android; wo es sie nicht gibt, die Dateiauswahl. Mehr als 100 auf einmal erlaubt Android nicht. */
    private void gallery() {
        Intent i = new Intent("android.provider.action.PICK_IMAGES").setType("video/*").putExtra("android.provider.extra.PICK_IMAGES_MAX", 100);
        try { startActivityForResult(i, PICK_VIDEO); } catch (ActivityNotFoundException | SecurityException e) { pick(PICK_VIDEO); }
    }

    private void pick(int what) {
        pause();
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(what == PICK_VIDEO ? "video/*" : "audio/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, what == PICK_VIDEO || what == PICK_LIBRARY);
        if (what == PICK_SOUND) i.setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"audio/*", "video/*"});
        if (what == PICK_LUT || what == PICK_PROJECT) i.setType("*/*");
        try { startActivityForResult(i, what); } catch (ActivityNotFoundException e) { toast("Keine Dateiauswahl gefunden"); }
    }

    @Override protected void onActivityResult(int request, int code, Intent data) {
        if (code != RESULT_OK || data == null) return;
        List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
        else if (data.getData() != null) uris.add(data.getData());
        if (uris.isEmpty()) return;
        if (request == PICK_LUT) { addLut(uris.get(0)); return; }
        if (request == PICK_PROJECT) { openFile(uris.get(0)); return; }
        if (request == PICK_LIBRARY) { collect(uris); return; }
        if (request == SAVE_PROJECT) { writeFile(uris.get(0)); return; }
        for (Uri u : uris) {
            try { getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
            catch (SecurityException e) { Log.w("videoschnitt", "Berechtigung nicht dauerhaft", e); }
        }
        if (request == PICK_MUSIC) { addMusic(uris.get(0)); return; }
        if (request == PICK_SOUND) { addSound(uris.get(0)); return; }
        int twice = 0;
        for (int i = uris.size() - 1; i >= 0; i--) for (Project.Clip m : project.material) if (m.uri.equals(uris.get(i).toString())) { uris.remove(i); twice++; break; }
        for (int i = uris.size() - 1; i >= 0; i--) if (uris.indexOf(uris.get(i)) < i) { uris.remove(i); twice++; }
        if (twice > 0) toast(twice == 1 ? "Eine Aufnahme ist schon dabei" : twice + " Aufnahmen sind schon dabei");
        if (uris.isEmpty()) return;
        List<Project.Clip> added = new ArrayList<>();
        int[] bad = {0};
        work("Videos werden gelesen", (percent, stop) -> {
            for (Uri u : uris) {
                try { added.add(Media.clip(this, u)); } catch (IOException | RuntimeException e) { Log.w("videoschnitt", "Video", e); bad[0]++; }
                percent.accept(100 * (added.size() + bad[0]) / uris.size());
            }
            if (added.size() > 1) {
                List<Project.Clip> order = Media.byTime(this, added);
                added.clear();
                added.addAll(order);
                StringBuilder lengths = new StringBuilder();
                for (Project.Clip c : added) lengths.append(' ').append(c.sourceMs);
                Log.i("videoschnitt", "Nach Zeit eingefuegt" + lengths);
            }
        }, () -> {
            if (bad[0] > 0) toast(bad[0] == 1 ? "Eine Datei konnte nicht gelesen werden" : bad[0] + " Dateien konnten nicht gelesen werden");
            if (added.isEmpty()) return;
            Log.i("videoschnitt", "Aufnahmen gelesen: " + added.size());
            int steady = 0;
            markFrom = -1;
            for (Project.Clip c : added) {
                if (!c.motion || c.inCamera) continue;
                c.lens = getPreferences(MODE_PRIVATE).getString("lens " + c.camera, "");
                if (c.lens.isEmpty() && !c.ownLens) continue;
                c.fix = true;
                c.smooth = kept("ruhe.glatt", c.smooth); c.horizon = kept("ruhe.horizont", 0); c.straight = kept("ruhe.gerade", 100); c.zoomMode = kept("ruhe.zoom", 0);
                c.mostZoom = kept("ruhe.grenze", 190); c.fov = kept("ruhe.feld", 100); c.edge = kept("ruhe.rand", 0);
                steady++;
            }
            for (Project.Clip c : project.clips) if (c.auto) project.stale = true;
            boolean first = project.material.isEmpty() && project.clips.isEmpty();
            if (steady > 0) toast("Bewegungsdaten gefunden, Stabilisierung ist eingeschaltet");
            if (!raw) goTo(TAKES);
            long at = shown.durationMs();
            shown.clips.addAll(added);
            position = at;
            if (!first) { changed(); return; }
            // Das Format steht am Anfang fest; erst danach rechnet die Stabilisierung, sonst taete sie es zweimal
            save();
            refresh();
            askFormat();
        });
    }

    private void addMusic(Uri uri) { addMusic(uri, null, ""); }

    /** name und credit: bekannte Angaben zum Lied; name null: aus der Datei. */
    private void addMusic(Uri uri, String name, String credit) {
        Project.Sound[] found = {null};
        work("Takt wird gesucht", (percent, stop) -> {
            found[0] = Media.sound(this, uri);
            if (found[0].sourceMs < 1000) throw new IOException("Das Lied ist zu kurz");
            if (name != null) { found[0].name = name; found[0].credit = credit; }
            found[0].beats = Media.beats(this, found[0].uri, percent, stop::get);
        }, () -> {
            Project.Sound old = project.music;
            if (old != null) { found[0].volume = old.volume; found[0].fadeIn = old.fadeIn; found[0].fadeOut = old.fadeOut; }
            project.music = found[0];
            // Der Schnitt liegt noch auf dem Takt des alten Lieds
            for (Project.Clip c : project.clips) if (c.auto && found[0].beats.found()) project.stale = true;
            selected = -1;
            picked = null;
            changed();
            Beats b = found[0].beats;
            Log.i("videoschnitt", "Takt " + (b.found() ? Math.round(b.bpm) : 0));
            if (thenBeat && b.found()) handler.post(this::askBeat);
            thenBeat = false;
            toast(b.found() ? "Takt gefunden: " + Math.round(b.bpm) + " Schläge pro Minute" : "In diesem Stück ist kein Takt zu erkennen");
        });
    }

    private void addSound(Uri uri) { addSound(uri, null, ""); }

    private void addSound(Uri uri, String name, String credit) {
        Project.Sound[] found = {null};
        work("Ton wird gelesen", (percent, stop) -> found[0] = Media.sound(this, uri), () -> {
            Project.Sound x = found[0];
            if (name != null) { x.name = name; x.credit = credit; }
            x.atMs = Math.min(position, Math.max(0, shown.durationMs() - 500));
            x.durationMs = x.sourceMs;
            x.volume = kept("ton.laut", 100);
            x.fadeIn = kept("ton.ein", 0);
            x.fadeOut = kept("ton.aus", 300);
            project.sounds.add(x);
            selected = -1;
            picked = x;
            changed();
        });
    }

    private interface Job { void run(IntConsumer percent, AtomicBoolean stop) throws IOException; }

    private static final String PASSING = "Übergänge werden vorbereitet";

    private void work(String title, Job job, Runnable done) {
        pause();
        // Die Vorschau gibt ihre Decoder frei, sie kommen sonst der Analyse in die Quere
        drop();
        AtomicBoolean stop = new AtomicBoolean();
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setPadding(dp(24), dp(16), dp(24), dp(8));
        AlertDialog d = new AlertDialog.Builder(this).setTitle(title).setView(bar).setCancelable(false).setNegativeButton("Abbrechen", (x, w) -> {
            stop.set(true);
            // Falls die Arbeit festhaengt, machen neue Auftraege auf einem frischen Faden weiter
            worker.shutdownNow();
            worker = Executors.newSingleThreadExecutor();
            preparing = false; // was noch wartete, kommt nicht mehr dran
            if (title.equals(PASSING)) Tail.skip(Film.tails(shown, 720, false));
            if (!Steadies.missing(shown)) load();
        }).show();
        if (d.getWindow() != null) d.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        worker.execute(() -> {
            Exception failed = null;
            try { job.run(p -> bar.post(() -> bar.setProgress(p)), stop); } catch (IOException | RuntimeException e) { failed = e; Log.w("videoschnitt", title, e); }
            Exception problem = failed;
            runOnUiThread(() -> {
                if (isDestroyed() || stop.get()) return;
                d.dismiss();
                if (problem != null) toast("Das hat nicht geklappt" + (problem.getMessage() == null ? "" : ": " + problem.getMessage())); else done.run();
                if (player == null && !Steadies.missing(shown)) load();
            });
        });
    }

    private Toast told;

    /** Eine neue Meldung loest die vorige ab, sonst stauten sie sich. */
    private void toast(String text) {
        if (told != null) told.cancel();
        told = Toast.makeText(this, text, Toast.LENGTH_LONG);
        told.show();
    }

    // ---------- Clip bearbeiten ----------

    private void split() {
        long inside = position - shown.startOf(selected);
        Project.Clip c = clip();
        if (inside < 200 || inside > c.durationMs() - 200) { toast("Schiebe die weisse Linie an die Stelle im Clip, an der geteilt werden soll"); return; }
        Project.Clip second = c.copy();
        c.endMs = second.startMs = c.startMs + Math.round(inside * (double) c.speed);
        second.transition = Project.CUT;
        shown.clips.add(++selected, second);
        changed();
    }

    /** Liste aller Aufnahmen: am Griff ziehen, mit den Pfeilen verschieben oder nach Namen ordnen. */
    private void askOrder() {
        pause();
        LinearLayout box = column();
        box.setPadding(dp(16), dp(4), dp(8), 0);
        TextView hint = label("Ziehe eine Aufnahme am Griff an ihren Platz oder nimm die Pfeile. Oder lass alle ordnen:", 13);
        hint.setPadding(dp(6), 0, 0, dp(6));
        box.addView(hint);
        LinearLayout sorts = new LinearLayout(this);
        box.addView(sorts);
        LinearLayout rows = column();
        box.addView(rows);
        java.util.concurrent.ExecutorService loader = Executors.newSingleThreadExecutor();
        java.util.concurrent.ExecutorService clock = Executors.newSingleThreadExecutor(); // wartet nicht auf die Vorschaubilder
        for (Project.Clip c : shown.clips) rows.addView(orderRow(c, rows, loader), new LinearLayout.LayoutParams(-1, dp(60)));
        Button names = button("Nach Dateinamen", v -> {
            List<View> all = new ArrayList<>();
            for (int i = 0; i < rows.getChildCount(); i++) all.add(rows.getChildAt(i));
            all.sort((a, b) -> Project.natural(((Project.Clip) a.getTag()).name, ((Project.Clip) b.getTag()).name));
            rows.removeAllViews();
            for (View r : all) rows.addView(r);
        });
        Button[] time = {null};
        time[0] = button("Nach Aufnahmezeit", v -> {
            v.setEnabled(false);
            List<Project.Clip> all = new ArrayList<>();
            for (int i = 0; i < rows.getChildCount(); i++) all.add((Project.Clip) rows.getChildAt(i).getTag());
            clock.execute(() -> {
                List<Project.Clip> order = Media.byTime(this, all);
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    v.setEnabled(true);
                    List<View> views = new ArrayList<>();
                    for (Project.Clip c : order) for (int i = 0; i < rows.getChildCount(); i++) if (rows.getChildAt(i).getTag() == c) views.add(rows.getChildAt(i));
                    rows.removeAllViews();
                    for (View r : views) rows.addView(r);
                });
            });
        });
        for (Button b : new Button[] {time[0], names}) { b.setTextColor(getColor(R.color.accent)); sorts.addView(b, new LinearLayout.LayoutParams(0, -2, 1)); }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        new AlertDialog.Builder(this).setTitle("Reihenfolge der Aufnahmen").setView(scroll).setNegativeButton("Abbrechen", null).setPositiveButton("Übernehmen", (d, w) -> {
            List<Project.Clip> now = new ArrayList<>();
            for (int i = 0; i < rows.getChildCount(); i++) now.add((Project.Clip) rows.getChildAt(i).getTag());
            if (now.equals(shown.clips)) return;
            shown.clips.clear();
            shown.clips.addAll(now);
            selected = -1;
            position = 0;
            changed();
            StringBuilder order = new StringBuilder();
            for (Project.Clip c : now) order.append(' ').append(c.name.replace(' ', '_'));
            Log.i("videoschnitt", "Reihenfolge" + order);
        }).setOnDismissListener(d -> { loader.shutdownNow(); clock.shutdownNow(); }).show();
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility") // fuer Bedienungshilfen gibt es die Pfeile
    private View orderRow(Project.Clip c, LinearLayout rows, java.util.concurrent.ExecutorService loader) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setTag(c);
        android.widget.ImageView picture = new android.widget.ImageView(this);
        picture.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        picture.setBackgroundColor(getColor(R.color.panel));
        row.addView(picture, new LinearLayout.LayoutParams(dp(72), dp(44)));
        loader.execute(() -> {
            android.graphics.Bitmap b;
            try (android.media.MediaMetadataRetriever r = Media.open(this, Uri.parse(c.uri))) { b = Media.frame(r, Math.min(1000, c.sourceMs / 2), 240, 240); }
            catch (IOException | RuntimeException e) { Log.w("videoschnitt", "Vorschaubild", e); return; }
            runOnUiThread(() -> { if (b != null) picture.setImageBitmap(b); });
        });
        TextView name = label(c.name + "\n" + clock(c.durationMs()).replaceAll(",.*", ""), 13);
        name.setMaxLines(3);
        name.setPadding(dp(8), 0, dp(4), 0);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        for (int by : new int[] {-1, 1}) {
            Button b = button(by < 0 ? "▲" : "▼", v -> {
                int to = rows.indexOfChild(row) + by;
                if (to < 0 || to >= rows.getChildCount()) return;
                rows.removeView(row);
                rows.addView(row, to);
            });
            b.setContentDescription(c.name + (by < 0 ? " nach oben" : " nach unten"));
            b.setMinWidth(dp(40));
            b.setMinimumWidth(dp(40));
            b.setPadding(0, 0, 0, 0);
            row.addView(b, new LinearLayout.LayoutParams(dp(40), dp(48)));
        }
        TextView grip = label("≡", 26);
        grip.setGravity(Gravity.CENTER);
        grip.setContentDescription(c.name + " ziehen");
        row.addView(grip, new LinearLayout.LayoutParams(dp(44), dp(52)));
        float[] from = {0};
        grip.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                    from[0] = e.getRawY();
                    row.setBackgroundColor(getColor(R.color.panel));
                    row.setElevation(dp(6));
                    return true;
                case android.view.MotionEvent.ACTION_MOVE:
                    float d = e.getRawY() - from[0];
                    int now = rows.indexOfChild(row), high = row.getHeight();
                    // Ueber die halbe Nachbarzeile hinweg: mit ihr tauschen. Bewegt wird die Nachbarzeile, damit der Finger diese hier behaelt
                    while (d > high * 0.5f && now < rows.getChildCount() - 1) { View o = rows.getChildAt(now + 1); rows.removeView(o); rows.addView(o, now); now++; from[0] += high; d -= high; }
                    while (d < -high * 0.5f && now > 0) { View o = rows.getChildAt(now - 1); rows.removeView(o); rows.addView(o, now); now--; from[0] -= high; d += high; }
                    row.setTranslationY(d);
                    return true;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    row.setTranslationY(0);
                    row.setElevation(0);
                    row.setBackground(null);
                    return true;
                default: return false;
            }
        });
        return row;
    }

    private void swap(int by) {
        Project.Clip c = shown.clips.remove(selected);
        selected += by;
        shown.clips.add(selected, c);
        position = shown.startOf(selected);
        changed();
    }

    private void askSpeed() {
        String[] names = new String[SPEEDS.length];
        int now = 3;
        for (int i = 0; i < SPEEDS.length; i++) {
            names[i] = TimelineView.speedLabel(SPEEDS[i]) + (SPEEDS[i] < 1 ? "  Zeitlupe" : SPEEDS[i] > 1 ? "  schneller" : "  normal");
            if (SPEEDS[i] == clip().speed) now = i;
        }
        // Noch unveraenderte Clips bekommen das zuletzt benutzte Tempo vorgeschlagen
        if (clip().speed == 1) now = kept("tempo.wahl", now);
        LinearLayout box = column();
        box.setPadding(dp(22), dp(8), dp(22), 0);
        RadioGroup speed = radios(names, now);
        box.addView(speed);
        long inside = position - shown.startOf(selected);
        long rest = Math.round((clip().durationMs() - inside) * (double) clip().speed);
        CheckBox part = check(box, "Nur ein Stück ab der weissen Linie");
        part.setChecked(kept("tempo.stueck", 0) == 1 && inside >= 0 && rest >= 500);
        LinearLayout span = column();
        int most = (int) Math.max(1, Math.min(60, rest / 500));
        SeekBar length = slider(span, most - 1, Math.min(most, kept("tempo.laenge", 4)) - 1, i -> String.format(Locale.GERMAN, "Länge im Original: %.1f Sekunden", (i + 1) / 2f));
        span.setVisibility(part.isChecked() ? View.VISIBLE : View.GONE);
        box.addView(span);
        part.setOnCheckedChangeListener((b, on) -> span.setVisibility(on ? View.VISIBLE : View.GONE));
        if (inside < 0 || rest < 500) part.setEnabled(false);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("Tempo").setView(scroll).setNegativeButton("Abbrechen", null)
                .setOnDismissListener(d -> { keep("tempo.wahl", speed.getCheckedRadioButtonId()); keep("tempo.stueck", part.isChecked() ? 1 : 0); keep("tempo.laenge", length.getProgress() + 1); })
                .setPositiveButton("Übernehmen", (d, w) -> {
                    float s = SPEEDS[speed.getCheckedRadioButtonId()];
                    if (part.isChecked()) speedPart(inside, (length.getProgress() + 1) * 500L, s); else each(false, c -> c.speed = s);
                });
        if (shown.clips.size() > 1) b.setNeutralButton("Für alle Clips", (d, w) -> { float s = SPEEDS[speed.getCheckedRadioButtonId()]; each(true, c -> c.speed = s); });
        b.show();
    }

    /** Trennt das Stueck heraus und aendert nur dessen Tempo; die Bilder laufen ohne Sprung weiter. */
    private void speedPart(long inside, long length, float speed) {
        Project.Clip c = clip();
        long from = c.startMs + Math.round(inside * (double) c.speed), to = Math.min(c.endMs, from + length);
        if (from - c.startMs < 200) from = c.startMs;
        if (c.endMs - to < 200) to = c.endMs;
        if (from > c.startMs) {
            Project.Clip rest = c.copy();
            rest.startMs = c.endMs = from;
            rest.transition = Project.CUT;
            shown.clips.add(++selected, rest);
            c = rest;
        }
        if (to < c.endMs) {
            Project.Clip rest = c.copy();
            rest.startMs = c.endMs = to;
            rest.transition = Project.CUT;
            shown.clips.add(selected + 1, rest);
        }
        c.speed = speed;
        changed();
    }

    // ---------- Filter und Uebergaenge ----------

    private String tileKey = "";
    private android.graphics.Bitmap tileAfter;
    private android.graphics.Bitmap[][] tileMoves;

    /** Holt je ein Bild vom Ende des vorigen und vom Anfang dieses Clips und zeigt damit die Auswahl. */
    private void openTiles(Runnable fill, boolean colours) {
        show(fill);
        refresh();
        colouring = colours;
        if (live != clip() || instant != colours) load(); // die Regler sollen schon beim ersten Ziehen wirken
        tileImages(selected, () -> { if (panelFill == fill) fillPanel(); });
    }

    private void tileImages(int index, Runnable done) {
        if (shown.clips.isEmpty()) return;
        Project.Clip b = shown.clips.get(Math.max(0, Math.min(index, shown.clips.size() - 1))), a = index > 0 ? shown.clips.get(index - 1) : b;
        String key = a.uri + a.endMs + "|" + b.uri + b.startMs;
        if (key.equals(tileKey)) { done.run(); return; }
        long endA = Math.max(a.startMs, a.endMs - 300), startB = Math.min(b.endMs, b.startMs + 500);
        String uriA = a.uri, uriB = b.uri;
        worker.execute(() -> {
            android.graphics.Bitmap x = null, y = null;
            try (android.media.MediaMetadataRetriever m = Media.open(this, Uri.parse(uriA))) { x = Media.frame(m, endA, 320, 320); } catch (IOException e) { Log.w("videoschnitt", "Vorschaubild", e); }
            try (android.media.MediaMetadataRetriever m = Media.open(this, Uri.parse(uriB))) { y = Media.frame(m, startB, 320, 320); } catch (IOException e) { Log.w("videoschnitt", "Vorschaubild", e); }
            android.graphics.Bitmap after = y;
            android.graphics.Bitmap[][] moves = null;
            if (x != null && y != null) try { moves = TransitionEffect.previews(x, y, 192, 108, Project.TRANSITIONS.length); }
            catch (androidx.media3.common.VideoFrameProcessingException | RuntimeException e) { Log.w("videoschnitt", "Vorschau der Übergänge", e); }
            android.graphics.Bitmap[][] ready = moves;
            Log.i("videoschnitt", "Kacheln bereit " + (ready == null ? 0 : ready.length - EndingEffect.NAMES.length));
            runOnUiThread(() -> { if (isDestroyed()) return; tileMoves = ready; tileAfter = after; tileKey = key; done.run(); });
        });
    }

    /** Eine Reihe von Kacheln mit Namen darunter. */
    private void tiles(String[] names, int now, boolean moving, IntConsumer done) {
        if (!moving) shrink();
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        View current = null;
        for (int i = 0; i < names.length; i++) {
            int index = i;
            LinearLayout one = column();
            one.setPadding(0, 0, dp(8), 0);
            one.addView(new EffectTile(this, moving || small == null ? tileAfter : look(i), moving && tileMoves != null ? new android.graphics.Bitmap[][] {tileMoves[i]} : null, i == now));
            TextView name = label(names[i], 13);
            name.setGravity(Gravity.CENTER);
            name.setWidth(dp(112));
            name.setLines(2);
            if (i == now) { name.setTextColor(getColor(R.color.accent)); current = one; }
            one.addView(name);
            one.setContentDescription(names[i]);
            one.setOnClickListener(v -> done.accept(index));
            row.addView(one);
        }
        scroll.addView(row);
        panel.addView(scroll);
        View target = current;
        if (target != null) scroll.post(() -> scroll.scrollTo(Math.max(0, target.getLeft() - dp(60)), 0));
    }

    private int[] small;
    private int smallWidth;

    /** Kleines Bild des Clips, auf dem Kacheln und Automatik rechnen. */
    private void shrink() {
        small = null;
        if (tileAfter == null) return;
        int h = Math.max(1, 200 * tileAfter.getHeight() / tileAfter.getWidth());
        android.graphics.Bitmap b = android.graphics.Bitmap.createScaledBitmap(tileAfter, smallWidth = 200, h, true);
        small = new int[200 * h];
        b.getPixels(small, 0, 200, 0, 0, 200, h);
    }

    /** Der Clip mit seinen eigenen Farben und diesem Filter. */
    private android.graphics.Bitmap look(int filter) {
        Grade g = clip().grade.copy();
        if (filter != g.look) g.mix = 100;
        g.look = filter;
        return android.graphics.Bitmap.createBitmap(g.picture(small, Luts.get(this, g.lut)), smallWidth, small.length / smallWidth, android.graphics.Bitmap.Config.ARGB_8888);
    }

    private void fillFilters() {
        if (selected < 0) return;
        Grade g = clip().grade;
        head("Filter");
        tiles(Grade.LOOKS, g.look, false, i -> { if (i != g.look) g.mix = 100; g.look = i; recoloured(); });
        if (g.look != 0) tune("Stärke des Filters", 0, 100, 5, g.mix, v -> v + " %", v -> g.mix = v);
        coloursForAll();
    }

    // ---------- Farben ----------

    private static final String[] PARTS = {"Licht", "Farbe", "Tönung", "Einzelfarben", "Effekte", "LUT"};
    private int part, tone;
    /** Clip, dessen Farben die Vorschau gerade ohne Neuladen uebernimmt. */
    private Project.Clip live;

    private void fillColours() {
        if (selected < 0) return;
        Grade g = clip().grade;
        head("Farben");
        chips(PARTS, part, i -> { part = i; fillPanel(); panelScroll.scrollTo(0, 0); });
        if (part == 0) {
            tune(g, "Belichtung", Grade.EXPOSURE);
            tune(g, "Kontrast", Grade.CONTRAST);
            tune(g, "Lichter", Grade.HIGHLIGHTS);
            tune(g, "Schatten", Grade.SHADOWS);
            tune(g, "Weiss", Grade.WHITE);
            tune(g, "Schwarz", Grade.BLACK);
        } else if (part == 1) {
            tune(g, "Temperatur", Grade.TEMPERATURE);
            tune(g, "Grün bis Magenta", Grade.TINT);
            tune(g, "Sättigung", Grade.SATURATION);
            tune(g, "Dynamik", Grade.VIBRANCE);
            panel.addView(label("Dynamik verstärkt vor allem blasse Farben und schont kräftige.", 13));
        } else if (part == 2) {
            hue(g, "Farbton der Schatten", Grade.SHADOW_HUE);
            tune("Schatten tönen", 0, 100, 5, g.values[Grade.SHADOW_COLOUR], v -> v == 0 ? "aus" : v + " %", v -> g.values[Grade.SHADOW_COLOUR] = v);
            hue(g, "Farbton der Lichter", Grade.LIGHT_HUE);
            tune("Lichter tönen", 0, 100, 5, g.values[Grade.LIGHT_COLOUR], v -> v == 0 ? "aus" : v + " %", v -> g.values[Grade.LIGHT_COLOUR] = v);
        } else if (part == 3) {
            chips(Grade.TONES, tone, i -> { tone = i; fillPanel(); });
            String[] names = {"Farbton", "Sättigung", "Helligkeit"};
            for (int i = 0; i < 3; i++) {
                int at = 3 * tone + i;
                tune(Grade.TONES[tone] + ": " + names[i], -100, 100, 5, g.tones[at], MainActivity::signed, v -> g.tones[at] = v);
            }
        } else if (part == 4) {
            tune("Schärfe", 0, 100, 5, g.values[Grade.SHARPNESS], v -> v == 0 ? "aus" : v + " %", v -> g.values[Grade.SHARPNESS] = v);
            tune(g, "Klarheit", Grade.CLARITY);
            tune(g, "Dunkler Rand", Grade.VIGNETTE);
            tune("Filmkorn", 0, 100, 5, g.values[Grade.GRAIN], v -> v == 0 ? "aus" : v + " %", v -> g.values[Grade.GRAIN] = v);
            if (raw) panel.addView(label("Den dunklen Rand siehst du erst im Schritt Gestalten.", 13));
        } else {
            String[] have = Luts.names(this), names = new String[have.length + 1];
            names[0] = "keine";
            int now = 0;
            for (int i = 0; i < have.length; i++) { names[i + 1] = have[i]; if (have[i].equals(g.lut)) now = i + 1; }
            int current = now;
            Button choose = button("LUT: " + names[now], v -> new AlertDialog.Builder(this).setTitle("LUT").setSingleChoiceItems(names, current, (d, i) -> { d.dismiss(); g.lut = i == 0 ? "" : names[i]; recoloured(); }).setNegativeButton("Abbrechen", null).show());
            choose.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            choose.setPadding(0, 0, 0, 0);
            panel.addView(choose);
            if (now > 0) tune("Stärke der LUT", 0, 100, 5, g.lutMix, v -> v + " %", v -> g.lutMix = v);
            panel.addView(button("LUT laden (.cube)", v -> pick(PICK_LUT)));
            panel.addView(label("Für flache Aufnahmen wie D-Log M bietet der Kamerahersteller passende LUTs an. Sie wirkt vor allen anderen Reglern.", 13));
        }
        android.widget.Switch old = new android.widget.Switch(this);
        old.setText("Vorher zeigen");
        old.setTextSize(15);
        old.setMinHeight(dp(48));
        old.setChecked(GradeEffect.before);
        old.setOnCheckedChangeListener((b, on) -> { GradeEffect.before = on; load(); });
        panel.addView(old, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout foot = new LinearLayout(this);
        foot.addView(button("Automatisch", v -> {
            shrink();
            if (small == null) { toast("Das Bild wird noch gelesen"); return; }
            g.automatic(small, Luts.get(this, g.lut));
            recoloured();
        }));
        foot.addView(button("Zurücksetzen", v -> { Grade fresh = new Grade(); fresh.look = g.look; fresh.mix = g.mix; g.set(fresh); recoloured(); }));
        panel.addView(foot);
        coloursForAll();
    }

    private static String signed(int v) { return v > 0 ? "+" + v : "" + v; }

    private void coloursForAll() {
        if (shown.clips.size() < 2) return;
        panel.addView(button("Farben für alle Clips übernehmen", v -> {
            for (Project.Clip c : shown.clips) if (c != clip()) c.grade.set(clip().grade);
            for (Project.Clip m : raw ? project.clips : project.material) for (Project.Clip c : shown.clips) if (m.uri.equals(c.uri)) { m.grade.set(clip().grade); break; }
            live = null; // die anderen Clips brauchen den Schritt jetzt auch
            recoloured();
            toast("Filter und Farben gelten für alle Clips");
        }));
    }

    private void tune(Grade g, String name, int index) { tune(name, -100, 100, 5, g.values[index], MainActivity::signed, v -> g.values[index] = v); }

    private void hue(Grade g, String name, int index) {
        tune(name, 0, 355, 5, g.values[index], v -> Grade.TONES[(v + 30) / 60 % 6] + ", " + v + "°", v -> g.values[index] = v);
    }

    /** Regler, der schon beim Ziehen wirkt. */
    private void tune(String name, int min, int max, int step, int value, IntFunction<String> text, IntConsumer done) {
        dial(name, min, max, step, value, text, done);
        SeekBar s = (SeekBar) panel.getChildAt(panel.getChildCount() - 1);
        TextView t = (TextView) panel.getChildAt(panel.getChildCount() - 2);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean user) {
                t.setText(name + ": " + text.apply(min + p * step));
                if (!user) return;
                done.accept(min + p * step);
                redraw();
            }
            @Override public void onStartTrackingTouch(SeekBar b) { handler.removeCallbacks(clean); }
            @Override public void onStopTrackingTouch(SeekBar b) { done.accept(min + b.getProgress() * step); dragged = true; recoloured(); }
        });
    }

    private void chips(String[] names, int now, IntConsumer done) {
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        View[] current = {null};
        for (int i = 0; i < names.length; i++) {
            int index = i;
            TextView t = label(names[i], 14);
            t.setPadding(dp(14), 0, dp(14), 0);
            t.setGravity(Gravity.CENTER);
            android.graphics.drawable.GradientDrawable back = new android.graphics.drawable.GradientDrawable();
            back.setCornerRadius(dp(18));
            back.setColor(i == now ? getColor(R.color.accent) : 0x22FFFFFF);
            t.setBackground(back);
            if (i == now) { t.setTextColor(0xFF1B1D20); current[0] = t; }
            t.setOnClickListener(v -> done.accept(index));
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-2, dp(40));
            l.setMargins(0, dp(4), dp(8), dp(4));
            row.addView(t, l);
        }
        scroll.addView(row);
        panel.addView(scroll);
        scroll.post(() -> { if (current[0] != null) scroll.scrollTo(Math.max(0, current[0].getLeft() - dp(80)), 0); });
    }

    /** Farben oder Filter sind offen; der Player haelt dann das letzte Bild bereit, um es mit neuen Werten zu zeichnen. */
    private boolean colouring, instant;

    private final Runnable again = () -> {
        if (player == null || player.isPlaying()) return;
        if (instant) player.experimentalRedrawLastFrame(); else player.seekTo(still());
    };

    private boolean dragged;
    private final Runnable clean = () -> { if (player != null && !player.isPlaying()) load(); };

    /** Zeichnet das stehende Bild mit den neuen Werten; beim Abspielen kommt das naechste ohnehin. */
    private void redraw() {
        if (handler.hasCallbacks(again)) return;
        handler.postDelayed(again, 40);
    }

    /** Farben sind fertig eingestellt: sichern, auf denselben Ursprung uebertragen und nur wenn noetig neu laden. */
    private void recoloured() {
        Project.Clip c = clip();
        // So behaelt auch ein neu berechneter Taktschnitt die Farben
        for (Project.Clip m : raw ? project.clips : project.material) if (m.uri.equals(c.uri)) m.grade.set(c.grade);
        save();
        refresh();
        // Beim Ziehen stimmt das Bild schon; das einmalige Laden danach stellt sicher, dass auch der letzte Wert zu sehen ist
        handler.removeCallbacks(clean);
        if (dragged && live == c && player != null) handler.postDelayed(clean, 700); else load();
        dragged = false;
        fillPanel();
    }

    private void addLut(Uri uri) {
        String[] got = {null, null};
        work("LUT wird gelesen", (percent, stop) -> {
            try { got[0] = Luts.add(this, uri); } catch (IOException e) { Log.w("videoschnitt", "LUT", e); got[1] = e.getMessage(); }
        }, () -> {
            if (got[0] == null) { toast(got[1] == null ? "Diese Datei ist nicht lesbar" : got[1]); return; }
            Log.i("videoschnitt", "LUT geladen " + got[0]);
            if (selected < 0) return;
            clip().grade.lut = got[0];
            clip().grade.lutMix = 100;
            if (panelFill == null) { part = 5; openTiles(this::fillColours, true); }
            recoloured();
        });
    }

    private void fillTransitions() {
        if (selected < 1) return;
        head("Übergang am Anfang des Clips");
        tiles(Project.TRANSITIONS, clip().transition, true, i -> { clip().transition = i; position = Math.max(0, shown.startOf(selected) - 900); playNext = true; settle(); });
        panel.addView(button("Nochmals abspielen", v -> { position = Math.max(0, shown.startOf(selected) - 900); playNext = true; load(); }));
        panel.addView(button("Für alle Schnitte übernehmen", v -> { int i = clip().transition; for (int k = 1; k < shown.clips.size(); k++) shown.clips.get(k).transition = i; settle(); toast("Übergang gilt für alle Schnitte"); }));
    }

    // ---------- Stabilisieren ----------

    private void openPanel() {
        Project.Clip c = clip();
        if (!c.fix && (c.ownLens || !c.lens.isEmpty()) && !c.inCamera) c.fix = true;
        long a = shown.startOf(selected), b = shown.startOf(selected + 1);
        if (position < a || position >= b) position = a;
        overview = false;
        show(this::fillSteady);
        changed();
    }

    private void show(Runnable fill) {
        panelFill = fill;
        panelScroll.setVisibility(View.VISIBLE);
        fillPanel();
        panelScroll.scrollTo(0, 0);
    }

    private void fillPanel() {
        if (panelFill == null) return;
        if (hearing != null) hearing.stop();
        int scroll = panelScroll.getScrollY();
        panel.removeAllViews();
        panelHead.removeAllViews();
        panelFill.run();
        panelScroll.post(() -> panelScroll.scrollTo(0, scroll));
    }

    private void head(String title) {
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(label(title, 16), new LinearLayout.LayoutParams(0, dp(48), 1));
        Button close = button("Fertig", v -> { closePanel(); refresh(); });
        close.setTextColor(getColor(R.color.accent));
        head.addView(close);
        panelHead.addView(head);
    }

    private void closePanel() {
        if (panelScroll.getVisibility() != View.VISIBLE) return;
        if (hearing != null) hearing.stop();
        panelScroll.setVisibility(View.GONE);
        panelFill = null;
        panel.removeAllViews();
        panelHead.removeAllViews();
        GradeEffect.before = false;
        if (colouring) { colouring = false; load(); }
        if (overview) { overview = false; load(); }
    }

    /** Der Horizont, die Glaettung und alles Weitere wirken sofort in der Vorschau darueber. */
    private void fillSteady() {
        Project.Clip c = clip();
        head("Stabilisieren und entzerren");
        if (c.flat) panel.addView(label("Die Kamera hat das Bild schon entzerrt. Wähle ein Objektiv mit „Linear“ im Namen.", 13));
        panel.addView(label(c.camera.isEmpty() ? "Dieses Video enthält keine Bewegungsdaten. Die Verzerrung lässt sich trotzdem herausrechnen."
                : c.inCamera ? c.camera + ". Die Kamera hat dieses Video schon selbst stabilisiert. Schalte das in der Kamera aus, wenn die App es übernehmen soll."
                : c.motion ? c.camera + ", Bewegungsdaten gefunden" : c.camera + ", keine Bewegungsdaten im Video", 13));
        toggle("Eingeschaltet", c.fix, on -> {
            if (on && c.lens.isEmpty() && !c.ownLens) { pickLens(c, name -> { setLens(c, name); c.fix = true; settle(); }); fillPanel(); return; }
            c.fix = on;
            settle();
        });
        Button lens = button("Objektiv: " + (!c.lens.isEmpty() ? c.lens : c.ownLens ? "laut Kamera" : "bitte wählen"), v -> pickLens(c, name -> { setLens(c, name); c.fix = true; settle(); }));
        lens.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        lens.setPadding(0, 0, 0, 0);
        panel.addView(lens);
        if (c.fix) {
            if (!raw) toggle("Abgeschnittenen Rand zeigen", overview, on -> { overview = on; load(); });
            if (c.motion) {
                dial("Glättung", 0, 100, 5, c.smooth, v -> v == 0 ? "aus" : v + " %", v -> c.smooth = v);
                if (c.upright) dial("Horizont waagrecht halten", 0, 100, 10, c.horizon, v -> v == 0 ? "aus" : v + " %", v -> c.horizon = v);
                pickOne("Zoom", Steadies.ZOOMS, c.zoomMode, i -> c.zoomMode = i);
                if (c.zoomMode != Steady.NONE) dial("Stärkster Zoom", 110, 300, 10, c.mostZoom, v -> v + " %", v -> c.mostZoom = v);
            }
            dial("Sichtfeld", 50, 200, 5, c.fov, v -> v + " %" + (v > 100 ? ", mit Rändern" : ""), v -> c.fov = v);
            pickOne("Ränder", Steadies.EDGES, c.edge, i -> c.edge = i);
            dial("Verzerrung herausrechnen", 0, 100, 10, c.straight, v -> v == 0 ? "aus" : v + " %", v -> c.straight = v);
            if (c.motion) {
                toggle("Sensor-Auslesezeit laut Kamera", c.readout < 0, on -> { c.readout = on ? -1 : 120; fillPanel(); settle(); });
                if (c.readout >= 0) dial("Rolling Shutter", 0, 300, 5, c.readout, v -> String.format(Locale.GERMAN, "%.1f ms", v / 10f), v -> c.readout = v);
                dial("Zeitversatz der Bewegungsdaten", -100, 100, 1, c.offset, v -> v + " ms", v -> c.offset = v);
            }
        }
        LinearLayout foot = new LinearLayout(this);
        foot.addView(button("Zurücksetzen", v -> {
            Project.Clip fresh = new Project.Clip();
            fresh.lens = c.lens;
            fresh.centre = c.centre;
            copySteady(fresh, c);
            c.fix = true;
            settle();
        }));
        if (shown.clips.size() > 1) foot.addView(button("Für alle Clips übernehmen", v -> {
            int n = 0;
            for (Project.Clip x : shown.clips) if (x != c && fits(c, x)) { copySteady(c, x); n++; }
            for (Project.Clip x : raw ? project.clips : project.material) if (fits(c, x)) copySteady(c, x);
            toast(n == 0 ? "Kein anderer Clip stammt von derselben Kamera" : n + (n == 1 ? " Clip angepasst" : " Clips angepasst"));
            settle();
        }));
        panel.addView(foot);
    }

    private static boolean fits(Project.Clip a, Project.Clip b) { return a.uri.equals(b.uri) || a.camera.equals(b.camera) && Math.abs(a.ratio - b.ratio) < 0.05 && (b.ownLens || !a.lens.isEmpty()); }

    private static void copySteady(Project.Clip a, Project.Clip b) {
        b.fix = a.fix; b.smooth = a.smooth; b.horizon = a.horizon; b.straight = a.straight; b.zoomMode = a.zoomMode; b.mostZoom = a.mostZoom;
        b.centre = a.centre;
        if (a.uri != null && a.uri.equals(b.uri)) b.points = a.copyPoints();
        b.fov = a.fov; b.edge = a.edge; b.readout = a.readout; b.offset = a.offset; b.lens = a.lens;
    }

    private void setLens(Project.Clip c, String name) {
        c.lens = name;
        getPreferences(MODE_PRIVATE).edit().putString("lens " + c.camera, name).apply();
    }

    /** Einstellung uebernehmen; sie gilt auch, wenn aus demselben Video spaeter zum Takt geschnitten wird. */
    private void settle() {
        if (picked instanceof Project.Text) {
            Project.Text t = (Project.Text) picked;
            kit().edit().putInt("text.theme", t.themed ? 1 : 0).putInt("text.bewegung", t.effect).putInt("text.schrift", t.font).putInt("text.farbe", t.colour)
                    .putInt("text.groesse", t.size).putInt("text.platz", t.place).putInt("text.tempo", t.pace).putInt("text.klang", t.clatter).putInt("text.maschine", t.machine)
                    .putInt("text.dauer", t.effect == Project.Text.TYPE ? kept("text.dauer", 3000) : (int) t.durationMs).apply();
        } else if (picked instanceof Project.Sound && picked != project.music) {
            Project.Sound x = (Project.Sound) picked;
            kit().edit().putInt("ton.laut", x.volume).putInt("ton.ein", x.fadeIn).putInt("ton.aus", x.fadeOut).apply();
        } else if (picked == null && selected >= 0 && panelFill != null && clip().fix) {
            Project.Clip c = clip();
            kit().edit().putInt("ruhe.glatt", c.smooth).putInt("ruhe.horizont", c.horizon).putInt("ruhe.gerade", c.straight).putInt("ruhe.zoom", c.zoomMode).putInt("ruhe.grenze", c.mostZoom)
                    .putInt("ruhe.feld", c.fov).putInt("ruhe.rand", c.edge).apply();
        }
        if (selected >= 0) for (Project.Clip m : raw ? project.clips : project.material) if (m.uri.equals(clip().uri)) copySteady(clip(), m);
        changed();
        fillPanel();
    }

    private void toggle(String text, boolean on, java.util.function.Consumer<Boolean> done) {
        android.widget.Switch s = new android.widget.Switch(this);
        s.setText(text);
        s.setTextSize(15);
        s.setChecked(on);
        s.setMinHeight(dp(48));
        s.setOnCheckedChangeListener((b, x) -> done.accept(x));
        panel.addView(s, new LinearLayout.LayoutParams(-1, -2));
    }

    private void dial(String name, int min, int max, int step, int value, IntFunction<String> text, IntConsumer done) {
        SeekBar s = slider(panel, (max - min) / step, (value - min) / step, i -> name + ": " + text.apply(min + i * step));
        TextView t = (TextView) panel.getChildAt(panel.getChildCount() - 2);
        s.setContentDescription(name);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean user) { t.setText(name + ": " + text.apply(min + p * step)); }
            @Override public void onStartTrackingTouch(SeekBar b) { }
            @Override public void onStopTrackingTouch(SeekBar b) { done.accept(min + b.getProgress() * step); settle(); }
        });
    }

    private void pickOne(String name, String[] options, int now, IntConsumer done) {
        Button b = button(name + ": " + options[now], v -> new AlertDialog.Builder(this).setTitle(name)
                .setSingleChoiceItems(options, now, (d, i) -> { d.dismiss(); done.accept(i); settle(); }).setNegativeButton("Abbrechen", null).show());
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setPadding(0, 0, 0, 0);
        panel.addView(b);
    }

    /** Suchbare Liste der Objektive, die zum Seitenverhaeltnis des Videos passen. */
    private void pickLens(Project.Clip c, java.util.function.Consumer<String> done) {
        List<String> all = new ArrayList<>();
        if (c.ownLens) all.add("Laut Kamera");
        try { for (String line : Steadies.lenses(this)) if (Math.abs(Steadies.lensRatio(line) - c.ratio) < 0.03) all.add(Steadies.lensName(line)); }
        catch (IOException e) { Log.w("videoschnitt", "Objektive", e); }
        LinearLayout box = column();
        box.setPadding(dp(22), 0, dp(22), 0);
        EditText search = new EditText(this);
        search.setHint("Suchen, zum Beispiel O4 Wide");
        search.setSingleLine();
        android.widget.ListView list = new android.widget.ListView(this);
        android.widget.ArrayAdapter<String> adapter = new android.widget.ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<>());
        list.setAdapter(adapter);
        box.addView(search);
        box.addView(list, new LinearLayout.LayoutParams(-1, dp(360)));
        java.util.function.Consumer<String> filter = text -> {
            String[] words = text.toLowerCase(Locale.ROOT).trim().split("\\s+");
            List<String> hits = new ArrayList<>();
            for (String name : all) {
                String low = name.toLowerCase(Locale.ROOT);
                boolean ok = true;
                for (String w : words) ok &= low.contains(w);
                if (ok) hits.add(name);
            }
            adapter.clear();
            adapter.addAll(hits);
        };
        String first = c.camera.contains("O4") ? "O4" : c.camera.replace("DJI ", "");
        search.setText(first);
        filter.accept(first);
        if (adapter.isEmpty()) { search.setText(""); filter.accept(""); }
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int n) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int n) { filter.accept(s.toString()); }
            @Override public void afterTextChanged(android.text.Editable e) { }
        });
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Objektiv").setView(box).setNegativeButton("Abbrechen", null).show();
        list.setOnItemClickListener((p, v, i, id) -> {
            String name = adapter.getItem(i);
            done.accept("Laut Kamera".equals(name) ? "" : name);
            d.dismiss();
        });
    }

    // ---------- Text ----------

    private void newText() {
        writeText("", text -> {
            Project.Text t = new Project.Text();
            t.text = text;
            t.atMs = Math.max(0, Math.min(position, shown.durationMs() - 1000));
            project.theme.style(t);
            t.themed = kept("text.theme", 1) == 1;
            if (!t.themed) { t.effect = kept("text.bewegung", t.effect); t.font = kept("text.schrift", t.font); t.colour = kept("text.farbe", t.colour); }
            t.size = kept("text.groesse", 100);
            t.place = kept("text.platz", t.place);
            t.durationMs = Math.min(kept("text.dauer", 3000), project.durationMs() - t.atMs);
            t.pace = kept("text.tempo", t.pace);
            t.clatter = kept("text.klang", t.clatter);
            t.machine = Math.max(0, Math.min(Typing.MACHINES.length - 1, kept("text.maschine", 0)));
            t.fit(project.durationMs() - t.atMs);
            project.texts.add(t);
            picked = t;
            selected = -1;
            openText();
            changed();
        });
    }

    private void writeText(String old, java.util.function.Consumer<String> done) {
        LinearLayout box = column();
        box.setPadding(dp(22), dp(8), dp(22), 0);
        EditText input = new EditText(this);
        input.setHint("Dein Text");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setText(old);
        box.addView(input);
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Text").setView(box).setNegativeButton("Abbrechen", null)
                .setPositiveButton("Übernehmen", (x, w) -> { String t = input.getText().toString().trim(); if (!t.isEmpty()) done.accept(t); }).create();
        if (d.getWindow() != null) d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.show();
        input.requestFocus();
    }

    private void openText() {
        Project.Text t = (Project.Text) picked;
        if (position < t.atMs || position >= t.atMs + t.durationMs) position = Math.min(shown.durationMs() - 1, t.atMs + t.durationMs / 2);
        show(this::fillText);
        refresh();
    }

    /** Nach dem Wechsel der Bewegung laeuft sie gleich einmal ab. */
    private void replay(Project.Text t) { position = Math.max(0, t.atMs - 300); playNext = true; }

    private void fillText() {
        if (!(picked instanceof Project.Text)) return;
        Project.Text t = (Project.Text) picked;
        head("Text");
        Button words = button("„" + t.text.replace('\n', ' ') + "“ ändern", v -> writeText(t.text, x -> { t.text = x; if (t.effect == Project.Text.TYPE) { t.fit(shown.durationMs() - t.atMs); replay(t); } settle(); }));
        words.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        words.setPadding(0, 0, 0, 0);
        panel.addView(words);
        toggle("Zum Theme „" + project.theme.title + "“ passend", t.themed, on -> { t.themed = on; if (on) { project.theme.style(t); t.fit(shown.durationMs() - t.atMs); replay(t); } settle(); });
        pickOne("Bewegung", Project.Text.EFFECTS, t.effect, i -> {
            boolean was = t.cutout();
            t.effect = i;
            t.themed = false;
            if (i == Project.Text.TYPE) { t.font = Project.Text.TYPEWRITER; t.fit(shown.durationMs() - t.atMs); }
            if (t.cutout() && !was) { t.place = 1; t.colour = 1; }
            if (!t.cutout() && was && t.colour == 1) t.colour = 0;
            replay(t);
        });
        if (t.effect == Project.Text.TYPE) {
            dial("Tipptempo", Typing.SLOWEST, Typing.FASTEST, 1, t.pace, v -> v + " Anschläge pro Sekunde", v -> { t.pace = v; t.fit(shown.durationMs() - t.atMs); replay(t); });
            dial("Tippgeräusch", 0, 100, 10, t.clatter, v -> v == 0 ? "aus" : v + " %", v -> { t.clatter = v; replay(t); });
            if (t.clatter > 0) pickOne("Maschine", Typing.MACHINES, t.machine, i -> { t.machine = i; replay(t); });
        }
        if (t.effect == Project.Text.ZOOM_IN || t.effect == Project.Text.ZOOM_OUT) {
            List<String> letters = new ArrayList<>();
            for (char x : t.text.toCharArray()) if (!Character.isWhitespace(x)) letters.add(letters.size() + 1 + ". " + x);
            pickOne("Buchstabe", letters.toArray(new String[0]), Math.min(t.letter, letters.size() - 1), i -> { t.letter = i; replay(t); });
        }
        pickOne("Schrift", Project.Text.FONTS, t.font, i -> { t.font = i; t.themed = false; });
        pickOne(t.cutout() ? "Farbe um den Text" : "Farbe", Project.Text.COLOUR_NAMES, t.colour, i -> { t.colour = i; t.themed = false; });
        pickOne("Platz", Project.PLACES, t.place, i -> t.place = i);
        dial("Grösse", 30, 300, 10, t.size, v -> v + " %", v -> t.size = v);
        dial("Dauer", 5, 300, 5, (int) Math.max(5, Math.min(300, t.durationMs / 100)), v -> String.format(Locale.GERMAN, "%.1f Sekunden", v / 10f),
                v -> { t.durationMs = Math.min(shown.durationMs() - t.atMs, v * 100L); replay(t); });
    }

    // ---------- Ton ----------

    /** Legt den Originalton des Clips als eigenes Stueck auf die Tonspur. */
    private void detach() {
        Project.Clip c = clip();
        pause();
        worker.execute(() -> {
            boolean sound = Media.hasSound(this, c.uri);
            runOnUiThread(() -> {
                if (isDestroyed() || selected < 0 || selected >= shown.clips.size() || clip() != c) return;
                if (sound) { detach(c); return; }
                Log.i("videoschnitt", "Kein Ton zum Abloesen");
                toast("Diese Aufnahme hat keinen Ton");
            });
        });
    }

    private void detach(Project.Clip c) {
        Project.Sound x = new Project.Sound();
        x.uri = c.uri; x.name = "Ton von " + c.name; x.sourceMs = c.sourceMs; x.startMs = c.startMs;
        x.atMs = shown.startOf(selected); x.durationMs = c.durationMs(); x.speed = c.speed; x.volume = c.volume == 0 ? 100 : c.volume;
        x.fadeOut = 0;
        c.volume = 0;
        project.sounds.add(x);
        selected = -1;
        picked = x;
        changed();
    }

    private void splitSound() {
        Project.Sound a = (Project.Sound) picked, b;
        long inside = position - a.atMs;
        if (inside < 200 || inside > a.durationMs - 200) { toast("Schiebe die weisse Linie an die Stelle, an der geteilt werden soll"); return; }
        try { b = Project.Sound.read(a.write()); } catch (org.json.JSONException e) { return; }
        b.atMs = position;
        b.startMs = a.startMs + Math.round(inside * (double) a.speed);
        b.durationMs = a.durationMs - inside;
        b.fadeIn = 0;
        b.levels = Curve.shifted(a.levels, -inside);
        a.durationMs = inside;
        a.fadeOut = 0;
        project.sounds.add(b);
        picked = b;
        changed();
    }

    private void openSound() { show(this::fillSound); refresh(); }

    private void fillSound() {
        if (!(picked instanceof Project.Sound)) return;
        Project.Sound x = (Project.Sound) picked;
        boolean music = x == project.music;
        head(music ? "Musik" : "Ton");
        panel.addView(label(x.name + (!music ? "" : x.beats != null && x.beats.found() ? ", " + Math.round(x.beats.bpm) + " Schläge pro Minute" : ", kein Takt erkannt"), 13));
        if (music) {
            LinearLayout row = new LinearLayout(this);
            row.addView(button("Anderes Lied", v -> chooseMusic()));
            row.addView(button("Entfernen", v -> { project.music = null; picked = null; changed(); }));
            panel.addView(row);
        }
        if (!x.credit.isEmpty()) {
            panel.addView(label(x.credit + (Openverse.owed(x.credit) ? "" : ". Eine Nennung ist nicht nötig."), 13));
            if (Openverse.owed(x.credit)) panel.addView(button("Musiknachweis kopieren", v -> copyCredit(x.credit)));
        }
        dial("Lautstärke", 0, 100, 5, x.volume, v -> v == 0 ? "stumm" : v + " %", v -> x.volume = v);
        dial("Einblenden", 0, 50, 5, x.fadeIn / 100, v -> v == 0 ? "aus" : String.format(Locale.GERMAN, "%.1f Sekunden", v / 10f), v -> x.fadeIn = v * 100);
        dial("Ausblenden", 0, 50, 5, x.fadeOut / 100, v -> v == 0 ? "aus" : String.format(Locale.GERMAN, "%.1f Sekunden", v / 10f), v -> x.fadeOut = v * 100);
        int most = (int) Math.max(0, x.sourceMs / 1000 - 1);
        if (music && x.beats != null && x.beats.found()) {
            SongStart[] start = {null};
            start[0] = new SongStart(x, () -> x.length(shown.durationMs()), true, () -> {
                x.startMs = Math.min(start[0].ms(), Math.max(0, x.sourceMs - 200));
                if (x.durationMs >= 0) x.durationMs = Math.min(x.durationMs, (long) ((x.sourceMs - x.startMs) / x.speed));
                // Der automatische Schnitt liegt jetzt nicht mehr auf dem Takt; neu berechnet beginnt er an dieser Stelle
                for (Project.Clip c : project.clips) if (c.auto) project.stale = true;
                if (project.plan != null) project.plan.strong = false;
                changed();
            });
            panel.addView(start[0]);
        } else dial("Beginnt im Original bei", 0, most, 1, (int) Math.min(most, x.startMs / 1000), v -> v / 60 + ":" + String.format(Locale.ROOT, "%02d", v % 60), v -> {
            x.startMs = v * 1000L;
            if (x.durationMs >= 0) x.durationMs = Math.min(x.durationMs, (long) ((x.sourceMs - x.startMs) / x.speed));
        });
        if (music) toggle("Bis zum Ende des Films", x.durationMs < 0, on -> { x.durationMs = on ? -1 : Math.max(200, x.length(shown.durationMs())); settle(); });
        if (Tracks.of(x.uri) == null && project.material.stream().noneMatch(c -> c.uri.equals(x.uri)) && !Library.has(this, x)) panel.addView(button("In die Soundsammlung", v -> work("Wird in die Sammlung kopiert", (percent, stop) -> Library.copy(this, x, stop::get), () -> { toast("In der Sammlung, auch für andere Projekte"); fillPanel(); })));
    }

    // ---------- Markieren ----------

    private void mark(Boolean wanted) { markWith(() -> shown.mark(Math.min(markFrom, position), Math.max(markFrom, position), wanted)); }

    private void markWith(Runnable how) {
        long a = Math.min(markFrom, position), b = Math.max(markFrom, position);
        if (b - a < 100) { toast("Schiebe zuerst die Zeitleiste bis ans Ende des Bereichs"); return; }
        how.run();
        markFrom = position;
        changed();
    }

    /** Uebernimmt die durch Markierungen getrennten Teile als einzelne Clips in den Schnitt. */
    private void takeOver() {
        pause();
        // Nichts markiert und noch kein Schnitt: Da gibt es nichts zu fragen
        if (project.marks.isEmpty() && project.clips.isEmpty()) { takeOver(false, true); return; }
        LinearLayout box = column();
        box.setPadding(dp(22), dp(8), dp(22), 0);
        int wanted = 0, free = 0;
        for (Project.Clip m : project.material) for (Parts.Part p : project.parts(m)) if (p.to - p.from >= 100) { if (p.kind == Parts.WANTED) wanted++; else if (p.kind == Parts.FREE) free++; }
        box.addView(label(project.marks.isEmpty() ? "Noch ist nichts markiert, jede Aufnahme kommt als ein Clip." : wanted + (wanted == 1 ? " Teil muss" : " Teile müssen") + " hinein, " + free + (free == 1 ? " ist" : " sind") + " frei. Gesperrtes bleibt draussen.", 14));
        // Gibt es nur freie Teile, steht die Frage nicht da und darf auch nicht von frueher gelten
        boolean ask = wanted > 0 && free > 0;
        RadioGroup what = radios(new String[] {"Alle Teile ausser den gesperrten", "Nur Teile, die hinein müssen"}, ask ? kept("teile.art", 0) : 0);
        if (ask) box.addView(what);
        boolean film = !project.clips.isEmpty();
        CheckBox replace = check(box, "Bisherigen Schnitt ersetzen");
        if (!film) box.removeView(replace);
        new AlertDialog.Builder(this).setTitle("In den Schnitt übernehmen").setView(box).setOnDismissListener(d -> { if (ask) keep("teile.art", what.getCheckedRadioButtonId()); }).setNegativeButton("Abbrechen", null)
                .setPositiveButton("Übernehmen", (d, w) -> takeOver(what.getCheckedRadioButtonId() != 0, replace.isChecked())).show();
    }

    private void takeOver(boolean wantedOnly, boolean replace) {
        List<Project.Clip> made = new ArrayList<>();
        for (Project.Clip m : project.material) {
            for (Parts.Part p : project.parts(m)) {
                if (p.kind == Parts.BANNED || p.kind == Parts.FREE && wantedOnly || p.to - p.from < 100) continue;
                Project.Clip c = m.copy();
                c.startMs = p.from;
                c.endMs = p.to;
                Project.Mark o = project.opening();
                if (o != null && o.uri.equals(c.uri) && p.kind == Parts.WANTED && p.from <= o.from && p.to >= o.to) made.add(0, c); else made.add(c);
            }
        }
        if (made.isEmpty()) { toast("Es gibt keinen Teil zum Übernehmen"); return; }
        long at = 0;
        if (replace && !project.clips.isEmpty()) { project.clips.clear(); project.stale = false; recut = true; } else at = project.durationMs();
        project.clips.addAll(made);
        position = at;
        changed();
        toast(made.size() == 1 ? "Ein Teil übernommen" : made.size() + " Teile übernommen");
    }

    private void removeRecording() {
        Project.Clip c = clip();
        int used = 0;
        for (Project.Clip x : project.clips) if (x.uri.equals(c.uri)) used++;
        Runnable remove = () -> {
            project.material.remove(c);
            boolean auto = false;
            for (int i = project.clips.size() - 1; i >= 0; i--) if (project.clips.get(i).uri.equals(c.uri)) { auto |= project.clips.get(i).auto; project.clips.remove(i); }
            for (int i = project.marks.size() - 1; i >= 0; i--) if (project.marks.get(i).uri.equals(c.uri)) project.marks.remove(i);
            project.stale |= auto && !project.material.isEmpty();
            selected = -1;
            changed();
        };
        if (used == 0) { remove.run(); return; }
        new AlertDialog.Builder(this).setTitle("Aufnahme entfernen?").setMessage(used == 1 ? "Ein Clip im Schnitt stammt daraus und fällt mit weg." : used + " Clips im Schnitt stammen daraus und fallen mit weg.")
                .setNegativeButton("Abbrechen", null).setPositiveButton("Entfernen", (d, w) -> remove.run()).show();
    }

    private void useTheme(Theme t) {
        project.theme = t;
        t.apply(project);
        StringBuilder used = new StringBuilder();
        for (Project.Clip c : project.clips) used.append(' ').append(c.transition);
        Log.i("videoschnitt", "Theme " + t.title + ":" + used);
    }

    private void pickTheme(Theme now, java.util.function.Consumer<Theme> done) {
        LinearLayout box = column();
        box.setPadding(dp(16), dp(8), dp(8), 0);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Theme für Übergänge, Titel und Filmende").setView(scroll).setNegativeButton("Abbrechen", null).create();
        Runnable[] fill = {null};
        fill[0] = () -> {
            box.removeAllViews();
            Button create = button("Eigenes Theme erstellen", v -> { d.dismiss(); editTheme(now, false, done); });
            create.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            create.setPadding(0, 0, 0, 0);
            create.setTextColor(getColor(R.color.accent));
            box.addView(create);
            List<Theme> all = Theme.own(this);
            all.addAll(Theme.given());
            for (Theme t : all) {
                LinearLayout row = new LinearLayout(this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, dp(5), 0, dp(5));
                row.addView(new EffectTile(this, tileAfter, moves(t.all()), t.same(now)));
                TextView name = label("", 16);
                name.setText(twoLines(t.title, t.about));
                name.setPadding(dp(12), 0, dp(4), 0);
                row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
                Button more = button("⋮", null);
                more.setTextSize(20);
                more.setContentDescription("Mehr zu " + t.title);
                more.setOnClickListener(v -> {
                    android.widget.PopupMenu m = new android.widget.PopupMenu(this, more);
                    if (t.id != null) m.getMenu().add("Bearbeiten").setOnMenuItemClickListener(i -> { d.dismiss(); editTheme(t, true, done); return true; });
                    m.getMenu().add("Als Vorlage nehmen").setOnMenuItemClickListener(i -> { d.dismiss(); editTheme(t, false, done); return true; });
                    if (t.id != null) m.getMenu().add("Löschen").setOnMenuItemClickListener(i -> {
                        new AlertDialog.Builder(this).setTitle("„" + t.title + "“ löschen?").setMessage("Filme, die es schon verwenden, bleiben, wie sie sind.").setNegativeButton("Abbrechen", null)
                                .setPositiveButton("Löschen", (x, w) -> { t.delete(this); fill[0].run(); }).show();
                        return true;
                    });
                    m.show();
                });
                row.addView(more);
                row.setOnClickListener(v -> { d.dismiss(); done.accept(t); });
                box.addView(row);
            }
        };
        fill[0].run();
        d.show();
        tileImages(shown.clips.size() > 1 ? 1 : 0, () -> { if (d.isShowing()) fill[0].run(); });
    }

    /** Eigenes Theme zusammenstellen. same: dieses aendern, sonst dient es nur als Vorlage. Nach dem Speichern gilt es sofort. */
    private void editTheme(Theme from, boolean same, java.util.function.Consumer<Theme> done) {
        String[] when = {"An Höhepunkten", "Bei neuen Abschnitten", "Dazwischen, alle zwei Takte"};
        int[][] sets = {from.strong, from.section, from.bar};
        int[] title = {from.effect, from.font, from.colour}, end = {from.end, from.endMs};
        LinearLayout box = column();
        box.setPadding(dp(22), dp(8), dp(22), 0);
        EditText name = new EditText(this);
        name.setHint("Name");
        name.setSingleLine();
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setText(same ? from.title : "Mein Theme " + (Theme.own(this).size() + 1));
        box.addView(name);
        LinearLayout parts = column();
        box.addView(parts);
        Runnable[] fill = {null};
        fill[0] = () -> {
            parts.removeAllViews();
            for (int k = 0; k < when.length; k++) {
                int part = k;
                LinearLayout row = new LinearLayout(this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, dp(6), 0, dp(6));
                row.addView(new EffectTile(this, tileAfter, moves(sets[k]), false));
                TextView text = label("", 16);
                StringBuilder names = new StringBuilder();
                for (int t : sets[k]) names.append(names.length() == 0 ? "" : ", ").append(Project.TRANSITIONS[t]);
                text.setText(twoLines(when[k], names.toString()));
                text.setPadding(dp(12), 0, 0, 0);
                row.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
                row.setOnClickListener(v -> pickMoves(when[part], sets[part], x -> { sets[part] = x; fill[0].run(); }));
                parts.addView(row);
            }
            choose(parts, "Bewegung des Titels", Project.Text.EFFECTS, title[0], i -> {
                boolean was = title[0] >= Project.Text.CUTOUT, now = i >= Project.Text.CUTOUT;
                title[0] = i;
                if (now && !was) title[2] = 1; else if (was && !now && title[2] == 1) title[2] = 0;
                fill[0].run();
            });
            choose(parts, "Schrift", Project.Text.FONTS, title[1], i -> { title[1] = i; fill[0].run(); });
            choose(parts, title[0] >= Project.Text.CUTOUT ? "Farbe um den Titel" : "Farbe des Titels", Project.Text.COLOUR_NAMES, title[2], i -> { title[2] = i; fill[0].run(); });
            LinearLayout last = new LinearLayout(this);
            last.setGravity(Gravity.CENTER_VERTICAL);
            last.setPadding(0, dp(6), 0, dp(6));
            last.addView(new EffectTile(this, tileAfter, moves(new int[] {Project.TRANSITIONS.length + end[0]}), false));
            TextView text = label("", 16);
            text.setText(twoLines("Filmende", ending(end[0], end[1])));
            text.setPadding(dp(12), 0, 0, 0);
            last.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
            last.setOnClickListener(v -> pickEnd("Filmende im Theme", null, end[0], end[1], (kind, ms) -> { end[0] = kind; end[1] = ms; fill[0].run(); }));
            parts.addView(last);
        };
        fill[0].run();
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        AlertDialog d = new AlertDialog.Builder(this).setTitle(same ? "Theme bearbeiten" : "Eigenes Theme").setView(scroll).setNegativeButton("Abbrechen", null)
                .setPositiveButton("Speichern", (x, w) -> {
                    String called = name.getText().toString().trim();
                    Theme t = new Theme(same ? from.id : Long.toString(System.currentTimeMillis(), 36), called.isEmpty() ? "Mein Theme" : called, sets[0], sets[1], sets[2], title[0], title[1], title[2], end[0], end[1]);
                    t.keep(this);
                    done.accept(t);
                }).create();
        d.setCanceledOnTouchOutside(false); // ein Tipp daneben soll die Arbeit nicht verwerfen
        d.show();
        tileImages(shown.clips.size() > 1 ? 1 : 0, () -> { if (d.isShowing()) fill[0].run(); });
    }

    private static String ending(int kind, int ms) { return EndingEffect.NAMES[kind] + (kind == EndingEffect.HARD ? "" : String.format(Locale.GERMAN, ", %.1f Sekunden", ms / 1000.0)); }

    private interface Ending { void take(int kind, int ms); }

    /** Filmende dieses Films; ohne eigene Wahl kommt es aus dem Theme. */
    private void askEnd() {
        pickEnd("Filmende", "Wie im Theme: " + ending(project.theme.end, project.theme.endMs), project.endKind, project.endKind < 0 ? project.theme.endMs : project.endMs, (kind, ms) -> {
            project.endKind = kind;
            project.endMs = ms;
            position = Math.max(0, project.durationMs() - project.endingMs() - 900);
            playNext = true;
            changed();
        });
    }

    /** given: Zeile fuer die Vorgabe (kind -1) oder null, wenn es keine gibt. */
    private void pickEnd(String title, String given, int now, int nowMs, Ending done) {
        int[] kind = {now};
        LinearLayout box = column();
        box.setPadding(dp(16), dp(4), dp(16), 0);
        SeekBar length = slider(box, (EndingEffect.MOST - EndingEffect.LEAST) / 100, (nowMs - EndingEffect.LEAST) / 100, i -> String.format(Locale.GERMAN, "Dauer: %.1f Sekunden", (EndingEffect.LEAST + i * 100) / 1000.0));
        length.setContentDescription("Dauer des Filmendes");
        TextView lengthText = (TextView) box.getChildAt(0);
        LinearLayout rows = column();
        box.addView(rows);
        Runnable[] fill = {null};
        fill[0] = () -> {
            rows.removeAllViews();
            boolean own = kind[0] > EndingEffect.HARD;
            length.setEnabled(own);
            length.setAlpha(own ? 1 : 0.4f);
            lengthText.setAlpha(own ? 1 : 0.4f);
            for (int i = given == null ? 0 : -1; i < EndingEffect.NAMES.length; i++) {
                int index = i;
                LinearLayout row = new LinearLayout(this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, dp(4), 0, dp(4));
                row.addView(new EffectTile(this, tileAfter, moves(new int[] {Project.TRANSITIONS.length + (i < 0 ? project.theme.end : i)}), i == kind[0]));
                TextView name = label(i < 0 ? given : EndingEffect.NAMES[i], 16);
                name.setPadding(dp(12), 0, 0, 0);
                if (i == kind[0]) name.setTextColor(getColor(R.color.accent));
                row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
                row.setSelected(i == kind[0]);
                row.setOnClickListener(v -> { kind[0] = index; fill[0].run(); });
                rows.addView(row);
            }
        };
        fill[0].run();
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        AlertDialog d = new AlertDialog.Builder(this).setTitle(title).setView(scroll).setNegativeButton("Abbrechen", null)
                .setPositiveButton("Übernehmen", (x, w) -> done.take(kind[0], EndingEffect.LEAST + length.getProgress() * 100)).show();
        tileImages(shown.clips.size() > 1 ? 1 : 0, () -> { if (d.isShowing()) fill[0].run(); });
    }

    private void choose(LinearLayout box, String name, String[] options, int now, IntConsumer done) {
        Button b = button(name + ": " + options[now], v -> new AlertDialog.Builder(this).setTitle(name)
                .setSingleChoiceItems(options, now, (x, i) -> { x.dismiss(); done.accept(i); }).setNegativeButton("Abbrechen", null).show());
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setPadding(0, 0, 0, 0);
        box.addView(b);
    }

    /** Mehrere Uebergaenge ankreuzen; sie wechseln sich im Film in dieser Reihenfolge ab. */
    private void pickMoves(String title, int[] now, java.util.function.Consumer<int[]> done) {
        java.util.LinkedHashSet<Integer> picked = new java.util.LinkedHashSet<>();
        for (int t : now) picked.add(t);
        LinearLayout box = column();
        box.setPadding(dp(16), dp(4), dp(16), 0);
        for (int i = 0; i < Project.TRANSITIONS.length; i++) {
            int index = i;
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(4), 0, dp(4));
            row.addView(new EffectTile(this, tileAfter, moves(new int[] {i}), false));
            CheckBox c = new CheckBox(this);
            c.setText(Project.TRANSITIONS[i]);
            c.setChecked(picked.contains(i));
            c.setMinHeight(dp(48));
            c.setOnCheckedChangeListener((b, on) -> { if (on) picked.add(index); else picked.remove(index); });
            LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(0, -2, 1);
            wide.leftMargin = dp(10);
            row.addView(c, wide);
            row.setOnClickListener(v -> c.toggle());
            box.addView(row);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        new AlertDialog.Builder(this).setTitle(title).setView(scroll).setNegativeButton("Abbrechen", null)
                .setPositiveButton("Übernehmen", (d, w) -> done.accept(picked.isEmpty() ? new int[] {Project.CUT} : picked.stream().mapToInt(i -> i).toArray())).show();
    }

    private android.graphics.Bitmap[][] moves(int[] all) {
        if (tileMoves == null) return null;
        android.graphics.Bitmap[][] out = new android.graphics.Bitmap[all.length][];
        for (int i = 0; i < all.length; i++) out[i] = tileMoves[all[i]];
        return out;
    }

    private static CharSequence twoLines(String title, String about) {
        android.text.SpannableString t = new android.text.SpannableString(title + "\n" + about);
        t.setSpan(new android.text.style.RelativeSizeSpan(0.8f), title.length(), t.length(), 0);
        return t;
    }

    private void askVolume() {
        LinearLayout box = column();
        box.setPadding(dp(22), dp(8), dp(22), 0);
        SeekBar bar = slider(box, 10, clip().volume / 10, i -> i == 0 ? "Stumm" : "Lautstärke " + i * 10 + " %");
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("Originalton").setView(box).setNegativeButton("Abbrechen", null)
                .setPositiveButton("Übernehmen", (d, w) -> each(false, c -> c.volume = bar.getProgress() * 10));
        if (shown.clips.size() > 1) b.setNeutralButton("Für alle Clips", (d, w) -> each(true, c -> c.volume = bar.getProgress() * 10));
        b.show();
    }

    private RadioGroup radios(String[] names, int current) {
        RadioGroup g = new RadioGroup(this);
        for (int i = 0; i < names.length; i++) {
            RadioButton r = new RadioButton(this);
            r.setText(names[i]);
            r.setId(i);
            r.setMinHeight(dp(44));
            g.addView(r);
        }
        g.check(current);
        return g;
    }

    private SeekBar slider(LinearLayout box, int max, int value, IntFunction<String> name) {
        TextView t = label(name.apply(value), 15);
        t.setPadding(0, dp(10), 0, 0);
        SeekBar s = new SeekBar(this);
        s.setMax(max);
        s.setProgress(value);
        s.setPadding(dp(16), dp(12), dp(16), dp(12));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean user) { t.setText(name.apply(p)); }
            @Override public void onStartTrackingTouch(SeekBar b) { }
            @Override public void onStopTrackingTouch(SeekBar b) { }
        });
        box.addView(t);
        box.addView(s);
        return s;
    }

    // ---------- Projekte ----------

    private void showProjects() {
        pause();
        String now = Projects.current(this);
        LinearLayout box = column();
        box.setPadding(dp(14), dp(8), dp(6), 0);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Deine Projekte").setView(scroll).setNegativeButton("Schliessen", null).setPositiveButton("Neues Projekt", (x, w) -> newProject())
                .setNeutralButton("Datei öffnen", (x, w) -> pick(PICK_PROJECT)).create();
        box.addView(label("Geöffnet: " + Projects.name(this, now) + ", " + project.versionTitle(), 14));
        LinearLayout first = new LinearLayout(this);
        first.addView(button("Neue Version", v -> { d.dismiss(); newVersion(); }), new LinearLayout.LayoutParams(0, -2, 1));
        first.addView(button("Versionen", v -> { d.dismiss(); showVersions(); }), new LinearLayout.LayoutParams(0, -2, 1));
        box.addView(first);
        box.addView(button("Als Datei speichern", v -> { d.dismiss(); askFile(now); }));
        TextView others = label("Alle Projekte", 14);
        others.setPadding(0, dp(14), 0, dp(2));
        box.addView(others);
        java.text.DateFormat date = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT, Locale.GERMAN);
        for (Projects.Entry e : Projects.list(this)) {
            Project p = e.id.equals(now) ? project : Projects.read(this, e.id);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            Button open = button("", v -> { d.dismiss(); if (!e.id.equals(now)) switchTo(e.id); });
            open.setText(twoLines(e.name + (e.id.equals(now) ? "  (offen)" : ""), about(p) + ", " + date.format(new java.util.Date(e.changed))));
            open.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            row.addView(open, new LinearLayout.LayoutParams(0, -2, 1));
            Button more = button("⋮", null);
            more.setTextSize(20);
            more.setContentDescription("Mehr zu " + e.name);
            more.setOnClickListener(v -> {
                android.widget.PopupMenu m = new android.widget.PopupMenu(this, more);
                m.getMenu().add("Umbenennen").setOnMenuItemClickListener(i -> { d.dismiss(); askProject("Projekt umbenennen", e.name, e.id, (n, old) -> { Projects.rename(this, e.id, n); replace(e.id, old); }); return true; });
                m.getMenu().add("Duplizieren").setOnMenuItemClickListener(i -> { d.dismiss(); switchTo(Projects.copy(this, e.id)); return true; });
                m.getMenu().add("Als Datei speichern").setOnMenuItemClickListener(i -> { d.dismiss(); askFile(e.id); return true; });
                m.getMenu().add("Löschen").setOnMenuItemClickListener(i -> { d.dismiss(); askDelete(e); return true; });
                m.show();
            });
            row.addView(more);
            box.addView(row);
        }
        d.show();
    }

    // ---------- Versionen ----------

    private void newVersion() {
        String id = Projects.current(this);
        askName("Neue Version", "Version " + Projects.nextVersion(this, id), n -> {
            closePanel();
            String before = project.versionTitle();
            try { Projects.newVersion(this, id, n); } catch (IOException e) { toast(e.getMessage()); return; }
            Project p = Projects.read(this, id);
            project.version = p.version;
            project.versionName = p.versionName;
            saved = project.write();
            refresh();
            toast("Du arbeitest jetzt in „" + n + "“. „" + before + "“ bleibt, wie sie ist.");
        });
    }

    private void showVersions() {
        pause();
        String id = Projects.current(this);
        LinearLayout box = column();
        box.setPadding(dp(14), dp(8), dp(6), 0);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Versionen von „" + Projects.name(this, id) + "“").setView(scroll).setNegativeButton("Schliessen", null).setPositiveButton("Neue Version", (x, w) -> newVersion()).create();
        java.text.DateFormat date = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT, Locale.GERMAN);
        for (Projects.Version e : Projects.versions(this, id)) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            Button open = button("", v -> { d.dismiss(); if (!e.open) openVersion(e); });
            open.setText(twoLines(e.name + (e.open ? "  (offen)" : ""), about(e.project) + ", " + date.format(new java.util.Date(e.changed))));
            open.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            row.addView(open, new LinearLayout.LayoutParams(0, -2, 1));
            Button more = button("⋮", null);
            more.setTextSize(20);
            more.setContentDescription("Mehr zu " + e.name);
            more.setOnClickListener(v -> {
                android.widget.PopupMenu m = new android.widget.PopupMenu(this, more);
                m.getMenu().add("Umbenennen").setOnMenuItemClickListener(i -> {
                    d.dismiss();
                    askName("Version umbenennen", e.name, n -> {
                        Projects.renameVersion(this, id, e.number, n);
                        if (e.open) { project.versionName = n; saved = project.write(); refresh(); }
                    });
                    return true;
                });
                if (!e.open) m.getMenu().add("Löschen").setOnMenuItemClickListener(i -> {
                    d.dismiss();
                    new AlertDialog.Builder(this).setTitle("„" + e.name + "“ löschen?").setMessage("Diese Version lässt sich nicht wiederherstellen.").setNegativeButton("Abbrechen", null)
                            .setPositiveButton("Version löschen", (x, w) -> { Projects.deleteVersion(this, id, e.number); toast("Version gelöscht"); }).show();
                    return true;
                });
                m.show();
            });
            row.addView(more);
            box.addView(row);
        }
        d.show();
    }

    private void openVersion(Projects.Version e) {
        closePanel();
        String id = Projects.current(this);
        try { Projects.openVersion(this, id, e.number); } catch (IOException x) { toast(x.getMessage()); return; }
        switchTo(id);
        Log.i("videoschnitt", "Version " + project.version + " offen");
    }

    private static String about(Project p) {
        return p.clips.isEmpty() ? p.material.isEmpty() ? "leer" : "noch kein Schnitt" : p.clips.size() + (p.clips.size() == 1 ? " Clip, " : " Clips, ") + clock(p.durationMs()).replaceAll(",.*", "") + " min";
    }

    // ---------- Projektdatei ----------

    private void askFile(String id) {
        ProjectFile.Contents[] all = {null};
        work("Projekt wird zusammengestellt", (percent, stop) -> all[0] = new ProjectFile.Contents(this, id), () -> {
            ProjectFile.Contents a = all[0];
            StringBuilder text = new StringBuilder("Die Datei enthält alles: ").append(a.versions.size() == 1 ? "das Projekt" : "alle " + a.versions.size() + " Versionen").append(" und ")
                    .append(a.media.size() == 1 ? "eine Aufnahme" : a.media.size() + " Aufnahmen und Lieder").append(" in voller Qualität.\n\nGrösse: etwa ").append(ProjectFile.bytes(a.bytes));
            if (!a.missing.isEmpty()) text.append("\n\nNicht mehr vorhanden und deshalb nicht dabei: ").append(String.join(", ", a.missing));
            new AlertDialog.Builder(this).setTitle("Als Datei speichern").setMessage(text).setNegativeButton("Abbrechen", null).setPositiveButton("Speicherort wählen", (d, w) -> {
                saving = id;
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream")
                        .putExtra(Intent.EXTRA_TITLE, Projects.name(this, id).replaceAll("[^\\p{L}\\p{N} ._()-]", "_") + ProjectFile.END);
                try { startActivityForResult(i, SAVE_PROJECT); } catch (ActivityNotFoundException e) { toast("Keine Dateiauswahl gefunden"); }
            }).show();
        });
    }

    private void writeFile(Uri target) {
        String id = saving != null ? saving : Projects.current(this);
        work("Projekt wird gespeichert", (percent, stop) -> ProjectFile.save(this, new ProjectFile.Contents(this, id), target, percent, stop::get), () -> toast("Projektdatei gespeichert"));
    }

    private void openFile(Uri from) {
        String[] id = {null};
        work("Projektdatei wird geöffnet", (percent, stop) -> id[0] = ProjectFile.load(this, from, percent, stop::get), () -> {
            switchTo(id[0]);
            String wish = Projects.wished;
            if (Projects.named(this, wish, id[0]) == null) { toast("„" + Projects.name(this, id[0]) + "“ ist geöffnet"); return; }
            // Der Name war vergeben: vorerst mit Nummer, der Nutzer entscheidet
            settleName(wish, id[0], (n, old) -> { Projects.rename(this, id[0], n); replace(id[0], old); });
        });
    }

    private void newProject() {
        askProject("Neues Projekt", Projects.free(this, Projects.suggestion(), null), null, (n, old) -> {
            String id = Projects.create(this, n);
            switchTo(id);
            replace(id, old);
        });
    }

    private interface Named { void take(String name, String replaced); }

    /** Fragt nach einem Projektnamen; replaced ist die Nummer des Projekts, das ueberschrieben werden soll, oder null. */
    private void askProject(String title, String proposal, String self, Named done) {
        askName(title, proposal, n -> {
            if (Projects.named(this, n, self) == null) done.take(n, null); else settleName(n, self, done);
        });
    }

    private void settleName(String name, String self, Named done) {
        Projects.Entry old = Projects.named(this, name, self);
        if (old == null) { done.take(name, null); return; }
        Log.i("videoschnitt", "Projektname vergeben: " + name);
        new AlertDialog.Builder(this).setTitle("„" + old.name + "“ gibt es schon").setMessage("Möchtest du das vorhandene Projekt überschreiben oder einen anderen Namen wählen?\n\nBeim Überschreiben wird das vorhandene Projekt mit allen Versionen gelöscht. Deine Videos und fertigen Filme bleiben erhalten.")
                .setNegativeButton("Abbrechen", null).setNeutralButton("Überschreiben", (d, w) -> done.take(name, old.id))
                .setPositiveButton("Name ändern", (d, w) -> askProject("Anderer Name", Projects.free(this, name, self), self, done)).show();
    }

    /** Loescht das ueberschriebene Projekt; ist es gerade offen, oeffnet sich vorher das neue. */
    private void replace(String id, String old) {
        if (old != null) {
            if (old.equals(Projects.current(this))) switchTo(id);
            Projects.delete(this, old);
        }
        refresh();
    }

    private void askName(String title, String old, java.util.function.Consumer<String> done) {
        LinearLayout box = column();
        box.setPadding(dp(22), dp(8), dp(22), 0);
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setText(old);
        input.selectAll();
        box.addView(input);
        new AlertDialog.Builder(this).setTitle(title).setView(box).setNegativeButton("Abbrechen", null)
                .setPositiveButton("Übernehmen", (d, w) -> { String n = input.getText().toString().trim(); done.accept(n.isEmpty() ? old : n); }).show();
    }

    private void askDelete(Projects.Entry e) {
        new AlertDialog.Builder(this).setTitle("„" + e.name + "“ löschen?").setMessage("Der Schnitt mit allen Versionen lässt sich nicht wiederherstellen. Deine Videos und fertigen Filme bleiben erhalten.")
                .setNegativeButton("Abbrechen", null).setPositiveButton("Projekt löschen", (d, w) -> {
                    boolean open = e.id.equals(Projects.current(this));
                    Projects.delete(this, e.id);
                    if (open) enter(Projects.current(this)); else toast("Projekt gelöscht");
                }).show();
    }

    /** Wechselt das Projekt; das bisherige ist nach jeder Aenderung schon gespeichert. */
    private void switchTo(String id) {
        closePanel();
        places[raw ? 0 : 1] = position;
        kit().edit().putInt("stelle0", (int) places[0]).putInt("stelle1", (int) places[1]).putFloat("zoom", timeline.zoom()).apply();
        enter(id);
    }

    /** Oeffnet ein Projekt, ohne sich die Stelle im bisherigen zu merken; nach dem Loeschen gehoerte sie sonst zum falschen. */
    private void enter(String id) {
        closePanel();
        Projects.open(this, id);
        bind(Projects.read(this, id));
        restoreStep();
        timeline.zoom(kit().getFloat("zoom", 0));
        saved = project.write();
        undo.clear();
        redo.clear();
        selected = -1;
        picked = null;
        markFrom = -1;
        aiming = false;
        refresh();
        load();
        checkFiles();
    }

    private void askFormat() {
        LinearLayout box = column();
        box.setPadding(dp(22), dp(8), dp(22), 0);
        RadioGroup g = radios(Project.FORMATS, project.format);
        CheckBox fill = new CheckBox(this);
        fill.setText("Bild füllen und Ränder abschneiden");
        fill.setChecked(project.fill);
        fill.setMinHeight(dp(48));
        box.addView(label("Die Stabilisierung rechnet für dieses Format und nutzt dafür das grösstmögliche Bild.", 13));
        box.addView(g);
        box.addView(fill);
        new AlertDialog.Builder(this).setTitle("Format des Films").setView(box).setNegativeButton("Abbrechen", (d, w) -> d.cancel()).setOnCancelListener(d -> { if (player == null) load(); }).setPositiveButton("Übernehmen", (d, w) -> {
            project.format = g.getCheckedRadioButtonId();
            project.fill = fill.isChecked();
            changed();
        }).show();
    }

    private void chooseMusic() { chooseMusic(false); }

    /** then: gleich danach zum Takt schneiden. */
    private void chooseMusic(boolean then) {
        thenBeat = then;
        pause();
        LinearLayout box = column();
        HorizontalScrollView strip = new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        LinearLayout moods = new LinearLayout(this);
        moods.setPadding(dp(14), 0, dp(14), 0);
        strip.addView(moods);
        box.addView(strip);
        android.widget.ListView list = new android.widget.ListView(this);
        list.setChoiceMode(android.widget.ListView.CHOICE_MODE_SINGLE);
        List<Tracks> now = new ArrayList<>();
        android.widget.ArrayAdapter<CharSequence> adapter = new android.widget.ArrayAdapter<>(this, android.R.layout.simple_list_item_single_choice, new ArrayList<>());
        list.setAdapter(adapter);
        box.addView(list, new LinearLayout.LayoutParams(-1, dp(360)));
        AlertDialog[] self = {null};
        Button online = button("Freie Musik im Internet suchen", v -> { self[0].dismiss(); searchMusic(MUSIC); });
        online.setTextColor(getColor(R.color.accent));
        Button own = button("Aus der Soundsammlung", v -> { self[0].dismiss(); showLibrary(MUSIC); });
        own.setTextColor(getColor(R.color.accent));
        LinearLayout more = new LinearLayout(this);
        more.addView(own, new LinearLayout.LayoutParams(0, -1, 1));
        more.addView(online, new LinearLayout.LayoutParams(0, -1, 1));
        box.addView(more);
        Tracks[] pick = {null};
        AlertDialog d = self[0] = new AlertDialog.Builder(this).setTitle(then ? "Zuerst ein Lied, zum Anhören antippen" : "Musik, zum Anhören antippen").setView(box)
                .setPositiveButton("Verwenden", (x, w) -> addMusic(pick[0].uri())).setNegativeButton("Abbrechen", null)
                .setNeutralButton("Eigene Datei", (x, w) -> pick(PICK_MUSIC)).setOnDismissListener(x -> silence()).create();
        Tracks.Group[] groups = Tracks.Group.values();
        Button[] tabs = new Button[groups.length + 1];
        IntConsumer show = g -> {
            now.clear();
            adapter.clear();
            for (Tracks t : Tracks.values()) if (g == 0 || t.group == groups[g - 1]) { now.add(t); adapter.add(twoLines(t.title, t.about + ", " + Math.round(t.bpm) + " Schläge")); }
            list.clearChoices();
            if (pick[0] != null && now.contains(pick[0])) list.setItemChecked(now.indexOf(pick[0]), true);
            list.setSelection(0);
            for (int i = 0; i < tabs.length; i++) tabs[i].setTextColor(getColor(i == g ? R.color.accent : R.color.text));
        };
        for (int i = 0; i < tabs.length; i++) {
            int g = i;
            tabs[i] = button(i == 0 ? "Alle" : groups[i - 1].title, v -> show.accept(g));
            moods.addView(tabs[i]);
        }
        show.accept(0);
        list.setOnItemClickListener((p, v, i, id) -> { pick[0] = now.get(i); d.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true); listen(pick[0]); });
        d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
    }

    private static final String[][] STYLES = {{"Drum and Bass", "drum and bass"}, {"Elektronisch", "electronic"}, {"Episch", "epic cinematic"}, {"Rock", "rock"}, {"Hip-Hop", "hip hop"}, {"Entspannt", "chill"}, {"Ambient", "ambient"}, {"Synthwave", "synthwave"}, {"Akustisch", "acoustic"}, {"Filmmusik", "cinematic"}, {"Techno", "techno"}, {"House", "house"}, {"Dubstep", "dubstep"}, {"Trap", "trap"}, {"Lo-Fi", "lofi"}, {"Metal", "metal"}, {"Punk", "punk"}, {"Funk", "funk"}, {"Jazz", "jazz"}, {"Reggae", "reggae"}, {"Klavier", "piano"}, {"Orchester", "orchestral"}, {"Fröhlich", "happy"}, {"Motivierend", "motivational"}, {"Düster", "dark"}};
    /** Zaehlt Suchen und Vorhoeren, damit verspaetete Antworten nichts mehr aendern. */
    private int asked;

    /** Leer; nur im automatischen Test zeigt es auf einen nachgestellten Dienst. Setzen laesst es sich nur ueber adb. */
    private static String testService() {
        try (java.util.Scanner s = new java.util.Scanner(Runtime.getRuntime().exec(new String[] {"getprop", "debug.gyrocut.musik"}).getInputStream(), "UTF-8")) {
            String v = s.hasNextLine() ? s.nextLine().trim() : "";
            return v.startsWith("http://10.0.2.2:") ? v : "";
        } catch (IOException e) { return ""; }
    }

    /** use: MUSIC und SOUND nehmen den Fund in den Film, KEEP legt nur in die Sammlung. */
    private void searchMusic(int use) {
        int from = use == SOUND ? 1 : 0;
        LinearLayout box = column();
        LinearLayout line = new LinearLayout(this);
        line.setPadding(dp(18), 0, dp(10), 0);
        EditText words = new EditText(this);
        words.setHint(from == 1 ? "Geräusch oder Stichwort" : "Stil, Stimmung oder Titel");
        words.setSingleLine();
        words.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        line.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        box.addView(line);
        HorizontalScrollView strip = new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        LinearLayout styles = new LinearLayout(this);
        styles.setPadding(dp(14), 0, dp(14), 0);
        strip.addView(styles);
        box.addView(strip);
        android.content.SharedPreferences wishes = getSharedPreferences("musiksuche", MODE_PRIVATE);
        CheckBox noises = new CheckBox(this);
        if (use != MUSIC) { noises = check(box, "Geräusche statt Lieder"); noises.setChecked(from == 1); }
        CheckBox effects = noises;
        CheckBox free = check(box, "Nur Lieder ohne Nennungspflicht");
        free.setChecked(wishes.getBoolean("frei", false));
        TextView state = label("Suche nach einem Stil oder tippe einen an.", 13);
        state.setPadding(dp(22), dp(4), dp(22), dp(4));
        box.addView(state);
        TextView loading = label("", 13);
        loading.setTextColor(getColor(R.color.accent));
        loading.setPadding(dp(22), dp(6), dp(22), 0);
        probe = new Probe(this, state);
        probe.setPadding(dp(8), 0, dp(22), 0);
        box.addView(probe);
        Probe mine = probe; // der naechste Dialog kann schon offen sein, wenn dieser sein Ende meldet
        android.widget.ListView list = new android.widget.ListView(this);
        list.setChoiceMode(android.widget.ListView.CHOICE_MODE_SINGLE);
        List<Openverse.Song> songs = new ArrayList<>();
        android.widget.ArrayAdapter<CharSequence> adapter = new android.widget.ArrayAdapter<>(this, android.R.layout.simple_list_item_single_choice, new ArrayList<>());
        list.setAdapter(adapter);
        box.addView(list, new LinearLayout.LayoutParams(-1, dp(Math.max(180, getResources().getConfiguration().screenHeightDp - (use == MUSIC ? 476 : 524)))));
        TextView note = label("Alles hier darf in Videos verwendet und veröffentlicht werden. Bei CC BY musst du den Urheber nennen, den Text dafür bekommst du beim Export. Bei CC0 und Gemeinfreiem ist keine Nennung nötig. " + Openverse.NOTE, 12);
        note.setTextColor(getColor(R.color.muted));
        note.setPadding(dp(22), dp(6), dp(22), 0);
        // Am selben Platz: kaeme beim Laden eine Zeile dazu, rutschten die Knoepfe aus dem Bild
        FrameLayout foot = new FrameLayout(this);
        foot.addView(note);
        foot.addView(loading);
        box.addView(foot);
        Openverse.Song[] pick = {null};
        Openverse.Search[] search = {null};
        // laeuft gerade ein Abruf; darf beim Blaettern von selbst weitergeladen werden
        boolean[] busy = {false}, flow = {false};
        AlertDialog d = new AlertDialog.Builder(this).setTitle(use == MUSIC ? "Freie Musik" : "Freie Musik und Geräusche").setView(box).setPositiveButton(use == KEEP ? "In die Sammlung" : "Verwenden", (x, w) -> fetch(pick[0], use))
                .setNegativeButton(use == KEEP ? "Fertig" : "Abbrechen", (x, w) -> x.cancel()).setOnCancelListener(x -> { if (use == KEEP) showLibrary(collecting); }).setNeutralButton(use == KEEP ? null : "In die Sammlung", null).create();
        Runnable[] again = {null};
        int[] tries = {0};
        Runnable next = again[0] = () -> {
            if (busy[0]) return;
            busy[0] = true;
            int turn = ++asked;
            Openverse.Search now = search[0];
            if (songs.isEmpty()) state.setText("Suche läuft …");
            new Thread(() -> {
                List<Openverse.Song> got = null;
                String problem = null;
                Openverse.Busy full = null;
                try { got = now.next(); } catch (Openverse.Busy e) { full = e; Log.i("videoschnitt", "Musiksuche wartet " + e.waitMs); } catch (IOException | RuntimeException e) { Log.w("videoschnitt", "Musiksuche", e); problem = e.getMessage(); }
                List<Openverse.Song> result = got;
                String trouble = problem;
                Openverse.Busy wait = full;
                runOnUiThread(() -> {
                    if (turn != asked || isDestroyed()) return;
                    if (wait != null && wait.soon() && ++tries[0] <= 3) { // gleich von selbst weiter, solange der Dialog offen bleibt
                        long end = android.os.SystemClock.elapsedRealtime() + wait.waitMs + 500;
                        new Runnable() {
                            @Override public void run() {
                                if (turn != asked || isDestroyed()) return;
                                long left = end - android.os.SystemClock.elapsedRealtime();
                                if (left <= 0) { busy[0] = false; again[0].run(); return; }
                                if (pick[0] == null) state.setText("Der Musikdienst nimmt gerade keine Anfragen an. Weiter in " + (left + 999) / 1000 + " s …");
                                state.postDelayed(this, 1000);
                            }
                        }.run();
                        return;
                    }
                    if (result != null) tries[0] = 0;
                    busy[0] = false;
                    flow[0] = result != null && !result.isEmpty();
                    if (result == null) { state.setText(wait != null ? (wait.waitMs > 3_600_000 ? "Der Musikdienst erlaubt pro Tag nur eine begrenzte Zahl an Suchen, für dein Netz ist sie erreicht. " : "") + "Neue Suchen gehen erst wieder ab " + Openverse.when(java.time.LocalDateTime.now(), wait.waitMs) + ". In einem anderen Netz geht es oft sofort, etwa mit mobilen Daten statt WLAN. Deine Soundsammlung und die mitgelieferten Lieder gehen immer." : trouble == null ? "Die Suche hat nicht geklappt" : trouble); }
                    if (adapter.getCount() > songs.size()) adapter.remove(adapter.getItem(songs.size()));
                    if (result != null) for (Openverse.Song s : result) {
                        songs.add(s);
                        adapter.add(twoLines(s.title, s.artist + ", " + s.durationMs / 60000 + String.format(Locale.ROOT, ":%02d", s.durationMs / 1000 % 60) + ", " + s.license + ", " + s.source));
                    }
                    if (now.more() || result == null) adapter.add(result == null ? twoLines("Erneut versuchen", "Dieselbe Suche noch einmal") : twoLines("Mehr anzeigen", "Weitere Treffer laden"));
                    // Beim Vorhoeren bleibt der Name des Lieds stehen
                    if (result != null && pick[0] == null) state.setText(songs.isEmpty() ? now.more() ? "Hier ist nichts Passendes dabei. Lade weitere Treffer." : now.free ? "Nichts ohne Nennungspflicht gefunden. Versuche ein anderes Wort oder schalte den Filter aus." : "Nichts gefunden. Versuche ein anderes Wort."
                            : songs.size() + (now.more() ? "+" : "") + (now.effects ? songs.size() == 1 && !now.more() ? " Geräusch zu „" : " Geräusche zu „" : songs.size() == 1 && !now.more() ? " Lied zu „" : " Lieder zu „") + now.queries.get(0) + "“" + (now.wider() ? " und Ähnlichem" : "") + ", zum Anhören antippen");
                    Log.i("videoschnitt", "Musiksuche " + songs.size());
                });
            }, "Musiksuche").start();
        };
        String[] last = {null};
        java.util.function.Consumer<String> start = q -> {
            Openverse.Search fresh = new Openverse.Search(q, free.isChecked(), effects.isChecked(), testService(), new java.io.File(getCacheDir(), "musiksuche"));
            if (!fresh.more()) return;
            last[0] = q;
            ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(words.getWindowToken(), 0);
            silence();
            search[0] = fresh;
            tries[0] = 0;
            busy[0] = flow[0] = false;
            pick[0] = null;
            songs.clear();
            adapter.clear();
            list.clearChoices();
            d.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            d.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(false);
            next.run();
        };
        free.setOnCheckedChangeListener((v, on) -> {
            wishes.edit().putBoolean("frei", on).apply();
            if (last[0] != null) start.accept(last[0]);
        });
        line.addView(button("Suchen", v -> start.accept(words.getText().toString())));
        words.setOnEditorActionListener((v, action, e) -> { start.accept(words.getText().toString()); return true; });
        Runnable offer = () -> {
            styles.removeAllViews();
            for (String[] s : effects.isChecked() ? NOISES : STYLES) styles.addView(button(s[0], v -> { words.setText(s[1]); start.accept(s[1]); }));
            words.setHint(effects.isChecked() ? "Geräusch oder Stichwort" : "Stil, Stimmung oder Titel");
        };
        offer.run();
        effects.setOnCheckedChangeListener((v, on) -> {
            offer.run();
            strip.scrollTo(0, 0);
            if (!words.getText().toString().trim().isEmpty()) start.accept(words.getText().toString());
        });
        list.setOnItemClickListener((p, v, i, id) -> {
            if (i >= songs.size()) { list.setItemChecked(i, false); if (pick[0] != null) list.setItemChecked(songs.indexOf(pick[0]), true); next.run(); return; }
            pick[0] = songs.get(i);
            d.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
            d.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(true);
            probe.play(pick[0]);
        });
        // Kurz vor dem Ende der Liste gleich weiterladen
        list.setOnScrollListener(new android.widget.AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(android.widget.AbsListView view, int now) { }
            @Override public void onScroll(android.widget.AbsListView view, int first, int seen, int all) {
                if (first > 0 && flow[0] && !busy[0] && search[0].more() && first + seen >= all - 5) next.run();
            }
        });
        d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        d.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(false);
        // Beim Sammeln bleibt die Suche offen, damit gleich mehreres hineinkommt
        d.getButton(use == KEEP ? AlertDialog.BUTTON_POSITIVE : AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> gather(pick[0]));
        Runnable mineToo = queueView = () -> {
            int open = Downloads.open(), sum = 0;
            for (Downloads.Item i : Downloads.all()) if (i.state != Downloads.FAILED) sum += i.percent;
            loading.setVisibility(open == 0 ? View.GONE : View.VISIBLE);
            note.setVisibility(open == 0 ? View.VISIBLE : View.INVISIBLE);
            loading.setText(open == 0 ? "" : "↓ " + open + (open == 1 ? " Sound lädt" : " Sounds laden") + " in die Sammlung, " + sum / open + " %");
        };
        queueView.run();
        d.setOnDismissListener(x -> { asked++; mine.stop(); if (probe == mine) probe = null; if (queueView == mineToo) queueView = null; });
    }

    private static final String[][] NOISES = {{"Zischen", "whoosh"}, {"Aufprall", "impact"}, {"Anschwellen", "riser"}, {"Drohne", "drone"}, {"Motor", "engine"}, {"Wind", "wind"}, {"Meer", "ocean"}, {"Regen", "rain"}, {"Donner", "thunder"}, {"Vögel", "birds"}, {"Stadt", "city"}, {"Applaus", "applause"}, {"Klick", "click"}, {"Kamera", "camera shutter"}, {"Störung", "glitch"}, {"Explosion", "explosion"}, {"Herzschlag", "heartbeat"}, {"Countdown", "countdown"}};

    /** Stellt einen Fund fuer die Sammlung an; gesucht und gesammelt wird weiter. */
    private void gather(Openverse.Song s) {
        if (s == null) return;
        if (Library.find(this, s) != null) { toast("„" + s.title + "“ ist schon in der Sammlung"); return; }
        if (!Downloads.add(this, s, testService())) { toast("„" + s.title + "“ wird schon geladen"); return; }
        toast("„" + s.title + "“ wird geladen. Du kannst weitersuchen.");
    }

    private Button sounds;
    /** Zeigt im offenen Dialog den Stand der Warteschlange, sonst null. */
    private Runnable queueView;
    /** Liste der offenen Sammlung, sonst null. */
    private Runnable libraryView;

    private final Downloads.Listener queue = new Downloads.Listener() {
        @Override public void onQueue() { showQueue(); }
        @Override public void onLoaded(Downloads.Item i, String trouble) {
            int left = Downloads.open();
            toast(trouble != null ? "„" + i.song.title + "“ konnte nicht geladen werden: " + trouble : "„" + i.song.title + "“ ist in der Sammlung" + (left == 0 ? "" : left == 1 ? ", noch ein Sound" : ", noch " + left + " Sounds"));
            if (trouble == null && libraryView != null) libraryView.run();
        }
    };

    /** Neben dem Lautsprecher steht, wie viele Sounds noch laden; ein Ausrufezeichen heisst, dass etwas nicht geklappt hat. */
    private void showQueue() {
        int open = Downloads.open(), bad = Downloads.all().size() - open;
        sounds.setText(open > 0 ? "↓ " + open : bad > 0 ? "!" : "");
        int colour = getColor(open > 0 || bad > 0 ? R.color.accent : R.color.text);
        sounds.setTextColor(colour);
        sounds.setCompoundDrawableTintList(open > 0 || bad > 0 ? android.content.res.ColorStateList.valueOf(colour) : null);
        sounds.setCompoundDrawablePadding(open > 0 || bad > 0 ? dp(4) : 0);
        if (Build.VERSION.SDK_INT >= 30) sounds.setStateDescription(open > 0 ? open + " werden geladen" : bad > 0 ? bad + " nicht geladen" : null);
        if (queueView != null) queueView.run();
    }

    /** Die Warteschlange in der Sammlung: je Sound eine Zeile mit Stand und Abbrechen oder neuem Versuch. */
    private void fillQueue(LinearLayout box) {
        List<Downloads.Item> all = Downloads.all();
        // Solange dieselben Zeilen dastehen, nur den Stand aendern; sonst ginge ein Tippen auf die Knoepfe verloren
        StringBuilder key = new StringBuilder();
        for (Downloads.Item i : all) key.append(i.song.credit()).append(i.state);
        if (key.toString().equals(box.getTag())) {
            for (Downloads.Item i : all) if (i.state == Downloads.RUNNING) {
                View row = box.getChildAt(1 + all.indexOf(i));
                ((TextView) ((LinearLayout) row).getChildAt(0)).setText(twoLines(i.song.title, "lädt, " + i.percent + " %"));
                ((ProgressBar) ((LinearLayout) row).getChildAt(1)).setProgress(i.percent);
            }
            return;
        }
        box.setTag(key.toString());
        box.removeAllViews();
        box.setVisibility(all.isEmpty() ? View.GONE : View.VISIBLE);
        if (all.isEmpty()) return;
        int open = Downloads.open();
        TextView title = label(open > 0 ? "Warteschlange: " + open + (open == 1 ? " Sound" : " Sounds") : "Nicht geladen", 13);
        title.setTextColor(getColor(R.color.accent));
        title.setPadding(dp(8), dp(4), 0, 0);
        box.addView(title);
        for (Downloads.Item i : all) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = label("", 15);
            name.setText(twoLines(i.song.title, i.state == Downloads.FAILED ? i.trouble : i.state == Downloads.WAITING ? "wartet" : "lädt, " + i.percent + " %"));
            name.setPadding(dp(8), dp(4), dp(4), dp(4));
            row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            if (i.state == Downloads.FAILED) {
                Button again = button("Erneut", v -> Downloads.retry(this, i));
                again.setTextColor(getColor(R.color.accent));
                row.addView(again);
            } else if (i.state == Downloads.RUNNING) {
                ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
                bar.setProgress(i.percent);
                row.addView(bar, new LinearLayout.LayoutParams(dp(90), -2));
            }
            Button stop = button("✕", v -> Downloads.remove(i));
            stop.setContentDescription(i.song.title + " abbrechen");
            row.addView(stop);
            box.addView(row);
        }
    }

    private void fetch(Openverse.Song s, int use) {
        Library.Entry have = Library.find(this, s);
        java.io.File[] file = {null};
        work(s.effect ? "Geräusch wird geladen" : "Lied wird geladen", (percent, stop) -> file[0] = have != null ? new java.io.File(Library.folder(this), have.file) : Openverse.load(s, Projects.songs(this), testService(), percent, stop::get), () -> {
            if (use == SOUND) addSound(Uri.fromFile(file[0]), s.title, s.credit()); else addMusic(Uri.fromFile(file[0]), s.title, s.credit());
        });
    }

    // ---------- Soundsammlung ----------

    private static final int KEEP = 0, MUSIC = 1, SOUND = 2;

    private void chooseSound() {
        pause();
        new AlertDialog.Builder(this).setTitle("Ton hinzufügen").setItems(new String[] {"Aus der Soundsammlung", "Aus dem Internet", "Eigene Datei"}, (d, i) -> { if (i == 0) showLibrary(SOUND); else if (i == 1) searchMusic(SOUND); else pick(PICK_SOUND); })
                .setNegativeButton("Abbrechen", null).show();
    }

    private void collect(List<Uri> uris) {
        int[] done = {0};
        work("Wird in die Sammlung kopiert", (percent, stop) -> {
            int at = 0;
            for (Uri u : uris) {
                if (stop.get()) return;
                try { Library.copy(this, Media.sound(this, u), stop::get); done[0]++; } catch (IOException | RuntimeException e) { Log.w("videoschnitt", "Sammlung", e); }
                percent.accept(100 * ++at / uris.size());
            }
        }, () -> {
            Log.i("videoschnitt", "Sammlung: " + done[0] + " Dateien");
            int bad = uris.size() - done[0];
            if (bad > 0) toast(bad == 1 ? "Eine Datei liess sich nicht übernehmen" : bad + " Dateien liessen sich nicht übernehmen");
            showLibrary(collecting);
        });
    }

    /** Wofuer die Sammlung zuletzt offen war; nach dem Hinzufuegen geht es dort weiter. */
    private int collecting;

    /** use: KEEP nur ansehen und ordnen, MUSIC und SOUND nehmen den gewaehlten Eintrag in den Film. */
    private void showLibrary(int use) {
        pause();
        collecting = use;
        LinearLayout box = column();
        LinearLayout tabs = new LinearLayout(this);
        tabs.setPadding(dp(14), 0, dp(14), 0);
        box.addView(tabs);
        TextView state = label("", 13);
        state.setPadding(dp(22), dp(4), dp(22), dp(4));
        box.addView(state);
        probe = new Probe(this, state);
        probe.setPadding(dp(8), 0, dp(22), 0);
        box.addView(probe);
        Probe mine = probe;
        LinearLayout rows = column();
        rows.setPadding(dp(14), 0, dp(6), 0);
        ScrollView scroll = new ScrollView(this);
        LinearLayout both = column(), line = column();
        line.setPadding(dp(14), 0, dp(6), 0);
        both.addView(line);
        both.addView(rows);
        scroll.addView(both);
        box.addView(scroll, new LinearLayout.LayoutParams(-1, dp(Math.max(160, Math.min(380, getResources().getConfiguration().screenHeightDp - 450)))));
        AlertDialog[] self = {null};
        LinearLayout add = new LinearLayout(this);
        add.setPadding(dp(14), 0, dp(14), 0);
        for (boolean net : new boolean[] {true, false}) {
            Button b = button(net ? "Aus dem Internet" : "Aus Dateien", v -> { self[0].dismiss(); if (net) searchMusic(KEEP); else pick(PICK_LIBRARY); });
            b.setTextColor(getColor(R.color.accent));
            add.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
        }
        box.addView(add);
        if (!missingNature().isEmpty()) {
            Button b = button("Echte Naturgeräusche holen", v -> { self[0].dismiss(); askNature(); });
            b.setTextColor(getColor(R.color.accent));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.setMargins(dp(14), 0, dp(14), 0);
            box.addView(b, p);
        }
        Library.Entry[] chosen = {null};
        AlertDialog.Builder make = new AlertDialog.Builder(this).setTitle("Soundsammlung").setView(box).setNegativeButton(use == KEEP ? "Schliessen" : "Abbrechen", null);
        if (use != KEEP) make.setPositiveButton("Verwenden", (x, w) -> { Library.Entry e = chosen[0]; if (use == MUSIC) addMusic(e.uri(this), e.name, e.credit); else addSound(e.uri(this), e.name, e.credit); });
        AlertDialog d = self[0] = make.create();
        int[] group = {use == MUSIC ? 1 : use == SOUND && Library.list(this).stream().anyMatch(e -> e.kind == Library.NOISE) ? 2 : 0};
        Runnable[] fill = {null};
        String[] names = {"Alle", "Musik", "Geräusche"};
        for (int i = 0; i < names.length; i++) { int g = i; tabs.addView(button(names[i], v -> { group[0] = g; fill[0].run(); })); }
        fill[0] = () -> {
            for (int i = 0; i < names.length; i++) ((Button) tabs.getChildAt(i)).setTextColor(getColor(i == group[0] ? R.color.accent : R.color.text));
            List<Library.Entry> all = Library.list(this);
            rows.removeAllViews();
            for (Library.Entry e : all) {
                if (group[0] > 0 && e.kind != group[0] - 1) continue;
                LinearLayout row = new LinearLayout(this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                Button name = button("", v -> {
                    chosen[0] = e;
                    for (int i = 0; i < rows.getChildCount(); i++) if (rows.getChildAt(i) instanceof LinearLayout) ((Button) ((LinearLayout) rows.getChildAt(i)).getChildAt(0)).setTextColor(getColor(rows.getChildAt(i) == row ? R.color.accent : R.color.text));
                    if (use != KEEP) d.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                    Openverse.Song s = new Openverse.Song();
                    s.title = e.name; s.url = e.uri(this).toString(); s.durationMs = e.durationMs;
                    probe.play(s);
                });
                long sec = Math.round(e.durationMs / 1000.0);
                name.setText(twoLines(e.name, (e.kind == Library.NOISE ? "Geräusch, " : "Musik, ") + (e.durationMs < 9500 ? seconds(e.durationMs / 1000.0) : sec / 60 + String.format(Locale.ROOT, ":%02d", sec % 60)) + (e.credit.isEmpty() ? "" : Openverse.owed(e.credit) ? ", mit Nennung" : ", ohne Nennung")));
                name.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                if (chosen[0] != null && chosen[0].file.equals(e.file)) name.setTextColor(getColor(R.color.accent));
                row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
                Button more = button("⋮", null);
                more.setTextSize(20);
                more.setContentDescription("Mehr zu " + e.name);
                more.setOnClickListener(v -> {
                    android.widget.PopupMenu m = new android.widget.PopupMenu(this, more);
                    m.getMenu().add("Umbenennen").setOnMenuItemClickListener(i -> { askName("Sound umbenennen", e.name, n -> { e.name = n; keepEntry(e); fill[0].run(); }); return true; });
                    m.getMenu().add(e.kind == Library.NOISE ? "Zur Musik" : "Zu den Geräuschen").setOnMenuItemClickListener(i -> { e.kind = e.kind == Library.NOISE ? Library.MUSIC : Library.NOISE; keepEntry(e); fill[0].run(); return true; });
                    if (!e.credit.isEmpty()) m.getMenu().add("Herkunft und Lizenz").setOnMenuItemClickListener(i -> { new AlertDialog.Builder(this).setTitle(e.name).setMessage(e.credit).setPositiveButton("Kopieren", (x, w) -> copyCredit(e.credit)).setNegativeButton("Schliessen", null).show(); return true; });
                    m.getMenu().add("Löschen").setOnMenuItemClickListener(i -> {
                        new AlertDialog.Builder(this).setTitle("„" + e.name + "“ löschen?").setMessage("Filme, die den Sound schon verwenden, behalten ihn.").setNegativeButton("Abbrechen", null).setPositiveButton("Löschen", (x, w) -> {
                            silence();
                            StringBuilder used = new StringBuilder(Projects.everything(this)).append(project.write().replace("\\/", "/"));
                            for (ArrayDeque<String> l : java.util.Arrays.asList(undo, redo)) for (String u : l) used.append(u.replace("\\/", "/"));
                            try { Library.remove(this, e, used.toString()); } catch (IOException x2) { toast(x2.getMessage()); }
                            if (chosen[0] != null && chosen[0].file.equals(e.file)) { chosen[0] = null; if (use != KEEP) d.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false); }
                            fill[0].run();
                        }).show();
                        return true;
                    });
                    m.show();
                });
                row.addView(more);
                rows.addView(row);
            }
            if (rows.getChildCount() == 0) {
                TextView none = label(all.isEmpty() ? "Hier sammelst du Lieder und Geräusche für alle deine Filme. Sie liegen dann auf dem Handy und gehen auch ohne Internet." : "In dieser Gruppe ist noch nichts.", 14);
                none.setPadding(dp(8), dp(14), dp(8), dp(14));
                rows.addView(none);
            }
            if (chosen[0] == null) state.setText(all.isEmpty() ? "Noch leer" : all.size() == 1 ? "1 Sound, zum Anhören antippen" : all.size() + " Sounds, zum Anhören antippen");
        };
        fill[0].run();
        Runnable list = libraryView = fill[0], shown = queueView = () -> fillQueue(line);
        queueView.run();
        d.setOnDismissListener(x -> { mine.stop(); if (probe == mine) probe = null; if (libraryView == list) libraryView = null; if (queueView == shown) queueView = null; });
        d.show();
        if (use != KEEP) d.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        Log.i("videoschnitt", "Sammlung offen: " + Library.list(this).size());
    }

    private List<Openverse.Song> missingNature() {
        java.util.Set<String> there = new java.util.HashSet<>();
        for (Library.Entry e : Library.list(this)) there.add(e.credit);
        List<Openverse.Song> out = Nature.songs();
        out.removeIf(s -> there.contains(s.credit()) || Downloads.find(s) != null);
        return out;
    }

    /** Fertige Auswahl gemeinfreier Naturaufnahmen, alles vorgewaehlt. */
    private void askNature() {
        List<Openverse.Song> all = missingNature();
        String[] names = new String[all.size()];
        boolean[] on = new boolean[names.length];
        for (int i = 0; i < names.length; i++) { names[i] = all.get(i).title + "\n" + all.get(i).source; on[i] = true; }
        LinearLayout head = column();
        head.setPadding(dp(22), dp(18), dp(22), dp(6));
        head.addView(label("Echte Naturgeräusche", 20));
        head.addView(label("In Nationalparks der USA aufgenommen und gemeinfrei, eine Nennung ist nicht nötig. Lade sie am besten im WLAN.", 13));
        new AlertDialog.Builder(this).setCustomTitle(head).setMultiChoiceItems(names, on, (d, i, now) -> on[i] = now).setNegativeButton("Abbrechen", (d, w) -> showLibrary(collecting)).setPositiveButton("Laden", (d, w) -> {
            List<Openverse.Song> want = new ArrayList<>();
            for (int i = 0; i < on.length; i++) if (on[i]) want.add(all.get(i));
            if (want.isEmpty()) { showLibrary(collecting); return; }
            for (Openverse.Song x : want) Downloads.add(this, x, "");
            showLibrary(collecting);
        }).show();
    }

    private void keepEntry(Library.Entry e) {
        try { Library.keep(this, e); } catch (IOException x) { toast(x.getMessage()); }
    }

    /** Im Film laeuft Musik, deren Herkunft genannt werden muss. */
    private boolean credited() { return !credits().isEmpty(); }

    /** Alle Nennungen, die der Film verlangt, je eine Zeile. */
    private String credits() {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        List<Project.Sound> all = new ArrayList<>(project.sounds);
        if (project.music != null) all.add(0, project.music);
        for (Project.Sound s : all) if (s.volume > 0 && Openverse.owed(s.credit)) out.add(s.credit);
        return String.join("\n", out);
    }

    private void showCredit() {
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Musiknachweis").setMessage("Setze beim Veröffentlichen diesen Text in die Beschreibung:\n\n" + credits())
                .setNegativeButton("Schliessen", null).setPositiveButton("Kopieren", (x, w) -> copyCredit()).show();
        TextView words = d.findViewById(android.R.id.message);
        if (words != null) words.setTextIsSelectable(true);
    }

    private void copyCredit() { copyCredit(credits()); }

    private void copyCredit(String text) {
        ((android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(android.content.ClipData.newPlainText("Musiknachweis", text));
        toast("Musiknachweis kopiert");
    }

    private void listen(Tracks t) {
        silence();
        sample = android.media.MediaPlayer.create(this, t.resource);
        if (sample == null) return;
        sample.seekTo((int) Math.max(0, t.peak * 240000 / t.bpm - 1500)); // kurz vor dem Hoehepunkt
        sample.start();
    }

    private void silence() {
        if (sample != null) { sample.release(); sample = null; }
        if (probe != null) probe.stop();
    }

    // ---------- Taktschnitt ----------

    /** Stufen des Schnitttempos: 2, 4, 8 bis 128 Schlaege je Einstellung. */
    private static final String[] PACES = {"sehr schnell", "schnell", "mittel", "ruhig", "sehr ruhig", "lange Einstellungen", "fast keine"};

    private static String seconds(double s) { return s < 9.5 ? String.format(Locale.GERMAN, "%.1f Sekunden", s) : Math.round(s) + " Sekunden"; }

    /** Filmlaenge zur Stellung des Reglers: bis 15 Minuten in Schritten von 5 Sekunden, darueber von 30. */
    private static long filmOf(int step) { return step < 180 ? (step + 1) * 5000L : 900_000 + (step - 179) * 30_000L; }

    private void askBeat() {
        if (project.music == null) { chooseMusic(true); return; }
        Beats beats = project.music.beats;
        if (beats == null || !beats.found()) { toast("In diesem Stück ist kein Takt zu erkennen. Nimm ein anderes Lied."); chooseMusic(true); return; }
        List<Project.Clip> material = project.material;
        long total = 0;
        for (Project.Clip c : material) for (Parts.Part p : project.parts(c)) if (p.kind != Parts.BANNED) total += p.to - p.from;
        int most = (int) Math.max(1, total <= 900_000 ? total / 5000 : 180 + (total - 900_000) / 30_000);

        LinearLayout box = column();
        box.setPadding(dp(22), dp(8), dp(22), 0);
        Runnable[] longer = {null};
        SeekBar length = slider(box, most - 1, Math.min(most, kept("takt.laenge", 12)) - 1, i -> { if (longer[0] != null) longer[0].run(); return "Länge höchstens " + clock(filmOf(i)).replaceAll(",.*", ""); });
        length.setContentDescription("Filmlänge");
        TextView limit = label("", 13);
        box.addView(limit);
        // Wer frueher die Stufe Ruhig hatte, beginnt eine Stufe ruhiger als bisher
        int before = new int[] {3, 1, 0}[Math.max(0, Math.min(2, kept("takt.tempo", 1)))];
        double[] least = {kept("takt.mindest", 0) / 2.0};
        IntFunction<String> often = i -> "Schnitte: " + PACES[i] + ", etwa alle " + seconds(Math.max(least[0], (2 << i) * 60 / beats.bpm));
        SeekBar pace = slider(box, PACES.length - 1, kept("takt.stufe", before), often);
        pace.setContentDescription("Schnitttempo");
        TextView paceText = (TextView) box.getChildAt(box.getChildCount() - 2);
        Button spots = button("", null);
        spots.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        spots.setPadding(0, 0, 0, 0);
        spots.setTextColor(getColor(R.color.accent));
        spots.setContentDescription("Schnittstellen im Lied");
        box.addView(spots);
        RadioGroup where = radios(new String[] {"Nur an meinen Stellen schneiden", "Dazwischen darf die App selbst schneiden"}, kept("takt.nur", 1) == 1 ? 0 : 1);
        box.addView(where);
        TextView reach = label("", 13);
        box.addView(reach);
        EditText title = new EditText(this);
        title.setHint("Titel am Anfang (freiwillig)");
        title.setSingleLine();
        title.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        // Wer den Titel aus dem Film geloescht hat, bekommt ihn nicht wieder vorgeschlagen
        if (project.plan == null) title.setText(kit().getString("takt.titel", ""));
        for (Project.Text t : project.texts) if (t.title) title.setText(t.text);
        box.addView(title);
        Theme[] theme = {project.theme};
        Button style = button("Theme: " + theme[0].title, null);
        style.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        style.setPadding(0, 0, 0, 0);
        style.setTextColor(getColor(R.color.accent));
        style.setOnClickListener(v -> pickTheme(theme[0], t -> { theme[0] = t; style.setText("Theme: " + t.title); }));
        box.addView(style);
        int good = 0, bad = 0;
        for (Project.Mark m : project.marks) if (m.wanted) good++; else bad++;
        TextView marks = label(good + bad == 0 ? "Unter „Aufnahmen“ legst du mit „Markieren“ fest, was unbedingt hinein soll und was gesperrt ist." : "Markiert: " + good + " müssen rein, " + bad + " gesperrt", 13);
        marks.setPadding(0, 0, 0, dp(8));
        box.addView(marks);
        // Was die meisten so lassen koennen, steht zugeklappt dahinter
        Button open = button("", null);
        open.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        open.setPadding(0, 0, 0, 0);
        open.setTextColor(getColor(R.color.accent));
        open.setContentDescription("Weitere Einstellungen");
        box.addView(open);
        LinearLayout rest = column();
        box.addView(rest);
        SeekBar shortest = slider(rest, 40, kept("takt.mindest", 0), i -> {
            least[0] = i / 2.0;
            paceText.setText(often.apply(pace.getProgress()));
            if (longer[0] != null) longer[0].run();
            return "Mindestlänge je Clip: " + (i == 0 ? "aus" : seconds(i / 2.0));
        });
        shortest.setContentDescription("Mindestlänge");
        RadioGroup order = radios(new String[] {"Szenen in der Reihenfolge der Aufnahmen", "Szenen zufällig gemischt"}, kept("takt.folge", 0));
        rest.addView(order);
        SeekBar lead = slider(rest, 60, kept("takt.vorlauf", 0), i -> {
            long ms = Math.min(i * 500L, filmOf(length.getProgress()) / 2);
            if (longer[0] != null) longer[0].run();
            return i == 0 ? "Die Musik setzt sofort ein" : "Die Musik setzt nach " + seconds(ms / 1000.0) + " ein" + (ms < i * 500L ? ", höchstens zur Hälfte des Films" : "");
        });
        lead.setContentDescription("Zeit bis zur Musik");
        java.util.function.LongSupplier wait = () -> Math.min(lead.getProgress() * 500L, filmOf(length.getProgress()) / 2);
        CheckBox strong = check(rest, "Mit der stärksten Stelle des Liedes beginnen");
        strong.setChecked(kept("takt.stark", 1) == 1);
        // Wer die Stelle selbst verschiebt, will nicht mehr die staerkste
        SongStart start = new SongStart(project.music, () -> filmOf(length.getProgress()) - wait.getAsLong(), false, () -> strong.setChecked(false));
        start.strongest(strong.isChecked());
        longer[0] = () -> {
            start.tell();
            long film = filmOf(length.getProgress());
            int all = project.music.cuts.size(), in = 0;
            boolean only = all > 0 && !(where.getCheckedRadioButtonId() != 0);
            for (long c : project.music.cuts) if (c > start.ms() + 80 && c < start.ms() + film - wait.getAsLong()) in++;
            spots.setText(twoLines("Schnittstellen im Lied ▸", all == 0 ? "Beim Anhören selbst markieren, wo geschnitten werden soll" : all == 1 ? "1 Stelle markiert" : all + " Stellen markiert"));
            where.setVisibility(all == 0 ? View.GONE : View.VISIBLE);
            reach.setText(in == all ? "" : in + " von " + all + " Stellen liegen in dem Teil des Lieds, den der Film benutzt. Länge und Liedbeginn bestimmen ihn.");
            reach.setVisibility(in == all ? View.GONE : View.VISIBLE);
            for (View v : new View[] {pace, paceText, shortest}) { v.setEnabled(!only); v.setAlpha(only ? 0.4f : 1); }
            StringBuilder says = new StringBuilder();
            if (length.getProgress() == length.getMax()) says.append("Mehr geht nicht: So lang sind deine Aufnahmen ohne die gesperrten Stellen. ");
            if (film - wait.getAsLong() > beats.times[beats.times.length - 1] - start.ms()) says.append("Das Lied ist kürzer und wiederholt sich im Takt. ");
            long clips = only ? in + 1 : Math.round(film / Math.max(least[0] * 1000, (2 << pace.getProgress()) * 60_000 / beats.bpm));
            if (clips > 300) says.append("Das werden etwa ").append(clips).append(" Clips, Vorschau und Export brauchen dann länger.");
            limit.setText(says.toString().trim());
            limit.setVisibility(says.length() == 0 ? View.GONE : View.VISIBLE);
        };
        longer[0].run();
        where.setOnCheckedChangeListener((g, id) -> longer[0].run());
        spots.setOnClickListener(v -> {
            start.stop();
            editCuts(() -> {
                // Wer Stellen markiert, will genau diesen Teil des Lieds und nicht irgendeine starke Stelle
                if (!project.music.cuts.isEmpty()) strong.setChecked(false);
                if (!project.music.cuts.isEmpty() && project.music.cuts.get(0) < start.ms()) start.begin(0);
                longer[0].run();
            });
        });
        rest.addView(start);
        strong.setOnCheckedChangeListener((v, on) -> start.strongest(on));
        CheckBox ramps = check(rest, "Einzelne Teile passend zur Musik beschleunigen");
        ramps.setChecked(kept("takt.rampen", 1) == 1);
        LinearLayout fast = column();
        SeekBar fastest = slider(fast, FASTEST.length - 1, kept("takt.schnellstens", 2), i -> "Höchstens " + FASTEST[i] + "-fache Geschwindigkeit");
        fastest.setContentDescription("Höchste Geschwindigkeit");
        rest.addView(fast);
        fast.setVisibility(ramps.isChecked() ? View.VISIBLE : View.GONE);
        ramps.setOnCheckedChangeListener((v, on) -> fast.setVisibility(on ? View.VISIBLE : View.GONE));
        CheckBox mute = check(rest, "Originalton stummschalten");
        mute.setChecked(kept("takt.stumm", 1) == 1);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        AlertDialog[] self = {null};
        if (!project.clips.isEmpty()) {
            Button only = button("Nur den jetzigen Schnitt auf den Takt rücken", v -> { self[0].dismiss(); align(); });
            only.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            only.setPadding(0, 0, 0, 0);
            only.setTextColor(getColor(R.color.accent));
            rest.addView(only);
        }
        boolean[] wide = {kept("takt.mehr", 0) == 1};
        Runnable fold = () -> {
            rest.setVisibility(wide[0] ? View.VISIBLE : View.GONE);
            List<String> own = new ArrayList<>();
            if (shortest.getProgress() > 0) own.add("mindestens " + seconds(shortest.getProgress() / 2.0) + " je Clip");
            if (order.getCheckedRadioButtonId() != 0) own.add("gemischt");
            if (lead.getProgress() > 0) own.add("Musik nach " + seconds(wait.getAsLong() / 1000.0));
            if (!strong.isChecked()) own.add("Liedbeginn selbst gewählt");
            if (!ramps.isChecked()) own.add("ohne Tempowechsel");
            if (!mute.isChecked()) own.add("mit Originalton");
            open.setText(wide[0] ? "Weitere Einstellungen ▴" : twoLines("Weitere Einstellungen ▾", own.isEmpty() ? "Reihenfolge, Liedbeginn, Tempo, Originalton" : String.join(", ", own)));
        };
        fold.run();
        open.setOnClickListener(v -> {
            wide[0] = !wide[0];
            keep("takt.mehr", wide[0] ? 1 : 0);
            fold.run();
            if (wide[0]) scroll.post(() -> scroll.smoothScrollTo(0, open.getTop())); else start.stop();
        });
        AlertDialog.Builder make = new AlertDialog.Builder(this).setTitle("Zum Takt schneiden").setView(scroll).setNegativeButton("Abbrechen", null);
        self[0] = make
                .setPositiveButton("Schneiden", (d, w) -> {
                    Project.CutPlan plan = new Project.CutPlan();
                    plan.lengthMs = filmOf(length.getProgress());
                    plan.pace = 2 << pace.getProgress();
                    plan.leastMs = shortest.getProgress() * 500L;
                    plan.strong = strong.isChecked(); plan.mute = mute.isChecked(); plan.ramps = ramps.isChecked();
                    plan.fastest = FASTEST[fastest.getProgress()];
                    plan.only = !(where.getCheckedRadioButtonId() != 0);
                    plan.mixed = order.getCheckedRadioButtonId() != 0;
                    plan.leadMs = wait.getAsLong();
                    if (!plan.strong) plan.fromMs = start.ms();
                    plan.title = title.getText().toString().trim();
                    project.theme = theme[0];
                    cut(plan);
                }).setOnDismissListener(d -> { start.stop(); kit().edit().putInt("takt.nur", !(where.getCheckedRadioButtonId() != 0) ? 1 : 0).putInt("takt.folge", order.getCheckedRadioButtonId() != 0 ? 1 : 0).putInt("takt.vorlauf", lead.getProgress()).putInt("takt.schnellstens", fastest.getProgress()).putInt("takt.laenge", length.getProgress() + 1 == most && most < kept("takt.laenge", 12) ? kept("takt.laenge", 12) : length.getProgress() + 1).putInt("takt.stufe", pace.getProgress()).putInt("takt.mindest", shortest.getProgress())
                        .putInt("takt.stark", strong.isChecked() ? 1 : 0).putInt("takt.stumm", mute.isChecked() ? 1 : 0).putInt("takt.rampen", ramps.isChecked() ? 1 : 0)
                        .putString("takt.titel", title.getText().toString().trim()).apply(); }).show();
    }

    /** Stellen im Lied markieren, an denen geschnitten werden soll: anhoeren und mittippen oder hinschieben. done: nach dem Uebernehmen. */
    private void editCuts(Runnable done) {
        Project.Sound song = project.music;
        pause();
        silence();
        LinearLayout box = column();
        box.setPadding(0, dp(6), 0, 0);
        TextView state = label("", 14);
        state.setPadding(dp(22), 0, dp(22), dp(6));
        box.addView(state);
        SeekBar whole = new SeekBar(this);
        whole.setContentDescription("Stelle im ganzen Lied");
        whole.setMax((int) song.sourceMs);
        whole.setPadding(dp(22), dp(10), dp(22), dp(10));
        android.media.MediaPlayer[] mine = {null};
        SongMarks[] marks = {null};
        Runnable[] tell = {null};
        LinearLayout row = new LinearLayout(this), fine = new LinearLayout(this);
        row.setPadding(dp(14), 0, dp(14), 0);
        fine.setPadding(dp(14), 0, dp(14), 0);
        marks[0] = new SongMarks(this, song, new SongMarks.Listener() {
            @Override public void onMoved(long ms) { if (mine[0] != null && sample == mine[0]) mine[0].seekTo(ms, android.media.MediaPlayer.SEEK_CLOSEST); tell[0].run(); }
            @Override public void onChanged() { tell[0].run(); }
        });
        box.addView(marks[0], new LinearLayout.LayoutParams(-1, -2));
        box.addView(whole);
        CheckBox snap = new CheckBox(this);
        snap.setText("Auf den nächsten Schlag einrasten");
        snap.setChecked(kept("stellen.takt", 1) == 1);
        snap.setMinHeight(dp(44));
        Button play = button("Anhören", null), here = button("Hier schneiden", null);
        play.setTextColor(getColor(R.color.accent));
        here.setTextColor(getColor(R.color.accent));
        here.setTextSize(17);
        row.addView(play, new LinearLayout.LayoutParams(0, dp(60), 1));
        row.addView(here, new LinearLayout.LayoutParams(0, dp(60), 1));
        box.addView(row);
        fine.addView(button("Früher", v -> marks[0].nudge(-1, snap.isChecked())), new LinearLayout.LayoutParams(0, -2, 1));
        fine.addView(button("Löschen", v -> marks[0].remove()), new LinearLayout.LayoutParams(0, -2, 1));
        fine.addView(button("Später", v -> marks[0].nudge(1, snap.isChecked())), new LinearLayout.LayoutParams(0, -2, 1));
        box.addView(fine);
        LinearLayout edge = column();
        edge.setPadding(dp(16), 0, dp(16), 0);
        edge.addView(snap);
        box.addView(edge);
        tell[0] = () -> {
            int n = marks[0].cuts.size(), at = marks[0].selected();
            state.setText(n == 0 ? clock(marks[0].position()) + " · Spiele das Lied ab und tippe im richtigen Moment auf „Hier schneiden“." : clock(marks[0].position()) + " · " + (n == 1 ? "1 Schnittstelle" : n + " Schnittstellen") + (at < 0 ? "" : ", gewählt: " + clock(marks[0].cuts.get(at))));
            whole.setProgress((int) marks[0].position());
            for (int i = 0; i < fine.getChildCount(); i++) { fine.getChildAt(i).setEnabled(at >= 0); fine.getChildAt(i).setAlpha(at >= 0 ? 1 : 0.35f); }
            play.setText(mine[0] != null && sample == mine[0] && mine[0].isPlaying() ? "Pause" : "Anhören");
        };
        whole.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean user) { if (user) { marks[0].position(p); if (mine[0] != null && sample == mine[0]) mine[0].seekTo(p, android.media.MediaPlayer.SEEK_CLOSEST); tell[0].run(); } }
            @Override public void onStartTrackingTouch(SeekBar b) { }
            @Override public void onStopTrackingTouch(SeekBar b) { }
        });
        Runnable[] run = {null};
        run[0] = () -> {
            if (mine[0] == null || sample != mine[0] || !mine[0].isPlaying()) { tell[0].run(); return; }
            marks[0].position(mine[0].getCurrentPosition());
            tell[0].run();
            marks[0].postDelayed(run[0], 30);
        };
        play.setOnClickListener(v -> {
            if (mine[0] != null && sample == mine[0]) {
                if (mine[0].isPlaying()) { mine[0].pause(); tell[0].run(); return; }
            } else {
                silence();
                java.io.File exact = Pcm.get(song.uri);
                mine[0] = sample = android.media.MediaPlayer.create(this, exact == null ? Uri.parse(song.uri) : Uri.fromFile(exact));
                if (sample == null) { toast("Das Lied lässt sich nicht abspielen"); return; }
                mine[0].setOnCompletionListener(x -> tell[0].run());
                mine[0].seekTo(marks[0].position(), android.media.MediaPlayer.SEEK_CLOSEST);
            }
            mine[0].start();
            run[0].run();
        });
        // Beim Mittippen hoert man den Ton etwas spaeter, als der Player zaehlt
        here.setOnClickListener(v -> {
            boolean playing = mine[0] != null && sample == mine[0] && mine[0].isPlaying();
            long at = playing ? Math.max(0, mine[0].getCurrentPosition() - 80) : marks[0].position();
            if (!marks[0].add(at, snap.isChecked()) && !playing) toast("Hier ist schon eine Schnittstelle");
        });
        tell[0].run();
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Schnittstellen im Lied").setView(scroll).setNegativeButton("Abbrechen", null).setNeutralButton("Alle löschen", null)
                .setOnDismissListener(x -> { keep("stellen.takt", snap.isChecked() ? 1 : 0); if (mine[0] != null && sample == mine[0]) silence(); })
                .setPositiveButton("Übernehmen", (x, w) -> {
                    if (song != project.music || song.cuts.equals(marks[0].cuts)) { done.run(); return; }
                    song.cuts.clear();
                    song.cuts.addAll(marks[0].cuts);
                    for (Project.Clip c : project.clips) if (c.auto) project.stale = true;
                    save(); // an Bild und Ton aendert sich erst beim naechsten Schnitt etwas
                    refresh();
                    Log.i("videoschnitt", "Schnittstellen" + song.cuts);
                    done.run();
                }).create();
        d.setCanceledOnTouchOutside(false);
        d.show();
        d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> marks[0].clear());
    }

    private static final int[] FASTEST = {2, 3, 4, 6, 8};

    private SongStart hearing; // spielt gerade die gewaehlte Stelle vor

    /** Auswahl der Stelle, an der das Lied einsetzt: Lautstaerke als Bild, Regler von Takt zu Takt und Anhoeren. */
    private final class SongStart extends LinearLayout {
        private final Project.Sound music;
        private final Beats beats;
        private final java.util.function.LongSupplier film;
        private final SeekBar bar;
        private final TextView text;
        private final Button hear;
        private final View picture;
        private final Runnable moved;
        private final boolean whole;
        private long at;
        private boolean strongest;

        /** film: Laenge, die im Bild hervorgehoben wird. whole: ganz links ist der Anfang des Lieds statt des ersten Takts. moved: von Hand verschoben. */
        SongStart(Project.Sound music, java.util.function.LongSupplier film, boolean whole, Runnable moved) {
            super(MainActivity.this);
            this.music = music; this.film = film; this.whole = whole; this.moved = moved; beats = music.beats;
            setOrientation(VERTICAL);
            text = label("", 15);
            text.setPadding(0, dp(4), 0, dp(4));
            addView(text);
            float loudest = 0.1f;
            for (float e : beats.energy) loudest = Math.max(loudest, e);
            float full = loudest;
            picture = new View(MainActivity.this) {
                private final android.graphics.Paint pen = new android.graphics.Paint();
                @Override protected void onDraw(android.graphics.Canvas c) {
                    int n = beats.times.length;
                    float left = dp(16), wide = (getWidth() - 2 * left) / n;
                    long from = ms(), to = from + SongStart.this.film.getAsLong(), over = to - beats.times[n - 1]; // was ueber das Ende reicht, beginnt wieder vorn
                    for (int i = 0; i < n; i++) {
                        pen.setColor(getColor(beats.times[i] >= from && beats.times[i] < to || beats.times[i] < over ? R.color.accent : R.color.muted));
                        float high = Math.max(dp(2), getHeight() * beats.energy[i] / full);
                        c.drawRect(left + i * wide, getHeight() - high, left + (i + 0.8f) * wide, getHeight(), pen);
                    }
                }
            };
            addView(picture, new LayoutParams(-1, dp(44)));
            // Nicht ganz bis zum Ende: etwas Lied muss fuer den Film uebrig bleiben
            int most = Math.max(0, (beats.times.length - 1 - beats.firstDownbeat) / 4 - 2);
            bar = new SeekBar(MainActivity.this);
            bar.setContentDescription("Beginn im Lied");
            bar.setMax(most);
            bar.setPadding(dp(16), dp(8), dp(16), dp(8));
            show(music.startMs);
            at = whole ? music.startMs : place();
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar b, int p, boolean user) {
                    text.setText(said(user ? place() : at));
                    if (user) { at = place(); strongest = false; picture.invalidate(); }
                }
                @Override public void onStartTrackingTouch(SeekBar b) { }
                @Override public void onStopTrackingTouch(SeekBar b) { chosen(); }
            });
            addView(bar);
            LinearLayout row = new LinearLayout(MainActivity.this);
            row.addView(button("Takt früher", v -> step(-1)), new LayoutParams(0, -2, 1));
            hear = button("Anhören", v -> { if (hearing != this) play(); else stop(); });
            hear.setTextColor(getColor(R.color.accent));
            row.addView(hear, new LayoutParams(0, -2, 1));
            row.addView(button("Takt später", v -> step(1)), new LayoutParams(0, -2, 1));
            addView(row);
            tell();
        }

        long ms() { return at; }

        /** Stelle, auf der der Regler steht. */
        private long place() { return whole && bar.getProgress() == 0 ? 0 : beats.times[Math.min(beats.times.length - 1, beats.firstDownbeat + 4 * bar.getProgress())]; }

        private void show(long ms) { bar.setProgress(Math.max(0, Math.min(bar.getMax(), Math.round((beats.nearest(ms) - beats.firstDownbeat) / 4f)))); }

        /** Beginnt das Lied hier statt an der bisherigen Stelle. */
        void begin(long ms) {
            show(ms);
            at = place();
            strongest = false;
            tell();
        }

        private void step(int bars) {
            bar.setProgress(bar.getProgress() + bars);
            at = place();
            strongest = false;
            chosen();
        }

        private void chosen() {
            tell();
            if (hearing == this) play();
            moved.run();
        }

        /** Zeigt die staerkste Stelle, solange niemand den Regler bewegt. */
        void strongest(boolean on) {
            if (on == strongest) return;
            strongest = on;
            tell();
            if (hearing == this) play();
        }

        /** Auch nach einer neuen Filmlaenge aufrufen. */
        void tell() {
            if (strongest) { at = beats.times[beats.strongestStart(film.getAsLong())]; show(at); }
            text.setText(said(at));
            picture.invalidate();
        }

        private String said(long ms) {
            long rest = beats.times[beats.times.length - 1] - ms;
            return "Das Lied beginnt bei " + clock(ms) + (whole && rest < film.getAsLong() - 1000 ? ", danach bleiben nur " + clock(rest).replaceAll(",.*", "") : "");
        }

        private void play() {
            pause();
            silence();
            hearing = this;
            java.io.File exact = Pcm.get(music.uri); // darin stimmt die Stelle auch bei MP3 genau
            android.media.MediaPlayer m = sample = android.media.MediaPlayer.create(MainActivity.this, exact == null ? Uri.parse(music.uri) : Uri.fromFile(exact));
            if (m == null) { stop(); toast("Das Lied lässt sich nicht abspielen"); return; }
            m.setOnCompletionListener(x -> { if (sample == m) stop(); });
            m.seekTo(ms(), android.media.MediaPlayer.SEEK_CLOSEST);
            m.start();
            hear.setText("Stopp");
            Log.i("videoschnitt", "Liedbeginn angehoert " + ms());
        }

        void stop() { silence(); if (hearing == this) hearing = null; hear.setText("Anhören"); }
    }

    private CheckBox check(LinearLayout box, String text) {
        CheckBox c = new CheckBox(this);
        c.setText(text);
        c.setChecked(true);
        c.setMinHeight(dp(44));
        box.addView(c);
        return c;
    }

    /** Derselbe Schnitt noch einmal; ein inzwischen geaenderter oder geloeschter Titel bleibt es auch. */
    private void renew() {
        project.plan.title = "";
        for (Project.Text t : project.texts) if (t.title) project.plan.title = t.text;
        cut(project.plan);
    }

    private void cut(Project.CutPlan plan) {
        long length = plan.lengthMs;
        int pace = plan.pace;
        Theme theme = project.theme;
        boolean strong = plan.strong, mute = plan.mute;
        String title = plan.title;
        List<Project.Clip> material = project.material;
        if (project.music.beats == null || !project.music.beats.found()) { toast("In diesem Stück ist kein Takt zu erkennen. Nimm ein anderes Lied."); return; }
        Project.Sound music = project.music;
        List<Project.Clip> source = new ArrayList<>();
        for (Project.Clip c : material) source.add(c.copy());
        work("Szenen werden gesucht", (percent, stop) -> {
            if (Media.unready(this, music.uri)) Media.beats(this, music.uri, p -> { }, stop::get);
            for (int i = 0; i < source.size() && !stop.get(); i++) {
                Project.Clip c = source.get(i);
                int done = i;
                if (!scenes.containsKey(c.uri)) {
                    Scenes s = Media.scenes(this, c.uri, c.sourceMs, p -> percent.accept((100 * done + p) / source.size()), stop::get);
                    if (!stop.get()) scenes.put(c.uri, s);
                }
            }
        }, () -> {
            Beats song = music.beats;
            long lead = Math.min(plan.leadMs, length / 2);
            int start = strong ? song.strongestStart(length - lead) : song.nearest(plan.fromMs >= 0 ? plan.fromMs : music.startMs);
            plan.fromMs = -1;
            while (start < song.times.length - 1 && !song.isDownbeat(start)) start++;
            // Ist das Lied zu kurz, springt es an einem Taktanfang zurueck
            int[] loop = length - lead > song.times[song.times.length - 1] - song.times[start] ? song.loop(start) : null;
            Beats heard = loop == null ? song : song.repeated(loop[0], loop[1], song.times[start] + length + 30_000);
            // Ab hier zaehlen die Schlaege ab dem Anfang des Films, vor der Musik sind es gedachte
            Beats beats = heard.after(start, lead);
            int first = 0;
            AutoCut.Marks marks = null;
            if (!music.cuts.isEmpty()) {
                List<Long> at = new ArrayList<>();
                long from = loop == null ? 0 : Grains.round(song.times[loop[0]]), to = loop == null ? 0 : from + Grains.round(song.times[loop[1]] - song.times[loop[0]]);
                for (long c : music.cutsHeard(from, to, song.times[start] + length)) { long t = c - song.times[start] + lead; if (t > lead + 80 && t < length - 80) at.add(t); }
                if (!at.isEmpty()) { marks = new AutoCut.Marks(beats, at, plan.only); beats = marks.beats; }
            }
            List<AutoCut.Source> sources = new ArrayList<>();
            for (Project.Clip c : source) {
                Scenes s = scenes.get(c.uri);
                // Gerechnet wird in Filmzeit, deshalb das Tempo des Clips herausrechnen
                AutoCut.Source from = new AutoCut.Source((long) Math.ceil(c.startMs / c.speed), (long) (c.endMs / c.speed), new Scenes(Math.max(1, (long) (s.stepMs / c.speed)), s.action, s.change));
                for (Project.Mark m : project.marks) if (m.uri.equals(c.uri)) (m.wanted ? from.wanted : from.banned).add(new long[] {(long) (m.from / c.speed), (long) Math.ceil(m.to / c.speed)});
                // Dieselbe Aufnahme zweimal ausgewaehlt: was der erste Eintrag abdeckt, soll nicht noch einmal kommen
                for (Project.Clip o : source) { if (o == c) break; if (Project.sameRecording(o, c)) from.banned.add(new long[] {(long) (o.startMs / c.speed), (long) Math.ceil(o.endMs / c.speed)}); }
                sources.add(from);
            }
            Project.Mark opening = project.opening();
            int in = -1;
            for (int i = source.size() - 1; opening != null && i >= 0; i--) if (source.get(i).uri.equals(opening.uri)) in = i;
            AutoCut.Result result = AutoCut.cut(beats, first, length, pace, plan.leastMs, plan.ramps ? plan.fastest : 1, sources, lead > 0 ? song.lead(lead) : -1,
                    in, in < 0 ? null : new long[] {(long) (opening.from / source.get(in).speed), (long) Math.ceil(opening.to / source.get(in).speed)}, plan.mixed ? new java.util.Random() : null, marks);
            List<AutoCut.Piece> pieces = result.pieces;
            int hit = 0, more = 0, same = 0;
            if (marks != null) {
                java.util.Set<Long> wanted = new java.util.HashSet<>();
                for (int i = 0; i < marks.at.length; i++) if (marks.at[i] && marks.beats.times[i] < result.durationMs - 40) wanted.add(marks.beats.times[i]);
                for (long[] c : result.cuts()) { if (wanted.remove(c[0])) hit++; else more++; same += c[1]; }
                Log.i("videoschnitt", "Schnittstellen " + hit + " von " + (hit + wanted.size()) + ", weitere " + more + (plan.only ? ", nur diese" : ""));
            }
            int struck = hit, left = marks == null ? 0 : marks.count, extra = more, smooth = same;
            if (pieces.isEmpty()) { toast("Das freie Material ist dafür zu kurz"); return; }
            List<Project.Clip> made = new ArrayList<>();
            for (AutoCut.Piece p : pieces) {
                Project.Clip c = source.get(p.source).copy();
                c.startMs = Math.round(p.startMs * (double) c.speed);
                c.endMs = Math.min(c.sourceMs, c.startMs + Math.round(p.sourceMs() * (double) c.speed));
                c.speed *= p.speed;
                c.auto = true;
                if (mute) c.volume = 0;
                made.add(c);
            }
            project.plan = plan;
            project.stale = false;
            recut = true;
            shown.clips.clear();
            shown.clips.addAll(made);
            music.startMs = song.times[start];
            music.atMs = lead;
            music.loopMs = Math.max(1_200_000, length + 60_000);
            music.loopFrom = loop == null ? 0 : Grains.round(song.times[loop[0]]);
            music.loopTo = loop == null ? 0 : music.loopFrom + Grains.round(song.times[loop[1]] - song.times[loop[0]]);
            music.durationMs = -1;
            Project.Text old = null;
            for (int i = project.texts.size() - 1; i >= 0; i--) if (project.texts.get(i).title) old = project.texts.remove(i);
            if (!title.isEmpty()) {
                // Ein schon gestalteter Titel behaelt sein Aussehen
                Project.Text t = old == null ? new Project.Text() : old;
                t.atMs = 0;
                t.text = title;
                t.title = true;
                // Der Titel endet auf einem Taktanfang nach gut zweieinhalb Sekunden
                int end = first + 4;
                while (end + 4 < beats.times.length && beats.times[end] - beats.times[first] < 2600) end += 4;
                t.durationMs = Math.min(shown.durationMs(), beats.times[Math.min(end, beats.times.length - 1)] - beats.times[first]);
                if (old == null) t.place = 1;
                project.texts.add(t);
            }
            useTheme(theme);
            for (Project.Text t : project.texts) if (t.title) t.fit(shown.durationMs() - t.atMs);
            picked = null;
            markFrom = -1;
            selected = -1;
            position = 0;
            changed();
            float top = 1;
            for (Project.Clip c : made) top = Math.max(top, c.speed);
            Log.i("videoschnitt", "Liedbeginn " + music.startMs + ", Tempo bis " + top);
            Log.i("videoschnitt", "Musik ab " + music.atMs + ", " + (plan.mixed ? "gemischt" : "der Reihe nach") + (in < 0 ? "" : ", Startszene " + opening.from));
            if (loop != null) Log.i("videoschnitt", "Lied springt bei " + music.loopTo + " nach " + music.loopFrom);
            Log.i("videoschnitt", "Taktschnitt " + made.size());
            StringBuilder lengths = new StringBuilder();
            for (Project.Clip c : made) lengths.append(' ').append(c.durationMs());
            Log.i("videoschnitt", "Laengen" + lengths);
            lengths.setLength(0);
            for (Project.Clip c : made) lengths.append(' ').append(c.name.replace(' ', '_')).append('@').append(c.startMs).append('-').append(c.endMs);
            Log.i("videoschnitt", "Stellen" + lengths);
            if (result.missed > 0) toast("Achtung: " + result.missed + (result.missed == 1 ? " gewünschter Bereich passt" : " gewünschte Bereiche passen") + " nicht ganz hinein. Stelle den Film länger ein.");
            else if (left > 0) toast(made.size() + (made.size() == 1 ? " Clip, " : " Clips, ") + (struck >= left ? "alle deine Schnittstellen sitzen" : struck + " von " + left + " deiner Schnittstellen sitzen. Sonst war der Film oder eine Aufnahme zu kurz")
                    + (plan.only && extra > 0 ? ". " + extra + (extra == 1 ? " weiterer Schnitt war" : " weitere Schnitte waren") + " nötig, weil keine Aufnahme lang genug ist" : "")
                    + (smooth > 0 ? ". Bei " + smooth + " davon läuft das Bild ohne Sprung weiter, weil fast alles Material gebraucht wird. Ein kürzerer Film hilft" : ""));
            else toast(made.size() == 1 ? "Ein Clip, passend zum Takt" : made.size() + " Clips, alle Schnitte liegen auf dem Takt");
        });
    }

    private void align() {
        project.alignToMusic();
        changed();
        toast("Schnitte auf den Takt gerückt");
    }

    // ---------- Export ----------

    private void askExport() {
        pause();
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
        LinearLayout box = column();
        box.setPadding(dp(22), dp(8), dp(22), 0);
        RadioGroup side = radios(new String[] {"720p, kleine Datei", "1080p", "1440p", "4K"}, kept("export.groesse", 1));
        TextView size = label("Grösse", 14), rate = label("Bilder pro Sekunde", 14);
        size.setTextColor(getColor(R.color.muted));
        rate.setTextColor(getColor(R.color.muted));
        rate.setPadding(0, dp(10), 0, 0);
        box.addView(size);
        box.addView(side);
        box.addView(rate);
        RadioGroup fps = radios(new String[] {"30 fps", "60 fps"}, kept("export.fluessig", 1));
        fps.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 2; i++) fps.getChildAt(i).setLayoutParams(new RadioGroup.LayoutParams(0, dp(48), 1));
        box.addView(fps);
        int slow = 0;
        for (Project.Clip c : project.clips) if (c.fps * c.speed < 48) slow++;
        if (slow > 0) box.addView(label(slow == project.clips.size() ? "Deine Aufnahmen haben weniger als 60 Bilder pro Sekunde, 60 fps bringt hier nichts." : slow + " von " + project.clips.size() + " Clips haben weniger als 60 Bilder pro Sekunde. Sie behalten ihre eigene Bildrate.", 13));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        new AlertDialog.Builder(this).setTitle("Exportieren").setView(scroll).setNegativeButton("Abbrechen", null).setOnDismissListener(d -> { keep("export.groesse", side.getCheckedRadioButtonId()); keep("export.fluessig", fps.getCheckedRadioButtonId()); }).setPositiveButton("Starten", (d, w) -> {
            Project.save(this, project.write());
            // Die Vorschau gibt ihre Decoder frei, der Export braucht sie
            drop();
            ExportService.start(this, SIDES[side.getCheckedRadioButtonId()], fps.getCheckedRadioButtonId() != 0 ? 60 : 30);
            handler.removeCallbacks(watchExport);
            handler.post(watchExport);
        }).show();
    }

    private final Runnable watchExport = new Runnable() {
        @Override public void run() {
            if (ExportService.state == ExportService.RUNNING) {
                if (exportDialog == null) {
                    exportBar = new ProgressBar(MainActivity.this, null, android.R.attr.progressBarStyleHorizontal);
                    exportBar.setPadding(dp(24), dp(16), dp(24), dp(8));
                    exportDialog = new AlertDialog.Builder(MainActivity.this).setTitle("Film wird erstellt").setMessage("Du kannst die App verlassen, es läuft im Hintergrund weiter.")
                            .setView(exportBar).setCancelable(false).setNegativeButton("Abbrechen", (d, w) -> {
                                ExportService.state = ExportService.IDLE;
                                stopService(new Intent(MainActivity.this, ExportService.class));
                            }).show();
                }
                exportBar.setProgress(ExportService.percent);
                handler.postDelayed(this, 500);
                return;
            }
            boolean was = exportDialog != null;
            if (was) { exportDialog.dismiss(); exportDialog = null; }
            if (ExportService.state == ExportService.DONE) finished(ExportService.result);
            if (ExportService.state == ExportService.FAILED)
                new AlertDialog.Builder(MainActivity.this).setTitle("Export fehlgeschlagen").setMessage("Versuche eine kleinere Auflösung.\n\nMeldung: " + ExportService.error).setPositiveButton("OK", null).show();
            ExportService.state = ExportService.IDLE;
            if (player == null && (was || held)) load();
        }
    };

    private void finished(Uri uri) {
        Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Intent share = new Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        AlertDialog.Builder done = new AlertDialog.Builder(this);
        boolean credit = credited();
        if (credit) done.setView(padded(button("Musiknachweis kopieren", v -> copyCredit())));
        done.setTitle("Dein Film ist fertig").setMessage("Gespeichert unter Movies/Gyrocut, sichtbar in der Galerie." + (credit ? "\n\nSetze beim Veröffentlichen diesen Text in die Beschreibung:\n" + credits() : ""))
                .setPositiveButton("Ansehen", (d, w) -> open(view)).setNeutralButton("Weitergeben", (d, w) -> open(Intent.createChooser(share, "Film weitergeben"))).setNegativeButton("Schliessen", null).show();
    }

    private View padded(View v) {
        LinearLayout box = column();
        box.setPadding(dp(18), 0, dp(18), 0);
        box.addView(v);
        return box;
    }

    private void open(Intent i) { try { startActivity(i); } catch (ActivityNotFoundException e) { toast("Keine passende App gefunden"); } }
}
