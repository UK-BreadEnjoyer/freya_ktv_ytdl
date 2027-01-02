package com.cameron.ktvhost;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;

import com.yausername.ffmpeg.FFmpeg;
import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLRequest;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Saves queued YouTube videos with yt-dlp (youtubedl-android), one at a time,
 * either inside the app's private storage or into a folder the host picked.
 *
 * Index (SharedPreferences "ktv", key "videos"):
 *   {videoId: {"ref": path-or-content-uri, "quality": 1080, "size": bytes}}
 */
final class VideoDownloader {

    interface Listener {
        /** state: queued | downloading | ready | error | none */
        void onProgress(String videoId, String state, int percent, String message);
    }

    private static final long UPDATE_EVERY_MS = 24L * 60 * 60 * 1000;

    private final Context ctx;
    private final SharedPreferences prefs;
    private final Listener listener;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    // Guarded by "this".
    private final Map<String, Integer> wanted = new HashMap<>();
    private final Map<String, String> titles = new HashMap<>();
    private final Map<String, String> errors = new HashMap<>();
    private String activeId;
    private int activePercent;
    private volatile String activeLine = "";
    private volatile long lastActivity;
    private volatile boolean timedOut;
    private volatile long idleLimitMs = 60000;
    private final java.util.ArrayDeque<String> logLines = new java.util.ArrayDeque<>();

    /** Diagnostic log the player's Settings panel shows, so problems can be sent for fixing. */
    void log(String id, String text) {
        String t = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
                .format(new java.util.Date());
        synchronized (logLines) {
            logLines.addLast(t + " " + (id == null ? "" : id + " ") + text);
            while (logLines.size() > 250) logLines.removeFirst();
        }
    }

    String logText() {
        StringBuilder b = new StringBuilder();
        synchronized (logLines) { for (String l : logLines) b.append(l).append('\n'); }
        return b.toString();
    }

    private static String fullError(Throwable t) {
        StringBuilder b = new StringBuilder();
        int depth = 0;
        for (Throwable c = t; c != null && depth < 4; c = c.getCause(), depth++) {
            b.append(c.getClass().getSimpleName()).append(": ").append(c.getMessage()).append(" | ");
        }
        String m = b.toString();
        return m.length() > 900 ? m.substring(0, 900) : m;
    }

    VideoDownloader(Context ctx, Listener listener) {
        this.ctx = ctx.getApplicationContext();
        this.prefs = this.ctx.getSharedPreferences("ktv", Context.MODE_PRIVATE);
        this.listener = listener;
        deleteRecursive(tempRoot()); // leftovers from a killed download
    }

    static boolean validId(String id) {
        return id != null && id.matches("[A-Za-z0-9_-]{11}");
    }

    static int normaliseQuality(int q) {
        if (q >= 1080) return 1080;
        if (q >= 720) return 720;
        if (q >= 480) return 480;
        return 360;
    }

    // ------------------------------------------------------------ settings

    boolean autoDownload() { return prefs.getBoolean("dlAuto", true); }

    int defaultQuality() { return prefs.getInt("dlQuality", 1080); }

    JSONObject settings() {
        JSONObject o = new JSONObject();
        try {
            o.put("auto", autoDownload());
            o.put("quality", defaultQuality());
            o.put("ask", prefs.getBoolean("dlAsk", true));
            o.put("location", prefs.getString("dlLocation", "app"));
            o.put("folderName", folderName());
            long bytes = 0;
            int count = 0;
            synchronized (this) {
                JSONObject index = index();
                for (Iterator<String> it = index.keys(); it.hasNext(); ) {
                    JSONObject e = index.optJSONObject(it.next());
                    if (e != null) {
                        bytes += e.optLong("size");
                        count++;
                    }
                }
            }
            o.put("count", count);
            o.put("bytes", bytes);
        } catch (Exception ignored) { }
        return o;
    }

