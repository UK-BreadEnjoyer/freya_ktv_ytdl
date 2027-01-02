package com.cameron.ktvhost;

import android.app.Activity;
import android.content.SharedPreferences;
import android.provider.DocumentsContract;
import android.content.IntentFilter;
import android.content.Context;
import android.content.BroadcastReceiver;
import android.app.DownloadManager;
import java.io.FileOutputStream;
import java.io.FileInputStream;
import java.io.File;
import android.provider.OpenableColumns;
import android.database.Cursor;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.view.View;
import android.view.KeyEvent;
import android.app.UiModeManager;
import android.content.res.Configuration;
import android.provider.Settings;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Freya KTV shell: fullscreen landscape WebView (assets/index.html) plus a
 * tiny LAN HTTP server so guests can browse the catalogue and request songs
 * from their phones.
 *
 * JS bridge is exposed as window.KtvHost:
 *   getServerInfo()       -> JSON string {"ip","port","code","url"}
 *   getPendingRequests()  -> JSON string array of {"songId","name","ts"},
 *                            and clears the pending list
 *   setCatalogue(json)    -> catalogue JSON string served at GET /api/songs
 *   setFullscreen(bool)   -> immersive fullscreen on/off
 *   toast(msg)            -> native toast
 *   openInBrave(url)      -> ACTION_VIEW in com.brave.browser (fallback:
 *                            default browser). The WebView cannot use
 *                            Brave's ad-blocking, so YouTube embed ads may
 *                            show in-app; Brave plays on youtube.com.
 *
 * Guest server (port 8765):
 *   GET  /              -> assets/guest.html
 *   GET  /yt-embed.html -> official YouTube IFrame embed page (stream only,
 *                          no downloading). In the app the host page loads
 *                          it from https://com.cameron.ktvhost/yt-embed.html,
 *                          intercepted below and served from assets, so
 *                          YouTube receives the app ID as Referer identity
 *                          (its error 153 requirement) instead of a
 *                          file:// or 127.0.0.1 origin it rejects.
 *   GET  /video/{id}?code= -> a downloaded video (Range requests supported)
 *   GET  /api/settings  -> {"auto","quality"} download defaults for phones
 *   GET  /api/request?code=&id= -> lyrics/download status of one guest add
 *   POST /api/lyrics-choice {"code","id","index"} -> guest picks lyrics
 *   GET  /api/songs     -> catalogue JSON (default "[]")
 *   GET  /api/ytsearch?code=&q= -> YouTube search metadata via public
 *                          Invidious/Piped instances (no API key needed);
 *                          403 on wrong code, 502 if all instances fail
 *   POST /api/queue     -> {"code","songId","name"} or
 *                          {"code","name","youtube":{"videoId","title",
 *                          "channel","duration"}}; 403 on wrong code,
 *                          400 on missing/invalid song, 200 {"ok":true}
 *
 * Controller server (same port, room-code gated, LAN only):
 *   GET  /ctl/state?code= -> host state JSON pushed by the host web
 *                          page via bridge setCtlState (library
 *                          metadata, queue, now playing, percents,
 *                          current lyric lines; no files/URIs)
 *   POST /ctl/cmd       -> {"code","cmd",...} whitelisted command
 *                          queued for the host web page, which polls
 *                          bridge getPendingCtlCmds and applies it;
 *                          403 wrong code, 400 invalid command
 */
public class MainActivity extends Activity {

    private static final int PORT = 8765;
    private static final int DISCOVERY_PORT = 8766;
    private volatile long lastCtlSeenMs = 0;
    private static final int FILE_CHOOSER_REQUEST = 1001;
    private static final int WATCH_FOLDER_REQUEST = 1002;
    private static final int DOWNLOAD_FOLDER_REQUEST = 1003;
    private static final int IMPORT_FOLDER_REQUEST = 1004;
    // YouTube embed identity: https:// + Android application ID, per
    // YouTube's Required Minimum Functionality (Referer identification).
    private static final String EMBED_HOST = "com.cameron.ktvhost";

    private WebView webView;
    private StemSeparator stemSeparator;
    private VideoDownloader downloader;
    private PrivateUpdater updater;

