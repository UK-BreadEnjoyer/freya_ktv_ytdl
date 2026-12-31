package com.cameron.ktvhost;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.text.InputType;
import android.webkit.WebView;
import android.widget.EditText;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Updates for the private copy: if the original has a newer version, ask GitHub
 * to merge and build it, wait, then offer the APK. The access key is typed into
 * a native dialog, kept on this device and never handed to the web page.
 */
final class PrivateUpdater {
    private static final String ORIGINAL_GRADLE =
            "https://raw.githubusercontent.com/UK-BreadEnjoyer/freya-ktv/main/android/app/build.gradle";
    private static final String REPO =
            "https://api.github.com/repos/UK-BreadEnjoyer/freya_ktv_ytdl";
    private static final String WORKFLOW = REPO + "/actions/workflows/sync-and-build.yml";

    private final Activity activity;
    private final WebView web;
    private final AtomicBoolean busy = new AtomicBoolean();
    private volatile String assetUrl = "";

    PrivateUpdater(Activity activity, WebView web) {
        this.activity = activity;
        this.web = web;
    }

    private SharedPreferences prefs() {
        return activity.getSharedPreferences("ktvupdate", Activity.MODE_PRIVATE);
    }

    void askKey() {
        activity.runOnUiThread(() -> {
            EditText input = new EditText(activity);
            input.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            input.setHint("github_pat_...");
            new AlertDialog.Builder(activity)
                    .setTitle("Update key")
                    .setMessage("Paste your GitHub token for freya_ktv_ytdl. It stays on this device.")
                    .setView(input)
                    .setPositiveButton("Save", (d, w) -> {
                        prefs().edit().putString("key", input.getText().toString().trim())
                                .remove("failed").apply();
                        check(true);
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        });
    }

    /** manual = the button was pressed (retries a failed merge and reports "up to date"). */
    void check(boolean manual) {
        if (!busy.compareAndSet(false, true)) return;
        new Thread(() -> {
            try {
                run(manual);
            } catch (Exception e) {
                if (manual) send("error", "Could not update: " + e.getMessage());
                else send("idle", "");
            } finally {
                busy.set(false);
            }
        }).start();
    }

    private void run(boolean manual) throws Exception {
        if (prefs().getString("key", "").isEmpty()) {
            send("nokey", "Add your update key to get updates");
            return;
        }
        if (manual) send("working", "Checking for updates...");
        HttpURLConnection who = open("https://api.github.com/user", true, "GET");
        int whoCode = who.getResponseCode();
        if (whoCode == 401) {
            throw new IOException("GitHub does not accept this key (expired, or copied wrongly). Add a new one.");
        }
        HttpURLConnection repo = open(REPO, true, "GET");
        if (repo.getResponseCode() == 404) {
            throw new IOException("The key works but cannot see freya_ktv_ytdl. Its resource owner or repository access excludes it.");
        }
        if (conflictPending()) {
            sendConflict();
            return;
        }
        String gradle = read(open(ORIGINAL_GRADLE, false, "GET"));
        String original = find(gradle, "versionName\\s+\"([^\"]+)\"");
        JSONObject release = latestRelease();
        if (newer(original, release.optString("version", "0"))) {
            if (!manual) {
                // Opening the app only checks. Merging and building starts when the button is pressed.
                send("available", "Version " + original + " of the original is available. "
                        + "Press the button to merge it and build your version.");
                return;
            } else if (merge(original)) {
                release = latestRelease();
            } else {
                return;
            }
        }
        offer(release, manual);
    }

    /** Starts the merge (or joins one already running) and waits for it. */
    private boolean merge(String version) throws Exception {
        send("working", "Version " + version + " found. Merging and building it, this takes a few minutes...");
        JSONObject last = latestRun();
        long before = last == null ? 0 : last.getLong("id");
        boolean running = last != null && !"completed".equals(last.getString("status"));
        if (!running) {
            HttpURLConnection c = open(WORKFLOW + "/dispatches", true, "POST");
            c.setDoOutput(true);
            try (OutputStream out = c.getOutputStream()) {
                out.write("{\"ref\":\"main\"}".getBytes("UTF-8"));
            }
            read(c);
        }
        for (int i = 0; i < 90; i++) {
            Thread.sleep(15000);
            JSONObject now;
            try {
                now = latestRun();
            } catch (IOException dropped) {
                continue;
            }
            if (now == null || (!running && now.getLong("id") == before)) continue;
            if (!"completed".equals(now.getString("status"))) continue;
            if ("success".equals(now.optString("conclusion"))) {
                prefs().edit().remove("failed").apply();
                if (conflictPending()) {
                    sendConflict();
                    return false;
                }
                return true;
            }
            prefs().edit().putString("failed", version).apply();
            send("error", "Version " + version + " could not be merged. Look for \"Sync failed\" in your repo.");
            return false;
        }
        send("error", "The build is taking a long time. Check again later.");
        return false;
    }

    /** The original's update clashed; it waits on the branch "sync-incoming" for a hand merge. */
    private boolean conflictPending() throws Exception {
        HttpURLConnection c = open(REPO + "/compare/main...sync-incoming", true, "GET");
        if (c.getResponseCode() == 404) return false;
        return new JSONObject(read(c)).optInt("ahead_by") > 0;
    }

    private void sendConflict() {
        send("conflict", "The original's update clashes with the downloader. "
                + "Open GitHub, tap Resolve conflicts, choose what to keep, then Merge. "
                + "Come back and press Check for updates.");
    }

    void openMerge() {
        Intent intent = new Intent(Intent.ACTION_VIEW,
                Uri.parse("https://github.com/UK-BreadEnjoyer/freya_ktv_ytdl/pulls"));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        activity.startActivity(intent);
    }

    private JSONObject latestRun() throws Exception {
        JSONArray runs = new JSONObject(read(open(WORKFLOW + "/runs?per_page=1", true, "GET")))
                .getJSONArray("workflow_runs");
        return runs.length() == 0 ? null : runs.getJSONObject(0);
    }

    /** {version, build, asset} of the newest private release. */
    private JSONObject latestRelease() throws Exception {
        JSONObject r = new JSONObject(read(open(REPO + "/releases/latest", true, "GET")));
        String tag = r.getString("tag_name");
        JSONObject out = new JSONObject();
        out.put("version", find(tag, "v([0-9.]+)-ytdl"));
        out.put("build", Integer.parseInt(find(tag, "-ytdl\\.([0-9]+)")));
        JSONArray assets = r.getJSONArray("assets");
        for (int i = 0; i < assets.length(); i++) {
            if (assets.getJSONObject(i).getString("name").endsWith(".apk")) {
                out.put("asset", assets.getJSONObject(i).getString("url"));
            }
        }
        return out;
    }

    private void offer(JSONObject release, boolean manual) throws Exception {
        String installedName = activity.getPackageManager()
                .getPackageInfo(activity.getPackageName(), 0).versionName;
        String version = release.getString("version");
        // ytdl_build is the GitHub build number (see build.gradle).
        int id = activity.getResources()
                .getIdentifier("ytdl_build", "string", activity.getPackageName());
        int installedBuild = id == 0 ? 0 : Integer.parseInt(activity.getString(id));
        boolean update = newer(version, installedName)
                || (version.equals(installedName) && release.getInt("build") > installedBuild);
        if (update && release.has("asset")) {
            assetUrl = release.getString("asset");
            send("ready", "New update ready to install: " + version);
        } else {
            send(manual ? "current" : "idle", "You are on the latest version (" + installedName + ")");
        }
    }

    /** Lists the private releases for the Versions picker (newest first). */
    void listVersions() {
        new Thread(() -> {
            String json;
            try {
                if (prefs().getString("key", "").isEmpty()) throw new IOException("Add your update key first");
                JSONArray all = new JSONArray(read(open(REPO + "/releases?per_page=40", true, "GET")));
                String installed = activity.getPackageManager()
                        .getPackageInfo(activity.getPackageName(), 0).versionName;
                int rid = activity.getResources()
                        .getIdentifier("ytdl_build", "string", activity.getPackageName());
                int build = rid == 0 ? 0 : Integer.parseInt(activity.getString(rid));
                JSONArray out = new JSONArray();
                for (int i = 0; i < all.length(); i++) {
                    JSONObject r = all.getJSONObject(i);
                    if (r.optBoolean("draft")) continue;
                    String tag = r.getString("tag_name");
                    Matcher m = Pattern.compile("v([0-9.]+)-ytdl\\.([0-9]+)").matcher(tag);
                    if (!m.find()) continue;
                    String asset = "";
                    JSONArray assets = r.getJSONArray("assets");
                    for (int j = 0; j < assets.length(); j++)
                        if (assets.getJSONObject(j).getString("name").endsWith(".apk"))
                            asset = assets.getJSONObject(j).getString("url");
                    if (asset.isEmpty()) continue;
                    JSONObject o = new JSONObject();
                    o.put("tag", tag);
                    o.put("date", r.optString("published_at", "").split("T")[0]);
                    o.put("asset", asset);
                    o.put("current", m.group(1).equals(installed) && Integer.parseInt(m.group(2)) == build);
                    out.put(o);
                }
                json = new JSONObject().put("ok", true).put("versions", out).toString();
            } catch (Exception e) {
                try { json = new JSONObject().put("ok", false).put("error", String.valueOf(e.getMessage())).toString(); }
                catch (Exception ignored) { return; }
            }
            final String j = json;
            activity.runOnUiThread(() ->
                    web.evaluateJavascript("window.__ktvVersions && window.__ktvVersions(" + j + ")", null));
        }).start();
    }

    /** Installs a release picked in the Versions list (same download path as an update). */
    void installVersion(String asset) {
        if (asset == null || !asset.startsWith(REPO + "/releases/assets/")) return;
        assetUrl = asset;
        install();
    }

    void install() {
        if (assetUrl.isEmpty() || !busy.compareAndSet(false, true)) return;
        new Thread(() -> {
            try {
                send("working", "Downloading the update...");
                HttpURLConnection c = open(assetUrl, true, "GET");
                c.setRequestProperty("Accept", "application/octet-stream");
                c.setInstanceFollowRedirects(false);
                int code = c.getResponseCode();
                if (code == 301 || code == 302 || code == 307) {
                    // The download host must not receive the key.
                    c = open(c.getHeaderField("Location"), false, "GET");
                }
                if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
                File dir = new File(activity.getExternalFilesDir(null), "updates");
                if (!dir.exists()) dir.mkdirs();
                File apk = new File(dir, "freya-ktv-update.apk");
                try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(apk)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                Intent intent = new Intent(Intent.ACTION_VIEW);
                intent.setDataAndType(Uri.parse(
                        "content://com.cameron.ktvhost.fileprovider/updates/" + apk.getName()),
                        "application/vnd.android.package-archive");
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                activity.startActivity(intent);
                send("ready", "Press Install to open the installer again");
            } catch (Exception e) {
                send("ready", "Download failed: " + e.getMessage() + ". Press Install to retry.");
            } finally {
                busy.set(false);
            }
        }).start();
    }

    private HttpURLConnection open(String url, boolean withKey, String method) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setUseCaches(false);
        c.setRequestProperty("User-Agent", "freya-ktv-ytdl");
        if (withKey) {
            c.setRequestProperty("Accept", "application/vnd.github+json");
            c.setRequestProperty("Authorization", "Bearer " + prefs().getString("key", ""));
        }
        return c;
    }

    private static String read(HttpURLConnection c) throws IOException {
        int code = c.getResponseCode();
        if (code == 401 || code == 403 || code == 404) {
            // Say which request failed and what GitHub says it needs.
            String path = c.getURL().getHost() + c.getURL().getPath();
            String needs = c.getHeaderField("X-Accepted-GitHub-Permissions");
            String why = "";
            try (InputStream err = c.getErrorStream()) {
                if (err != null) {
                    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[2048];
                    int n = err.read(buf);
                    if (n > 0) out.write(buf, 0, n);
                    why = new JSONObject(out.toString("UTF-8")).optString("message");
                }
            } catch (Exception ignored) { }
            throw new IOException("GitHub refused (" + code + ") " + path
                    + (why.isEmpty() ? "" : ": " + why)
                    + (needs == null ? "" : ". Needs: " + needs));
        }
        if (code >= 300) throw new IOException("GitHub error " + code);
        if (code == 204) return "";
        try (InputStream in = c.getInputStream()) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }

    private static String find(String text, String regex) throws IOException {
        Matcher m = Pattern.compile(regex).matcher(text);
        if (!m.find()) throw new IOException("Unexpected reply from GitHub");
        return m.group(1);
    }

    static boolean newer(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? Integer.parseInt(x[i]) : 0;
            int q = i < y.length ? Integer.parseInt(y[i]) : 0;
            if (p != q) return p > q;
        }
        return false;
    }

    private void send(String state, String message) {
        String json;
        try {
            json = new JSONObject().put("state", state).put("message", message).toString();
        } catch (Exception e) {
            return;
        }
        activity.runOnUiThread(() ->
                web.evaluateJavascript("window.__ktvUpdate && window.__ktvUpdate(" + json + ")", null));
    }
}
