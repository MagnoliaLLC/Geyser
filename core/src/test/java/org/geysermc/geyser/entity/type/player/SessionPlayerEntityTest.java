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

package org.geysermc.geyser.entity.type.player;

import org.cloudburstmc.protocol.bedrock.data.AttributeData;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.UpdateAttributesPacket;
import org.geysermc.geyser.GeyserImpl;
import org.geysermc.geyser.entity.attribute.GeyserAttributeType;
import org.geysermc.geyser.scoreboard.network.util.GeyserMockContext;
import org.geysermc.geyser.session.GeyserSession;
import org.geysermc.geyser.session.cache.EntityCache;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.geysermc.geyser.scoreboard.network.util.GeyserMockContext.mockContext;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The client forgets its attributes when it respawns or changes dimension; the resend must leave it with a movement speed.
 */
public class SessionPlayerEntityTest {
    private static final String MOVEMENT = "minecraft:movement";

    @Test
    void resendCarriesJavasDefaultMovementSpeedTheServerNeverSent() {
        mockContext(context -> {
            GeyserSession session = session(context);
            SessionPlayerEntity player = new SessionPlayerEntity(session);

            player.resendAttributes();

            assertEquals(List.of(0.1f), movementValues(session));
        });
    }

    @Test
    void resendKeepsTheMovementSpeedTheServerSent() {
        mockContext(context -> {
            GeyserSession session = session(context);
            SessionPlayerEntity player = new SessionPlayerEntity(session);
            player.getAttributes().put(GeyserAttributeType.MOVEMENT_SPEED, GeyserAttributeType.MOVEMENT_SPEED.getAttribute(0.13f));

            player.resendAttributes();

            assertEquals(List.of(0.13f), movementValues(session));
        });
    }

    private static GeyserSession session(GeyserMockContext context) {
        GeyserSession session = context.mock(GeyserSession.class);
        when(session.getGeyser()).thenReturn(context.mockOrSpy(GeyserImpl.class));
        when(session.getEntityCache()).thenReturn(context.mock(EntityCache.class));
        return session;
    }

    private static List<Float> movementValues(GeyserSession session) {
        ArgumentCaptor<BedrockPacket> sent = ArgumentCaptor.forClass(BedrockPacket.class);
        verify(session).sendUpstreamPacket(sent.capture());
        UpdateAttributesPacket packet = assertInstanceOf(UpdateAttributesPacket.class, sent.getValue());
        return packet.getAttributes().stream()
            .filter(attribute -> attribute.getName().equals(MOVEMENT))
            .map(AttributeData::getValue)
            .toList();
    }
}
