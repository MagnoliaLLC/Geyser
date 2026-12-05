/*
 * Copyright (c) 2026 GeyserMC. http://geysermc.org
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 *
 * @author GeyserMC
 * @link https://github.com/GeyserMC/Geyser
 */

package org.geysermc.geyser.session.cache;

import org.geysermc.geyser.GeyserLogger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

public class LatencyPingCacheTest {
    /**
     * What a 1.20.10+ client multiplies the stamp by before echoing it.
     */
    private static final long MODERN_FACTOR = 1_000_000_000L;

    private GeyserLogger logger;
    private LatencyPingCache cache;
    private List<Long> sentStamps;
    private List<String> ran;

    @BeforeEach
    void setUp() {
        logger = mock(GeyserLogger.class);
        cache = new LatencyPingCache(logger);
        sentStamps = new ArrayList<>();
        ran = new ArrayList<>();
    }

    private long ping(String name) {
        cache.send(() -> ran.add(name), sentStamps::add);
        return sentStamps.getLast();
    }

    @Test
    void answersInOrderRunEachCallbackOnce() {
        long first = ping("first");
        long second = ping("second");

        cache.answered(first * MODERN_FACTOR);
        assertEquals(List.of("first"), ran);

        cache.answered(second * MODERN_FACTOR);
        assertEquals(List.of("first", "second"), ran);
        assertEquals(0, cache.size());
    }

    @Test
    void unansweredPingIsSettledByTheNextAnswer() {
        ping("lost");
        long answered = ping("answered");
        long later = ping("later");

        cache.answered(answered * MODERN_FACTOR);
        assertEquals(List.of("lost", "answered"), ran);

        cache.answered(later * MODERN_FACTOR);
        assertEquals(List.of("lost", "answered", "later"), ran);
    }

    @Test
    void lateAnswerToSettledPingRunsNothing() {
        long lost = ping("lost");
        long answered = ping("answered");
        ping("waiting");

        cache.answered(answered * MODERN_FACTOR);
        assertEquals(List.of("lost", "answered"), ran);

        cache.answered(lost * MODERN_FACTOR);

        assertEquals(List.of("lost", "answered"), ran);
        assertEquals(1, cache.size());
    }

    @Test
    void everyEchoFactorFindsItsPing() {
        long legacyPlayStation = ping("x1");
        long legacy = ping("x1000");
        long modern = ping("x1e9");

        cache.answered(legacyPlayStation);
        cache.answered(legacy * 1000);
        cache.answered(modern * MODERN_FACTOR);

        assertEquals(List.of("x1", "x1000", "x1e9"), ran);
    }

    @Test
    void foreignEchoRunsTheOldestCallback() {
        ping("oldest");
        ping("newest");

        cache.answered(-1234567890L);
        assertEquals(List.of("oldest"), ran);

        cache.answered(1_234_567_891_234L);
        assertEquals(List.of("oldest", "newest"), ran);

        cache.answered(0);
        assertEquals(List.of("oldest", "newest"), ran);
    }

    @Test
    void throwingCallbackDoesNotStopTheRest() {
        cache.send(() -> {
            throw new IllegalStateException("planted");
        }, sentStamps::add);
        long after = ping("after");

        cache.answered(after * MODERN_FACTOR);

        assertEquals(List.of("after"), ran);
        verify(logger).error(anyString(), any(IllegalStateException.class));
    }

    @Test
    void failedSendQueuesNothing() {
        assertThrows(IllegalStateException.class, () -> cache.send(() -> ran.add("unsent"), stamp -> {
            throw new IllegalStateException("closed");
        }));
        long sent = ping("sent");

        cache.answered(sent * MODERN_FACTOR);

        assertEquals(List.of("sent"), ran);
    }

    @Test
    void stampsNeverEndInZeroAndWrapBelowTheLimit() {
        for (int i = 0; i < 25; i++) {
            ping("ping " + i);
        }
        sentStamps.forEach(stamp -> assertNotEquals(0, stamp % 10, "stamp " + stamp));
        assertEquals(sentStamps.stream().distinct().count(), sentStamps.size());

        assertEquals(11, LatencyPingCache.after(9));
        assertEquals(1, LatencyPingCache.after(LatencyPingCache.STAMP_LIMIT - 1));
        assertTrue(LatencyPingCache.STAMP_LIMIT * MODERN_FACTOR > 0, "a stamp times a billion must fit a long");
    }

    @Test
    void echoesDecodeToTheirStamp() {
        assertEquals(123, LatencyPingCache.stampOf(123));
        assertEquals(123, LatencyPingCache.stampOf(123_000));
        assertEquals(123, LatencyPingCache.stampOf(123 * MODERN_FACTOR));
        assertEquals(-1, LatencyPingCache.stampOf(0));
        assertEquals(-1, LatencyPingCache.stampOf(-5));
        assertEquals(-1, LatencyPingCache.stampOf(1_234_567_891_234L));
    }

    @Test
    void concurrentSendersGoOutInStampOrder() throws InterruptedException {
        List<Long> wire = new ArrayList<>();
        int threads = 8;
        int perThread = 500;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            for (int t = 0; t < threads; t++) {
                pool.execute(() -> {
                    try {
                        start.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    for (int i = 0; i < perThread; i++) {
                        cache.send(() -> { }, wire::add);
                    }
                });
            }
            start.countDown();
        } finally {
            pool.shutdown();
            assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS));
        }

        assertEquals(threads * perThread, wire.size());
        for (int i = 1; i < wire.size(); i++) {
            assertTrue(wire.get(i) > wire.get(i - 1), "stamp " + wire.get(i) + " went out after " + wire.get(i - 1));
        }
        assertEquals(threads * perThread, cache.size());
    }
}
