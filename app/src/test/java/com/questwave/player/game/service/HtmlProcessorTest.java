package com.questwave.player.game.service;

import static org.junit.Assert.assertEquals;

import com.questwave.player.model.service.HtmlProcessor;
import com.questwave.player.ui.settings.SettingsController;

import org.junit.Test;

public class HtmlProcessorTest {
    private final HtmlProcessor sut = new HtmlProcessor();

    private String convertImage(boolean autoWidth, boolean autoHeight) {
        var controller = new SettingsController();
        controller.isUseAutoWidth = autoWidth;
        controller.isUseAutoHeight = autoHeight;
        controller.customWidthImage = 300;
        controller.customHeightImage = 200;
        sut.setController(controller);
        return sut.convertQspHtmlToWebViewHtml("<img src=\"a.png\">");
    }

    @Test
    public void imagesFitTheScreenByDefault() {
        assertEquals("<html><head></head><body><img src=\"a.png\" "
                        + "style=\"display: inline; height: auto; max-width: 100%;\"></body></html>",
                convertImage(true, true));
    }

    @Test
    public void imagesUseBothOwnSizes() {
        assertEquals("<html><head></head><body><img src=\"a.png\" "
                        + "style=\"max-width: 300px; max-height: 200px; width: auto; height: auto;\">"
                        + "</body></html>",
                convertImage(false, false));
    }

    @Test
    public void convertQspHtmlToWebViewHtml_escapedQuotes() {
        String html = "Test1 \\\"Test2\\\" Test3";

        String result = sut.convertQspHtmlToWebViewHtml(html);

        assertEquals("<html><head></head><body>Test1 'Test2' Test3</body></html>", result);
    }

    @Test
    public void convertQspHtmlToWebViewHtml_lineBreaks() {
        String html = "Test1\nTest2\r\nTest3";

        String result = sut.convertQspHtmlToWebViewHtml(html);

        assertEquals("<html><head></head><body>Test1<br>Test2<br>Test3</body></html>", result);
    }

    @Test
    public void convertQspStringToWebViewHtml_lineBreaks() {
        String str = "Test1\nTest2\r\nTest3";

        String result = sut.convertQspStringToWebViewHtml(str);

        assertEquals("Test1<br>Test2<br>Test3", result);
    }
}
