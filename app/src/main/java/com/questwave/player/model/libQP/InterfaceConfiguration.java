package com.questwave.player.model.libQP;

public class InterfaceConfiguration {
    // Written by the engine thread, read by the main thread.
    public volatile boolean useHtml;
    public volatile int fontSize;
    public volatile int backColor;
    public volatile int fontColor;
    public volatile int linkColor;

    public void reset() {
        useHtml = false;
        fontSize = 0;
        backColor = 0;
        fontColor = 0;
        linkColor = 0;
    }
}
