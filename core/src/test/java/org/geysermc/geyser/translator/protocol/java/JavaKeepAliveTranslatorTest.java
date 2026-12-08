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

package org.geysermc.geyser.translator.protocol.java;

import org.geysermc.geyser.GeyserImpl;
import org.geysermc.geyser.configuration.GeyserConfig;
import org.geysermc.geyser.session.GeyserSession;
import org.geysermc.mcprotocollib.network.packet.Packet;
import org.geysermc.mcprotocollib.protocol.packet.common.clientbound.ClientboundKeepAlivePacket;
import org.geysermc.mcprotocollib.protocol.packet.common.serverbound.ServerboundKeepAlivePacket;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A forwarded keep alive is answered once: on the client's echo, or at the deadline when the echo is stuck behind a
 * slow link.
 */
public class JavaKeepAliveTranslatorTest {
    private final JavaKeepAliveTranslator translator = new JavaKeepAliveTranslator();
    private final List<Runnable> waitingForClient = new ArrayList<>();
    private final List<Runnable> deadlines = new ArrayList<>();
    private GeyserSession session;
    private GeyserConfig.GameplayConfig gameplay;

    @BeforeEach
    void setUp() {
        session = mock(GeyserSession.class);
        GeyserImpl geyser = mock(GeyserImpl.class);
        GeyserConfig config = mock(GeyserConfig.class);
        gameplay = mock(GeyserConfig.GameplayConfig.class);
        when(session.getGeyser()).thenReturn(geyser);
        when(geyser.config()).thenReturn(config);
        when(config.gameplay()).thenReturn(gameplay);
        when(gameplay.forwardPlayerPing()).thenReturn(true);

        doAnswer(invocation -> waitingForClient.add(invocation.getArgument(1)))
            .when(session).sendNetworkLatencyStackPacket(anyBoolean(), any(Runnable.class));
        doAnswer(invocation -> {
            deadlines.add(invocation.getArgument(0));
            return null;
        }).when(session).scheduleInEventLoop(any(Runnable.class), anyLong(), any(TimeUnit.class));
    }

    @Test
    void anEchoAnswersOnceAndTheDeadlineAddsNothing() {
        translator.translate(session, new ClientboundKeepAlivePacket(41));
        clientAnswers();
        deadlinesPass();

        assertEquals(List.of(41L), answeredIds());
    }

    @Test
    void aStuckEchoIsAnsweredAtTheDeadlineAndTheLateEchoAddsNothing() {
        translator.translate(session, new ClientboundKeepAlivePacket(42));
        deadlinesPass();
        clientAnswers();

        assertEquals(List.of(42L), answeredIds());
    }

    @Test
    void anEchoThatNeverComesIsStillAnswered() {
        translator.translate(session, new ClientboundKeepAlivePacket(43));
        deadlinesPass();

        assertEquals(List.of(43L), answeredIds());
    }

    @Test
    void theDeadlineLeavesRoomUnderTheProxyReadTimeout() {
        translator.translate(session, new ClientboundKeepAlivePacket(44));

        verify(session).scheduleInEventLoop(any(Runnable.class), eq(JavaKeepAliveTranslator.ECHO_DEADLINE_SECONDS), eq(TimeUnit.SECONDS));
        assertTrue(15 + JavaKeepAliveTranslator.ECHO_DEADLINE_SECONDS < 25, "a keep alive every 15 s, answered by the deadline, inside Velocity's 25 s");
    }

    @Test
    void nothingIsForwardedOrAnsweredWithPingForwardingOff() {
        when(gameplay.forwardPlayerPing()).thenReturn(false);

        translator.translate(session, new ClientboundKeepAlivePacket(45));

        verify(session, never()).sendNetworkLatencyStackPacket(anyBoolean(), any(Runnable.class));
        verify(session, never()).scheduleInEventLoop(any(Runnable.class), anyLong(), any(TimeUnit.class));
        verify(session, never()).sendDownstreamPacket(any(Packet.class));
    }

    @Test
    void anEchoAndTheDeadlineRacingAnswerOnce() throws InterruptedException {
        for (int round = 0; round < 2_000; round++) {
            AtomicInteger sent = new AtomicInteger();
            Runnable answer = JavaKeepAliveTranslator.once(sent::incrementAndGet);
            CountDownLatch start = new CountDownLatch(1);
            Thread echo = Thread.ofPlatform().start(() -> awaitThenRun(start, answer));
            Thread deadline = Thread.ofPlatform().start(() -> awaitThenRun(start, answer));
            start.countDown();
            echo.join();
            deadline.join();

            assertEquals(1, sent.get(), "round " + round);
        }
    }

    private static void awaitThenRun(CountDownLatch start, Runnable answer) {
        try {
            start.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        answer.run();
    }

    private void clientAnswers() {
        List<Runnable> answered = List.copyOf(waitingForClient);
        waitingForClient.clear();
        answered.forEach(Runnable::run);
    }

    private void deadlinesPass() {
        List<Runnable> due = List.copyOf(deadlines);
        deadlines.clear();
        due.forEach(Runnable::run);
    }

    private List<Long> answeredIds() {
        ArgumentCaptor<Packet> sent = ArgumentCaptor.forClass(Packet.class);
        verify(session, atLeast(0)).sendDownstreamPacket(sent.capture());
        return sent.getAllValues().stream()
            .map(packet -> ((ServerboundKeepAlivePacket) packet).getPingId())
            .toList();
    }
}
