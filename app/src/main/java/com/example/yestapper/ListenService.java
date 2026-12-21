package com.example.yestapper;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.RecognitionListener;
import org.vosk.android.SpeechService;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Foreground service that keeps the microphone open and listens (offline) for the
 * trigger phrases. Each phrase runs its own taps through ClickService.
 */
public class ListenService extends Service implements RecognitionListener {

    static final String ACTION_STOP = "com.example.yestapper.STOP";
    private static final String CHANNEL_ID = "listening";
    private static final int NOTIFICATION_ID = 1;
    private static final long COOLDOWN_MS = 1500;
    private static final float SAMPLE_RATE = 16000f;

    /** True while the service is alive. Read by MainActivity to show GO/STOP. */
    static volatile boolean running;

    private final Handler main = new Handler(Looper.getMainLooper());
    private Model model;
    private Recognizer recognizer;
    private SpeechService speech;
    private volatile boolean destroyed;
    private long lastTrigger;
    private boolean pressedThisPhrase;
    private boolean sequenceRunning;

    private final List<Trigger> triggers = new ArrayList<>();
    private boolean quick;
    private boolean stopAfter;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID, "Listening", NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("Shown while Yes Tapper is listening for your trigger phrases");
        getSystemService(NotificationManager.class).createNotificationChannel(ch);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }

        // Must go foreground right away (within a few seconds of startForegroundService).
        startForeground(NOTIFICATION_ID, buildNotification("Starting…"),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);

        if (running) { // already listening
            if (speech != null) updateNotification(listeningText());
            return START_NOT_STICKY;
        }
        running = true;

        triggers.clear();
        for (int n = 1; n <= Prefs.SLOTS; n++) {
            Trigger t = Trigger.load(this, n);
            if (t != null) triggers.add(t);
        }
        quick = Prefs.quick(this);
        stopAfter = Prefs.stopAfter(this);

        if (triggers.isEmpty()) {
            fail("Set up at least one trigger tab (phrase and first tap position).");
            return START_NOT_STICKY;
        }
        if (!ModelManager.isReady(this)) {
            fail("Voice model isn't downloaded yet. Open Yes Tapper and download it.");
            return START_NOT_STICKY;
        }

        updateNotification("Loading voice model…");
        new Thread(() -> {
            try {
                Model m = new Model(ModelManager.modelDir(this).getAbsolutePath());
                // Only the trigger phrases or "something else": far fewer false hits
                // than full dictation.
                JSONArray grammar = new JSONArray();
                for (Trigger t : triggers) {
                    for (String p : t.phrases) grammar.put(p);
                }
                grammar.put("[unk]");
                Recognizer r = new Recognizer(m, SAMPLE_RATE, grammar.toString());
                SpeechService s = new SpeechService(r, SAMPLE_RATE);
                main.post(() -> {
                    model = m;
                    recognizer = r;
                    speech = s;
                    if (destroyed) {
                        releaseRecognizer();
                        return;
                    }
                    speech.startListening(this);
                    updateNotification(listeningText());
                });
            } catch (Exception e) {
                main.post(() -> fail("Couldn't start listening: " + e.getMessage()));
            }
        }, "vosk-loader").start();

        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        running = false;
        main.removeCallbacksAndMessages(null); // cancel a pending second tap
        releaseRecognizer();
        super.onDestroy();
    }

    private void releaseRecognizer() {
        if (speech != null) {
            speech.stop();
            speech.shutdown();
            speech = null;
        }
        if (recognizer != null) {
            recognizer.close();
            recognizer = null;
        }
        if (model != null) {
            model.close();
            model = null;
        }
    }

    // ---- RecognitionListener (Vosk calls these on the main thread) ----

    @Override
    public void onPartialResult(String hypothesis) {
        if (!quick || pressedThisPhrase) return;
        Trigger t = match(hypothesis, "partial");
        if (t != null) {
            pressedThisPhrase = true;
            run(t);
        }
    }

    @Override
    public void onResult(String hypothesis) {
        handleFinal(hypothesis);
    }

    @Override
    public void onFinalResult(String hypothesis) {
        handleFinal(hypothesis);
    }

    private void handleFinal(String hypothesis) {
        boolean alreadyPressed = pressedThisPhrase;
        pressedThisPhrase = false; // next phrase starts fresh
        if (alreadyPressed) return;
        Trigger t = match(hypothesis, "text");
        if (t != null) run(t);
    }

    @Override
    public void onError(Exception e) {
        updateNotification("Microphone problem: " + e.getMessage());
    }

    @Override
    public void onTimeout() {}

    // ---- Helpers ----

    /** The trigger whose phrase was heard. If several match, the longest phrase wins. */
    private Trigger match(String json, String key) {
        if (json == null) return null;
        String text;
        try {
            text = " " + Prefs.normalize(new JSONObject(json).optString(key, "")) + " ";
        } catch (JSONException e) {
            return null;
        }
        Trigger best = null;
        int bestLen = 0;
        for (Trigger t : triggers) {
            for (String p : t.phrases) {
                if (p.length() > bestLen && text.contains(" " + p + " ")) {
                    best = t;
                    bestLen = p.length();
                }
            }
        }
        return best;
    }

    private void run(Trigger t) {
        if (sequenceRunning) return; // still waiting to do a second tap
        long now = SystemClock.elapsedRealtime();
        if (now - lastTrigger < COOLDOWN_MS) return;
        lastTrigger = now;

        ClickService clicker = ClickService.get();
        if (clicker == null) {
            buzz(false);
            updateNotification("Heard " + t.label() + ", but the click service is off. "
                    + "Turn it on in Accessibility settings.");
            return;
        }

        // Tap 1
        if (clicker.tapAt(t.coord) == null) {
            buzz(false);
            updateNotification("Heard " + t.label() + " at " + clock() + ", but Android refused tap 1.");
            return;
        }
        if (t.coord2 == null) {
            finished(t.label() + ": tapped " + t.coordText);
            return;
        }

        // Tap 2, after the delay
        sequenceRunning = true;
        updateNotification(t.label() + ": tapped " + t.coordText + ", tapping " + t.coord2Text
                + " in " + formatSecs(t.delayMs) + "…");
        main.postDelayed(() -> {
            sequenceRunning = false;
            if (destroyed) return;
            lastTrigger = SystemClock.elapsedRealtime(); // cooldown counts from the last tap
            ClickService c = ClickService.get();
            if (c == null || c.tapAt(t.coord2) == null) {
                buzz(false);
                updateNotification(t.label() + ": tapped " + t.coordText
                        + ", but Android refused tap 2 at " + clock() + ".");
                return;
            }
            finished(t.label() + ": tapped " + t.coordText + ", then " + t.coord2Text);
        }, t.delayMs);
    }

    private void finished(String result) {
        buzz(true);
        if (stopAfter) {
            Toast.makeText(this, result + ". Stopped listening.", Toast.LENGTH_SHORT).show();
            stopSelf();
        } else {
            updateNotification(result + " at " + clock() + ". Still listening.");
        }
    }

    private static String clock() {
        return DateFormat.getTimeInstance(DateFormat.MEDIUM).format(new Date());
    }

    private static String formatSecs(long ms) {
        double s = ms / 1000.0;
        return (s == Math.rint(s) ? String.valueOf((long) s) : String.valueOf(s)) + "s";
    }

    private String listeningText() {
        StringBuilder sb = new StringBuilder("Listening for:");
        for (Trigger t : triggers) sb.append("\n• ").append(t.label());
        return sb.toString();
    }

    private void fail(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        stopSelf();
    }

    private void buzz(boolean ok) {
        Vibrator v = getSystemService(Vibrator.class);
        if (v == null || !v.hasVibrator()) return;
        if (ok) {
            v.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE));
        } else {
            v.vibrate(VibrationEffect.createWaveform(new long[] {0, 70, 90, 70}, -1));
        }
    }

    private Notification buildNotification(String text) {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, ListenService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Yes Tapper is listening")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "Stop", stop).build())
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
    }

    private void updateNotification(String text) {
        if (destroyed) return;
        getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, buildNotification(text));
    }
}
