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

import net.kyori.adventure.key.Key;
import org.geysermc.geyser.level.JavaDimension;
import org.geysermc.geyser.registry.java.JavaRegistries;
import org.geysermc.geyser.registry.java.JavaRegistry;
import org.geysermc.geyser.registry.java.JavaRegistryProvider;
import org.geysermc.geyser.session.GeyserSession;
import org.geysermc.geyser.util.ChunkUtils;
import org.geysermc.geyser.util.DimensionUtils;
import org.geysermc.mcprotocollib.protocol.data.game.entity.player.GameMode;
import org.geysermc.mcprotocollib.protocol.data.game.entity.player.PlayerSpawnInfo;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundLoginPacket;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.Set;

import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A server switch hands the player to a server whose player is not sprinting.
 */
public class JavaLoginTranslatorTest {

    @Test
    @SuppressWarnings("unchecked")
    void serverSwitchForgetsTheLastServersSprint() {
        try (MockedStatic<DimensionUtils> dimensionUtils = mockStatic(DimensionUtils.class);
             MockedStatic<ChunkUtils> chunkUtils = mockStatic(ChunkUtils.class)) {
            GeyserSession session = mock(GeyserSession.class, RETURNS_DEEP_STUBS);
            JavaDimension overworld = new JavaDimension(-64, 384, false, false, 0, false, null);
            JavaRegistry<JavaDimension> dimensions = mock(JavaRegistry.class);
            when(dimensions.getOrThrow(0)).thenReturn(overworld);
            JavaRegistryProvider registries = mock(JavaRegistryProvider.class);
            when(registries.registry(JavaRegistries.DIMENSION_TYPE)).thenReturn(dimensions);
            when(session.javaRegistries()).thenReturn(registries);
            when(session.isSpawned()).thenReturn(true);
            when(session.isSentSpawnPacket()).thenReturn(true);
            when(session.isSprinting()).thenReturn(true);
            when(session.getNetwork().registeredChannels()).thenReturn(Set.of());

            new JavaLoginTranslator().translate(session, login());

            verify(session).setSprinting(false);
        }
    }

    private static ClientboundLoginPacket login() {
        Key world = Key.key("minecraft", "world");
        PlayerSpawnInfo spawnInfo = new PlayerSpawnInfo(0, world, GameMode.SURVIVAL, GameMode.SURVIVAL, false, null, 0, 63);
        return new ClientboundLoginPacket(7, false, new Key[] {world}, 20, 10, 10, false, true, false, spawnInfo, false, false);
    }
}
