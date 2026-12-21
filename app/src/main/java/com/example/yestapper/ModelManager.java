package com.example.yestapper;

import android.content.Context;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.FileReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Downloads and unpacks the small offline English Vosk model (one time). */
final class ModelManager {
    private static final String MODEL_NAME = "vosk-model-small-en-us-0.15";
    private static final String MODEL_URL =
            "https://alphacephei.com/vosk/models/" + MODEL_NAME + ".zip";
    private static final String DONE_MARKER = ".ready";

    interface Progress {
        void onProgress(String message);
    }

    private ModelManager() {}

    static File modelDir(Context c) {
        return new File(c.getFilesDir(), "vosk-model");
    }

    static boolean isReady(Context c) {
        return new File(modelDir(c), DONE_MARKER).exists();
    }

    /**
     * Words in the phrases that the voice model doesn't know (it can never hear those).
     * Returns an empty list if the model's word list can't be found.
     */
    static List<String> unknownWords(Context c, List<String> phrases) {
        List<String> unknown = new ArrayList<>();
        File words = new File(modelDir(c), "graph/words.txt");
        if (!words.exists()) return unknown;
        Set<String> vocab = new HashSet<>();
        try (BufferedReader r = new BufferedReader(new FileReader(words))) {
            String line;
            while ((line = r.readLine()) != null) {
                int sp = line.indexOf(' ');
                vocab.add(sp > 0 ? line.substring(0, sp) : line.trim());
            }
        } catch (IOException e) {
            return unknown;
        }
        for (String phrase : phrases) {
            for (String w : phrase.split(" ")) {
                if (!vocab.contains(w) && !unknown.contains(w)) unknown.add(w);
            }
        }
        return unknown;
    }

    /** Blocking. Call from a background thread. */
    static void download(Context c, Progress progress) throws IOException {
        File zip = new File(c.getCacheDir(), "model.zip");
        HttpURLConnection conn = (HttpURLConnection) new URL(MODEL_URL).openConnection();
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(30000);
        try {
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("Server answered " + code);
            }
            long total = conn.getContentLengthLong();
            try (InputStream in = new BufferedInputStream(conn.getInputStream());
                 OutputStream out = new BufferedOutputStream(new FileOutputStream(zip))) {
                byte[] buf = new byte[64 * 1024];
                long done = 0;
                int lastPercent = -1;
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                    done += n;
                    if (total > 0) {
                        int percent = (int) (done * 100 / total);
                        if (percent != lastPercent) {
                            lastPercent = percent;
                            progress.onProgress("Downloading voice model… " + percent + "%");
                        }
                    }
                }
            }
        } finally {
            conn.disconnect();
        }

        progress.onProgress("Unpacking voice model…");
        File dest = modelDir(c);
        deleteRecursive(dest);
        if (!dest.mkdirs() && !dest.isDirectory()) {
            throw new IOException("Couldn't create " + dest);
        }
        String destPath = dest.getCanonicalPath() + File.separator;
        String prefix = MODEL_NAME + "/";

        try (ZipInputStream zis = new ZipInputStream(
                new BufferedInputStream(new FileInputStream(zip)))) {
            ZipEntry entry;
            byte[] buf = new byte[64 * 1024];
            while ((entry = zis.getNextEntry()) != null) {
                String name = entry.getName();
                if (name.startsWith(prefix)) name = name.substring(prefix.length());
                if (name.isEmpty()) continue;
                File f = new File(dest, name);
                if (!f.getCanonicalPath().startsWith(destPath)) {
                    throw new IOException("Unexpected file in model zip: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    f.mkdirs();
                } else {
                    File parent = f.getParentFile();
                    if (parent != null) parent.mkdirs();
                    try (OutputStream out = new BufferedOutputStream(new FileOutputStream(f))) {
                        int n;
                        while ((n = zis.read(buf)) != -1) out.write(buf, 0, n);
                    }
                }
            }
        } finally {
            zip.delete();
        }

        if (!new File(dest, DONE_MARKER).createNewFile() && !isReady(c)) {
            throw new IOException("Couldn't finish unpacking");
        }
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursive(k);
        f.delete();
    }
}
