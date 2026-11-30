package com.questwave.player.helpers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.questwave.player.helpers.utils.PendingAnswer;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class PendingAnswerTest {

    @Test
    public void closeReleasesBlockedThread() throws InterruptedException {
        var pending = new PendingAnswer();
        var latch = new CountDownLatch(1);
        assertTrue(pending.register(latch::countDown));
        var waiter = new Thread(() -> {
            try {
                latch.await();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });
        waiter.start();
        pending.close();
        waiter.join(TimeUnit.SECONDS.toMillis(5));
        assertFalse(waiter.isAlive());
    }

    @Test
    public void closedRefusesNewWaits() {
        var pending = new PendingAnswer();
        pending.close();
        assertFalse(pending.register(() -> {}));
    }

    @Test
    public void finishedWaitIsNotReleasedAgain() {
        var pending = new PendingAnswer();
        var releases = new AtomicInteger();
        pending.register(releases::incrementAndGet);
        pending.clear();
        pending.close();
        assertEquals(0, releases.get());
    }
}
