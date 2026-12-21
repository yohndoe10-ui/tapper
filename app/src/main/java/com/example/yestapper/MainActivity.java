package com.example.yestapper;

import android.Manifest;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    private static final int REQ_PERMS = 1;
    private static final String PERM_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS";

    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView status;
    private Button downloadButton;
    private Button goButton;
    private EditText trigger;
    private EditText coord;
    private EditText delay;
    private EditText coord2;
    private CheckBox quickTrigger;
    private CheckBox stopAfter;
    private volatile boolean downloading;
    private String downloadMessage;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setContentView(R.layout.activity_main);

        // Android 15 draws apps edge-to-edge; keep content clear of the status/nav bars.
        View root = findViewById(R.id.root);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        status = findViewById(R.id.status);
        downloadButton = findViewById(R.id.downloadButton);
        goButton = findViewById(R.id.goButton);
        trigger = findViewById(R.id.trigger);
        coord = findViewById(R.id.coord);
        delay = findViewById(R.id.delay);
        coord2 = findViewById(R.id.coord2);
        quickTrigger = findViewById(R.id.quickTrigger);
        stopAfter = findViewById(R.id.stopAfter);

        trigger.setText(Prefs.trigger(this));
        coord.setText(Prefs.coord(this));
        delay.setText(Prefs.delay(this));
        coord2.setText(Prefs.coord2(this));
        quickTrigger.setChecked(Prefs.quick(this));
        stopAfter.setChecked(Prefs.stopAfter(this));

        downloadButton.setOnClickListener(v -> startDownload());
        findViewById(R.id.accessibilityButton).setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        goButton.setOnClickListener(v -> onGoPressed());
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveSettings();
    }

    private void refresh() {
        boolean model = ModelManager.isReady(this);
        boolean clicker = isClickServiceEnabled();
        boolean listening = ListenService.running;

        StringBuilder sb = new StringBuilder();
        if (downloading) {
            sb.append("Voice model: ").append(downloadMessage != null ? downloadMessage : "downloading…");
        } else {
            sb.append("Voice model: ").append(model ? "ready ✓" : "not downloaded yet");
        }
        sb.append("\nClick service: ").append(clicker ? "on ✓" : "off");
        sb.append("\nListening: ").append(listening ? "yes, say \"" + Prefs.trigger(this) + "\" to tap" : "no");
        status.setText(sb);

        downloadButton.setEnabled(!model && !downloading);
        downloadButton.setText(model ? "Voice model downloaded ✓"
                : "Download voice model (about 40 MB, one time)");
        goButton.setEnabled(model);
        goButton.setText(listening ? "STOP" : "GO");
    }

    private void saveSettings() {
        Prefs.get(this).edit()
                .putString(Prefs.TRIGGER, trigger.getText().toString().trim())
                .putString(Prefs.COORD, coord.getText().toString().trim())
                .putString(Prefs.DELAY, delay.getText().toString().trim())
                .putString(Prefs.COORD2, coord2.getText().toString().trim())
                .putBoolean(Prefs.QUICK, quickTrigger.isChecked())
                .putBoolean(Prefs.STOP_AFTER, stopAfter.isChecked())
                .apply();
    }

    private void startDownload() {
        if (downloading) return;
        downloading = true;
        downloadMessage = "starting download…";
        refresh();
        new Thread(() -> {
            try {
                ModelManager.download(getApplicationContext(), msg -> {
                    downloadMessage = msg;
                    main.post(this::refresh);
                });
                main.post(() -> {
                    downloading = false;
                    refresh();
                    Toast.makeText(this, "Voice model ready", Toast.LENGTH_SHORT).show();
                });
            } catch (Exception e) {
                main.post(() -> {
                    downloading = false;
                    refresh();
                    Toast.makeText(this, "Download failed: " + e.getMessage()
                            + ". Check your internet and try again.", Toast.LENGTH_LONG).show();
                });
            }
        }, "model-download").start();
    }

    private void onGoPressed() {
        saveSettings();
        if (ListenService.running) {
            startService(new Intent(this, ListenService.class).setAction(ListenService.ACTION_STOP));
            main.postDelayed(this::refresh, 400);
            return;
        }

        if (Prefs.parseCoord(coord.getText().toString()) == null) {
            Toast.makeText(this, "Type the tap position like (0.102, 0.154)", Toast.LENGTH_LONG).show();
            return;
        }

        if (Prefs.parseDelayMs(delay.getText().toString()) < 0) {
            Toast.makeText(this, "Delay should be a number of seconds, like 1 or 0.5", Toast.LENGTH_LONG).show();
            return;
        }
        String second = coord2.getText().toString().trim();
        if (!second.isEmpty() && Prefs.parseCoord(second) == null) {
            Toast.makeText(this, "Second position should look like (0.102, 0.154), or leave it empty",
                    Toast.LENGTH_LONG).show();
            return;
        }

        List<String> phrases = Prefs.parsePhrases(trigger.getText().toString());
        if (phrases.isEmpty()) {
            Toast.makeText(this, "Type a trigger word or phrase, like: yes", Toast.LENGTH_LONG).show();
            return;
        }
        List<String> unknown = ModelManager.unknownWords(this, phrases);
        if (!unknown.isEmpty()) {
            Toast.makeText(this, "The voice model doesn't know: " + String.join(", ", unknown)
                    + ". Try different words.", Toast.LENGTH_LONG).show();
            return;
        }

        List<String> needed = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECORD_AUDIO);
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(PERM_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            needed.add(PERM_NOTIFICATIONS);
        }
        if (needed.isEmpty()) {
            startListening();
        } else {
            requestPermissions(needed.toArray(new String[0]), REQ_PERMS);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQ_PERMS) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startListening();
        } else {
            Toast.makeText(this, "Yes Tapper needs the microphone to hear you",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void startListening() {
        if (!isClickServiceEnabled()) {
            Toast.makeText(this, "Listening, but the click service is off, so nothing will be pressed. "
                    + "Turn it on in step 2.", Toast.LENGTH_LONG).show();
        }
        startForegroundService(new Intent(this, ListenService.class));
        main.postDelayed(this::refresh, 400);
    }

    private boolean isClickServiceEnabled() {
        if (ClickService.get() != null) return true;
        String enabled = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) return false;
        ComponentName me = new ComponentName(this, ClickService.class);
        for (String s : enabled.split(":")) {
            ComponentName c = ComponentName.unflattenFromString(s);
            if (me.equals(c)) return true;
        }
        return false;
    }
}
