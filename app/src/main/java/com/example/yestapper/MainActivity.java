package com.example.yestapper;

import android.Manifest;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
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
import android.widget.ScrollView;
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
    private CheckBox quickTrigger;
    private CheckBox stopAfter;
    private ScrollView scroll;
    private volatile boolean downloading;
    private String downloadMessage;

    // Index 0 = Home, 1..3 = trigger tabs.
    private final Button[] tabButtons = new Button[Prefs.SLOTS + 1];
    private final View[] pages = new View[Prefs.SLOTS + 1];
    private final EditText[] phrase = new EditText[Prefs.SLOTS + 1];
    private final EditText[] coord = new EditText[Prefs.SLOTS + 1];
    private final EditText[] delay = new EditText[Prefs.SLOTS + 1];
    private final EditText[] coord2 = new EditText[Prefs.SLOTS + 1];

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
        quickTrigger = findViewById(R.id.quickTrigger);
        stopAfter = findViewById(R.id.stopAfter);
        scroll = findViewById(R.id.scroll);

        tabButtons[0] = findViewById(R.id.tabHome);
        tabButtons[1] = findViewById(R.id.tab1);
        tabButtons[2] = findViewById(R.id.tab2);
        tabButtons[3] = findViewById(R.id.tab3);
        pages[0] = findViewById(R.id.pageHome);
        pages[1] = findViewById(R.id.page1);
        pages[2] = findViewById(R.id.page2);
        pages[3] = findViewById(R.id.page3);

        for (int n = 1; n <= Prefs.SLOTS; n++) {
            View page = pages[n];
            ((TextView) page.findViewById(R.id.tabTitle)).setText("Trigger " + n);
            phrase[n] = page.findViewById(R.id.phrase);
            coord[n] = page.findViewById(R.id.coord);
            delay[n] = page.findViewById(R.id.delay);
            coord2[n] = page.findViewById(R.id.coord2);
            // The three tabs share view IDs, so don't let Android restore their text by ID
            // (e.g. after rotation); it's always loaded from settings instead.
            for (EditText f : new EditText[] {phrase[n], coord[n], delay[n], coord2[n]}) {
                f.setSaveEnabled(false);
            }
            phrase[n].setText(Prefs.phrase(this, n));
            coord[n].setText(Prefs.coord(this, n));
            delay[n].setText(Prefs.delay(this, n));
            coord2[n].setText(Prefs.coord2(this, n));
        }
        for (int i = 0; i < tabButtons.length; i++) {
            final int tab = i;
            tabButtons[i].setOnClickListener(v -> showTab(tab));
        }

        quickTrigger.setChecked(Prefs.quick(this));
        stopAfter.setChecked(Prefs.stopAfter(this));

        downloadButton.setOnClickListener(v -> startDownload());
        findViewById(R.id.accessibilityButton).setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        goButton.setOnClickListener(v -> onGoPressed());

        showTab(0);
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

    private void showTab(int tab) {
        for (int i = 0; i < pages.length; i++) {
            pages[i].setVisibility(i == tab ? View.VISIBLE : View.GONE);
            tabButtons[i].setAlpha(i == tab ? 1f : 0.5f);
        }
        scroll.scrollTo(0, 0);
        saveSettings();
        refresh();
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
        sb.append("\nListening: ").append(listening ? "yes" : "no");
        for (int n = 1; n <= Prefs.SLOTS; n++) {
            List<String> p = Prefs.parsePhrases(phrase[n].getText().toString());
            sb.append("\nTrigger ").append(n).append(": ")
                    .append(p.isEmpty() ? "off" : "\"" + String.join("\" / \"", p) + "\"");
        }
        status.setText(sb);

        downloadButton.setEnabled(!model && !downloading);
        downloadButton.setText(model ? "Voice model downloaded ✓"
                : "Download voice model (about 40 MB, one time)");
        goButton.setEnabled(model);
        goButton.setText(listening ? "STOP" : "GO");
    }

    private void saveSettings() {
        SharedPreferences.Editor e = Prefs.get(this).edit();
        for (int n = 1; n <= Prefs.SLOTS; n++) {
            Prefs.putSlot(e, Prefs.PHRASE, n, phrase[n].getText().toString().trim());
            Prefs.putSlot(e, Prefs.COORD, n, coord[n].getText().toString().trim());
            Prefs.putSlot(e, Prefs.DELAY, n, delay[n].getText().toString().trim());
            Prefs.putSlot(e, Prefs.COORD2, n, coord2[n].getText().toString().trim());
        }
        e.putBoolean(Prefs.QUICK, quickTrigger.isChecked())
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

        // Check every trigger tab; jump to the first one with a problem.
        int active = 0;
        List<String> seen = new ArrayList<>();
        for (int n = 1; n <= Prefs.SLOTS; n++) {
            String ph = phrase[n].getText().toString();
            List<String> phrases = Prefs.parsePhrases(ph);
            if (phrases.isEmpty()) continue;
            active++;
            String error = Trigger.check(ph, coord[n].getText().toString(),
                    delay[n].getText().toString(), coord2[n].getText().toString());
            if (error == null) {
                List<String> unknown = ModelManager.unknownWords(this, phrases);
                if (!unknown.isEmpty()) {
                    error = "The voice model doesn't know: " + String.join(", ", unknown)
                            + ". Try different words";
                }
            }
            if (error == null) {
                for (String p : phrases) {
                    if (seen.contains(p)) {
                        error = "\"" + p + "\" is already used by another trigger";
                        break;
                    }
                    seen.add(p);
                }
            }
            if (error != null) {
                showTab(n);
                Toast.makeText(this, "Trigger " + n + ": " + error, Toast.LENGTH_LONG).show();
                return;
            }
        }
        if (active == 0) {
            showTab(1);
            Toast.makeText(this, "Set up at least one trigger: a phrase and a first tap position",
                    Toast.LENGTH_LONG).show();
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
            Toast.makeText(this, "Listening, but the click service is off, so nothing will be tapped. "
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
