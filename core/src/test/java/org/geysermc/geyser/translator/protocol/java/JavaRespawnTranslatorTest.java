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
import org.cloudburstmc.protocol.bedrock.data.entity.EntityFlag;
import org.geysermc.geyser.entity.type.player.SessionPlayerEntity;
import org.geysermc.geyser.level.JavaDimension;
import org.geysermc.geyser.registry.java.JavaRegistries;
import org.geysermc.geyser.registry.java.JavaRegistry;
import org.geysermc.geyser.registry.java.JavaRegistryProvider;
import org.geysermc.geyser.session.GeyserSession;
import org.geysermc.geyser.util.ChunkUtils;
import org.geysermc.geyser.util.DimensionUtils;
import org.geysermc.mcprotocollib.network.packet.Packet;
import org.geysermc.mcprotocollib.protocol.data.game.entity.player.GameMode;
import org.geysermc.mcprotocollib.protocol.data.game.entity.player.PlayerSpawnInfo;
import org.geysermc.mcprotocollib.protocol.data.game.entity.player.PlayerState;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundRespawnPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.ServerboundPlayerLoadedPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.player.ServerboundPlayerCommandPacket;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.util.HashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The server keeps a player sprinting through a respawn while the Bedrock client stops; these check the sprint is stopped once the
 * client has died or changed dimension, and only then.
 */
public class JavaRespawnTranslatorTest {
    private static final Key WORLD = Key.key("minecraft", "world");
    private static final Key OTHER_WORLD = Key.key("minecraft", "spawn");

    private final JavaRespawnTranslator translator = new JavaRespawnTranslator();
    private final JavaDimension overworld = new JavaDimension(-64, 384, false, false, 0, false, null);
    private MockedStatic<DimensionUtils> dimensionUtils;
    private MockedStatic<ChunkUtils> chunkUtils;
    private GeyserSession session;
    private SessionPlayerEntity player;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        dimensionUtils = mockStatic(DimensionUtils.class);
        chunkUtils = mockStatic(ChunkUtils.class);

        session = mock(GeyserSession.class);
        player = mock(SessionPlayerEntity.class);
        when(player.javaId()).thenReturn(42);
        when(player.isAlive()).thenReturn(true);
        when(player.getAttributes()).thenReturn(new HashMap<>());
        when(session.getPlayerEntity()).thenReturn(player);

        JavaRegistry<JavaDimension> dimensions = mock(JavaRegistry.class);
        when(dimensions.getOrThrow(0)).thenReturn(overworld);
        JavaRegistryProvider registries = mock(JavaRegistryProvider.class);
        when(registries.registry(JavaRegistries.DIMENSION_TYPE)).thenReturn(dimensions);
        when(session.javaRegistries()).thenReturn(registries);
        when(session.getDimensionType()).thenReturn(overworld);
        when(session.getWorldName()).thenReturn(WORLD);
    }

    @AfterEach
    void tearDown() {
        dimensionUtils.close();
        chunkUtils.close();
    }

    @Test
    void sprintIsStoppedOnceTheClientHasChangedWorld() {
        when(session.isSprinting()).thenReturn(true);

        translator.translate(session, respawnInto(OTHER_WORLD));

        assertLoadedThenStopped();
        verify(session).setSprinting(false);
    }

    @Test
    void sprintOnlyTheServerKnowsOfIsStopped() {
        when(player.getFlag(EntityFlag.SPRINTING)).thenReturn(true);

        translator.translate(session, respawnInto(OTHER_WORLD));

        assertLoadedThenStopped();
    }

    @Test
    void sprintIsStoppedAfterDeathInTheSameWorld() {
        when(session.isSprinting()).thenReturn(true);
        when(player.isAlive()).thenReturn(false);

        translator.translate(session, respawnInto(WORLD));

        assertLoadedThenStopped();
    }

    @Test
    void livingPlayerRespawnedInTheSameWorldKeepsSprinting() {
        when(session.isSprinting()).thenReturn(true);

        translator.translate(session, respawnInto(WORLD));

        assertSame(ServerboundPlayerLoadedPacket.INSTANCE, sentOnly());
        verify(session, never()).setSprinting(anyBoolean());
    }

    @Test
    void walkingPlayerIsSentNoStop() {
        translator.translate(session, respawnInto(OTHER_WORLD));

        assertSame(ServerboundPlayerLoadedPacket.INSTANCE, sentOnly());
    }

    private void assertLoadedThenStopped() {
        List<Packet> sent = sent();
        assertEquals(2, sent.size());
        assertSame(ServerboundPlayerLoadedPacket.INSTANCE, sent.get(0));
        ServerboundPlayerCommandPacket stop = assertInstanceOf(ServerboundPlayerCommandPacket.class, sent.get(1));
        assertEquals(PlayerState.STOP_SPRINTING, stop.getState());
        assertEquals(42, stop.getEntityId());
    }

    private Packet sentOnly() {
        List<Packet> sent = sent();
        assertEquals(1, sent.size());
        return sent.getFirst();
    }

    private List<Packet> sent() {
        ArgumentCaptor<Packet> sent = ArgumentCaptor.forClass(Packet.class);
        verify(session, atLeast(0)).sendDownstreamGamePacket(sent.capture());
        return sent.getAllValues();
    }

    private static ClientboundRespawnPacket respawnInto(Key world) {
        PlayerSpawnInfo spawnInfo = new PlayerSpawnInfo(0, world, 0, GameMode.SURVIVAL, GameMode.SURVIVAL, false, false, null, 0, 63);
        return new ClientboundRespawnPacket(spawnInfo, true, true);
    }
}