    // Per guest request: lyrics/download status polled by the phone.
    private final Map<String, String> requestStatus = Collections.synchronizedMap(
            new LinkedHashMap<String, String>() {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> e) {
                    return size() > 200;
                }
            });
    private final List<JSONObject> pendingLyricPicks = new CopyOnWriteArrayList<>();
    private ValueCallback<Uri[]> filePathCallback;

    private final SecureRandom random = new SecureRandom();
    private final String roomCode =
            String.format(Locale.US, "%04d", new SecureRandom().nextInt(10000));
    private volatile String catalogueJson = "[]";
    private volatile String statusJson = "{\"nowPlaying\":null,\"queue\":[],\"updatedAt\":\"\"}";
    private volatile String ctlStateJson =
            "{\"v\":1,\"library\":[],\"queue\":[],\"nowPlaying\":null,"
            + "\"playing\":false,\"positionSec\":0,\"durationSec\":0,"
            + "\"vocalPercent\":100,\"volumePercent\":90,"
            + "\"lyrics\":{\"songId\":\"\",\"lineIndex\":-1,\"lines\":[]},"
            + "\"updatedAt\":\"\"}";
    private final List<String> pendingImports = new CopyOnWriteArrayList<>();
    private final List<JSONObject> pendingRequests = new CopyOnWriteArrayList<>();
    private final List<JSONObject> pendingCtlCmds = new CopyOnWriteArrayList<>();

    private ServerSocket serverSocket;
    private Thread serverThread;
    private volatile boolean serverRunning = false;

    // ------------------------------------------------------------------ UI

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        stemSeparator = new StemSeparator(this, (kind, songId, percent, state) -> {
            String json = "{\"kind\":\"" + kind + "\",\"songId\":\""
                    + songId.replace("\\", "").replace("\"", "")
                    + "\",\"percent\":" + percent + ",\"state\":\""
                    + state.replace("\\", "").replace("\"", "") + "\"}";
            runOnUiThread(() -> {
                if (webView != null) {
                    webView.evaluateJavascript(
                            "window.__ktvStemProgress && window.__ktvStemProgress("
                                    + json + ")", null);
                }
            });
        });
        downloader = new VideoDownloader(this, (videoId, state, percent, message) -> {
            try {
                JSONObject o = new JSONObject();
                o.put("videoId", videoId);
                o.put("state", state);
                o.put("percent", percent);
                o.put("message", message);
                runOnUiThread(() -> {
                    if (webView != null) webView.evaluateJavascript(
                            "window.__ktvVideoProgress && window.__ktvVideoProgress("
                                    + o + ")", null);
                });
            } catch (Exception ignored) { }
        });
        webView = new WebView(this);
        webView.setBackgroundColor(Color.BLACK);
        webView.setFocusable(true);
        webView.setFocusableInTouchMode(true);
        webView.requestFocus();
        setContentView(webView);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        // Host page is file://; the YouTube embed iframe is http://127.0.0.1.
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        // YouTube embed may show "video unavailable" without third-party cookies.
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                // Private copy updater, injected so index.html stays as the original's.
                if (!"file:///android_asset/index.html".equals(url)) return;
                try (InputStream in = getAssets().open("ytdl-update.js")) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    view.evaluateJavascript(out.toString("UTF-8"), null);
                } catch (IOException ignored) { }
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(
                    WebView view, WebResourceRequest request) {
                Uri url = request.getUrl();
                if ("https".equals(url.getScheme())
                        && EMBED_HOST.equals(url.getHost())
                        && ("/yt-embed.html".equals(url.getPath())
                            || "/roman.json".equals(url.getPath()))) {
                    boolean isRoman = "/roman.json".equals(url.getPath());
                    Map<String, String> headers = new HashMap<>();
                    headers.put("Cache-Control", "no-store");
                    headers.put("Referrer-Policy",
                            "strict-origin-when-cross-origin");
                    headers.put("Access-Control-Allow-Origin", "*");
                    return new WebResourceResponse(
                            isRoman ? "application/json" : "text/html",
                            "utf-8", 200, "OK", headers,
                            new ByteArrayInputStream(readAsset(
                                    isRoman ? "roman.json" : "yt-embed.html")
                                    .getBytes(StandardCharsets.UTF_8)));
                }
                if ("https".equals(url.getScheme())
                        && EMBED_HOST.equals(url.getHost())
                        && url.getPath() != null
                        && url.getPath().startsWith("/doc/")) {
                    try {
                        Uri doc = Uri.parse(Uri.decode(
                                url.getPath().substring("/doc/".length())));
                        InputStream in =
                                getContentResolver().openInputStream(doc);
                        if (in != null) {
                            Map<String, String> headers = new HashMap<>();
                            headers.put("Access-Control-Allow-Origin", "*");
                            headers.put("Cache-Control", "no-store");
                            String type = getContentResolver().getType(doc);
                            return new WebResourceResponse(
                                    type != null ? type
                                            : "application/octet-stream",
                                    null, 200, "OK", headers, in);
                        }
                    } catch (Exception ignored) { }
                }
                if ("https".equals(url.getScheme())
                        && EMBED_HOST.equals(url.getHost())
                        && url.getPath() != null
                        && url.getPath().startsWith("/stem/")) {
                    try {
                        String name = new File(Uri.decode(
                                url.getPath().substring("/stem/".length())))
                                .getName();
                        File f = new File(new File(getFilesDir(), "stems"),
                                name);
                        if (f.exists()) {
                            Map<String, String> headers = new HashMap<>();
                            headers.put("Access-Control-Allow-Origin", "*");
                            headers.put("Cache-Control", "no-store");
                            return new WebResourceResponse(
                                    name.endsWith(".m4a")
                                            ? "audio/mp4" : "audio/wav",
                                    null, 200, "OK",
                                    headers, new FileInputStream(f));
                        }
                    } catch (Exception ignored) { }
                }
                if ("https".equals(url.getScheme())
                        && EMBED_HOST.equals(url.getHost())
                        && url.getPath() != null
                        && url.getPath().startsWith("/centre/")) {
                    try {
                        String name = new File(Uri.decode(
                                url.getPath().substring("/centre/".length())))
                                .getName();
                        File f = new File(new File(getCacheDir(), "centre"),
                                name);
                        if (f.exists()) {
                            Map<String, String> headers = new HashMap<>();
                            headers.put("Access-Control-Allow-Origin", "*");
                            headers.put("Cache-Control", "no-store");
                            return new WebResourceResponse(
                                    name.endsWith(".m4a")
                                            ? "audio/mp4" : "audio/wav",
                                    null, 200, "OK",
                                    headers, new FileInputStream(f));
                        }
                    } catch (Exception ignored) { }
                }
                if ("https".equals(url.getScheme())
                        && EMBED_HOST.equals(url.getHost())
                        && url.getPath() != null
                        && url.getPath().startsWith("/imported/")) {
                    try {
                        String name = Uri.decode(
                                url.getPath().substring("/imported/".length()));
                        File f = new File(new File(getCacheDir(), "imports"),
                                new File(name).getName());
                        if (f.exists()) {
                            Map<String, String> headers = new HashMap<>();
                            headers.put("Access-Control-Allow-Origin", "*");
                            headers.put("Cache-Control", "no-store");
                            return new WebResourceResponse(
                                    "application/octet-stream", null, 200, "OK",
                                    headers, new FileInputStream(f));
                        }
                    } catch (Exception ignored) { }
                }
                return super.shouldInterceptRequest(view, request);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view,
                                                    WebResourceRequest request) {
                Uri url = request.getUrl();
                String scheme = url.getScheme();
                if (!request.isForMainFrame()
                        || "file".equals(scheme) || "about".equals(scheme)
                        || "data".equals(scheme) || "blob".equals(scheme)) {
                    return false;
                }
                if (("http".equals(scheme) || "https".equals(scheme))
                        && ("127.0.0.1".equals(url.getHost())
                            || "localhost".equals(url.getHost())
                            || EMBED_HOST.equals(url.getHost()))) {
                    return false;
                }
                // External links (e.g. youtube.com) open in Brave/browser,
                // never navigate the host page away.
                openInBrave(url.toString());
                return true;
            }
        });
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view,
                                             ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (filePathCallback != null) {
                    filePathCallback.onReceiveValue(null);
                }
                filePathCallback = callback;

                // Accept whatever the page asked for; default to media + text
                // (audio/video songs, .lrc/.txt lyrics).
                String[] accept = params.getAcceptTypes();
                List<String> mimeTypes = new ArrayList<>();
                if (accept != null) {
                    for (String type : accept) {
                        if (type != null && type.contains("/")) {
                            mimeTypes.add(type.trim());
                        }
                    }
                }
                if (mimeTypes.isEmpty()) {
                    mimeTypes.add("audio/*");
                    mimeTypes.add("video/*");
                    mimeTypes.add("text/*");
                }

                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                intent.putExtra(Intent.EXTRA_MIME_TYPES,
                        mimeTypes.toArray(new String[0]));
                intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

                try {
                    startActivityForResult(intent, FILE_CHOOSER_REQUEST);
                } catch (Exception e) {
                    filePathCallback = null;
                    callback.onReceiveValue(null);
                    Toast.makeText(MainActivity.this,
                            "No file picker available", Toast.LENGTH_SHORT).show();
                }
                return true;
            }
        });

        updater = new PrivateUpdater(this, webView);
        webView.addJavascriptInterface(new Bridge(), "KtvHost");
        handleImportIntent(getIntent());
        webView.loadUrl("file:///android_asset/index.html");

        setFullscreen(true);
        startServer();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == WATCH_FOLDER_REQUEST) {
            if (resultCode == RESULT_OK && data != null
                    && data.getData() != null) {
                Uri tree = data.getData();
                try {
                    getContentResolver().takePersistableUriPermission(tree,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                } catch (Exception ignored) { }
                getSharedPreferences("ktv", MODE_PRIVATE).edit()
                        .putString("watchTree", tree.toString()).apply();
                if (webView != null) webView.evaluateJavascript(
                    "window.__ktvScanWatch && window.__ktvScanWatch()", null);
            }
            return;
        }
        if (requestCode == IMPORT_FOLDER_REQUEST) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                final Uri tree = data.getData();
                new Thread(() -> {
                    JSONArray array = new JSONArray();
                    String folder = "Imported";
                    try {
                        String rootId = DocumentsContract.getTreeDocumentId(tree);
                        int slash = Math.max(rootId.lastIndexOf('/'), rootId.lastIndexOf(':'));
                        if (slash >= 0 && slash + 1 < rootId.length())
                            folder = rootId.substring(slash + 1);
                        getContentResolver().takePersistableUriPermission(tree,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    } catch (Exception ignored) { }
                    try {
                        scanDocs(tree, DocumentsContract.getTreeDocumentId(tree),
                                array, 0, true);
                    } catch (Exception ignored) { }
                    final String js = "window.__ktvImportFolderPicked && window.__ktvImportFolderPicked("
                            + JSONObject.quote(folder) + ","
                            + JSONObject.quote(array.toString()) + ")";
                    runOnUiThread(() -> {
                        if (webView != null) webView.evaluateJavascript(js, null);
                    });
                }).start();
            }
            return;
        }
        if (requestCode == DOWNLOAD_FOLDER_REQUEST) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                Uri tree = data.getData();
                try {
                    getContentResolver().takePersistableUriPermission(tree,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                    downloader.setFolder(tree);
                } catch (Exception e) {
                    Toast.makeText(this, "That folder cannot be written to",
                            Toast.LENGTH_LONG).show();
                }
            }
            if (webView != null) webView.evaluateJavascript(
                "window.__ktvDownloadSettingsChanged && "
                + "window.__ktvDownloadSettingsChanged()", null);
            return;
        }
        if (requestCode != FILE_CHOOSER_REQUEST || filePathCallback == null) {
            return;
        }
        Uri[] results = null;
        if (resultCode == RESULT_OK && data != null) {
            if (data.getClipData() != null) {
                int count = data.getClipData().getItemCount();
                results = new Uri[count];
                for (int i = 0; i < count; i++) {
                    results[i] = data.getClipData().getItemAt(i).getUri();
                }
            } else if (data.getData() != null) {
                results = new Uri[]{data.getData()};
            }
        }
        filePathCallback.onReceiveValue(results);
        filePathCallback = null;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleImportIntent(intent);
        if (webView != null) {
            webView.evaluateJavascript(
                "window.__ktvCheckImports && window.__ktvCheckImports()", null);
        }
    }

    /** Copy shared/opened audio/video into cache for the page to import. */
    private void handleImportIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_VIEW.equals(action)
                && !Intent.ACTION_SEND.equals(action)
                && !Intent.ACTION_SEND_MULTIPLE.equals(action)) return;
        List<Uri> uris = new ArrayList<>();
        if (intent.getData() != null) uris.add(intent.getData());
        Object stream = intent.getParcelableExtra(Intent.EXTRA_STREAM);
        if (stream instanceof Uri) uris.add((Uri) stream);
        ArrayList<Uri> multi =
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
        if (multi != null) uris.addAll(multi);
        if (intent.getClipData() != null) {
            for (int i = 0; i < intent.getClipData().getItemCount(); i++) {
                Uri u = intent.getClipData().getItemAt(i).getUri();
                if (u != null) uris.add(u);
            }
        }
        new Thread(() -> {
            for (Uri uri : uris) {
                try {
                    String name = "song.mp3";
                    try (Cursor c = getContentResolver().query(uri,
                            null, null, null, null)) {
                        if (c != null && c.moveToFirst()) {
                            int idx = c.getColumnIndex(
                                    OpenableColumns.DISPLAY_NAME);
                            if (idx >= 0 && c.getString(idx) != null) {
                                name = new File(c.getString(idx)).getName();
                            }
                        }
                    }
                    File dir = new File(getCacheDir(), "imports");
                    if (!dir.exists()) dir.mkdirs();
                    File out = new File(dir, name);
                    try (InputStream in =
                                 getContentResolver().openInputStream(uri);
                         OutputStream os = new FileOutputStream(out)) {
                        if (in == null) continue;
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                    }
                    pendingImports.add(name);
                    runOnUiThread(() -> {
                        if (webView != null) webView.evaluateJavascript(
                            "window.__ktvCheckImports && "
                            + "window.__ktvCheckImports()", null);
                    });
                } catch (Exception ignored) { }
            }
        }).start();
    }

    private void scanDocs(Uri treeUri, String docId, JSONArray out,
                          int depth) {
        scanDocs(treeUri, docId, out, depth, false);
    }

    private void scanDocs(Uri treeUri, String docId, JSONArray out,
                          int depth, boolean withSidecars) {
        if (depth > 4 || out.length() > 2000) return;
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri, docId);
        try (Cursor c = getContentResolver().query(children,
                new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE},
                null, null, null)) {
            if (c == null) return;
            while (c.moveToNext()) {
                String id = c.getString(0);
                String name = c.getString(1);
                String mime = c.getString(2);
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    scanDocs(treeUri, id, out, depth + 1, withSidecars);
                } else if (mime != null && (mime.startsWith("audio/")
                        || mime.startsWith("video/")
                        || (withSidecars && name != null && name.toLowerCase().matches(".*\\.(url|lrc|txt)$")))) {
                    JSONObject o = new JSONObject();
                    o.put("name", name);
                    o.put("uri", DocumentsContract
                            .buildDocumentUriUsingTree(treeUri, id)
                            .toString());
                    out.put(o);
                }
            }
        } catch (Exception ignored) { }
    }

    /** TV remote: D-pad spatial focus + Enter in the page, media
     *  keys drive playback. Volume keys stay with the TV system. */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        String remote = null;
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT: remote = "ArrowLeft"; break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: remote = "ArrowRight"; break;
            case KeyEvent.KEYCODE_DPAD_UP: remote = "ArrowUp"; break;
            case KeyEvent.KEYCODE_DPAD_DOWN: remote = "ArrowDown"; break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER: remote = "Enter"; break;
            default: break;
        }
        if (remote != null && webView != null) {
            webView.evaluateJavascript(
                "window.__ktvRemoteKey && window.__ktvRemoteKey('"
                        + remote + "')", null);
            return true;
        }
        String media = null;
        switch (keyCode) {
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: media = "toggle"; break;
            case KeyEvent.KEYCODE_MEDIA_PLAY: media = "play"; break;
            case KeyEvent.KEYCODE_MEDIA_PAUSE: media = "pause"; break;
            case KeyEvent.KEYCODE_MEDIA_NEXT: media = "next"; break;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS: media = "restart"; break;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: media = "fwd"; break;
            case KeyEvent.KEYCODE_MEDIA_REWIND: media = "back"; break;
            default: break;
        }
        if (media != null && webView != null) {
            webView.evaluateJavascript(
                "window.__ktvMediaKey && window.__ktvMediaKey('"
                        + media + "')", null);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public void onBackPressed() {
        if (webView == null) { super.onBackPressed(); return; }
        // Let the page close panels/player first; only exit if it says no.
        webView.evaluateJavascript(
            "window.__ktvBack ? String(window.__ktvBack()) : 'false'",
            value -> {
                if (!"\"true\"".equals(value)) {
                    runOnUiThread(MainActivity.super::onBackPressed);
                }
            });
    }

    @Override
    protected void onDestroy() {
        stopServer();
        if (webView != null) {
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    private void setFullscreen(final boolean fullscreen) {
        runOnUiThread(() -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowInsetsController controller =
                        getWindow().getInsetsController();
                if (controller != null) {
                    if (fullscreen) {
                        controller.hide(WindowInsets.Type.systemBars());
                        controller.setSystemBarsBehavior(
                                WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                    } else {
                        controller.show(WindowInsets.Type.systemBars());
                    }
                }
            } else {
                int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
                if (fullscreen) {
                    flags |= View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
                }
                getWindow().getDecorView().setSystemUiVisibility(flags);
            }
        });
    }

    // -------------------------------------------------------------- Bridge

    private class Bridge {

        /** True on Android TV / Google TV (leanback UI mode). */
        @JavascriptInterface
        public boolean isTelevision() {
            try {
                UiModeManager ui = (UiModeManager)
                        getSystemService(Context.UI_MODE_SERVICE);
                return ui != null && ui.getCurrentModeType()
                        == Configuration.UI_MODE_TYPE_TELEVISION;
            } catch (Exception e) { return false; }
        }


        /** {"ip":"192.168.1.20","port":8765,"code":"1234","url":"http://.../?code=1234"} */
        @JavascriptInterface
        public String getServerInfo() {
            try {
                String ip = getLanIp();
                JSONObject info = new JSONObject();
                info.put("ip", ip);
                info.put("port", PORT);
                info.put("code", roomCode);
                info.put("url", "http://" + ip + ":" + PORT + "/?code=" + roomCode);
                return info.toString();
            } catch (Exception e) {
                return "{}";
            }
        }

        @JavascriptInterface
        public boolean controllerConnected() {
            return System.currentTimeMillis() - lastCtlSeenMs < 10000;
        }

        /** LAN discovery: broadcast the room code, collect host
         *  replies, call back window.__ktvDiscovered(json). */
        @JavascriptInterface
        public void discoverHost(String code) {
            final String wanted = code == null ? "" : code.trim();
            new Thread(() -> {
                java.util.LinkedHashSet<String> hosts =
                        new java.util.LinkedHashSet<>();
                try {
                    android.net.wifi.WifiManager wifi =
                            (android.net.wifi.WifiManager)
                            getApplicationContext().getSystemService(
                                    Context.WIFI_SERVICE);
                    android.net.wifi.WifiManager.MulticastLock lock =
                            wifi != null ? wifi.createMulticastLock(
                                    "freya-ktv-discovery") : null;
                    if (lock != null) {
                        lock.setReferenceCounted(false);
                        lock.acquire();
                    }
                    try (java.net.DatagramSocket socket =
                            new java.net.DatagramSocket()) {
                        socket.setBroadcast(true);
                        socket.setSoTimeout(700);
                        byte[] payload = ("FREYAKTV-DISCOVER " + wanted)
                                .getBytes(StandardCharsets.UTF_8);
                        java.net.DatagramPacket packet =
                                new java.net.DatagramPacket(payload,
                                        payload.length,
                                        java.net.InetAddress.getByName(
                                                "255.255.255.255"),
                                        DISCOVERY_PORT);
                        long deadline = System.currentTimeMillis() + 2800;
                        int sends = 0;
                        while (System.currentTimeMillis() < deadline) {
                            if (sends < 3) {
                                socket.send(packet);
                                sends++;
                            }
                            byte[] buf = new byte[256];
                            java.net.DatagramPacket reply =
                                    new java.net.DatagramPacket(
                                            buf, buf.length);
                            try {
                                socket.receive(reply);
                            } catch (java.net.SocketTimeoutException e) {
                                continue;
                            }
                            String text = new String(reply.getData(), 0,
                                    reply.getLength(),
                                    StandardCharsets.UTF_8).trim();
                            if (text.startsWith("FREYAKTV-HOST")) {
                                hosts.add(reply.getAddress()
                                        .getHostAddress());
                            }
                        }
                    } finally {
                        if (lock != null && lock.isHeld()) lock.release();
                    }
                } catch (Exception ignored) { }
                try {
                    org.json.JSONArray array = new org.json.JSONArray();
                    for (String host : hosts) {
                        JSONObject item = new JSONObject();
                        item.put("host", host);
                        item.put("code", wanted);
                        array.put(item);
                    }
                    final String json = array.toString();
                    runOnUiThread(() -> {
                        if (webView != null) {
                            webView.evaluateJavascript(
                                    "window.__ktvDiscovered && " +
                                    "window.__ktvDiscovered(" +
                                    JSONObject.quote(json) + ")",
                                    null);
                        }
                    });
                } catch (Exception ignored) { }
            }).start();
        }

        /** Copy a watched-folder file to cache so the player can play it
         *  reliably (range requests etc.), then notify the page. */
        @JavascriptInterface
        public void prepareDoc(String docUri, String fileName) {
            new Thread(() -> {
                String result = "";
                try {
                    File dir = new File(getCacheDir(), "imports");
                    if (!dir.exists()) dir.mkdirs();
                    File out = new File(dir, new File(fileName).getName());
                    try (InputStream in = getContentResolver()
                                 .openInputStream(Uri.parse(docUri));
                         OutputStream os = new FileOutputStream(out)) {
                        if (in != null) {
                            byte[] buf = new byte[65536];
                            int n;
                            while ((n = in.read(buf)) > 0) {
                                os.write(buf, 0, n);
                            }
                            result = out.getName();
                        }
                    }
                } catch (Exception ignored) { }
                final String name = result;
                runOnUiThread(() -> {
                    if (webView != null) webView.evaluateJavascript(
                        "window.__ktvDocReady && window.__ktvDocReady("
                        + JSONObject.quote(name) + ")", null);
                });
            }).start();
        }

        /** Pick a device folder to watch for songs (no copying). */
        @JavascriptInterface
        public void pickWatchFolder() {
            runOnUiThread(() -> {
                Intent intent = new Intent(
                        Intent.ACTION_OPEN_DOCUMENT_TREE);
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                startActivityForResult(intent, WATCH_FOLDER_REQUEST);
            });
        }

        /** Host: stage a song's audio for the controller (chunks, like stemUpload). */
        @JavascriptInterface
        public void stemStageBegin(String key) {
            try { stemSeparator.stageBegin(key); } catch (Exception ignored) { }
        }

        @JavascriptInterface
        public void stemStageChunk(String base64) {
            try { stemSeparator.stageChunk(base64); } catch (Exception ignored) { }
        }

        @JavascriptInterface
        public void stemStageEnd() {
            try { stemSeparator.stageClose(); } catch (Exception ignored) { }
        }

        /** Controller: separate the host's audio on this device (url = host-relative path). */
        @JavascriptInterface
        public boolean ctlSeparate(String key, String baseUrl, String path,
                                   String code, String method) {
            try {
                String url = baseUrl + path + (path.contains("?") ? "&" : "?")
                        + "code=" + java.net.URLEncoder.encode(code, "UTF-8");
                return stemSeparator.separateUrl(key, url, method);
            } catch (Exception e) {
                return false;
            }
        }

        /** Controller: upload the finished stems to the host; reports via __ktvCtlPushed. */
        @JavascriptInterface
        public void ctlPushStems(String key, String baseUrl, String code) {
            new Thread(() -> {
                boolean ok = stemSeparator.pushStems(key, baseUrl, code);
                runOnUiThread(() -> {
                    if (webView != null) webView.evaluateJavascript(
                        "window.__ktvCtlPushed && window.__ktvCtlPushed("
                        + JSONObject.quote(key) + "," + ok + ")", null);
                });
            }).start();
        }

        /** Pick a folder whose songs (and .url/.lrc sidecars) are imported or uploaded. */
        @JavascriptInterface
        public void pickImportFolder() {
            runOnUiThread(() -> {
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try {
                    startActivityForResult(intent, IMPORT_FOLDER_REQUEST);
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "No folder picker available",
                            Toast.LENGTH_SHORT).show();
                }
            });
        }

        /** JSON [{name,uri}] of media files in the watched folder. */
        @JavascriptInterface
        public String scanWatchFolder() {
            JSONArray array = new JSONArray();
            String tree = getSharedPreferences("ktv", MODE_PRIVATE)
                    .getString("watchTree", null);
            if (tree == null) return array.toString();
            try {
                Uri treeUri = Uri.parse(tree);
                String rootId = DocumentsContract.getTreeDocumentId(treeUri);
                scanDocs(treeUri, rootId, array, 0);
            } catch (Exception ignored) { }
            return array.toString();
        }

        /** TV/phone: unknown-apps install permission, with a route
         *  to the system toggle when it is not granted yet. */
        private boolean ensureInstallPermission() {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                    || getPackageManager().canRequestPackageInstalls()) {
                return true;
            }
            try {
                Intent intent = new Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName()));
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
                Toast.makeText(MainActivity.this,
                        "Allow Freya KTV to install updates, then tap "
                        + "Download update again.",
                        Toast.LENGTH_LONG).show();
            } catch (Exception ignored) { }
            return false;
        }

        /** Download an update APK in-app and open the installer. */
        @JavascriptInterface
        public void downloadUpdate(String url, String fileName) {
            runOnUiThread(() -> {
                if (!ensureInstallPermission()) return;
                try {
                    File dir = new File(getExternalFilesDir(null), "updates");
                    if (!dir.exists()) dir.mkdirs();
                    File out = new File(dir,
                            new File(fileName).getName());
                    if (out.exists()) out.delete();
                    DownloadManager dm = (DownloadManager)
                            getSystemService(Context.DOWNLOAD_SERVICE);
                    DownloadManager.Request req =
                            new DownloadManager.Request(Uri.parse(url));
                    req.setTitle("Freya KTV update");
                    req.setNotificationVisibility(
                            DownloadManager.Request
                                    .VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                    req.setDestinationUri(Uri.fromFile(out));
                    long id = dm.enqueue(req);
                    BroadcastReceiver receiver = new BroadcastReceiver() {
                        @Override
                        public void onReceive(Context ctx, Intent intent) {
                            long done = intent.getLongExtra(
                                    DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                            if (done != id) return;
                            try { unregisterReceiver(this); }
                            catch (Exception ignored) { }
                            if (!ensureInstallPermission()) return;
                            Uri apk = Uri.parse(
                                    "content://com.cameron.ktvhost.fileprovider"
                                    + "/updates/" + Uri.encode(out.getName()));
                            Intent install = new Intent(Intent.ACTION_VIEW);
                            install.setDataAndType(apk,
                                    "application/vnd.android.package-archive");
                            install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                                    | Intent.FLAG_ACTIVITY_NEW_TASK);
                            startActivity(install);
                        }
                    };
                    registerReceiver(receiver, new IntentFilter(
                            DownloadManager.ACTION_DOWNLOAD_COMPLETE),
                            Context.RECEIVER_EXPORTED);
                } catch (Exception ignored) { }
            });
        }

        // ---- Private copy updates ----

        @JavascriptInterface
        public void checkPrivateUpdate(boolean manual) {
            updater.check(manual);
        }

        @JavascriptInterface
        public void setUpdateKey() {
            updater.askKey();
        }

        @JavascriptInterface
        public void listPrivateVersions() { updater.listVersions(); }

        @JavascriptInterface
        public void installPrivateVersion(String asset) { updater.installVersion(asset); }

        @JavascriptInterface
        public void openPrivateMerge() {
            runOnUiThread(() -> updater.openMerge());
        }

        @JavascriptInterface
        public void installPrivateUpdate() {
            updater.install();
        }

        // ---- YouTube downloads ----

        @JavascriptInterface
        public String getDownloadSettings() {
            return downloader.settings().toString();
        }

        @JavascriptInterface
        public void setDownloadSettings(String json) {
            downloader.saveSettings(json);
        }

        @JavascriptInterface
        public void pickDownloadFolder() {
            runOnUiThread(() -> {
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                try {
                    startActivityForResult(intent, DOWNLOAD_FOLDER_REQUEST);
                } catch (ActivityNotFoundException e) {
                    Toast.makeText(MainActivity.this,
                            "No folder picker available", Toast.LENGTH_SHORT).show();
                }
            });
        }

        @JavascriptInterface
        public void downloadVideo(String videoId, int quality, String title) {
            downloader.request(videoId, quality, title);
        }

        @JavascriptInterface
        public String downloadLog() {
            return downloader.logText();
        }

        @JavascriptInterface
        public String videoStatus(String videoId) {
            return downloader.status(videoId);
        }

        @JavascriptInterface
        public void deleteVideo(String videoId) {
            downloader.delete(videoId);
        }

        @JavascriptInterface
        public void deleteAllVideos() {
            downloader.deleteAll();
        }

        @JavascriptInterface
        public void setRequestStatus(String requestId, String json) {
            if (requestId != null && json != null) requestStatus.put(requestId, json);
        }

        /** JSON [{"id","index"}] of lyrics picked on phones; clears the list. */
        @JavascriptInterface
        public String getPendingLyricPicks() {
            JSONArray array = new JSONArray();
            for (JSONObject pick : pendingLyricPicks) {
                array.put(pick);
                pendingLyricPicks.remove(pick);
            }
            return array.toString();
        }

        /** JSON array of imported file names waiting; clears the list. */
        @JavascriptInterface
        public String getPendingImports() {
            JSONArray array = new JSONArray();
            for (String name : pendingImports) array.put(name);
            pendingImports.clear();
            return array.toString();
        }

        /** JSON array of queued guest requests; clears the pending list. */
        @JavascriptInterface
        public String getPendingRequests() {
            JSONArray array = new JSONArray();
            for (JSONObject request : pendingRequests) {
                array.put(request);
            }
            pendingRequests.clear();
            return array.toString();
        }

        /** Recently-played history JSON, mirrored to history.json in the
         *  app's external files folder (accessible via a file manager). */
        @JavascriptInterface
        public void saveHistory(String json) {
            new Thread(() -> {
                try {
                    File dir = getExternalFilesDir(null);
                    if (dir == null) dir = getFilesDir();
                    File tmp = new File(dir, "history.json.tmp");
                    try (FileOutputStream out = new FileOutputStream(tmp)) {
                        out.write((json == null ? "{}" : json)
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    }
                    File dest = new File(dir, "history.json");
                    if (!tmp.renameTo(dest)) {
                        try (FileOutputStream out = new FileOutputStream(dest)) {
                            out.write((json == null ? "{}" : json)
                                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        }
                        tmp.delete();
                    }
                } catch (Exception ignored) {}
            }).start();
        }

        /** history.json document URI in the watched folder root, or null.
         *  Creates it when create is true and the grant allows writing. */
        private Uri watchHistoryUri(boolean create) throws Exception {
            String tree = getSharedPreferences("ktv", MODE_PRIVATE)
                    .getString("watchTree", null);
            if (tree == null) return null;
            Uri treeUri = Uri.parse(tree);
            String rootId = DocumentsContract.getTreeDocumentId(treeUri);
            Uri children = DocumentsContract
                    .buildChildDocumentsUriUsingTree(treeUri, rootId);
            try (Cursor c = getContentResolver().query(children,
                    new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                            DocumentsContract.Document.COLUMN_DISPLAY_NAME},
                    null, null, null)) {
                if (c != null) while (c.moveToNext()) {
                    if ("history.json".equals(c.getString(1))) {
                        return DocumentsContract.buildDocumentUriUsingTree(
                                treeUri, c.getString(0));
                    }
                }
            }
            if (!create) return null;
            Uri rootDoc = DocumentsContract
                    .buildDocumentUriUsingTree(treeUri, rootId);
            return DocumentsContract.createDocument(getContentResolver(),
                    rootDoc, "application/json", "history.json");
        }

        /** history.json contents from the watched folder, or "". */
        @JavascriptInterface
        public String readWatchHistory() {
            try {
                Uri uri = watchHistoryUri(false);
                if (uri == null) return "";
                try (InputStream in = getContentResolver()
                        .openInputStream(uri);
                     ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                    if (in == null) return "";
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        if (out.size() > 4 * 1024 * 1024) break;
                    }
                    return out.toString("UTF-8");
                }
            } catch (Exception e) { return ""; }
        }

        /** Write history.json into the watched folder root.
         *  Returns "ok", "no-folder" or "error". Never blocks playback:
         *  the page calls this debounced and ignores failures. */
        @JavascriptInterface
        public String writeWatchHistory(String json) {
            String tree = getSharedPreferences("ktv", MODE_PRIVATE)
                    .getString("watchTree", null);
            if (tree == null) return "no-folder";
            try {
                Uri uri = watchHistoryUri(true);
                if (uri == null) return "error";
                try (OutputStream out = getContentResolver()
                        .openOutputStream(uri, "wt")) {
                    if (out == null) return "error";
                    out.write((json == null ? "{}" : json)
                            .getBytes(StandardCharsets.UTF_8));
                }
                return "ok";
            } catch (Exception e) { return "error"; }
        }

        /** Read-only companion status JSON (titles/artists only, no ids
         *  or URLs) served at GET /status; page at GET /now. */
        @JavascriptInterface
        public void setStatus(String json) {
            statusJson = (json == null || json.trim().isEmpty())
                    ? "{\"nowPlaying\":null,\"queue\":[],\"updatedAt\":\"\"}"
                    : json;
        }

        /** Catalogue JSON string served verbatim at GET /api/songs. */
        @JavascriptInterface
        public void setCatalogue(String json) {
            catalogueJson = (json == null || json.trim().isEmpty()) ? "[]" : json;
        }

        /** Controller state JSON (metadata only, built by the host
         *  web page) served at GET /ctl/state to room-code holders. */
        @JavascriptInterface
        public void setCtlState(String json) {
            if (json != null && !json.trim().isEmpty()) {
                ctlStateJson = json;
            }
        }

        /** JSON array of queued controller commands; clears the list. */
        @JavascriptInterface
        public String getPendingCtlCmds() {
            JSONArray array = new JSONArray();
            for (JSONObject cmd : pendingCtlCmds) {
                array.put(cmd);
            }
            pendingCtlCmds.clear();
            return array.toString();
        }

        @JavascriptInterface
        public void setFullscreen(boolean fullscreen) {
            MainActivity.this.setFullscreen(fullscreen);
        }

        @JavascriptInterface
        public void toast(String message) {
            runOnUiThread(() -> Toast.makeText(MainActivity.this,
                    message == null ? "" : message, Toast.LENGTH_SHORT).show());
        }

        /**
         * Open a URL in Brave (com.brave.browser) so its Shields/ad-blocking
         * apply - the in-app WebView cannot use them. Falls back to the
         * default browser with a toast if Brave is not installed.
         * Only http/https URLs are accepted.
         */
        /**
         * Separation methods (native bridge contract for web):
         *   "dsp" - fast adaptive spectral DSP, always ready,
         *           seconds per song, good quality.
         *   "ai"  - UVR MDX-Net ONNX, best quality, minutes per
         *           song, needs the one-time 33 MB model
         *           download (stemDownloadModel).
         * Instant centre cut stays in the web player.
         * stemModelStatus() = AI model state:
         *   "missing" | "downloading:<pct>" | "ready" |
         *   "error:<message>" (download progress also arrives
         *   via the progress callback, kind="model").
         * stemMethodStatus(method) = same for "ai", "ready"
         *   for "dsp". stemMethods() = "dsp:ready,ai:<state>".
         * stemSeparateUploaded(songId, method) /
         * stemSeparateDoc(songId, docUri, method) start a job
         * and return true if accepted, false if another job is
         * busy (queue in web, poll stemBusy/stemStatus) or the
         * AI model is missing (stemStatus then reports
         * "error:AI model not downloaded yet"). The old
         * no-method overloads default to "dsp". Progress/cancel/
         * status/stem files are method-independent; both
         * methods write the same stem pair, last one wins
         * (stemInfo shows method=dsp|ai).
         */
        @JavascriptInterface
        public String stemModelStatus() {
            return stemSeparator.modelStatus();
        }

        @JavascriptInterface
        public String stemMethodStatus(String method) {
            return stemSeparator.methodStatus(method);
        }

        @JavascriptInterface
        public String stemMethods() {
            return stemSeparator.methodsSummary();
        }

        @JavascriptInterface
        public void stemDownloadModel() {
            stemSeparator.downloadModel();
        }

        @JavascriptInterface
        public String stemStatus(String songId) {
            return stemSeparator.stemStatus(songId);
        }

        @JavascriptInterface
        public String stemInfo(String songId) {
            return stemSeparator.stemInfo(songId);
        }

        @JavascriptInterface
        public String stemTiming() {
            return stemSeparator.stemTiming();
        }

        @JavascriptInterface
        public void stemUploadBegin(String songId) {
            try { stemSeparator.uploadBegin(songId); }
            catch (Exception ignored) { }
        }

        @JavascriptInterface
        public void stemUploadChunk(String base64) {
            try { stemSeparator.uploadChunk(base64); }
            catch (Exception ignored) { }
        }

        @JavascriptInterface
        public void stemSeparateUploaded(String songId) {
            stemSeparator.separateUploaded(songId);
        }

        /** method: "dsp" | "ai". Returns true if accepted. */
        @JavascriptInterface
        public boolean stemSeparateUploaded(String songId,
                                            String method) {
            return stemSeparator.separateUploaded(songId, method);
        }

        @JavascriptInterface
        public void stemSeparateDoc(String songId, String docUri) {
            stemSeparator.separateDoc(songId, docUri);
        }

        /** method: "dsp" | "ai". Returns true if accepted. */
        @JavascriptInterface
        public boolean stemSeparateDoc(String songId, String docUri,
                                       String method) {
            return stemSeparator.separateDoc(songId, docUri, method);
        }

        @JavascriptInterface
        public void stemPrune(String keepCsv, double capBytes) {
            stemSeparator.prune(keepCsv, (long) capBytes);
        }

        @JavascriptInterface
        public void stemCancel(String songId) {
            stemSeparator.cancel(songId);
        }

        @JavascriptInterface
        public String stemBusy() {
            return stemSeparator.busySongId();
        }

        @JavascriptInterface
        public void stemDelete(String songId) {
            stemSeparator.deleteSong(songId);
        }

        @JavascriptInterface
        public void stemTouch(String songId) {
            stemSeparator.touch(songId);
        }

        @JavascriptInterface
        public String centreStatus(String songId) {
            return stemSeparator.centreStatus(songId);
        }

        @JavascriptInterface
        public void centreExtractDoc(String songId, String docUri) {
            stemSeparator.centreExtractDoc(songId, docUri);
        }

        @JavascriptInterface
        public void centreUploadBegin(String songId) {
            try { stemSeparator.centreUploadBegin(songId); }
            catch (Exception ignored) { }
        }

        @JavascriptInterface
        public void centreUploadChunk(String base64) {
            try { stemSeparator.centreUploadChunk(base64); }
            catch (Exception ignored) { }
        }

        @JavascriptInterface
        public void centreExtractUploaded(String songId) {
            stemSeparator.centreExtractUploaded(songId);
        }

        @JavascriptInterface
        public void openInBrave(String url) {
            MainActivity.this.openInBrave(url);
        }

        /** Fetch a page for the host UI (followlyrics romanisation).
         *  Allowlisted hosts only;
         *  browser UA + Referer; result via __ktvFetchDone(id,json)
         *  with {status,body}. No downloading of media, ever. */
        @JavascriptInterface
        public void fetchPage(String id, String url) {
            new Thread(() -> {
                int status = 0;
                String body = "";
                try {
                    Uri uri = Uri.parse(url == null ? "" : url);
                    String host = uri.getHost() == null
                            ? "" : uri.getHost().toLowerCase(Locale.US);
                    boolean allowed = "zh.followlyrics.com".equals(host);
                    if (allowed && "https".equals(uri.getScheme())) {
                        String referer = "https://zh.followlyrics.com/";
                        String[] r = httpGetFull(url, referer);
                        status = Integer.parseInt(r[0]);
                        body = r[1];
                    }
                } catch (Exception ignored) { }
                try {
                    JSONObject out = new JSONObject();
                    out.put("status", status);
                    out.put("body", body);
                    final String js = "window.__ktvFetchDone && "
                            + "window.__ktvFetchDone("
                            + JSONObject.quote(id == null ? "" : id) + ","
                            + JSONObject.quote(out.toString()) + ")";
                    runOnUiThread(() -> {
                        if (webView != null)
                            webView.evaluateJavascript(js, null);
                    });
                } catch (Exception ignored) { }
            }, "ktv-fetch-page").start();
        }
    }

    private void openInBrave(String url) {
        if (url == null) {
            return;
        }
        Uri uri = Uri.parse(url.trim());
        String scheme = uri.getScheme();
        if (!"https".equals(scheme) && !"http".equals(scheme)) {
            return;
        }
        runOnUiThread(() -> {
            Intent brave = new Intent(Intent.ACTION_VIEW, uri);
            brave.setPackage("com.brave.browser");
            brave.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                startActivity(brave);
            } catch (ActivityNotFoundException e) {
                Toast.makeText(MainActivity.this,
                        "Brave not installed - opening default browser",
                        Toast.LENGTH_SHORT).show();
                try {
                    Intent fallback = new Intent(Intent.ACTION_VIEW, uri);
                    fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(fallback);
                } catch (ActivityNotFoundException ignored) {
                    Toast.makeText(MainActivity.this,
                            "No browser available", Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    // --------------------------------------------------------- LAN address

    private String getLanIp() {
        String fallback = null;
        try {
            List<NetworkInterface> interfaces =
                    Collections.list(NetworkInterface.getNetworkInterfaces());
            for (NetworkInterface iface : interfaces) {
                if (!iface.isUp() || iface.isLoopback()) {
                    continue;
                }
                for (InetAddress address :
                        Collections.list(iface.getInetAddresses())) {
                    if (address instanceof Inet4Address
                            && !address.isLoopbackAddress()) {
                        String ip = address.getHostAddress();
                        if (address.isSiteLocalAddress()) {
                            // Prefer Wi-Fi / Ethernet style interfaces.
                            String name = iface.getName().toLowerCase(Locale.US);
                            if (name.startsWith("wlan") || name.startsWith("eth")
                                    || name.startsWith("ap")) {
                                return ip;
                            }
                            if (fallback == null) {
                                fallback = ip;
                            }
                        } else if (fallback == null) {
                            fallback = ip;
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // fall through to fallback
        }
        return fallback != null ? fallback : "127.0.0.1";
    }

    /** Answer LAN discovery broadcasts that carry our room code,
     *  so a controller only needs the code, never the IP. */
    private void startDiscoveryResponder() {
        Thread thread = new Thread(() -> {
            try (java.net.DatagramSocket socket =
                    new java.net.DatagramSocket(DISCOVERY_PORT)) {
                socket.setBroadcast(true);
                byte[] buf = new byte[256];
                while (serverRunning) {
                    java.net.DatagramPacket packet =
                            new java.net.DatagramPacket(buf, buf.length);
                    socket.receive(packet);
                    String text = new String(packet.getData(), 0,
                            packet.getLength(),
                            StandardCharsets.UTF_8).trim();
                    if (text.equals("FREYAKTV-DISCOVER " + roomCode)) {
                        byte[] reply = ("FREYAKTV-HOST " + roomCode)
                                .getBytes(StandardCharsets.UTF_8);
                        socket.send(new java.net.DatagramPacket(reply,
                                reply.length, packet.getAddress(),
                                packet.getPort()));
                    }
                }
            } catch (Exception ignored) { }
        });
        thread.setDaemon(true);
        thread.start();
    }

    // ---------------------------------------------------------- HTTP server

    private void startServer() {
        serverRunning = true;
        startDiscoveryResponder();
        serverThread = new Thread(() -> {
            try {
                serverSocket = new ServerSocket(PORT);
                while (serverRunning) {
                    Socket client = serverSocket.accept();
                    new Thread(() -> handleClient(client)).start();
                }
            } catch (IOException e) {
                if (serverRunning) {
                    runOnUiThread(() -> Toast.makeText(MainActivity.this,
                            "Guest server failed to start on port " + PORT,
                            Toast.LENGTH_LONG).show());
                }
            }
        }, "ktv-guest-server");
        serverThread.setDaemon(true);
        serverThread.start();
    }

    private void stopServer() {
        serverRunning = false;
        try {
            if (serverSocket != null) {
                serverSocket.close();
            }
        } catch (IOException ignored) {
        }
    }

    private void handleClient(Socket client) {
        try {
            client.setSoTimeout(10000);
            InputStream in = client.getInputStream();
            // Read raw bytes: Content-Length counts UTF-8 bytes, not chars.
            // Reading chars hung on Chinese titles (bytes > chars), so guest
            // adds timed out with "Cannot reach the host".
            String headerBlock = readHeaderBlock(in);
            if (headerBlock == null) {
                return;
            }
            String[] headerLines = headerBlock.split("\r\n");
            String requestLine = headerLines.length > 0 ? headerLines[0] : "";
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) {
                send(client, 400, "application/json", "{\"ok\":false,\"error\":\"bad request\"}");
                return;
            }
            String method = parts[0].toUpperCase(Locale.US);
            String path = parts[1];
            String query = "";
            int queryIndex = path.indexOf('?');
            if (queryIndex >= 0) {
                query = path.substring(queryIndex + 1);
                path = path.substring(0, queryIndex);
            }

            int contentLength = 0;
            for (int i = 1; i < headerLines.length; i++) {
                String header = headerLines[i];
                int colon = header.indexOf(':');
                if (colon > 0 && header.substring(0, colon).trim()
                        .equalsIgnoreCase("Content-Length")) {
                    try {
                        contentLength = Integer.parseInt(
                                header.substring(colon + 1).trim());
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            boolean ctlStem = "POST".equals(method) && "/ctl/stem".equals(path);
            boolean ctlUpload = "POST".equals(method)
                    && "/ctl/upload".equals(path);
            int bodyLimit = "/ctl/cmd".equals(path) ? 262144 : 65536;
            if (contentLength < 0 || (!ctlUpload && !ctlStem
                    && contentLength > bodyLimit)) {
                send(client, 413, "application/json",
                        "{\"ok\":false,\"error\":\"too large\"}");
                return;
            }
            if (ctlUpload) {
                handleCtlUpload(client, in, query, contentLength);
                return;
            }
            if (ctlStem) {
                handleCtlStem(client, in, query, contentLength);
                return;
            }
            String body = "";
            if (contentLength > 0) {
                byte[] buffer = new byte[contentLength];
                int read = 0;
                while (read < contentLength) {
                    int n = in.read(buffer, read, contentLength - read);
                    if (n < 0) {
                        break;
                    }
                    read += n;
                }
                body = new String(buffer, 0, read, StandardCharsets.UTF_8);
            }

            if ("GET".equals(method) && "/ctl/audio".equals(path)) {
                serveStaged(client, query);
            } else if (("GET".equals(method) || "HEAD".equals(method))
                    && path.startsWith("/video/")) {
                serveVideo(client, path.substring("/video/".length()), query,
                        header(headerLines, "Range"), "HEAD".equals(method));
            } else if ("OPTIONS".equals(method)) {
                send(client, 204, "text/plain", "");
            } else if ("GET".equals(method)
                    && ("/".equals(path) || "/index.html".equals(path))) {
                send(client, 200, "text/html; charset=utf-8", readAsset("guest.html"));
            } else if ("GET".equals(method) && "/yt-embed.html".equals(path)) {
                send(client, 200, "text/html; charset=utf-8", readAsset("yt-embed.html"));
            } else if ("GET".equals(method) && "/api/ytsearch".equals(path)) {
                handleYtSearch(client, query);
            } else if ("GET".equals(method) && "/status".equals(path)) {
                send(client, 200, "application/json; charset=utf-8", statusJson);
            } else if ("GET".equals(method) && "/now".equals(path)) {
                send(client, 200, "text/html; charset=utf-8", readAsset("now.html"));
            } else if ("GET".equals(method) && "/api/songs".equals(path)) {
                send(client, 200, "application/json; charset=utf-8", catalogueJson);
            } else if ("POST".equals(method) && "/api/queue".equals(path)) {
                handleQueue(client, body);
            } else if ("GET".equals(method) && "/api/settings".equals(path)) {
                handleGuestSettings(client);
            } else if ("GET".equals(method) && "/api/request".equals(path)) {
                handleRequestStatus(client, query);
            } else if ("POST".equals(method) && "/api/lyrics-choice".equals(path)) {
                handleLyricsChoice(client, body);
            } else if ("GET".equals(method) && "/ctl/state".equals(path)) {
                handleCtlState(client, query);
            } else if ("POST".equals(method) && "/ctl/cmd".equals(path)) {
                handleCtlCmd(client, body);
            } else {
                send(client, 404, "application/json", "{\"ok\":false,\"error\":\"not found\"}");
            }
        } catch (Exception ignored) {
            // Client went away or sent garbage; nothing to do.
        } finally {
            try {
                client.close();
            } catch (IOException ignored) {
            }
        }
    }

    /** Read HTTP headers up to the blank line; null on EOF/oversize. */
    private static String readHeaderBlock(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int matched = 0; // progress matching \r\n\r\n
        int b;
        while ((b = in.read()) >= 0) {
            out.write(b);
            if (out.size() > 16384) {
                return null;
            }
            if ((matched == 0 || matched == 2) && b == '\r') {
                matched++;
            } else if ((matched == 1 || matched == 3) && b == '\n') {
                matched++;
                if (matched == 4) {
                    byte[] bytes = out.toByteArray();
                    return new String(bytes, 0, bytes.length - 4,
                            StandardCharsets.UTF_8);
                }
            } else {
                matched = b == '\r' ? 1 : 0;
            }
        }
        return null;
    }

    private void handleQueue(Socket client, String body) throws IOException {
        JSONObject payload;
        try {
            payload = new JSONObject(body);
        } catch (Exception e) {
            send(client, 400, "application/json",
                    "{\"ok\":false,\"error\":\"invalid json\"}");
            return;
        }

        String code = payload.optString("code", "").trim();
        if (!roomCode.equals(code)) {
            send(client, 403, "application/json",
                    "{\"ok\":false,\"error\":\"wrong code\"}");
            return;
        }
        JSONObject youtube = payload.optJSONObject("youtube");
        boolean hasSongId = payload.has("songId") && !payload.isNull("songId")
                && !payload.optString("songId", "").trim().isEmpty();
        if (youtube == null && !hasSongId) {
            send(client, 400, "application/json",
                    "{\"ok\":false,\"error\":\"missing songId\"}");
            return;
        }

        String requestId;
        try {
            JSONObject request = new JSONObject();
            if (youtube != null) {
                String videoId = youtube.optString("videoId", "").trim();
                if (!videoId.matches("[A-Za-z0-9_-]{11}")) {
                    send(client, 400, "application/json",
                            "{\"ok\":false,\"error\":\"invalid videoId\"}");
                    return;
                }
                JSONObject yt = new JSONObject();
                yt.put("videoId", videoId);
                yt.put("title", cap(youtube.optString("title", "").trim(), 200));
                yt.put("channel", cap(youtube.optString("channel", "").trim(), 100));
                yt.put("duration", Math.max(0, youtube.optInt("duration", 0)));
                request.put("youtube", yt);
            } else {
                request.put("songId", payload.get("songId")); // keep original type
            }
            request.put("name", cap(payload.optString("name", "").trim(), 40));
            request.put("ts", System.currentTimeMillis());
            // 0 = stream only, -1 = not chosen (host default).
            int quality = payload.optInt("quality", -1);
            request.put("quality", quality <= 0 ? (quality == 0 ? 0 : -1)
                    : VideoDownloader.normaliseQuality(quality));
            requestId = Long.toHexString(random.nextLong());
            request.put("requestId", requestId);
            requestStatus.put(requestId, "{\"lyrics\":\"searching\"}");
            pendingRequests.add(request);
        } catch (Exception e) {
            send(client, 400, "application/json",
                    "{\"ok\":false,\"error\":\"invalid request\"}");
            return;
        }
        send(client, 200, "application/json",
                "{\"ok\":true,\"id\":\"" + requestId + "\"}");
    }

    private void handleGuestSettings(Socket client) throws IOException {
        send(client, 200, "application/json",
                "{\"auto\":" + downloader.autoDownload()
                        + ",\"quality\":" + downloader.defaultQuality() + "}");
    }

    private void handleRequestStatus(Socket client, String query) throws IOException {
        Map<String, String> params = parseQuery(query);
        if (!roomCode.equals(params.getOrDefault("code", ""))) {
            send(client, 403, "application/json", "{\"ok\":false}");
            return;
        }
        String status = requestStatus.get(params.getOrDefault("id", ""));
        send(client, status == null ? 404 : 200, "application/json; charset=utf-8",
                status == null ? "{\"ok\":false}" : status);
    }

    private void handleLyricsChoice(Socket client, String body) throws IOException {
        try {
            JSONObject payload = new JSONObject(body);
            if (!roomCode.equals(payload.optString("code", ""))) {
                send(client, 403, "application/json", "{\"ok\":false}");
                return;
            }
            String id = payload.getString("id");
            if (!requestStatus.containsKey(id)) {
                send(client, 404, "application/json", "{\"ok\":false}");
                return;
            }
            JSONObject pick = new JSONObject();
            pick.put("id", id);
            pick.put("index", payload.getInt("index"));
            pendingLyricPicks.add(pick);
            send(client, 200, "application/json", "{\"ok\":true}");
        } catch (org.json.JSONException e) {
            send(client, 400, "application/json", "{\"ok\":false}");
        }
    }

    private static String header(String[] lines, String name) {
        for (int i = 1; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            if (colon > 0 && lines[i].substring(0, colon).trim().equalsIgnoreCase(name)) {
                return lines[i].substring(colon + 1).trim();
            }
        }
        return null;
    }

    /** Saved video with Range support, so the player can seek. */
    private void serveVideo(Socket client, String videoId, String query,
                            String range, boolean headOnly) throws IOException {
        if (!roomCode.equals(parseQuery(query).getOrDefault("code", ""))) {
            send(client, 403, "application/json", "{\"ok\":false}");
            return;
        }
        ParcelFileDescriptor fd = VideoDownloader.validId(videoId)
                ? downloader.open(videoId) : null;
        if (fd == null) {
            send(client, 404, "application/json", "{\"ok\":false}");
            return;
        }
        try (FileInputStream in = new ParcelFileDescriptor.AutoCloseInputStream(fd)) {
            long size = fd.getStatSize();
            long[] span = ByteRange.parse(range, size);
            OutputStream out = client.getOutputStream();
            if (span == null) {
                out.write(("HTTP/1.1 416 Range Not Satisfiable\r\n"
                        + "Content-Range: bytes */" + size + "\r\n"
                        + "Content-Length: 0\r\nConnection: close\r\n\r\n")
                        .getBytes(StandardCharsets.UTF_8));
                return;
            }
            long length = span[1] - span[0] + 1;
            boolean partial = range != null;
            out.write(((partial ? "HTTP/1.1 206 Partial Content\r\n" : "HTTP/1.1 200 OK\r\n")
                    + "Content-Type: video/mp4\r\n"
                    + "Accept-Ranges: bytes\r\n"
                    + (partial ? "Content-Range: bytes " + span[0] + "-" + span[1]
                            + "/" + size + "\r\n" : "")
                    + "Content-Length: " + length + "\r\n"
                    // Needed or WebAudio (vocal cut) receives silence.
                    + "Access-Control-Allow-Origin: *\r\n"
                    + "Cache-Control: no-store\r\n"
                    + "Connection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            if (headOnly) return;
            in.getChannel().position(span[0]);
            byte[] buf = new byte[65536];
            while (length > 0) {
                int n = in.read(buf, 0, (int) Math.min(buf.length, length));
                if (n < 0) break;
                out.write(buf, 0, n);
                length -= n;
            }
            out.flush();
        }
    }

    private static Map<String, String> parseQuery(String query) {
        Map<String, String> params = new HashMap<>();
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                try {
                    params.put(URLDecoder.decode(pair.substring(0, eq), "UTF-8"),
                            URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
                } catch (Exception ignored) {
                }
            }
        }
        return params;
    }

    private static String cap(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    // ------------------------------------------------- YouTube search proxy
    // Metadata only, via public Invidious/Piped instances - no API key and
    // no downloading. Playback is always the official YouTube embed.

    // Public instances die/bot-block often; race a spread, proven one first
    // (api.piped.private.coffee returned 肆無忌憚 results 27 Dec 2026).
    private static final String[][] YT_INSTANCES = {
            {"piped", "https://api.piped.private.coffee"},
            {"piped", "https://pipedapi.ducks.party"},
            {"piped", "https://pipedapi.leptons.xyz"},
            {"piped", "https://pipedapi.drgns.space"},
            {"piped", "https://pipedapi.reallyaweso.me"},
            {"invidious", "https://yt.chocolatemoo53.com"},
            {"invidious", "https://yewtu.be"},
            {"invidious", "https://invidious.f5.si"},
            {"invidious", "https://inv.nadeko.net"},
            {"invidious", "https://invidious.nerdvpn.de"},
            {"invidious", "https://invidious.jing.rocks"},
            {"invidious", "https://yt.artemislena.eu"},
    };


    // ------------------------------------------------- Controller mode
    // Same-APK controllers on the LAN: state out, commands in.
    // Stateless here (state is the host web page's snapshot, commands
    // are a short queue), so several controllers can join at once.
    // Room code gates both directions; no files or URIs ever move.

    private void handleCtlState(Socket client, String query)
            throws IOException {
        Map<String, String> params = parseQuery(query);
        if (!roomCode.equals(params.getOrDefault("code", "").trim())) {
            send(client, 403, "application/json",
                    "{\"ok\":false,\"error\":\"wrong code\"}");
            return;
        }
        lastCtlSeenMs = System.currentTimeMillis();
        send(client, 200, "application/json; charset=utf-8", ctlStateJson);
    }

    /** Controller file upload: raw body streamed to the imports
     *  cache; host web imports it like an Open-with file. Room
     *  code gates it; name is sanitised; 500MB cap. */
    /** Controller -> host: one separated stem. Both in = stems ready. */
    private void handleCtlStem(Socket client, InputStream in, String query,
                               int contentLength) throws IOException {
        Map<String, String> params = parseQuery(query);
        if (!roomCode.equals(params.getOrDefault("code", "").trim())) {
            send(client, 403, "application/json", "{\"ok\":false}");
            return;
        }
        String key = params.getOrDefault("key", "");
        String which = params.getOrDefault("which", "");
        if (key.isEmpty() || key.length() > 200
                || !("vocal".equals(which) || "inst".equals(which))
                || contentLength <= 0 || contentLength > 200L * 1024 * 1024) {
            send(client, 400, "application/json", "{\"ok\":false}");
            return;
        }
        boolean complete;
        try {
            complete = stemSeparator.acceptRemoteStem(key, which,
                    params.getOrDefault("ext", "m4a"), in, contentLength);
        } catch (IOException e) {
            send(client, 400, "application/json", "{\"ok\":false}");
            return;
        }
        send(client, 200, "application/json", "{\"ok\":true}");
        if (complete) {
            final String json = "{\"kind\":\"stem\",\"songId\":"
                    + JSONObject.quote(key) + ",\"percent\":100,\"state\":\"ready\"}";
            runOnUiThread(() -> {
                if (webView != null) webView.evaluateJavascript(
                        "window.__ktvStemProgress && window.__ktvStemProgress(" + json + ")", null);
            });
        }
    }

    /** Host -> controller: a song's audio staged by the page. */
    private void serveStaged(Socket client, String query) throws IOException {
        Map<String, String> params = parseQuery(query);
        if (!roomCode.equals(params.getOrDefault("code", "").trim())) {
            send(client, 403, "application/json", "{\"ok\":false}");
            return;
        }
        File f = stemSeparator.stagedFile(params.getOrDefault("key", ""));
        if (f == null) {
            send(client, 404, "application/json", "{\"ok\":false}");
            return;
        }
        OutputStream out = client.getOutputStream();
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\n"
                + "Content-Length: " + f.length() + "\r\nConnection: close\r\n\r\n")
                .getBytes(StandardCharsets.UTF_8));
        try (InputStream in = new java.io.FileInputStream(f)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        out.flush();
    }

    private void handleCtlUpload(Socket client, InputStream in,
            String query, int contentLength) throws IOException {
        Map<String, String> params = parseQuery(query);
        if (!roomCode.equals(params.getOrDefault("code", "").trim())) {
            send(client, 403, "application/json",
                    "{\"ok\":false,\"error\":\"wrong code\"}");
            return;
        }
        if (contentLength <= 0 || contentLength > 500L * 1024 * 1024) {
            send(client, 413, "application/json",
                    "{\"ok\":false,\"error\":\"too large\"}");
            return;
        }
        String name = params.getOrDefault("name", "song.mp3");
        name = name.replaceAll("[^A-Za-z0-9._ \\[\\]()\u3040-\u30ff\uac00-\ud7af\u4e00-\u9fff-]", "_");
        if (name.isEmpty() || name.startsWith(".")) name = "song.mp3";
        if (name.length() > 120) name = name.substring(name.length() - 120);
        File dir = new File(getCacheDir(), "imports");
        if (!dir.exists()) dir.mkdirs();
        File out = new File(dir, name);
        int suffix = 1;
        while (out.exists()) {
            int dot = name.lastIndexOf('.');
            String stem = dot > 0 ? name.substring(0, dot) : name;
            String ext = dot > 0 ? name.substring(dot) : "";
            out = new File(dir, stem + " (" + (++suffix) + ")" + ext);
        }
        long remaining = contentLength;
        byte[] buffer = new byte[65536];
        try (java.io.FileOutputStream fos =
                new java.io.FileOutputStream(out)) {
            while (remaining > 0) {
                int n = in.read(buffer, 0,
                        (int) Math.min(buffer.length, remaining));
                if (n < 0) break;
                fos.write(buffer, 0, n);
                remaining -= n;
            }
        }
        if (remaining > 0) {
            out.delete();
            send(client, 400, "application/json",
                    "{\"ok\":false,\"error\":\"incomplete\"}");
            return;
        }
        pendingImports.add(out.getName());
        send(client, 200, "application/json", "{\"ok\":true}");
    }

    private void handleCtlCmd(Socket client, String body)
            throws IOException {
        JSONObject payload;
        try {
            payload = new JSONObject(body);
        } catch (Exception e) {
            send(client, 400, "application/json",
                    "{\"ok\":false,\"error\":\"invalid json\"}");
            return;
        }
        if (!roomCode.equals(payload.optString("code", "").trim())) {
            send(client, 403, "application/json",
                    "{\"ok\":false,\"error\":\"wrong code\"}");
            return;
        }
        lastCtlSeenMs = System.currentTimeMillis();
        JSONObject cmd = validateCtlCmd(payload);
        if (cmd == null) {
            send(client, 400, "application/json",
                    "{\"ok\":false,\"error\":\"invalid cmd\"}");
            return;
        }
        try {
            cmd.put("ts", System.currentTimeMillis());
        } catch (Exception ignored) { }
        // Bounded queue: a runaway controller cannot grow it forever.
        while (pendingCtlCmds.size() >= 100) {
            pendingCtlCmds.remove(0);
        }
        pendingCtlCmds.add(cmd);
        send(client, 200, "application/json", "{\"ok\":true}");
    }

    /** Whitelist + clean one controller command; null = reject.
     *  Mirrors ctlCmd() in web/index.html, which re-validates on
     *  the host page before applying. Only known fields survive. */
    private static JSONObject validateCtlCmd(JSONObject payload) {
        String name = payload.optString("cmd", "").trim();
        try {
            JSONObject out = new JSONObject();
            out.put("cmd", name);
            switch (name) {
                case "play": case "pause": case "toggle": case "skip":
                case "restart": case "queue-clear":
                case "sep-cancel": case "host-player":
                case "watch-folder": case "update-check":
                    return out;
                case "lyrics-offset": {
                    double d = payload.optDouble("deltaMs", 0);
                    if (d == 0 || Math.abs(d) > 60000
                            || Double.isNaN(d)) return null;
                    out.put("deltaMs", Math.round(d));
                    return out;
                }
                case "lyrics-line": {
                    double t = payload.optDouble("time", -1);
                    if (Double.isNaN(t) || t < 0 || t > 86400) return null;
                    out.put("time", t);
                    return out;
                }
                case "highlight-mode":
                    out.put("word", payload.optBoolean("word"));
                    return out;
                case "roman": case "qr":
                    out.put("show", payload.optBoolean("show"));
                    return out;
                case "script": {
                    String script = payload.optString("script", "");
                    if (!script.equals("original")
                            && !script.equals("simplified")
                            && !script.equals("traditional")) return null;
                    out.put("script", script);
                    return out;
                }
                case "key": {
                    double d = payload.optDouble("delta", 0);
                    if (d != 1 && d != -1) return null;
                    out.put("delta", (int) d);
                    return out;
                }
                case "yt-api-key":
                    out.put("key", cap(payload.optString(
                            "key", "").trim(), 200));
                    return out;
                case "host-update": {
                    String url = payload.optString("url", "");
                    if (!url.matches("https://github\\.com/"
                            + "UK-BreadEnjoyer/freya-ktv/releases/"
                            + "download/v[0-9.]+/freya-ktv-[0-9.]+"
                            + "\\.apk")) return null;
                    out.put("url", url);
                    out.put("tag", cap(payload.optString(
                            "tag", ""), 30));
                    return out;
                }
                case "open-search":
                    out.put("query", cap(payload.optString(
                            "query", ""), 200));
                    return out;
                case "queue-add": {
                    Object id = payload.opt("songId");
                    if (!(id instanceof String)) return null;
                    String songId = ((String) id).trim();
                    if (songId.isEmpty() || songId.length() > 200) {
                        return null;
                    }
                    out.put("songId", songId);
                    return out;
                }
                case "queue-stream": {
                    JSONObject youtube = payload.optJSONObject("youtube");
                    if (youtube != null) {
                        String videoId =
                                youtube.optString("videoId", "").trim();
                        if (!videoId.matches("[A-Za-z0-9_-]{11}")) {
                            return null;
                        }
                        JSONObject yt = new JSONObject();
                        yt.put("videoId", videoId);
                        yt.put("title",
                                cap(youtube.optString("title", "").trim(), 200));
                        yt.put("channel",
                                cap(youtube.optString("channel", "").trim(), 100));
                        yt.put("duration",
                                Math.max(0, youtube.optInt("duration", 0)));
                        out.put("youtube", yt);
                        String audioVideo = payload.optString("audioVideoId", "");
                        if (audioVideo.matches("[A-Za-z0-9_-]{11}")) {
                            out.put("audioVideoId", audioVideo);
                        }
                        return out;
                    }
                    return null;
                }
                case "queue-remove": {
                    int index = ctlIndex(payload, "index");
                    if (index < 0) return null;
                    out.put("index", index);
                    String songId = payload.optString("songId", "").trim();
                    if (!songId.isEmpty()) {
                        out.put("songId", cap(songId, 200));
                    }
                    return out;
                }
                case "queue-move": {
                    int from = ctlIndex(payload, "from");
                    int to = ctlIndex(payload, "to");
                    if (from < 0 || to < 0) return null;
                    out.put("from", from);
                    out.put("to", to);
                    return out;
                }
                case "song-edit": case "song-lyrics":
                case "song-delete": case "separate": {
                    String songId = payload.optString("songId", "").trim();
                    if (songId.isEmpty() || songId.length() > 200) {
                        return null;
                    }
                    out.put("songId", songId);
                    if ("song-edit".equals(name)) {
                        String title = cap(payload.optString(
                                "title", "").trim(), 200);
                        if (title.isEmpty()) return null;
                        out.put("title", title);
                        out.put("artist", cap(payload.optString(
                                "artist", "").trim(), 200));
                        String language = payload.optString(
                                "language", "Other");
                        out.put("language", java.util.Arrays.asList(
                                "Mandarin", "Cantonese", "Japanese",
                                "Korean", "English", "Tagalog", "Other")
                                .contains(language) ? language : "Other");
                        String paired = payload.optString(
                                "pairedYtId", "");
                        out.put("pairedYtId", paired.matches(
                                "[A-Za-z0-9_-]{11}") ? paired : "");
                        String yv = payload.optString("youtubeId", "");
                        String ya = payload.optString("audioYtId", "");
                        if (yv.matches("[A-Za-z0-9_-]{11}")) {
                            out.put("youtubeId", yv);
                            out.put("audioYtId", ya.matches(
                                    "[A-Za-z0-9_-]{11}") ? ya : "");
                        }
                        out.put("trimStart", Math.max(0, Math.min(86400,
                                payload.optDouble("trimStart", 0))));
                        out.put("trimEnd", Math.max(0, Math.min(86400,
                                payload.optDouble("trimEnd", 0))));
                    }
                    if ("song-lyrics".equals(name)) {
                        out.put("lyrics", cap(payload.optString(
                                "lyrics", ""), 60000));
                        out.put("title", cap(payload.optString(
                                "title", "").trim(), 200));
                        out.put("artist", cap(payload.optString(
                                "artist", "").trim(), 200));
                    }
                    return out;
                }
                case "sep-method": {
                    String method = payload.optString("method", "");
                    if (!method.equals("centre") && !method.equals("dsp")
                            && !method.equals("ai")) return null;
                    out.put("method", method);
                    return out;
                }
                case "sep-all":
                    return out;
                case "text-input":
                    out.put("fieldId", cap(payload.optString(
                            "fieldId", ""), 80));
                    out.put("value", cap(payload.optString(
                            "value", ""), 4000));
                    return out;
                case "seek": {
                    double delta = payload.optDouble("delta", 0);
                    if (delta == 0 || Math.abs(delta) > 3600
                            || Double.isNaN(delta)) return null;
                    out.put("delta", delta);
                    return out;
                }
                case "auto-sep":
                    out.put("enabled", payload.optBoolean("enabled"));
                    return out;
                case "vocal": case "volume": {
                    if (!payload.has("percent")) return null;
                    double percent = payload.optDouble("percent",
                            Double.NaN);
                    if (Double.isNaN(percent) || Double.isInfinite(percent)) {
                        return null;
                    }
                    out.put("percent", Math.max(0,
                            Math.min(100, Math.round(percent))));
                    return out;
                }
                default:
                    return null;
            }
        } catch (Exception e) {
            return null;
        }
    }

    /** Integral index field in [0, 10000], else -1. */
    private static int ctlIndex(JSONObject payload, String key) {
        if (!payload.has(key)) return -1;
        double value = payload.optDouble(key, -1);
        if (value < 0 || value > 10000 || value != Math.floor(value)) {
            return -1;
        }
        return (int) value;
    }

    private void handleYtSearch(Socket client, String query) throws IOException {
        Map<String, String> params = parseQuery(query);
        if (!roomCode.equals(params.getOrDefault("code", "").trim())) {
            send(client, 403, "application/json",
                    "{\"ok\":false,\"error\":\"wrong code\"}");
            return;
        }
        String q = cap(params.getOrDefault("q", "").trim(), 100);
        if (q.isEmpty()) {
            send(client, 400, "application/json",
                    "{\"ok\":false,\"error\":\"missing q\"}");
            return;
        }
        JSONObject result = searchYouTube(q);
        if (result == null) {
            send(client, 502, "application/json",
                    "{\"ok\":false,\"error\":\"search unavailable\"}");
        } else {
            send(client, 200, "application/json; charset=utf-8", result.toString());
        }
    }

    /** Race all instances; first non-empty normalised result wins. */
    private JSONObject searchYouTube(String q) {
        ExecutorService pool = Executors.newFixedThreadPool(YT_INSTANCES.length);
        try {
            List<Future<JSONObject>> futures = new ArrayList<>();
            for (String[] inst : YT_INSTANCES) {
                final String kind = inst[0];
                final String base = inst[1];
                futures.add(pool.submit(() -> fetchYtInstance(kind, base, q)));
            }
            long deadline = System.currentTimeMillis() + 15000;
            while (System.currentTimeMillis() < deadline) {
                boolean anyRunning = false;
                for (Future<JSONObject> f : futures) {
                    if (f.isDone()) {
                        try {
                            JSONObject r = f.get();
                            if (r != null) {
                                return r;
                            }
                        } catch (Exception ignored) {
                        }
                    } else {
                        anyRunning = true;
                    }
                }
                if (!anyRunning) {
                    break;
                }
                Thread.sleep(150);
            }
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            pool.shutdownNow();
        }
    }

    private JSONObject fetchYtInstance(String kind, String base, String q) {
        try {
            String encoded = URLEncoder.encode(q, "UTF-8");
            String url = "invidious".equals(kind)
                    ? base + "/api/v1/search?q=" + encoded + "&type=video"
                    : base + "/search?q=" + encoded + "&filter=videos";
            String body = httpGet(url);
            if (body == null) {
                return null;
            }
            JSONArray items;
            if ("invidious".equals(kind)) {
                items = new JSONArray(body);
            } else {
                items = new JSONObject(body).optJSONArray("items");
                if (items == null) {
                    return null;
                }
            }
            JSONArray results = new JSONArray();
            List<String> seen = new ArrayList<>();
            for (int i = 0; i < items.length() && results.length() < 20; i++) {
                JSONObject it = items.optJSONObject(i);
                if (it == null) {
                    continue;
                }
                String type = it.optString("type", "");
                if (!type.isEmpty() && !"video".equals(type) && !"stream".equals(type)) {
                    continue;
                }
                String videoId = it.optString("videoId", "");
                if (videoId.isEmpty()) {
                    String itemUrl = it.optString("url", "");
                    int v = itemUrl.indexOf("v=");
                    if (v >= 0) {
                        videoId = itemUrl.substring(v + 2);
                        int amp = videoId.indexOf('&');
                        if (amp >= 0) {
                            videoId = videoId.substring(0, amp);
                        }
                    }
                }
                if (!videoId.matches("[A-Za-z0-9_-]{11}") || seen.contains(videoId)) {
                    continue;
                }
                String title = it.optString("title", "").trim();
                if (title.isEmpty()) {
                    continue;
                }
                seen.add(videoId);
                JSONObject r = new JSONObject();
                r.put("videoId", videoId);
                r.put("title", cap(title, 200));
                String channel = it.optString("author", "");
                if (channel.isEmpty()) {
                    channel = it.optString("uploaderName", "");
                }
                r.put("channel", cap(channel.trim(), 100));
                int duration = it.optInt("lengthSeconds", 0);
                if (duration == 0) {
                    duration = it.optInt("duration", 0);
                }
                r.put("duration", Math.max(0, duration));
                r.put("thumbnail",
                        "https://i.ytimg.com/vi/" + videoId + "/hqdefault.jpg");
                results.put(r);
            }
            if (results.length() == 0) {
                return null;
            }
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("source", base.replace("https://", ""));
            out.put("results", results);
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    /** GET with browser UA + Referer. Returns {status, body}. */
    private String[] httpGetFull(String url, String referer) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(10000);
            conn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36");
            if (referer != null && !referer.isEmpty())
                conn.setRequestProperty("Referer", referer);
            conn.setRequestProperty("Accept",
                    "application/json,text/html,*/*");
            int status = conn.getResponseCode();
            InputStream in = status >= 200 && status < 300
                    ? conn.getInputStream() : conn.getErrorStream();
            String body = "";
            if (in != null) {
                try (InputStream stream = in) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buffer = new byte[8192];
                    int n;
                    while ((n = stream.read(buffer)) > 0) {
                        out.write(buffer, 0, n);
                        if (out.size() > 2_000_000) break;
                    }
                    body = out.toString(StandardCharsets.UTF_8.name());
                }
            }
            return new String[]{String.valueOf(status), body};
        } catch (Exception e) {
            return new String[]{"0", ""};
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private String httpGet(String url) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent", "FreyaKTV/1.31");
            conn.setRequestProperty("Accept", "application/json");
            if (conn.getResponseCode() != 200) {
                return null;
            }
            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int n;
                while ((n = in.read(buffer)) > 0) {
                    out.write(buffer, 0, n);
                    if (out.size() > 2_000_000) {
                        return null;
                    }
                }
                return out.toString(StandardCharsets.UTF_8.name());
            }
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private String readAsset(String name) {
        try (InputStream in = getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        } catch (IOException e) {
            return "<!DOCTYPE html><html><body style=\"background:#000;color:#fff;"
                    + "font-family:sans-serif\"><h1>Freya KTV</h1>"
                    + "<p>Guest page missing.</p></body></html>";
        }
    }

    private void send(Socket client, int status, String contentType, String body)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String reason;
        switch (status) {
            case 200: reason = "OK"; break;
            case 204: reason = "No Content"; break;
            case 400: reason = "Bad Request"; break;
            case 403: reason = "Forbidden"; break;
            case 404: reason = "Not Found"; break;
            case 413: reason = "Payload Too Large"; break;
            case 502: reason = "Bad Gateway"; break;
            default: reason = "Error"; break;
        }
        String headers = "HTTP/1.1 " + status + " " + reason + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + bytes.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Access-Control-Allow-Origin: *\r\n"
                + "Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n"
                + "Access-Control-Allow-Headers: Content-Type\r\n"
                + "Connection: close\r\n"
                + "\r\n";
        OutputStream out = client.getOutputStream();
        out.write(headers.getBytes(StandardCharsets.UTF_8));
        out.write(bytes);
        out.flush();
    }
}
