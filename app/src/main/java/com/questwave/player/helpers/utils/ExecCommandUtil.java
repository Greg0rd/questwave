package com.questwave.player.helpers.utils;

import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Reads QSP commands from WebView custom-scheme links.
 * Plain exec: links are URI-decoded by Android; exec-b64: links carry UTF-8 Base64.
 */
public final class ExecCommandUtil {
    private ExecCommandUtil() {
    }

    @Nullable
    public static String getExecCommand(@NonNull Uri uri) {
        var scheme = uri.getScheme();
        if (scheme == null) return null;

        if ("exec".equalsIgnoreCase(scheme)) {
            // The whole text after "exec:" - getSchemeSpecificPart() would drop a "#..." part.
            var text = uri.toString();
            return Uri.decode(text.substring(text.indexOf(':') + 1));
        }

        if ("exec-b64".equalsIgnoreCase(scheme)) {
            var encodedCommand = uri.getEncodedSchemeSpecificPart();
            if (encodedCommand == null) return null;
            try {
                return Base64Util.decodeBase64(encodedCommand);
            } catch (IllegalArgumentException exception) {
                return null;
            }
        }

        return null;
    }
}
