/*
 * Copyright (c) 2019-2022 GeyserMC. http://geysermc.org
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

import org.cloudburstmc.math.vector.Vector3f;
import org.cloudburstmc.protocol.bedrock.data.entity.EntityFlag;
import org.cloudburstmc.protocol.bedrock.packet.SetPlayerGameTypePacket;
import org.geysermc.geyser.entity.attribute.GeyserAttributeType;
import org.geysermc.geyser.entity.type.player.SessionPlayerEntity;
import org.geysermc.geyser.level.JavaDimension;
import org.geysermc.geyser.session.GeyserSession;
import org.geysermc.geyser.registry.java.JavaRegistries;
import org.geysermc.geyser.translator.protocol.PacketTranslator;
import org.geysermc.geyser.translator.protocol.Translator;
import org.geysermc.geyser.util.ChunkUtils;
import org.geysermc.geyser.util.DimensionUtils;
import org.geysermc.geyser.util.EntityUtils;
import org.geysermc.mcprotocollib.protocol.data.game.entity.player.PlayerSpawnInfo;
import org.geysermc.mcprotocollib.protocol.data.game.entity.player.PlayerState;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundRespawnPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.ServerboundPlayerLoadedPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.player.ServerboundPlayerCommandPacket;

@Translator(packet = ClientboundRespawnPacket.class)
public class JavaRespawnTranslator extends PacketTranslator<ClientboundRespawnPacket> {

    @Override
    public void translate(GeyserSession session, ClientboundRespawnPacket packet) {
        SessionPlayerEntity entity = session.getPlayerEntity();
        PlayerSpawnInfo spawnInfo = packet.getCommonPlayerSpawnInfo();

        // Read before the metadata and health are reset: the flag is the server's own view of the sprint
        boolean sprinting = session.isSprinting() || entity.getFlag(EntityFlag.SPRINTING);
        boolean died = !entity.isAlive();

        if (!packet.isKeepMetadata()) {
            entity.resetMetadata();
        }

        if (!packet.isKeepAttributeModifiers()) {
            entity.resetAttributes();
        }

        session.setSpawned(false);
        entity.setMotion(Vector3f.ZERO);
        entity.setLastTickEndVelocity(Vector3f.ZERO);

        entity.setHealth(entity.getMaxHealth());
        entity.getAttributes().put(GeyserAttributeType.HEALTH, entity.createHealthAttribute());

        session.setInventoryHolder(null);
        session.setClosingInventory(false);

        entity.setLastDeathPosition(spawnInfo.getLastDeathPos());
        entity.updateBedrockMetadata();

        SetPlayerGameTypePacket playerGameTypePacket = new SetPlayerGameTypePacket();
        playerGameTypePacket.setGamemode(EntityUtils.toBedrockGamemode(spawnInfo.getGameMode()).ordinal());
        session.sendUpstreamPacket(playerGameTypePacket);
        session.setGameMode(spawnInfo.getGameMode());

        if (session.isRaining()) {
            session.updateRain(0);
        }

        if (session.isThunder()) {
            session.updateThunder(0);
        }

        JavaDimension newDimension = JavaRegistries.DIMENSION_TYPE.getOrThrow(session.javaRegistries(), spawnInfo.getDimension());
        boolean changedWorld = session.getDimensionType() != newDimension || !spawnInfo.getWorldName().equals(session.getWorldName());
        if (changedWorld) {
            // Switching to a new world (based off the world name change or new dimension); send a fake dimension change
            if (session.getDimensionType().bedrockId() == newDimension.bedrockId()) {
                int fakeDim = DimensionUtils.getTemporaryDimension(session.getDimensionType().bedrockId(), newDimension.bedrockId());
                DimensionUtils.fastSwitchDimension(session, fakeDim);
            }
            session.setWorldName(spawnInfo.getWorldName());
            session.resetTimeParameters();
            DimensionUtils.switchDimension(session, newDimension);

            ChunkUtils.loadDimension(session);
        }

        session.sendDownstreamGamePacket(ServerboundPlayerLoadedPacket.INSTANCE);

        if (sprinting && (died || changedWorld)) {
            stopSprinting(session, entity);
        }
    }

    /**
     * Stops the sprint the server carries through a respawn. The Bedrock client is no longer sprinting once it has died or changed
     * dimension, but the server keeps the player sprinting (Paper reuses the player on a respawn), and it drops a stop that arrives
     * before the client has loaded. The sprint's speed modifier then stays in the movement speed the client is sent, so the player
     * walks at sprint speed with a sprinting FOV until they sprint again; and while Geyser still thinks they sprint, a new sprint is
     * never forwarded. Sent after {@link ServerboundPlayerLoadedPacket}, as the server ignores sprint commands until then.
     * Fixes https://github.com/GeyserMC/Geyser/issues/6800 and https://github.com/GeyserMC/Geyser/issues/6903
     */
    private static void stopSprinting(GeyserSession session, SessionPlayerEntity entity) {
        session.setSprinting(false);
        session.sendDownstreamGamePacket(new ServerboundPlayerCommandPacket(entity.javaId(), PlayerState.STOP_SPRINTING));
    }
}
