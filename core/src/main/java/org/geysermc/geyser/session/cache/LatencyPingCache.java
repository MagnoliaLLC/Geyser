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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.LongConsumer;

/**
 * Callbacks waiting on the Bedrock client to answer a {@code NetworkStackLatencyPacket}.
 * <p>
 * Every ping carries a stamp of Geyser's own, and an answer runs the callback of the ping it echoes, together with the
 * callbacks of every ping sent before it that is still waiting. The client answers pings in the order they were sent,
 * but it does not answer all of them: a ping it never answers would leave a queue that runs one callback per answer
 * a step behind for the rest of the session, every later teleport accept and forwarded keep alive running one answer
 * late. An answer to a later ping proves the client has processed every packet sent before it, so the earlier
 * callbacks are due as well, and run first, in the order they were sent.
 * <p>
 * The client multiplies the stamp it echoes by a power of ten (a thousand on most platforms before 1.20.10, a
 * billion since, PlayStation before 1.20.10 not at all). Stamps therefore stay below a billion, where the product
 * still fits a {@code long}, and never end in a zero, so stripping the echo's trailing zeros gives the stamp back
 * whatever the factor. An echo that cannot be read that way runs the oldest callback, as every answer did before.
 * <p>
 * Pings may be sent from any thread; answers arrive on the network thread. Sending and answering hold this cache's
 * monitor only to stamp, queue and dequeue; callbacks run after it is released.
 */
public final class LatencyPingCache {
    /**
     * Stamps stay below this, so a stamp multiplied by a billion still fits a {@code long}.
     */
    static final long STAMP_LIMIT = 1_000_000_000L;

    private final GeyserLogger logger;
    private final Deque<PendingPing> pending = new ArrayDeque<>();
    private long lastStamp;
    private boolean wrapped;

    public LatencyPingCache(GeyserLogger logger) {
        this.logger = logger;
    }

    /**
     * Stamps a ping, hands it to {@code sender} and queues {@code callback} to run once the client answers it.
     * Both happen under this cache's monitor, so pings sent from several threads go out in stamp order.
     *
     * @param callback what to run once the client has processed every packet sent before the ping
     * @param sender sends the ping carrying the given stamp; if it throws, nothing is queued
     */
    public void send(Runnable callback, LongConsumer sender) {
        synchronized (this) {
            long stamp = after(lastStamp);
            sender.accept(stamp);
            if (stamp < lastStamp) {
                wrapped = true;
            }
            lastStamp = stamp;
            pending.addLast(new PendingPing(stamp, callback));
        }
    }

    /**
     * Runs the callbacks the client's answer settles, oldest first: its own and those of every earlier ping still
     * waiting. A late answer to a ping already settled runs nothing; an echo that is not one of Geyser's stamps runs
     * the oldest callback. A callback that throws is logged, and the rest still run.
     *
     * @param echo the timestamp the client answered with
     */
    public void answered(long echo) {
        for (Runnable callback : settle(echo)) {
            try {
                callback.run();
            } catch (RuntimeException e) {
                logger.error("Failed to run a latency ping callback", e);
            }
        }
    }

    /**
     * @return how many pings are waiting for an answer
     */
    public synchronized int size() {
        return pending.size();
    }

    private synchronized List<Runnable> settle(long echo) {
        long stamp = stampOf(echo);
        if (stamp > 0 && isPending(stamp)) {
            List<Runnable> due = new ArrayList<>();
            PendingPing head;
            do {
                head = pending.removeFirst();
                due.add(head.callback());
            } while (head.stamp() != stamp);
            if (due.size() > 1) {
                logger.debug("Latency ping " + stamp + " was answered after " + (due.size() - 1) + " unanswered ping(s); running their callbacks as well");
            }
            return due;
        }

        if (stamp > 0 && (wrapped || stamp <= lastStamp)) {
            logger.debug("Ignoring a late answer to latency ping " + stamp + ", whose callback already ran");
            return List.of();
        }

        PendingPing oldest = pending.pollFirst();
        if (oldest == null) {
            logger.debug("Received a latency packet that we don't have a ping for: " + echo);
            return List.of();
        }
        logger.debug("Received a latency packet whose timestamp (" + echo + ") isn't one of ours; running the oldest callback");
        return List.of(oldest.callback());
    }

    private boolean isPending(long stamp) {
        for (PendingPing ping : pending) {
            if (ping.stamp() == stamp) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the stamp after {@code stamp}: never a multiple of ten, and back to 1 at {@link #STAMP_LIMIT}.
     */
    static long after(long stamp) {
        long next = stamp + 1;
        if (next % 10 == 0) {
            next++;
        }
        return next < STAMP_LIMIT ? next : 1;
    }

    /**
     * Returns the stamp an echo carries, or -1 if it carries none: the echo without its trailing zeros, when that is
     * below {@link #STAMP_LIMIT}.
     */
    static long stampOf(long echo) {
        if (echo <= 0) {
            return -1;
        }
        long stamp = echo;
        while (stamp % 10 == 0) {
            stamp /= 10;
        }
        return stamp < STAMP_LIMIT ? stamp : -1;
    }

    private record PendingPing(long stamp, Runnable callback) {
    }
}
