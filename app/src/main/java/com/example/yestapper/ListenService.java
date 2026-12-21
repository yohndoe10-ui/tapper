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
import java.util.Date;
import java.util.List;

/**
 * Foreground service that keeps the microphone open and listens (offline) for the trigger phrase.
 * When it hears it, it asks ClickService to press the chosen button.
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

    private List<String> phrases;
    private String triggerLabel; // for messages, e.g. "go now"
    private String coordText;
    private double[] coord;
    private String coord2Text;
    private double[] coord2; // null = single tap only
    private long delayMs;
    private boolean sequenceRunning;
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
        ch.setDescription("Shown while Yes Tapper is listening for your trigger phrase");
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

        phrases = Prefs.parsePhrases(Prefs.trigger(this));
        if (phrases.isEmpty()) phrases.add("yes");
        triggerLabel = "\"" + String.join("\" or \"", phrases) + "\"";
        coordText = Prefs.coord(this);
        coord = Prefs.parseCoord(coordText);
        coord2Text = Prefs.coord2(this).trim();
        coord2 = coord2Text.isEmpty() ? null : Prefs.parseCoord(coord2Text);
        delayMs = Prefs.parseDelayMs(Prefs.delay(this));
        if (delayMs < 0) delayMs = 1000;
        quick = Prefs.quick(this);
        stopAfter = Prefs.stopAfter(this);

        if (coord == null) {
            fail("Set the tap position first, like (0.102, 0.154).");
            return START_NOT_STICKY;
        }
        if (!coord2Text.isEmpty() && coord2 == null) {
            fail("Second tap position should look like (0.102, 0.154), or leave it empty.");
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
                // Only the trigger phrase(s) or "something else": far fewer false hits
                // than full dictation.
                JSONArray grammar = new JSONArray();
                for (String p : phrases) grammar.put(p);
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
        if (saysPhrase(hypothesis, "partial")) {
            pressedThisPhrase = true;
            trigger();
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
        if (!alreadyPressed && saysPhrase(hypothesis, "text")) trigger();
    }

    @Override
    public void onError(Exception e) {
        updateNotification("Microphone problem: " + e.getMessage());
    }

    @Override
    public void onTimeout() {}

    // ---- Helpers ----

    private boolean saysPhrase(String json, String key) {
        if (json == null) return false;
        try {
            String text = " " + Prefs.normalize(new JSONObject(json).optString(key, "")) + " ";
            for (String p : phrases) {
                if (text.contains(" " + p + " ")) return true;
            }
        } catch (JSONException ignored) {
        }
        return false;
    }

    private void trigger() {
        if (sequenceRunning) return; // still waiting to do the second tap
        long t = SystemClock.elapsedRealtime();
        if (t - lastTrigger < COOLDOWN_MS) return;
        lastTrigger = t;

        ClickService clicker = ClickService.get();
        if (clicker == null) {
            buzz(false);
            updateNotification("Heard " + triggerLabel + ", but the click service is off. Turn it on in Accessibility settings.");
            return;
        }

        // Tap 1
        if (clicker.tapAt(coord) == null) {
            buzz(false);
            updateNotification("Heard " + triggerLabel + " at " + now() + ", but Android refused tap 1.");
            return;
        }
        if (coord2 == null) {
            finished("Tapped " + coordText);
            return;
        }

        // Tap 2, after the delay
        sequenceRunning = true;
        updateNotification("Tapped " + coordText + ", tapping " + coord2Text + " in "
                + formatSecs(delayMs) + "…");
        main.postDelayed(() -> {
            sequenceRunning = false;
            if (destroyed) return;
            lastTrigger = SystemClock.elapsedRealtime(); // cooldown counts from the last tap
            ClickService c = ClickService.get();
            if (c == null || c.tapAt(coord2) == null) {
                buzz(false);
                updateNotification("Tapped " + coordText + ", but Android refused tap 2 at " + now() + ".");
                return;
            }
            finished("Tapped " + coordText + ", then " + coord2Text);
        }, delayMs);
    }

    private void finished(String result) {
        buzz(true);
        if (stopAfter) {
            Toast.makeText(this, result + ". Stopped listening.", Toast.LENGTH_SHORT).show();
            stopSelf();
        } else {
            updateNotification(result + " at " + now() + ". Still listening.");
        }
    }

    private static String now() {
        return DateFormat.getTimeInstance(DateFormat.MEDIUM).format(new Date());
    }

    private static String formatSecs(long ms) {
        double s = ms / 1000.0;
        return (s == Math.rint(s) ? String.valueOf((long) s) : String.valueOf(s)) + "s";
    }

    private String listeningText() {
        return "Listening for " + triggerLabel + " → tap " + coordText
                + (coord2 == null ? "" : ", wait " + formatSecs(delayMs) + ", tap " + coord2Text);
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
