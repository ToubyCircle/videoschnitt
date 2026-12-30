package de.videoschnitt;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.extractor.DefaultExtractorsFactory;

import java.util.Locale;

/** Hoert ein Lied aus der Sammlung oder aus dem Internet an, waehrend es noch laedt, samt Leiste zum Spulen. */
final class Probe extends LinearLayout {
    /** So lange darf der Sprung in die Mitte dauern, dann geht es von vorn los. */
    private static final long PATIENCE = 4000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SeekBar bar;
    private final TextView time, state;
    private ExoPlayer player;
    private String title;
    private long lengthMs, askedAt;
    /** Der Sprung in die Mitte steht noch aus; schon einmal zu hoeren gewesen; der Finger liegt auf der Leiste. */
    private boolean leaping, heard, held;

    /** state: Zeile fuer Meldungen. */
    Probe(Context c, TextView state) {
        super(c);
        this.state = state;
        setGravity(Gravity.CENTER_VERTICAL);
        bar = new SeekBar(c);
        bar.setContentDescription("Stelle im Lied");
        time = new TextView(c);
        time.setTextSize(12);
        time.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); // sonst wuerde sie jede Sekunde vorgelesen
        addView(bar, new LayoutParams(0, -2, 1));
        addView(time);
        setVisibility(View.INVISIBLE);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int value, boolean byUser) {
                if (!byUser) return;
                clock(value);
                if (!held) go(value); // ueber Tastatur oder Bedienungshilfe
            }
            @Override public void onStartTrackingTouch(SeekBar b) { held = true; }
            @Override public void onStopTrackingTouch(SeekBar b) { held = false; go(b.getProgress()); }
        });
    }

    void play(Openverse.Song s) {
        stop();
        title = s.title;
        lengthMs = Math.max(1, s.durationMs);
        heard = held = false;
        askedAt = System.currentTimeMillis();
        // Mitten hinein statt in ein leises Vorspiel
        long from = s.durationMs > 60_000 ? (long) (s.durationMs * 0.3) : 0;
        leaping = from > 0;
        bar.setMax((int) lengthMs);
        bar.setSecondaryProgress(0);
        bar.setProgress((int) from);
        clock(from);
        setVisibility(View.VISIBLE);
        state.setText("„" + title + "“ wird geladen …");
        androidx.media3.datasource.DataSource.Factory net = new androidx.media3.datasource.DefaultDataSource.Factory(getContext(), new DefaultHttpDataSource.Factory().setUserAgent(Openverse.AGENT).setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(15_000).setReadTimeoutMs(30_000));
        // Auch MP3 ohne Verzeichnis lassen sich so spulen
        DefaultExtractorsFactory formats = new DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true);
        ExoPlayer p = player = new ExoPlayer.Builder(getContext())
                .setLoadControl(new DefaultLoadControl.Builder().setBufferDurationsMs(20_000, 40_000, 500, 1000).build())
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
                .build();
        p.addListener(new Player.Listener() {
            @Override public void onPlaybackStateChanged(int now) {
                if (p != player) return;
                if (now == Player.STATE_READY) {
                    leaping = false;
                    state.setText("Du hörst „" + title + "“");
                    if (!heard) Log.i("videoschnitt", "Vorhoeren laeuft nach " + (System.currentTimeMillis() - askedAt) + " ms ab " + p.getCurrentPosition());
                    heard = true;
                } else if (now == Player.STATE_BUFFERING) state.setText("„" + title + "“ wird geladen …");
                else if (now == Player.STATE_ENDED) state.setText("„" + title + "“ ist zu Ende");
            }
            @Override public void onPlayerError(PlaybackException e) {
                if (p != player) return;
                Log.w("videoschnitt", "Vorhoeren", e);
                // Manche Server koennen nicht springen
                if (leaping) { front(); p.prepare(); }
                else state.setText("Dieses Lied lässt sich gerade nicht vorhören");
            }
        });
        p.setMediaSource(new ProgressiveMediaSource.Factory(net, formats).createMediaSource(MediaItem.fromUri(Uri.parse(s.url))), from);
        p.setPlayWhenReady(true);
        p.prepare();
        if (leaping) handler.postDelayed(() -> { if (p == player && leaping) front(); }, PATIENCE);
        tick();
    }

    private void front() {
        leaping = false;
        Log.i("videoschnitt", "Vorhoeren von vorn");
        player.seekTo(0);
    }

    private void go(long ms) {
        if (player == null) return;
        leaping = false; // jetzt gilt die gewaehlte Stelle
        Log.i("videoschnitt", "Vorhoeren ab " + ms);
        player.seekTo(ms);
        if (player.getPlaybackState() == Player.STATE_IDLE) player.prepare(); // nach einem Fehler noch einmal versuchen
    }

    private void tick() {
        ExoPlayer p = player;
        if (p == null) return;
        if (p.getDuration() > 0 && p.getDuration() != lengthMs) { lengthMs = p.getDuration(); bar.setMax((int) lengthMs); }
        bar.setSecondaryProgress((int) p.getBufferedPosition());
        if (!held) { bar.setProgress((int) p.getCurrentPosition()); clock(p.getCurrentPosition()); }
        handler.postDelayed(this::tick, 250);
    }

    private void clock(long ms) {
        String now = minutes(ms) + " / " + minutes(lengthMs);
        if (!now.contentEquals(time.getText())) time.setText(now);
    }

    private static String minutes(long ms) { return ms / 60000 + String.format(Locale.ROOT, ":%02d", ms / 1000 % 60); }

    void stop() {
        handler.removeCallbacksAndMessages(null);
        if (player != null) { player.release(); player = null; }
        setVisibility(View.INVISIBLE);
    }
}
