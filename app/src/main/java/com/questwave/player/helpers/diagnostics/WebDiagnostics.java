package com.questwave.player.helpers.diagnostics;

import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Build;
import android.os.SystemClock;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.questwave.player.R;

import java.io.File;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Debug-only diagnostics of everything the game pages ask the WebView to show: the requests
 * that reach {@code shouldInterceptRequest}, the page callbacks, what happens to the
 * {@code <img>}, {@code <video>} and {@code <audio>} elements inside the page (reported by a
 * script), the picture dialog, and what this phone can decode. Every entry point does nothing
 * in release builds, and nothing here changes what the player does.
 */
public final class WebDiagnostics {
    private static final String TAG = "WebRes";
    private static final String TAG_JS = "WebJS";
    private static final String TAG_MEDIA = "Media";
    private static final String JS_NAME = "qlog";
    private static final int MAX_JS_REPORTS = 400;
    private static final long REPEAT_WINDOW_MS = 2000;

    private static boolean environmentLogged;
    private static final Map<String, long[]> RECENT = new HashMap<>();
    private static final WeakHashMap<WebView, Bridge> BRIDGES = new WeakHashMap<>();

    private WebDiagnostics() {
    }

    /** What happened while one file request was being served. */
    public static final class Trace {
        public String requestedPath;
        public String relPath;
        public String root;
        public String extension;
        public String mime;
        public long size = -1;
        /** How the file was reached: as a file, as a document by its path, or by search. */
        public String way;
        public String outcome = "not served";
        public Throwable error;
    }

    /** The script reports here; only a short line per report is kept. */
    private static final class Bridge {
        private final String label;
        private final AtomicInteger count = new AtomicInteger();
        volatile long startedAt;
        volatile long finishedAt;

        Bridge(String label) {
            this.label = label;
        }

        void reset() {
            count.set(0);
        }

        @JavascriptInterface
        public void report(String message) {
            if (message == null) return;
            // A page without video and audio is summarised on every refresh of the text;
            // nothing in it is worth a line (the +2.5 s and +8 s summaries stay).
            if (message.startsWith("summary(now)") && message.contains("video=0 audio=0")) return;
            var n = count.incrementAndGet();
            if (n > MAX_JS_REPORTS) {
                if (n == MAX_JS_REPORTS + 1) {
                    QuestLog.event(TAG_JS, label + ": report limit reached for this page");
                }
                return;
            }
            QuestLog.event(TAG_JS, label + ": " + cut(message, 700));
        }
    }

    // region setup

    /** Called once for every game WebView, after its settings are set. */
    public static void attach(@NonNull WebView view) {
        if (!QuestLog.isFull()) return;
        logEnvironmentOnce();
        var label = label(view);
        var bridge = new Bridge(label);
        synchronized (BRIDGES) {
            BRIDGES.put(view, bridge);
        }
        view.addJavascriptInterface(bridge, JS_NAME);
        var s = view.getSettings();
        QuestLog.event(TAG, label + " WebView created: javaScript=" + s.getJavaScriptEnabled()
                + ", mediaPlaybackRequiresUserGesture=" + s.getMediaPlaybackRequiresUserGesture()
                + ", domStorage=" + s.getDomStorageEnabled()
                + ", allowFileAccess=" + s.getAllowFileAccess()
                + ", allowContentAccess=" + s.getAllowContentAccess()
                + ", loadsImagesAutomatically=" + s.getLoadsImagesAutomatically()
                + ", blockNetworkLoads=" + s.getBlockNetworkLoads()
                + ", wideViewPort=" + s.getUseWideViewPort());
    }

