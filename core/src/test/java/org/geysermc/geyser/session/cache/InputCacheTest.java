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

import org.geysermc.geyser.session.GeyserSession;
import org.geysermc.mcprotocollib.network.packet.Packet;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.level.ServerboundPlayerInputPacket;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class InputCacheTest {
    @Test
    void sendWhileSneakingWrapsTheActionInSneakingInput() {
        GeyserSession session = mock(GeyserSession.class);
        InputCache inputCache = new InputCache(session);
        Packet action = mock(Packet.class);

        inputCache.sendWhileSneaking(() -> session.sendDownstreamGamePacket(action));

        ArgumentCaptor<Packet> sent = ArgumentCaptor.forClass(Packet.class);
        verify(session, times(3)).sendDownstreamGamePacket(sent.capture());
        List<Packet> packets = sent.getAllValues();

        ServerboundPlayerInputPacket sneaking = assertInstanceOf(ServerboundPlayerInputPacket.class, packets.get(0));
        assertTrue(sneaking.isShift());
        assertSame(action, packets.get(1));
        ServerboundPlayerInputPacket restored = assertInstanceOf(ServerboundPlayerInputPacket.class, packets.get(2));
        assertFalse(restored.isShift());
        assertEquals(sneaking.withShift(false), restored);
    }
}
