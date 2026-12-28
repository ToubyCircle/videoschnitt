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
    // Nur vom Hauptthread aus benutzt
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
            handler.post(() -> {
                if (gone || state != RUNNING) return;
                try { run(p, side, fps); } catch (RuntimeException e) { fail(e); }
            });
        }).start();
        return START_NOT_STICKY;
    }

    /** Schalter fuer Tests, nur ueber adb zu setzen. */
    private static boolean set(String name) {
        try (java.util.Scanner s = new java.util.Scanner(Runtime.getRuntime().exec(new String[] {"getprop", "debug.gyrocut." + name}).getInputStream(), "UTF-8")) { return s.hasNext(); }
        catch (IOException e) { return false; }
    }

    private void run(Project p, int side, int fps) {
        part = new File(getExternalCacheDir() != null ? getExternalCacheDir() : getCacheDir(), "export.mp4");
        Film.withSilence = set("alt");
        androidx.media3.effect.DebugTraceUtil.enableTracing = set("spur");
        double pixels = Film.size(p, side)[0] * (double) Film.size(p, side)[1] * fps;
        boolean large = side > 1440;
        int bitrate = (int) Math.max(4e6, pixels * (large ? 0.16 : 0.25));
        transformer = new Transformer.Builder(this)
                .setVideoMimeType(large ? MimeTypes.VIDEO_H265 : MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .setEncoderFactory(new DefaultEncoderFactory.Builder(this).setEnableFallback(true)
                        .setRequestedVideoEncoderSettings(new VideoEncoderSettings.Builder().setBitrate(bitrate).build()).build())
                .setAssetLoaderFactory(new androidx.media3.transformer.DefaultAssetLoaderFactory(this,
                        new androidx.media3.transformer.DefaultDecoderFactory.Builder(this).build(), androidx.media3.common.util.Clock.DEFAULT,
                        Film.sources(this), new androidx.media3.datasource.DataSourceBitmapLoader(this)))
                .addListener(new Transformer.Listener() {
                    @Override public void onCompleted(Composition composition, ExportResult r) { new Thread(ExportService.this::publish).start(); }
                    @Override public void onError(Composition composition, ExportResult r, ExportException e) {
                        // Decoder und Encoder fallen gelegentlich aus, ohne dass am Film etwas falsch waere
                        if (gone || state != RUNNING) return;
                        int code = e.errorCode;
                        boolean codec = code == ExportException.ERROR_CODE_MUXING_TIMEOUT || code >= 3000 && code < 5000;
                        if (!codec || ++tries > 2) { fail(e); return; }
                        Log.w("videoschnitt", "Neuer Versuch " + tries + " nach " + e.getErrorCodeName());
                        if (set("spur")) for (String l : androidx.media3.effect.DebugTraceUtil.generateTraceSummary().split("(?<=\\},)")) Log.w("videoschnitt", "Spur " + l);
                        handler.removeCallbacksAndMessages(null);
                        handler.postDelayed(() -> {
                            if (gone || state != RUNNING) return;
                            try { run(p, side, fps); } catch (RuntimeException x) { fail(x); }
                        }, 1500);
                    }
                }).build();
        transformer.start(Film.build(p, side, fps, true, false, 1, null), part.getPath());
        handler.post(this::poll);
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
        if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE && holder.progress != percent) {
            percent = holder.progress;
            getSystemService(NotificationManager.class).notify(1, note(percent));
        }
        watch(holder.progress);
        handler.postDelayed(this::poll, 500);
    }

    private void publish() {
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
            v.clear();
            v.put(MediaStore.Video.Media.IS_PENDING, 0);
            r.update(uri, v, null, null);
            Uri done = uri;
            handler.post(() -> {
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
        if (part != null && part.exists() && !part.delete()) Log.w("videoschnitt", "Zwischendatei bleibt liegen");
        if (lock != null && lock.isHeld()) lock.release();
        if (state == RUNNING) { state = FAILED; error = "vom System beendet"; }
        super.onDestroy();
    }
}