    private static synchronized void logEnvironmentOnce() {
        if (environmentLogged) return;
        environmentLogged = true;
        try {
            var pkg = WebView.getCurrentWebViewPackage();
            QuestLog.event(TAG_MEDIA, "WebView implementation: " + (pkg == null ? "unknown"
                    : pkg.packageName + " " + pkg.versionName));
        } catch (RuntimeException e) {
            QuestLog.error(TAG_MEDIA, "Cannot read the WebView package", e);
        }
        try {
            var list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            var types = new String[]{
                    "video/x-vnd.on2.vp8", "video/x-vnd.on2.vp9", "video/av01",
                    "video/avc", "video/hevc"};
            for (var type : types) {
                var found = new StringBuilder();
                for (var info : list.getCodecInfos()) {
                    if (info.isEncoder() || !supports(info, type)) continue;
                    if (found.length() > 0) found.append(", ");
                    found.append(info.getName());
                    if (Build.VERSION.SDK_INT >= 29) {
                        found.append(info.isHardwareAccelerated() ? " (hardware)" : " (software)");
                    }
                    try {
                        var video = info.getCapabilitiesForType(type).getVideoCapabilities();
                        if (video != null) {
                            found.append(" up to ").append(video.getSupportedWidths().getUpper())
                                    .append('x').append(video.getSupportedHeights().getUpper());
                        }
                    } catch (RuntimeException ignored) {
                        // The capabilities are only extra detail.
                    }
                }
                QuestLog.event(TAG_MEDIA, "Decoders for " + type + ": "
                        + (found.length() == 0 ? "NONE" : found));
            }
        } catch (RuntimeException e) {
            QuestLog.error(TAG_MEDIA, "Cannot list the codecs", e);
        }
    }

    private static boolean supports(@NonNull MediaCodecInfo info, @NonNull String type) {
        for (var supported : info.getSupportedTypes()) {
            if (supported.equalsIgnoreCase(type)) return true;
        }
        return false;
    }

    // endregion

    // region page callbacks

    public static void pageStarted(@NonNull WebView view, @Nullable String url) {
        if (!QuestLog.isFull()) return;
        var bridge = bridgeOf(view);
        if (bridge != null) {
            bridge.reset();
            bridge.startedAt = SystemClock.elapsedRealtime();
            bridge.finishedAt = 0;
        }
    }

    public static void pageFinished(@NonNull WebView view, @Nullable String url) {
        if (!QuestLog.isFull()) return;
        var bridge = bridgeOf(view);
        if (bridge != null) bridge.finishedAt = SystemClock.elapsedRealtime();
        view.evaluateJavascript(SCRIPT, null);
    }

    /** One line per page: how long the load and the first frame took. */
    public static void pageVisible(@NonNull WebView view, @Nullable String url) {
        if (!QuestLog.isFull()) return;
        var bridge = bridgeOf(view);
        var now = SystemClock.elapsedRealtime();
        if (bridge == null || bridge.startedAt == 0) {
            QuestLog.event(TAG, label(view) + " page shown");
            return;
        }
        QuestLog.event(TAG, label(view) + " page shown: loaded in "
                + (bridge.finishedAt == 0 ? "?" : String.valueOf(bridge.finishedAt - bridge.startedAt))
                + " ms, first frame after " + (now - bridge.startedAt) + " ms"
                + (url != null && !url.equals("file:///") ? " (" + tail(url) + ")" : ""));
    }

    public static void loadError(@NonNull WebView view, @NonNull WebResourceRequest request,
                                 @NonNull WebResourceError error) {
        if (!QuestLog.isFull()) return;
        QuestLog.error(TAG, label(view) + " LOAD ERROR " + error.getErrorCode()
                + " (" + error.getDescription() + ") for " + tail(request.getUrl().toString())
                + " mainFrame=" + request.isForMainFrame(), null);
    }

    public static void httpError(@NonNull WebView view, @NonNull WebResourceRequest request,
                                 @NonNull WebResourceResponse response) {
        if (!QuestLog.isFull()) return;
        QuestLog.error(TAG, label(view) + " HTTP ERROR " + response.getStatusCode()
                + " " + response.getReasonPhrase() + " for " + tail(request.getUrl().toString()),
                null);
    }

    public static void resourceLoading(@NonNull WebView view, @Nullable String url) {
        // The page of the game itself (data:) and game files (file:) are normal; anything
        // else, in particular http(s), means the game text reaches for the network.
        if (!QuestLog.isFull() || url == null || url.startsWith("file:")
                || url.startsWith("data:")) return;
        QuestLog.event(TAG, label(view) + " NETWORK: the WebView loads " + tail(url));
    }

