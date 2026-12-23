package com.questwave.player.helpers.diagnostics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class ScreenGateTest {
    private final ScreenGate sut = new ScreenGate();

    @Test
    public void countsStartedScreens() {
        sut.screenStarted();
        sut.screenStarted();

        assertEquals(1, sut.screenStopped());
        assertTrue(sut.isShown());
        assertEquals(0, sut.screenStopped());
        assertFalse(sut.isShown());
    }

    @Test(timeout = 5000)
    public void waiterSleepsUntilAScreenStarts() throws InterruptedException {
        var woken = new CountDownLatch(1);
        var waiter = new Thread(() -> {
            try {
                sut.awaitShown();
                woken.countDown();
            } catch (InterruptedException ignored) {
                // the latch stays closed and the test fails
            }
        });
        waiter.start();

        assertFalse(woken.await(200, TimeUnit.MILLISECONDS));
        sut.screenStarted();
        assertTrue(woken.await(2, TimeUnit.SECONDS));
    }

    @Test(timeout = 5000)
    public void noWaitWhileAScreenIsStarted() throws InterruptedException {
        sut.screenStarted();

        sut.awaitShown();
    }
}
