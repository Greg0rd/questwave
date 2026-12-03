package com.questwave.player.helpers.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.net.Uri;
import android.util.Base64;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class ExecCommandUtilAndroidTest {
    @Test
    public void plainExecCommandIsNotMistakenForBase64() {
        assertEquals("init", ExecCommandUtil.getExecCommand(Uri.parse("exec:init")));
        assertEquals("main", ExecCommandUtil.getExecCommand(Uri.parse("exec:main")));
    }

    @Test
    public void plainExecCommandPreservesPlusAndDecodesUriEscapesOnlyOnce() {
        assertEquals("look here+100%",
                ExecCommandUtil.getExecCommand(Uri.parse("exec:look%20here+100%25")));
    }

    @Test
    public void base64ExecCommandDecodesUtf8() {
        String command = "локация + 100%";
        String encoded = Base64Util.encodeBase64(command, Base64.NO_WRAP);

        assertEquals(command,
                ExecCommandUtil.getExecCommand(Uri.parse("exec-b64:" + encoded)));
    }

    @Test
    public void unsupportedSchemeIsIgnored() {
        assertNull(ExecCommandUtil.getExecCommand(Uri.parse("https://example.com")));
    }
}
