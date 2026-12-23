package com.questwave.player.model.service;

import static com.questwave.player.helpers.utils.StringUtil.isNullOrEmpty;

import android.util.Log;

import androidx.annotation.NonNull;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import com.questwave.player.helpers.utils.ImageStyle;
import com.questwave.player.ui.settings.SettingsController;

import java.util.ArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class HtmlProcessor {
    private final String TAG = this.getClass().getSimpleName();
    private SettingsController controller;

    public void setController(SettingsController controller) {
        this.controller = controller;
    }

    /**
     * Bring the HTML code <code>html</code> obtained from the library to
     * HTML code acceptable for display in {@linkplain android.webkit.WebView}.
     */
    public String convertQspHtmlToWebViewHtml(String html) {
        if (isNullOrEmpty(html)) return "";
        // The links are encoded in the source text, before the HTML parser sees them: the
        // parser turns "&gt", "&lt", "&amp" and similar into characters, and QSP code uses
        // "&" as the statement separator ("a = 1 &gt 'loc'" is a valid command).
        var document = Jsoup.parse(encodeExecInSource(
                unescapeQuotes(encodeExecInSource(html , EXEC_HREF_ESCAPED)) , EXEC_HREF));
        document.outputSettings().prettyPrint(false);
        var body = document.body();
        encodeExec(body);
        processHTMLImages(body);
        processHTMLVideos(body);
        return lineBreaksInHTML(document.toString());
    }

    @NonNull
    private String unescapeQuotes(String str) {
        return str.replace("\\\"", "'");
    }

    /** The same, for a link written with backslash-escaped quotes: {@code href=\"exec:...\"}. */
    private static final Pattern EXEC_HREF_ESCAPED = Pattern.compile(
            "(href\\s*=\\s*)(\\\\\")exec:([\\s\\S]*?)\\2", Pattern.CASE_INSENSITIVE);

    private static final Pattern EXEC_HREF = Pattern.compile(
            "(href\\s*=\\s*)([\"'])exec:([\\s\\S]*?)\\2", Pattern.CASE_INSENSITIVE);

    /**
     * Replaces the command of every {@code href="exec:..."} (or {@code href='exec:...'}) in
     * the source text with its Base64 form, exactly as written by the game.
     */
    @NonNull
    private String encodeExecInSource(@NonNull String source , @NonNull Pattern pattern) {
        var matcher = pattern.matcher(source);
        var result = new StringBuffer();
        while (matcher.find()) {
            var exec = normalizePathsInExec(matcher.group(3));
            var encoded = toBase64(exec);
            matcher.appendReplacement(result , Matcher.quoteReplacement(
                    matcher.group(1) + matcher.group(2) + "exec-b64:" + encoded
                            + matcher.group(2)));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    /** Plain Java Base64 (no line breaks), so that the unit tests can run it on the JVM. */
    @NonNull
    private static String toBase64(@NonNull String text) {
        return java.util.Base64.getEncoder().encodeToString(
                text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** Only for links that the source pass could not match, for example unquoted ones. */
    private void encodeExec(@NonNull Element documentBody) {
        for (var anchor : documentBody.select("a[href]")) {
            var href = anchor.attr("href");
            if (href.regionMatches(true, 0, "exec:", 0, 5)) {
                var exec = normalizePathsInExec(href.substring(5));
                var encodedExec = toBase64(exec);
                anchor.attr("href", "exec-b64:" + encodedExec);
            }
        }
    }

    private boolean isExecHref(@NonNull String href) {
        return href.regionMatches(true, 0, "exec:", 0, 5)
                || href.regionMatches(true, 0, "exec-b64:", 0, 9);
    }

    @NonNull
    private String normalizePathsInExec(@NonNull String exec) {
        return exec.replace("\\", "/");
    }

    /** Comments are matched too, so that a tag written inside one is not taken for a block. */
    private static final Pattern CODE_OR_COMMENT = Pattern.compile(
            "<!--.*?-->|<(script|style)\\b[^>]*>.*?</\\1\\s*>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    /** A line break of the text becomes a {@code <br>}; scripts and styles are left as written. */
    @NonNull
    private String lineBreaksInHTML(@NonNull String s) {
        var matcher = CODE_OR_COMMENT.matcher(s);
        var result = new StringBuilder(s.length());
        var from = 0;
        while (matcher.find()) {
            result.append(toBreaks(s.substring(from, matcher.start()))).append(matcher.group());
            from = matcher.end();
        }
        return result.append(toBreaks(s.substring(from))).toString();
    }

    @NonNull
    private static String toBreaks(@NonNull String text) {
        return text.replace("\n", "<br>")
                .replace("\r", "");
    }

    private void processHTMLImages(@NonNull Element documentBody) {
        var dynBlackList = new ArrayList<String>();
        for (var element : documentBody.select("a")) {
            if (isExecHref(element.attr("href"))) {
                dynBlackList.add(element.select("img").attr("src"));
            }
        }
        for (var img : documentBody.select("img")) {
            if (controller.isUseFullscreenImages) {
                if (!dynBlackList.contains(img.attr("src"))) {
                    img.attr("onclick" , "img.onClickImage(this.src);");
                }
            }
            img.attr("style", mergeStyle(img.attr("style"), ImageStyle.of(
                    controller.isUseAutoWidth, controller.customWidthImage,
                    controller.isUseAutoHeight, controller.customHeightImage)));
        }
    }

    private void processHTMLVideos(Element documentBody) {
        for (var video : documentBody.select("video")) {
            video.attr("style", mergeStyle(video.attr("style"), "max-width:100%;"))
                    .attr("muted", "true");
        }
    }

    private static final Pattern DISPLAY_PROPERTY =
            Pattern.compile("(^|;)\\s*display\\s*:", Pattern.CASE_INSENSITIVE);

    /**
     * Keeps the game's own style and puts the player's size rules after it, so they win.
     * The game's "display" stays too: a hidden or a block picture must not turn inline.
     */
    @NonNull
    private static String mergeStyle(@NonNull String game, @NonNull String player) {
        var own = game.trim();
        if (own.isEmpty()) return player;
        var rules = DISPLAY_PROPERTY.matcher(own).find()
                ? player.replace("display: inline; ", "")
                : player;
        return (own.endsWith(";") ? own : own + ";") + " " + rules;
    }

    /**
     * Convert the string <code>str</code> obtained from the library to HTML code,
     * acceptable for display in {@linkplain android.webkit.WebView}.
     */
    public String convertQspStringToWebViewHtml(String str) {
        if (isNullOrEmpty(str)) return "";

        // QSP strings can contain HTML anchors even when useHtml is disabled.
        // Encode exec URLs here too, so commands containing HTML entities or
        // URI-special characters survive WebView URL parsing unchanged.
        return lineBreaksInHTML(encodeExecInSource(str , EXEC_HREF));
    }

    /**
     * Remove HTML tags from the <code>html</code> string and return the resulting string.
     */
    public String removeHTMLTags(String html) {
        if (isNullOrEmpty(html)) return "";
        var result = new StringBuilder();
        var len = html.length();
        var fromIdx = 0;
        while (fromIdx < len) {
            var idx = html.indexOf('<', fromIdx);
            if (idx == -1) {
                result.append(html.substring(fromIdx));
                break;
            }
            result.append(html, fromIdx, idx);
            var endIdx = html.indexOf('>', idx + 1);
            if (endIdx == -1) {
                Log.w(TAG,"Invalid HTML: element at " + idx + " is not closed");
                result.append(html.substring(idx));
                break;
            }
            fromIdx = endIdx + 1;
        }
        return result.toString();
    }

    public String getSrcDir(String html) {
        var document = Jsoup.parse(html);
        var imageElement = document.select("img").first();
        String srcValue = null;
        if (imageElement != null) {
            srcValue = imageElement.attr("src");
        }
        return srcValue;
    }

    /**
     * True if the text contains something that looks like a tag: {@code <}, then any
     * characters (a quoted part may contain {@code >}), then {@code >}.
     * Written as a loop: the former regular expression recursed once per character and
     * overflowed the stack on long text.
     */
    public boolean hasHTMLTags(String text) {
        if (text == null) return false;
        int length = text.length();
        int lastClose = text.lastIndexOf('>');
        for (int start = text.indexOf('<'); start >= 0 && start < lastClose;
             start = text.indexOf('<', start + 1)) {
            int i = start + 1;
            while (i < length) {
                char c = text.charAt(i);
                if (c == '>') return true;
                if (c == '"' || c == '\'') {
                    int close = text.indexOf(c, i + 1);
                    if (close < 0) break;
                    i = close + 1;
                } else {
                    i++;
                }
            }
        }
        return false;
    }
}