    // endregion

    // region requests

    /** A request that is not for a game file; the WebView handles it by itself. */
    public static void passedThrough(@NonNull WebView view, @NonNull WebResourceRequest request) {
        if (!QuestLog.isFull()) return;
        // The text page itself is loaded as data: on every refresh; not worth a line.
        if ("data".equals(request.getUrl().getScheme()) && request.isForMainFrame()) return;
        QuestLog.event(TAG, label(view) + " " + request.getMethod() + " PASSED to the WebView, "
                + "scheme=" + request.getUrl().getScheme() + " url="
                + tail(request.getUrl().toString()) + " mainFrame=" + request.isForMainFrame());
    }

    /** One game file request: what was asked, what was found and what was answered. */
    public static void request(@NonNull WebView view, @NonNull WebResourceRequest request,
                               @NonNull Trace trace, @NonNull WebResourceResponse response,
                               long startedAt) {
        if (!QuestLog.isFull()) return;
        var ok = "OK".equals(trace.outcome);
        var key = trace.relPath + "|" + trace.outcome;
        var repeats = repeatCount(key);
        if (repeats < 0) return;

        var headers = request.getRequestHeaders();
        String range = null;
        String accept = null;
        if (headers != null) {
            for (var entry : headers.entrySet()) {
                var name = entry.getKey() == null ? "" : entry.getKey().toLowerCase(Locale.ROOT);
                if (name.equals("range")) range = entry.getValue();
                if (name.equals("accept")) accept = entry.getValue();
            }
        }
        if (ok && (range == null || "bytes=0-".equals(range.trim())) && "GET".equals(request.getMethod())
                && (response.getStatusCode() == 200 || response.getStatusCode() == 0)) {
            // The usual case: a short line. Everything unusual keeps the full detail below.
            var brief = new StringBuilder(label(view)).append(" GET ")
                    .append(trace.relPath != null ? trace.relPath : trace.requestedPath)
                    .append(" | ").append(trace.mime).append(" | ").append(trace.size).append(" B")
                    .append(" | ").append(SystemClock.elapsedRealtime() - startedAt).append(" ms")
                    .append(" | ").append(trace.way);
            if (repeats > 0) brief.append(" | +").append(repeats).append(" repeats");
            QuestLog.event(TAG, brief.toString());
            return;
        }
        var line = new StringBuilder(label(view)).append(' ').append(request.getMethod())
                .append(" rel=").append(trace.relPath != null ? trace.relPath
                        : trace.requestedPath)
                .append(" | ext=").append(trace.extension)
                .append(" | mime=").append(trace.mime == null && trace.extension != null
                        ? (ok ? "NULL (unknown extension)" : "-") : trace.mime)
                .append(" | size=").append(trace.size)
                .append(" | open: ").append(trace.outcome)
                .append(" | answer ").append(response.getStatusCode()).append(' ')
                .append(response.getMimeType())
                .append(" enc=").append(response.getEncoding())
                .append(" | accept=").append(cut(accept, 60));
        if (range != null) {
            line.append(" | Range requested: ").append(range)
                    .append(" (not supported, the whole file is sent)");
        }
        line.append(" | mainFrame=").append(request.isForMainFrame())
                .append(" gesture=").append(request.hasGesture())
                .append(" | ").append(SystemClock.elapsedRealtime() - startedAt).append(" ms");
        if (repeats > 0) line.append(" | +").append(repeats).append(" repeats");
        if (!ok) {
            line.append(" | url=").append(tail(request.getUrl().toString()));
            QuestLog.error(TAG, line.toString(), trace.error);
        } else {
            QuestLog.event(TAG, line.toString());
        }
    }

    /** The same request again within two seconds is only counted; -1 means "skip". */
    private static int repeatCount(@NonNull String key) {
        var now = SystemClock.elapsedRealtime();
        synchronized (RECENT) {
            if (RECENT.size() > 500) RECENT.clear();
            var seen = RECENT.get(key);
            if (seen != null && now - seen[0] < REPEAT_WINDOW_MS) {
                seen[1]++;
                return -1;
            }
            var repeats = seen == null ? 0 : (int) seen[1];
            RECENT.put(key, new long[]{now, 0});
            return repeats;
        }
    }

