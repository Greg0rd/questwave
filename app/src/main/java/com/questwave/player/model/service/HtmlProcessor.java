package com.questwave.player.model.service;

import static com.questwave.player.helpers.utils.Base64Util.encodeBase64;
import static com.questwave.player.helpers.utils.StringUtil.isNotEmpty;
import static com.questwave.player.helpers.utils.StringUtil.isNullOrEmpty;

import android.util.Base64;
import android.util.Log;

import androidx.annotation.NonNull;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import com.questwave.player.helpers.utils.ImageStyle;
import com.questwave.player.ui.settings.SettingsController;

import java.util.ArrayList;
import java.util.regex.Pattern;

public class HtmlProcessor {
    private final String TAG = this.getClass().getSimpleName();
    private static final String HTML_PATTERN = "<(\"[^\"]*\"|'[^']*'|[^'\">])*>";
    private final Pattern pattern = Pattern.compile(HTML_PATTERN);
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
        var document = Jsoup.parse(unescapeQuotes(html));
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

    private void encodeExec(@NonNull Element documentBody) {
        for (var anchor : documentBody.select("a[href]")) {
            var href = anchor.attr("href");
            if (href.regionMatches(true, 0, "exec:", 0, 5)) {
                var exec = normalizePathsInExec(href.substring(5));
                var encodedExec = encodeBase64(exec, Base64.NO_WRAP);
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

    @NonNull
    private String lineBreaksInHTML(@NonNull String s) {
        return s.replace("\n", "<br>")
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
            img.attr("style", ImageStyle.of(
                    controller.isUseAutoWidth, controller.customWidthImage,
                    controller.isUseAutoHeight, controller.customHeightImage));
        }
    }

    private void processHTMLVideos(Element documentBody) {
        documentBody.select("video")
                .attr("style", "max-width:100%;")
                .attr("muted", "true");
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
        if (str.toLowerCase(java.util.Locale.ROOT).contains("<a")) {
            var document = Jsoup.parseBodyFragment(str);
            document.outputSettings().prettyPrint(false);
            encodeExec(document.body());
            str = document.body().html();
        }
        return lineBreaksInHTML(str);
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

    public boolean hasHTMLTags(String text){
        return pattern.matcher(text).find();
    }
}
