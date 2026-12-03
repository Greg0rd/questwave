package com.questwave.player.game.service;

import static org.junit.Assert.assertEquals;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;
import com.questwave.player.model.service.HtmlProcessor;

@RunWith(AndroidJUnit4.class)
public class HtmlProcessorAndroidTest {
    private final HtmlProcessor sut = new HtmlProcessor();

    @Test
    public void convertQspHtmlToWebViewHtml_execLinksSupportBothQuoteStyles() {
        String html = "<a href=\"exec:main\">Main</a>"
                + "<a href='exec:init'>Init</a>";

        String result = sut.convertQspHtmlToWebViewHtml(html);

        assertEquals("<html><head></head><body>"
                        + "<a href=\"exec-b64:bWFpbg==\">Main</a>"
                        + "<a href=\"exec-b64:aW5pdA==\">Init</a>"
                        + "</body></html>",
                result);
    }

    @Test
    public void convertQspHtmlToWebViewHtml_execBlocks() {
        String html = "<a href=\"exec:'Test' & gt 'Test'\" />";

        String result = sut.convertQspHtmlToWebViewHtml(html);

        assertEquals("<html><head></head><body><a href=\"exec-b64:J1Rlc3QnICYgZ3QgJ1Rlc3Qn\"></a></body></html>", result);
    }
}