    void saveSettings(String json) {
        try {
            JSONObject o = new JSONObject(json);
            SharedPreferences.Editor e = prefs.edit();
            if (o.has("auto")) e.putBoolean("dlAuto", o.getBoolean("auto"));
            if (o.has("ask")) e.putBoolean("dlAsk", o.getBoolean("ask"));
            if (o.has("quality")) {
                e.putInt("dlQuality", normaliseQuality(o.getInt("quality")));
            }
            if (o.has("location")) {
                e.putString("dlLocation",
                        "folder".equals(o.getString("location")) ? "folder" : "app");
            }
            e.apply();
        } catch (Exception ignored) { }
    }

    void setFolder(Uri tree) {
        prefs.edit().putString("dlTree", tree.toString())
                .putString("dlLocation", "folder").apply();
    }

    private String folderName() {
        String tree = prefs.getString("dlTree", null);
        if (tree == null) return "";
        try {
            String id = DocumentsContract.getTreeDocumentId(Uri.parse(tree));
            return id.startsWith("primary:") ? "Internal storage/" + id.substring(8) : id;
        } catch (Exception e) {
            return "chosen folder";
        }
    }

    // --------------------------------------------------------------- index

    private JSONObject index() {
        try {
            return new JSONObject(prefs.getString("videos", "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private void saveIndex(JSONObject index) {
        prefs.edit().putString("videos", index.toString()).apply();
    }

    /** Index entry whose file still exists, else null (and forgotten). */
    private synchronized JSONObject entry(String id) {
        JSONObject index = index();
        JSONObject e = index.optJSONObject(id);
        if (e == null) return null;
        try (ParcelFileDescriptor fd = openRef(e.optString("ref"))) {
            return e;
        } catch (Exception gone) {
            index.remove(id);
            saveIndex(index);
            return null;
        }
    }

    private ParcelFileDescriptor openRef(String ref) throws IOException {
        if (ref.startsWith("content://")) {
            ParcelFileDescriptor fd =
                    ctx.getContentResolver().openFileDescriptor(Uri.parse(ref), "r");
            if (fd == null) throw new FileNotFoundException(ref);
            return fd;
        }
        return ParcelFileDescriptor.open(new File(ref), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    /** For the local video server; null if this video is not saved. */
    ParcelFileDescriptor open(String id) {
        JSONObject e = entry(id);
        if (e == null) return null;
        try {
            return openRef(e.optString("ref"));
        } catch (Exception ex) {
            return null;
        }
    }

    synchronized String status(String id) {
        JSONObject o = new JSONObject();
        try {
            JSONObject e = entry(id);
            if (e != null) {
                String ref = e.optString("ref");
                o.put("quality", e.optInt("quality"));
                o.put("uri", ref.startsWith("content://")
                        ? ref : Uri.fromFile(new File(ref)).toString());
            }
            // "ready" wins over a pending quality upgrade: the old file plays.
            if (e != null) {
                o.put("state", "ready");
            } else if (id.equals(activeId)) {
                o.put("state", "downloading");
                o.put("percent", activePercent);
                o.put("line", activeLine);
            } else if (wanted.containsKey(id)) {
                o.put("state", "queued");
            } else if (errors.containsKey(id)) {
                o.put("state", "error");
                o.put("message", errors.get(id));
            } else {
                o.put("state", "none");
            }
        } catch (Exception ignored) { }
        return o.toString();
    }

    // ------------------------------------------------------------ download

    void request(String id, int quality, String title) {
        log(id, "download requested");
        if (!validId(id)) { log(id, "rejected: not a valid video id"); return; }
        final int q = normaliseQuality(quality);
        final boolean submit;
        synchronized (this) {
            JSONObject e = entry(id);
            if (e != null && e.optInt("quality") >= q) {
                listener.onProgress(id, "ready", 100, "");
                return;
            }
            errors.remove(id);
            titles.put(id, title == null ? "" : title);
            Integer old = wanted.get(id);
            wanted.put(id, old == null ? q : Math.max(old, q));
            submit = old == null && !id.equals(activeId);
        }
        if (submit) {
            listener.onProgress(id, "queued", 0, "");
            worker.execute(() -> run(id));
        }
    }

    private void run(String id) {
        final int quality;
        synchronized (this) {
            Integer q = wanted.get(id);
            if (q == null) return; // deleted while waiting
            quality = q;
            activeId = id;
            activePercent = 0;
        }
        listener.onProgress(id, "downloading", 0, "");
        timedOut = false;
        log(id, "start: " + (titles.get(id) == null ? "" : titles.get(id)));
        activeLine = "Starting the downloader";
        lastActivity = System.currentTimeMillis();
        final boolean[] finished = {false};
        Thread dog = new Thread(() -> {
            while (true) {
                try { Thread.sleep(5000); } catch (InterruptedException e) { return; }
                synchronized (VideoDownloader.this) { if (finished[0]) return; }
                if (System.currentTimeMillis() - lastActivity > idleLimitMs) {
                    timedOut = true;
                    try { YoutubeDL.getInstance().destroyProcessById(id); } catch (Throwable ignored) { }
                    lastActivity = System.currentTimeMillis();
                }
            }
        }, "ytdl-watchdog");
        dog.setDaemon(true);
        dog.start();
        File temp = new File(tempRoot(), id);
        String failure = null;
        String note = "";
        try {
            YoutubeDL.getInstance().init(ctx);
            FFmpeg.getInstance().init(ctx);
            try { log(id, "yt-dlp version: " + YoutubeDL.getInstance().version(ctx)); }
            catch (Throwable v) { log(id, "yt-dlp version unknown"); }
            log(id, "downloader ready; checking for an update");
            activeLine = "Checking the YouTube downloader";
            lastActivity = System.currentTimeMillis();
            updateEngine(false);
            log(id, "asking YouTube for the audio");
            activeLine = "Asking YouTube for the audio";
            lastActivity = System.currentTimeMillis();
            File video;
            try {
                idleLimitMs = 60000;
                video = fetch(id, quality, temp, 1);
            } catch (Exception first) {
                log(id, "first try failed: " + (timedOut ? "no answer for 60 s" : fullError(first)));
                if (!isWanted(id)) throw first;
                // YouTube changes often: refresh yt-dlp and try once more with other clients.
                timedOut = false;
                activeLine = "Updating the downloader, then trying again";
                lastActivity = System.currentTimeMillis();
                updateEngine(true);
                log(id, "retrying with a refreshed downloader (the YouTube script solver can take several minutes on a TV, it is saved afterwards)");
                idleLimitMs = 600000;
                lastActivity = System.currentTimeMillis();
                video = fetch(id, quality, temp, 2);
            }
            if (isWanted(id)) note = store(id, quality, video);
        } catch (Throwable t) {
            failure = timedOut ? "Timed out - YouTube did not answer" : shortError(t);
            log(id, "FAILED: " + (timedOut ? "timed out (no activity for 2 min)" : fullError(t)));
        }
        synchronized (this) { finished[0] = true; }
        dog.interrupt();
        activeLine = "";
        deleteRecursive(temp);

        boolean again = false;
        boolean cancelled;
        synchronized (this) {
            activeId = null;
            Integer now = wanted.get(id);
            cancelled = now == null;
            if (!cancelled && failure == null && now > quality) {
                again = true;
            } else {
                wanted.remove(id);
                if (!cancelled && failure != null) errors.put(id, failure);
            }
        }
        if (cancelled) {
            listener.onProgress(id, "none", 0, "");
        } else if (again) {
            worker.execute(() -> run(id));
        } else if (failure != null) {
            listener.onProgress(id, "error", 0, failure);
        } else {
            log(id, "saved" + (note.isEmpty() ? "" : " (" + note + ")"));
            listener.onProgress(id, "ready", 100, note);
        }
    }

    private synchronized boolean isWanted(String id) {
        return wanted.containsKey(id);
    }

    private void updateEngine(boolean force) {
        long last = prefs.getLong("dlEngineChecked", 0);
        if (!force && System.currentTimeMillis() - last < UPDATE_EVERY_MS) return;
        // Run it on its own thread so a stuck network cannot block downloads.
        Thread t = new Thread(() -> {
            try {
                YoutubeDL.getInstance().updateYoutubeDL(ctx, YoutubeDL.UpdateChannel._STABLE);
                prefs.edit().putLong("dlEngineChecked", System.currentTimeMillis()).apply();
            } catch (Exception ignored) {
                // Offline or GitHub rate limit: use the copy we have.
            }
        }, "ytdl-update");
        t.setDaemon(true);
        t.start();
        try { t.join(30000); } catch (InterruptedException ignored) { }
    }

    private File fetch(String id, int quality, File temp, int attempt) throws Exception {
        deleteRecursive(temp);
        if (!temp.mkdirs()) throw new IOException("Could not create a temporary folder");
        YoutubeDLRequest request =
                new YoutubeDLRequest("https://www.youtube.com/watch?v=" + id);
        // Audio only: small files, and enough for vocal separation. The
        // picture is streamed from YouTube while this downloads.
        request.addOption("-f", "bestaudio[ext=m4a]/bestaudio");
        request.addOption("--no-playlist");
        request.addOption("--no-mtime");
        request.addOption("--socket-timeout", "15");
        request.addOption("--force-ipv4");
        // Attempt 1: a client that needs no JavaScript solving (the solver hangs for minutes on
        // TV-class CPUs). Attempt 2: yt-dlp's normal clients, given plenty of time once.
        if (attempt == 1) request.addOption("--extractor-args", "youtube:player_client=android_vr;player_skip=js");
        request.addOption("--retries", "3");
        request.addOption("-o", temp.getAbsolutePath() + "/video.%(ext)s");

        final float[] last = {0};
        final int[] stream = {0};
        YoutubeDL.getInstance().execute(request, id, (progress, eta, line) -> {
            lastActivity = System.currentTimeMillis();
            if (line != null && !line.trim().isEmpty()) {
                String l = line.trim();
                if (!l.startsWith("[download]") || l.contains("Destination") || l.contains("100%"))
                    log(id, l.length() > 200 ? l.substring(0, 200) : l);
                activeLine = l.length() > 90 ? l.substring(0, 90) : l;
            }
            float p = progress;
            if (p >= 0) {
                // Video then audio each count 0-100.
                if (p + 30 < last[0]) stream[0] = 1;
                last[0] = p;
                int overall = (int) (p * 0.99f);
                boolean changed;
                synchronized (VideoDownloader.this) {
                    changed = overall > activePercent;
                    if (changed) activePercent = overall;
                }
                if (changed) listener.onProgress(id, "downloading", overall, "");
            }
            return kotlin.Unit.INSTANCE;
        });

        File[] files = temp.listFiles();
        if (files != null) {
            for (File f : files) {
                String n = f.getName();
                // "video.mp4", not the per-stream "video.f137.mp4" or ".part".
                if (n.matches("video\\.[A-Za-z0-9]+") && !n.endsWith(".part")) return f;
            }
        }
        throw new IOException("Download finished without a video file");
    }

    /** Move into the chosen location; returns a note for the host (or ""). */
    private String store(String id, int quality, File video) throws IOException {
        long size = video.length();
        String ext = video.getName().substring(video.getName().lastIndexOf('.') + 1);
        String ref = null;
        String note = "";
        String tree = prefs.getString("dlTree", null);
        if ("folder".equals(prefs.getString("dlLocation", "app")) && tree != null) {
            try {
                ref = copyToFolder(Uri.parse(tree), id, ext, video);
            } catch (Exception e) {
                note = "Could not write to your folder, saved inside the app instead.";
            }
        }
        if (ref == null) {
            File dir = new File(ctx.getFilesDir(), "videos");
            if (!dir.isDirectory() && !dir.mkdirs()) {
                throw new IOException("Could not create the videos folder");
            }
            File out = new File(dir, id + "-" + quality + "." + ext);
            if (!video.renameTo(out)) {
                try (InputStream in = new FileInputStream(video);
                     OutputStream os = new java.io.FileOutputStream(out)) {
                    copy(in, os);
                }
            }
            ref = out.getAbsolutePath();
        }
        synchronized (this) {
            JSONObject index = index();
            JSONObject old = index.optJSONObject(id);
            if (old != null && !ref.equals(old.optString("ref"))) {
                deleteRef(old.optString("ref"));
            }
            try {
                JSONObject e = new JSONObject();
                e.put("ref", ref);
                e.put("quality", quality);
                e.put("size", size);
                index.put(id, e);
            } catch (Exception ex) {
                throw new IOException(ex);
            }
            saveIndex(index);
        }
        return note;
    }

    private String copyToFolder(Uri tree, String id, String ext, File video)
            throws IOException {
        ContentResolver resolver = ctx.getContentResolver();
        Uri parent = DocumentsContract.buildDocumentUriUsingTree(
                tree, DocumentsContract.getTreeDocumentId(tree));
        String title;
        synchronized (this) {
            title = titles.containsKey(id) ? titles.get(id) : "";
        }
        title = title.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").trim();
        if (title.length() > 60) title = title.substring(0, 60).trim();
        String name = (title.isEmpty() ? "" : title + " ") + "[" + id + "]." + ext;
        String mime = "webm".equals(ext) ? "audio/webm"
                : "mkv".equals(ext) ? "video/x-matroska"
                : "m4a".equals(ext) ? "audio/mp4" : "video/mp4";
        Uri doc = DocumentsContract.createDocument(resolver, parent, mime, name);
        if (doc == null) throw new IOException("createDocument failed");
        try (InputStream in = new FileInputStream(video);
             OutputStream os = resolver.openOutputStream(doc)) {
            if (os == null) throw new IOException("openOutputStream failed");
            copy(in, os);
        } catch (IOException e) {
            deleteRef(doc.toString());
            throw e;
        }
        // Keep the YouTube link next to the audio, so the picture travels with the
        // song when it is imported or sent to the TV (same base name, .url).
        try {
            String base = name.substring(0, name.length() - ext.length() - 1);
            Uri link = DocumentsContract.createDocument(resolver, parent,
                    "application/octet-stream", base + ".url");
            if (link != null) {
                try (OutputStream os = resolver.openOutputStream(link)) {
                    if (os != null) os.write(("[InternetShortcut]\r\nURL=https://www.youtube.com/watch?v="
                            + id + "\r\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
            }
        } catch (Exception ignored) { }
        return doc.toString();
    }

    // -------------------------------------------------------------- delete

    void delete(String id) {
        boolean active;
        synchronized (this) {
            wanted.remove(id);
            errors.remove(id);
            active = id.equals(activeId);
            JSONObject index = index();
            JSONObject e = index.optJSONObject(id);
            if (e != null) {
                deleteRef(e.optString("ref"));
                index.remove(id);
                saveIndex(index);
            }
        }
        if (active) YoutubeDL.getInstance().destroyProcessById(id);
        listener.onProgress(id, "none", 0, "");
    }

    void deleteAll() {
        java.util.List<String> ids = new java.util.ArrayList<>();
        synchronized (this) {
            for (Iterator<String> it = index().keys(); it.hasNext(); ) ids.add(it.next());
            ids.addAll(wanted.keySet());
        }
        for (String id : ids) delete(id);
    }

    private void deleteRef(String ref) {
        try {
            if (ref.startsWith("content://")) {
                DocumentsContract.deleteDocument(ctx.getContentResolver(), Uri.parse(ref));
            } else {
                new File(ref).delete();
            }
        } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------- helpers

    private File tempRoot() {
        return new File(ctx.getCacheDir(), "ytdl");
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }

    private static void deleteRecursive(File f) {
        File[] children = f.listFiles();
        if (children != null) {
            for (File c : children) deleteRecursive(c);
        }
        f.delete();
    }

    private static String shortError(Throwable t) {
        String m = String.valueOf(t.getMessage());
        int at = m.lastIndexOf("ERROR:");
        if (at >= 0) m = m.substring(at + 6);
        m = m.trim();
        return m.length() > 160 ? m.substring(0, 160) : m;
    }
}