    // endregion

    // region picture dialog

    /** The result of resolving the address of a tapped picture. */
    public static void imageTap(@Nullable String src, @NonNull String result) {
        if (!QuestLog.isFull()) return;
        QuestLog.event(TAG, "Picture tapped: src=" + tail(src) + " -> " + result);
    }

    /** The full-screen picture dialog is about to load this file. */
    public static void imageDialog(@NonNull String path) {
        if (!QuestLog.isFull()) return;
        var file = new File(path);
        var name = file.getName();
        var dot = name.lastIndexOf('.');
        var ext = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
        // Debug only: a short disk read on the main thread, not worth a StrictMode report.
        final var policy = android.os.StrictMode.allowThreadDiskReads();
        final boolean exists;
        final long size;
        try {
            exists = file.exists();
            size = file.length();
        } finally {
            android.os.StrictMode.setThreadPolicy(policy);
        }
        QuestLog.event(TAG, "Picture dialog: file=" + path + " ext=" + ext
                + " exists=" + exists + " size=" + size
                + (ext.equals("gif") || ext.equals("webm") || ext.equals("mp4")
                ? " (an ImageView shows at most the first frame of this)" : ""));
    }

    public static void imageDialogResult(@NonNull String path, @Nullable Exception error) {
        if (!QuestLog.isFull()) return;
        if (error == null) {
            QuestLog.event(TAG, "Picture dialog: loaded " + path);
        } else {
            QuestLog.error(TAG, "Picture dialog: FAILED to load " + path, error);
        }
    }

    // endregion

    // region helpers

    @Nullable
    private static Bridge bridgeOf(@NonNull WebView view) {
        synchronized (BRIDGES) {
            return BRIDGES.get(view);
        }
    }

    @NonNull
    private static String label(@NonNull WebView view) {
        return view.getId() == R.id.main_desc ? "[main]" : "[vars]";
    }

    @NonNull
    private static String tail(@Nullable String text) {
        if (text == null) return "null";
        return text.length() > 200 ? "…" + text.substring(text.length() - 200) : text;
    }

    @NonNull
    private static String cut(@Nullable String text, int max) {
        if (text == null) return "null";
        return text.length() > max ? text.substring(0, max) + "…" : text;
    }

    // endregion

