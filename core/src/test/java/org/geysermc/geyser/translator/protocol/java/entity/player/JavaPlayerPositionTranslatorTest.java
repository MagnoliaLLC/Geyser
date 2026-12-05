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

package org.geysermc.geyser.translator.protocol.java.entity.player;

import org.cloudburstmc.math.vector.Vector3d;
import org.cloudburstmc.math.vector.Vector3f;
import org.geysermc.geyser.GeyserImpl;
import org.geysermc.geyser.GeyserLogger;
import org.geysermc.geyser.entity.type.Entity;
import org.geysermc.geyser.entity.type.player.SessionPlayerEntity;
import org.geysermc.geyser.session.GeyserSession;
import org.geysermc.mcprotocollib.network.packet.Packet;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.entity.player.ClientboundPlayerPositionPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.level.ServerboundAcceptTeleportationPacket;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Teleport accepts wait for the client to answer a latency ping; these drive the vehicle path, which accepts at once.
 */
public class JavaPlayerPositionTranslatorTest {
    private final JavaPlayerPositionTranslator translator = new JavaPlayerPositionTranslator();
    private final List<Runnable> waitingForClient = new ArrayList<>();
    private final AtomicInteger reconfigCount = new AtomicInteger();
    private GeyserSession session;

    @BeforeEach
    void setUp() {
        session = mock(GeyserSession.class);
        GeyserImpl geyser = mock(GeyserImpl.class);
        when(geyser.getLogger()).thenReturn(mock(GeyserLogger.class));
        when(session.getGeyser()).thenReturn(geyser);
        when(session.isLoggedIn()).thenReturn(true);

        SessionPlayerEntity player = mock(SessionPlayerEntity.class);
        when(player.getVehicle()).thenReturn(mock(Entity.class));
        when(player.position()).thenReturn(Vector3f.from(1, 64, 1));
        when(session.getPlayerEntity()).thenReturn(player);

        AtomicInteger teleportCount = new AtomicInteger();
        when(session.getTeleportCount()).thenAnswer(invocation -> teleportCount.get());
        doAnswer(invocation -> {
            teleportCount.set(invocation.getArgument(0));
            return null;
        }).when(session).setTeleportCount(anyInt());
        when(session.getReconfigCount()).thenAnswer(invocation -> reconfigCount.get());

        doAnswer(invocation -> waitingForClient.add(invocation.getArgument(1)))
            .when(session).sendNetworkLatencyStackPacket(anyBoolean(), any(Runnable.class));
    }

    @Test
    void eachAnsweredTeleportIsAccepted() {
        translator.translate(session, teleport(7));
        clientAnswers();
        translator.translate(session, teleport(8));
        clientAnswers();

        assertEquals(List.of(7, 8), acceptedIds());
    }

    @Test
    void onlyTheLatestOfWaitingTeleportsIsAccepted() {
        translator.translate(session, teleport(7));
        translator.translate(session, teleport(8));
        translator.translate(session, teleport(9));
        clientAnswers();

        assertEquals(List.of(9), acceptedIds());
    }

    @Test
    void acceptForThePreviousServerIsDropped() {
        translator.translate(session, teleport(7));
        reconfigCount.incrementAndGet();
        clientAnswers();

        verify(session, never()).sendDownstreamGamePacket(any(Packet.class));
    }

    private void clientAnswers() {
        List<Runnable> answered = List.copyOf(waitingForClient);
        waitingForClient.clear();
        answered.forEach(Runnable::run);
    }

    private List<Integer> acceptedIds() {
        ArgumentCaptor<Packet> sent = ArgumentCaptor.forClass(Packet.class);
        verify(session, atLeast(0)).sendDownstreamGamePacket(sent.capture());
        return sent.getAllValues().stream()
            .map(packet -> ((ServerboundAcceptTeleportationPacket) packet).getId())
            .toList();
    }

    private static ClientboundPlayerPositionPacket teleport(int id) {
        return new ClientboundPlayerPositionPacket(id, Vector3d.from(100, 70, 100), Vector3d.ZERO, 0, 0, List.of());
    }
}
