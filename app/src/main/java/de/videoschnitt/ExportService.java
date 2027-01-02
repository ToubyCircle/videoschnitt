package de.videoschnitt;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.MediaStore;
import android.util.Log;
import androidx.media3.common.MimeTypes;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.DefaultEncoderFactory;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.ProgressHolder;
import androidx.media3.transformer.Transformer;
import androidx.media3.transformer.VideoEncoderSettings;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Rechnet den Film im Hintergrund und legt ihn unter Movies/Gyrocut ab. */
public class ExportService extends Service {
    static final int IDLE = 0, RUNNING = 1, DONE = 2, FAILED = 3;
    static final String STOP = "de.videoschnitt.STOP";
    // Geschrieben wird nur im Hauptfaden
    static volatile int state = IDLE;
    static int percent;
    static Uri result;
    static String error;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Transformer transformer;
    private PowerManager.WakeLock lock;
    private File part;
    private volatile boolean gone;
    private int tries;

    static void start(Context c, int shortSide, int fps) {
        state = RUNNING; percent = 0; result = null; error = null;
        c.startForegroundService(new Intent(c, ExportService.class).putExtra("side", shortSide).putExtra("fps", fps));
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        Pcm.init(this);
        Lettering.init(this);
        if (STOP.equals(intent.getAction())) {
            state = IDLE;
            stopSelf();
            return START_NOT_STICKY;
        }
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("export", "Export", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, note(0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        if (lock != null) return START_NOT_STICKY;
        lock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "videoschnitt:export");
        lock.acquire(6 * 3600_000L);
        int side = intent.getIntExtra("side", 1080), fps = intent.getIntExtra("fps", 30);
        Project p = Project.load(this);
        new Thread(() -> {
            Steadies.prepare(this, p, x -> { }, () -> gone || state != RUNNING);
            android.os.SystemClock.sleep(800); // die Vorschau gibt ihre Decoder im Hintergrund frei
            Tail.clear(this, true);
            Tail.prepare(this, Film.tails(p, side, true), x -> { }, () -> gone || state != RUNNING);
            // Bis Version 1.105 liess sich auch von stummen Aufnahmen ein Ton abloesen; zu hoeren ist da nichts
            p.sounds.removeIf(x -> java.util.stream.Stream.concat(p.clips.stream(), p.material.stream()).anyMatch(c -> c.uri.equals(x.uri)) && Media.readable(this, x.uri) && !Media.hasSound(this, x.uri));
            if (p.music != null && p.music.beats != null && p.music.beats.found()) Media.restore(this, p.music.uri, () -> gone || state != RUNNING);
            java.util.Set<String> loud = new java.util.HashSet<>();
            for (Project.Clip c : p.clips) if (c.volume > 0 && !loud.contains(c.uri) && Media.hasSound(this, c.uri)) loud.add(c.uri);
            handler.post(() -> {
                if (gone || state != RUNNING) return;
                try { run(p, side, fps, loud); } catch (RuntimeException e) { fail(e); }
            });
        }).start();
        return START_NOT_STICKY;
    }

    private File file(String name) { return new File(getExternalCacheDir() != null ? getExternalCacheDir() : getCacheDir(), name); }

    /**
     * Zuerst der Ton, dann das Bild, am Ende zusammengefuegt. In einem Durchgang haelt der Transformer fertigen Ton zurueck, bis das
     * Bild nachkommt; der Encoder fuer den Ton wacht danach nicht immer wieder auf, und beide warten aufeinander.
     */
    private void run(Project p, int side, int fps, java.util.Set<String> loud) {
        boolean mute = Film.audio(p, loud) == null;
        File sound = file("export-ton.mp4"), picture = file("export-bild.mp4");
        part = file("export.mp4");
        double pixels = Film.size(p, side)[0] * (double) Film.size(p, side)[1] * fps;
        boolean large = side > 1440;
        int bitrate = (int) Math.max(4e6, pixels * (large ? 0.16 : 0.25));
        Transformer.Builder forPicture = new Transformer.Builder(this)
                .setVideoMimeType(large ? MimeTypes.VIDEO_H265 : MimeTypes.VIDEO_H264)
                .setEncoderFactory(new DefaultEncoderFactory.Builder(this).setEnableFallback(true)
                        .setRequestedVideoEncoderSettings(new VideoEncoderSettings.Builder().setBitrate(bitrate).build()).build());
        Runnable film = () -> step(forPicture, () -> Film.build(p, side, fps, true, false, 1, null), picture, mute ? 0 : 4, 97, () -> new Thread(() -> {
            try { join(picture, mute ? null : sound, part); }
            catch (IOException | RuntimeException e) { handler.post(() -> fail(e)); return; }
            publish();
        }).start());
        if (mute) film.run();
        else step(new Transformer.Builder(this).setAudioMimeType(MimeTypes.AUDIO_AAC), () -> Film.audio(p, loud), sound, 0, 4, film);
    }

    private int from, to, turn;

    /** Nur im automatischen Test: Der erste Durchgang gilt dann als gescheitert. Setzen laesst es sich nur ueber adb. */
    private static boolean stumble() {
        try (java.util.Scanner s = new java.util.Scanner(Runtime.getRuntime().exec(new String[] {"getprop", "debug.gyrocut.stolpern"}).getInputStream(), "UTF-8")) { return s.hasNext(); }
        catch (IOException e) { return false; }
    }

    /** Ein Durchgang des Transformers; low bis high ist sein Anteil am Fortschritt. */
    private void step(Transformer.Builder builder, java.util.function.Supplier<Composition> film, File target, int low, int high, Runnable done) {
        from = low; to = high;
        builder.setAssetLoaderFactory(new androidx.media3.transformer.DefaultAssetLoaderFactory(this,
                new androidx.media3.transformer.DefaultDecoderFactory.Builder(this).build(), androidx.media3.common.util.Clock.DEFAULT,
                Film.sources(this), new androidx.media3.datasource.DataSourceBitmapLoader(this)));
        transformer = builder.build();
        // Der Builder gibt seine Zuhoerer an jeden weiteren Transformer weiter. Ohne diese Nummer meldete sich nach einem zweiten
        // Versuch auch der erste fertig, und zwei Vorgaenge schrieben zugleich in dieselbe Datei
        int mine = ++turn;
        transformer.addListener(new Transformer.Listener() {
            @Override public void onCompleted(Composition composition, ExportResult r) {
                if (gone || state != RUNNING || mine != turn) return;
                if (tries == 0 && stumble()) { again("Test"); return; }
                turn++;
                handler.removeCallbacksAndMessages(null);
                done.run();
            }
            @Override public void onError(Composition composition, ExportResult r, ExportException e) {
                // Decoder und Encoder fallen gelegentlich aus, ohne dass am Film etwas falsch waere
                if (gone || state != RUNNING || mine != turn) return;
                int code = e.errorCode;
                boolean codec = code == ExportException.ERROR_CODE_MUXING_TIMEOUT || code >= 3000 && code < 5000;
                if (!codec || tries >= 2) { fail(e); return; }
                again(e.getErrorCodeName());
            }
            private void again(String why) {
                turn++;
                Log.w("videoschnitt", "Neuer Versuch " + ++tries + " nach " + why);
                handler.removeCallbacksAndMessages(null);
                handler.postDelayed(() -> {
                    if (gone || state != RUNNING) return;
                    try { step(builder, film, target, low, high, done); } catch (RuntimeException x) { fail(x); }
                }, 1500);
            }
        });
        transformer.start(film.get(), target.getPath());
        handler.post(this::poll);
    }

    /** Kopiert Bild und Ton ohne neue Berechnung in eine Datei. */
    private void join(File picture, File sound, File target) throws IOException {
        java.util.List<android.media.MediaExtractor> in = new java.util.ArrayList<>();
        android.media.MediaMuxer out = null;
        try {
            out = new android.media.MediaMuxer(target.getPath(), android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int most = 1 << 20;
            for (File f : new File[] {picture, sound}) {
                if (f == null) continue;
                android.media.MediaExtractor ex = new android.media.MediaExtractor();
                in.add(ex);
                ex.setDataSource(f.getPath());
                if (ex.getTrackCount() == 0) throw new IOException("Leere Zwischendatei");
                android.media.MediaFormat format = ex.getTrackFormat(0);
                if (format.containsKey(android.media.MediaFormat.KEY_MAX_INPUT_SIZE)) most = Math.max(most, format.getInteger(android.media.MediaFormat.KEY_MAX_INPUT_SIZE));
                ex.selectTrack(0);
                out.addTrack(format);
                // Hochformat liegt quer in der Datei und wird erst durch diesen Hinweis aufgerichtet
                if (f == picture && format.containsKey(android.media.MediaFormat.KEY_ROTATION)) out.setOrientationHint(format.getInteger(android.media.MediaFormat.KEY_ROTATION));
                // Der Vorlauf des Encoders liegt vor dem Anfang des Films
                while (ex.getSampleTime() < 0 && ex.advance()) { }
            }
            out.start();
            java.nio.ByteBuffer data = java.nio.ByteBuffer.allocateDirect(most);
            android.media.MediaCodec.BufferInfo info = new android.media.MediaCodec.BufferInfo();
            while (!gone) {
                // Immer die Spur, die weiter zurueckliegt; so liegen Bild und Ton in der Datei beieinander
                int next = -1;
                for (int i = 0; i < in.size(); i++) if (in.get(i).getSampleTime() >= 0 && (next < 0 || in.get(i).getSampleTime() < in.get(next).getSampleTime())) next = i;
                if (next < 0) break;
                android.media.MediaExtractor ex = in.get(next);
                int size = ex.readSampleData(data, 0);
                if (size < 0) break;
                info.set(0, size, ex.getSampleTime(), (ex.getSampleFlags() & android.media.MediaExtractor.SAMPLE_FLAG_SYNC) != 0 ? android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                out.writeSampleData(next, data, info);
                ex.advance();
            }
            out.stop();
        } finally {
            for (android.media.MediaExtractor ex : in) ex.release();
            if (out != null) out.release();
            if (!picture.delete() | sound != null && !sound.delete()) Log.w("videoschnitt", "Zwischendatei bleibt liegen");
        }
    }

    private int seen = -1;
    private long moved;
    private boolean told;

    /** Schreibt ins Protokoll, woran der Export haengt, wenn es laenger nicht weitergeht. */
    private void watch(int now) {
        long time = android.os.SystemClock.elapsedRealtime();
        if (now != seen) { seen = now; moved = time; told = false; Log.i("videoschnitt", "Export " + now + " %"); }
        if (told || time - moved < 9000) return;
        told = true;
        Log.w("videoschnitt", "Export steht bei " + now + " %");
        for (java.util.Map.Entry<Thread, StackTraceElement[]> t : Thread.getAllStackTraces().entrySet()) {
            StackTraceElement[] at = t.getValue();
            StringBuilder b = new StringBuilder("Faden " + t.getKey().getName() + ' ' + t.getKey().getState());
            for (int i = 0; i < Math.min(9, at.length); i++) b.append(" < ").append(at[i].getClassName().replaceAll(".*\\.", "")).append('.').append(at[i].getMethodName()).append(':').append(at[i].getLineNumber());
            Log.w("videoschnitt", b.toString());
        }
    }

    private void poll() {
        if (state != RUNNING || transformer == null) return;
        ProgressHolder holder = new ProgressHolder();
        int now = transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE ? from + holder.progress * (to - from) / 100 : percent;
        if (now != percent) {
            percent = now;
            getSystemService(NotificationManager.class).notify(1, note(percent));
        }
        watch(now);
        handler.postDelayed(this::poll, 500);
    }

    private void publish() {
        if (gone) return;
        ContentResolver r = getContentResolver();
        Uri uri = null;
        try {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Video.Media.DISPLAY_NAME, "Film-" + new SimpleDateFormat("yyyy-MM-dd-HHmmss", Locale.ROOT).format(new Date()) + ".mp4");
            v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
            v.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Gyrocut");
            v.put(MediaStore.Video.Media.IS_PENDING, 1);
            uri = r.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
            if (uri == null) throw new IOException("Speicher nicht erreichbar");
            try (OutputStream out = r.openOutputStream(uri)) { Files.copy(part.toPath(), out); }
            if (gone) throw new IOException("Abgebrochen");
            v.clear();
            v.put(MediaStore.Video.Media.IS_PENDING, 0);
            r.update(uri, v, null, null);
            Uri done = uri;
            handler.post(() -> {
                if (gone) return; // state gehoert dann schon dem naechsten Export
                state = DONE; percent = 100; result = done;
                Log.i("videoschnitt", "Export fertig");
                finishNote("Dein Film ist fertig");
                stopSelf();
            });
        } catch (IOException | RuntimeException e) {
            if (uri != null) r.delete(uri, null, null);
            handler.post(() -> fail(e));
        }
    }

    private void fail(Exception e) {
        if (gone) return;
        Log.e("videoschnitt", "Export", e);
        state = FAILED;
        error = e instanceof ExportException ? ((ExportException) e).getErrorCodeName() : String.valueOf(e.getMessage());
        finishNote("Export fehlgeschlagen");
        stopSelf();
    }

    private PendingIntent open() {
        return PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification note(int percent) {
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, ExportService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, "export").setSmallIcon(R.drawable.ic_stat).setContentTitle("Film wird erstellt")
                .setContentText(percent + " %").setProgress(100, percent, percent == 0).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open())
                .addAction(new Notification.Action.Builder(null, "Abbrechen", stop).build()).build();
    }

    private void finishNote(String text) {
        getSystemService(NotificationManager.class).notify(2, new Notification.Builder(this, "export").setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(text).setAutoCancel(true).setContentIntent(open()).build());
    }

    @Override public void onDestroy() {
        gone = true;
        handler.removeCallbacksAndMessages(null);
        if (transformer != null) transformer.cancel();
        transformer = null;
        Tail.clear(this, true);
        for (String f : new String[] {"export-ton.mp4", "export-bild.mp4"}) if (file(f).exists() && !file(f).delete()) Log.w("videoschnitt", "Zwischendatei bleibt liegen");
        if (part != null && part.exists() && !part.delete()) Log.w("videoschnitt", "Zwischendatei bleibt liegen");
        if (lock != null && lock.isHeld()) lock.release();
        if (state == RUNNING) { state = FAILED; error = "vom System beendet"; }
        super.onDestroy();
    }
}