    /** Runs inside every game page and reports the state of the media elements. */
    private static final String SCRIPT = """
            (function () {
              if (window.__qlog) { window.__qlog.summary('again'); return; }
              function send(m) { try { qlog.report(String(m)); } catch (e) {} }
              function tail(u) { u = String(u || ''); return u.length > 140 ? '...' + u.slice(-140) : u; }
              function ext(u) { var p = String(u || '').split('?')[0]; var i = p.lastIndexOf('.'); return i < 0 ? '' : p.slice(i + 1).toLowerCase(); }
              function img(i) {
                var s = i.currentSrc || i.src;
                return 'src=' + tail(s) + ' ext=' + ext(s) + ' complete=' + i.complete
                  + ' natural=' + i.naturalWidth + 'x' + i.naturalHeight
                  + ' css=' + i.clientWidth + 'x' + i.clientHeight;
              }
              var codes = {1: 'ABORTED', 2: 'NETWORK', 3: 'DECODE', 4: 'SRC_NOT_SUPPORTED'};
              function vid(v) {
                var s = v.currentSrc || v.src, e = v.error;
                return 'src=' + tail(s) + ' ext=' + ext(s) + ' ready=' + v.readyState + ' net=' + v.networkState
                  + ' video=' + v.videoWidth + 'x' + v.videoHeight + ' css=' + v.clientWidth + 'x' + v.clientHeight
                  + ' dur=' + v.duration + ' time=' + v.currentTime + ' paused=' + v.paused
                  + ' autoplay=' + v.autoplay + ' muted=' + v.muted + ' loop=' + v.loop
                  + ' controls=' + v.controls + ' preload=' + v.preload
                  + (e ? ' ERROR code=' + e.code + ' ' + (codes[e.code] || '') + ' msg=' + e.message : '');
              }
              ['loadstart', 'loadedmetadata', 'loadeddata', 'canplay', 'canplaythrough', 'play', 'playing',
               'pause', 'ended', 'stalled', 'suspend', 'abort', 'emptied', 'waiting', 'error', 'resize'
              ].forEach(function (n) {
                document.addEventListener(n, function (ev) {
                  var t = ev.target;
                  if (!t || !t.tagName) return;
                  if (t.tagName === 'VIDEO' || t.tagName === 'AUDIO') {
                    send(t.tagName.toLowerCase() + ' ' + ev.type + ' ' + vid(t));
                  } else if (n === 'error') {
                    send('ERROR on <' + t.tagName.toLowerCase() + '> '
                      + (t.tagName === 'IMG' ? img(t) : tail(t.currentSrc || t.src || t.href)));
                  }
                }, true);
              });
              document.addEventListener('load', function (ev) {
                var t = ev.target;
                if (t && t.tagName === 'IMG') send('img load ' + img(t));
              }, true);
              window.addEventListener('error', function (ev) {
                if (ev.message) send('JS error: ' + ev.message + ' at ' + tail(ev.filename) + ':' + ev.lineno);
              });
              window.addEventListener('unhandledrejection', function (ev) { send('JS promise rejected: ' + ev.reason); });
              ['error', 'warn'].forEach(function (k) {
                var o = console[k];
                console[k] = function () {
                  send('console.' + k + ': ' + Array.prototype.slice.call(arguments).join(' '));
                  if (o) o.apply(console, arguments);
                };
              });
              try {
                new MutationObserver(function (ms) {
                  ms.forEach(function (m) {
                    m.addedNodes.forEach(function (n) {
                      if (n.tagName === 'VIDEO' || n.tagName === 'IMG' || n.tagName === 'AUDIO') {
                        send('added <' + n.tagName.toLowerCase() + '> ' + String(n.outerHTML).slice(0, 220));
                      }
                    });
                  });
                }).observe(document.documentElement, {childList: true, subtree: true});
              } catch (e) {}
              function summary(why) {
                var vs = document.getElementsByTagName('video'), is = document.getElementsByTagName('img'),
                    as = document.getElementsByTagName('audio'), ss = document.getElementsByTagName('source');
                var p = document.createElement('video');
                send('summary(' + why + '): ' + tail(location.href) + ' html=' + document.documentElement.outerHTML.length
                  + ' chars, img=' + is.length + ' video=' + vs.length + ' audio=' + as.length + ' source=' + ss.length
                  + ' | canPlayType webm=' + p.canPlayType('video/webm') + ' vp8=' + p.canPlayType('video/webm; codecs="vp8"')
                  + ' vp9=' + p.canPlayType('video/webm; codecs="vp9"') + ' mp4=' + p.canPlayType('video/mp4')
                  + ' h264=' + p.canPlayType('video/mp4; codecs="avc1.42E01E"'));
                var k;
                for (k = 0; k < vs.length && k < 20; k++) send('  video[' + k + '] ' + vid(vs[k]) + ' html=' + String(vs[k].outerHTML).slice(0, 300));
                for (k = 0; k < as.length && k < 10; k++) send('  audio[' + k + '] ' + vid(as[k]));
                var shown = 0;
                for (k = 0; k < is.length && shown < 30; k++) {
                  var s = is[k].currentSrc || is[k].src, e = ext(s);
                  if (!is[k].complete || is[k].naturalWidth === 0 || ['gif', 'webp', 'apng', 'webm', 'mp4', 'svg'].indexOf(e) >= 0) {
                    shown++;
                    send('  img[' + k + '] ' + img(is[k]) + ' html=' + String(is[k].outerHTML).slice(0, 220));
                  }
                }
              }
              window.__qlog = {summary: summary};
              summary('now');
              setTimeout(function () { summary('+2.5s'); }, 2500);
              setTimeout(function () { summary('+8s'); }, 8000);
            })();
            """;
}
