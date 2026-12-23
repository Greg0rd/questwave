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

    private String styledImage(String style) {
        var controller = new SettingsController();
        controller.isUseAutoWidth = true;
        controller.isUseAutoHeight = true;
        sut.setController(controller);
        var result = sut.convertQspHtmlToWebViewHtml("<img src=\"a.png\" style=\"" + style + "\">");
        var start = result.indexOf("style=\"") + "style=\"".length();
        return result.substring(start, result.indexOf('"', start));
    }

    @Test
    public void imageKeepsTheStyleOfTheGame() {
        assertEquals("float: left; margin: 4px; display: inline; height: auto; max-width: 100%;",
                styledImage("float: left; margin: 4px"));
    }

    @Test
    public void imageKeepsTheDisplayOfTheGame() {
        assertEquals("display:none; height: auto; max-width: 100%;", styledImage("display:none;"));
    }

    @Test
    public void videoKeepsTheStyleOfTheGame() {
        var controller = new SettingsController();
        sut.setController(controller);

        var result = sut.convertQspHtmlToWebViewHtml("<video style=\"margin: auto\"></video>");

        org.junit.Assert.assertTrue(result, result.contains("style=\"margin: auto; max-width:100%;\""));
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
    public void scriptsAndStylesKeepTheirLines() {
        var script = "<script>\n// note\nvar a = 1;\n</script>";
        var style = "<STYLE type=\"text/css\">\n.a {\n color: red;\n}\n</STYLE>";

        assertEquals("a<br>" + script + "<br>b<br>" + style + "<br>c",
                sut.convertQspStringToWebViewHtml("a\n" + script + "\nb\n" + style + "\nc"));
    }

    @Test
    public void scriptsKeepTheirLinesInHtmlMode() {
        sut.setController(new SettingsController());

        var result = sut.convertQspHtmlToWebViewHtml("a\n<script>\nx();\ny();\n</script>\nb");

        assertEquals("<html><head></head><body>a<br><script>\nx();\ny();\n</script><br>b"
                + "</body></html>", result);
    }

    @Test
    public void tagInsideACommentDoesNotStopLineBreaks() {
        assertEquals("<!-- <script> --><br>text<br></script>",
                sut.convertQspStringToWebViewHtml("<!-- <script> -->\ntext\n</script>"));
    }

    @Test
    public void convertQspStringToWebViewHtml_lineBreaks() {
        String str = "Test1\nTest2\r\nTest3";

        String result = sut.convertQspStringToWebViewHtml(str);

        assertEquals("Test1<br>Test2<br>Test3", result);
    }

    private static String commandOf(String result) {
        var start = result.indexOf("exec-b64:") + "exec-b64:".length();
        var end = result.indexOf('"' , start);
        return new String(java.util.Base64.getDecoder().decode(result.substring(start , end)) ,
                java.nio.charset.StandardCharsets.UTF_8);
    }

    @Test
    public void execCommandKeepsHtmlEntitiesAsWritten() {
        // "&gt" after the QSP statement separator must not become ">".
        String[] commands = {"a = 1 &gt 'loc'", "a=1&gt 'loc'", "msg 'a &amp; b'",
                "x = 1 &lt 2", "if $a <> 'b' : gt 'a'", "gosub 'x', 1 &para"};
        for (var command : commands) {
            var result = sut.convertQspHtmlToWebViewHtml(
                    "<a href=\"exec:" + command + "\">link</a>");
            assertEquals(command , commandOf(result));
        }
    }

    @Test
    public void execInPlainStringIsEncodedToo() {
        var result = sut.convertQspStringToWebViewHtml("<a href=\"exec:a=1 &gt 'x'\">go</a>");
        assertEquals("a=1 &gt 'x'" , commandOf(result));
    }

    @Test
    public void execLinkWorksWithAnyWayOfWritingTheAttribute() {
        String[] links = {
                "<a href=\"exec:gt 'loc'\">t</a>",
                "<a href='exec:gt loc'>t</a>",
                "<a  href = \"exec:gt 'loc'\" class=\"x\">t</a>",
                "<A HREF=\"EXEC:gt 'loc'\">t</A>",
                "<a href=\\\"exec:gt 'loc'\\\">t</a>",
        };
        String[] expected = {"gt 'loc'", "gt loc", "gt 'loc'", "gt 'loc'", "gt 'loc'"};
        for (int i = 0; i < links.length; i++) {
            assertEquals(links[i] , expected[i] , commandOf(sut.convertQspHtmlToWebViewHtml(links[i])));
        }
    }

    @Test
    public void hasHTMLTags_detectsTags() {
        org.junit.Assert.assertTrue(sut.hasHTMLTags("a <img src=\"x.png\"> b"));
        org.junit.Assert.assertTrue(sut.hasHTMLTags("<b>"));
        org.junit.Assert.assertTrue(sut.hasHTMLTags("<a title=\"1 > 0\">"));
        org.junit.Assert.assertTrue(sut.hasHTMLTags("<\n>"));
    }

    @Test
    public void hasHTMLTags_ignoresPlainText() {
        org.junit.Assert.assertFalse(sut.hasHTMLTags(null));
        org.junit.Assert.assertFalse(sut.hasHTMLTags(""));
        org.junit.Assert.assertFalse(sut.hasHTMLTags("a < b"));
        org.junit.Assert.assertFalse(sut.hasHTMLTags("b > a"));
        org.junit.Assert.assertFalse(sut.hasHTMLTags("> <"));
        org.junit.Assert.assertFalse(sut.hasHTMLTags("<a \"b>"));
    }

    @Test
    public void hasHTMLTags_handlesVeryLongTextWithoutStackOverflow() {
        var longText = "<" + "x".repeat(200_000) + ">";
        org.junit.Assert.assertTrue(sut.hasHTMLTags(longText));
        org.junit.Assert.assertFalse(sut.hasHTMLTags("<" + "x".repeat(200_000)));
    }
}
