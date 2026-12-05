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

package org.geysermc.geyser.network.bedrock.nethernet;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.embedded.EmbeddedChannel;
import org.cloudburstmc.protocol.bedrock.netty.BedrockPacketWrapper;
import org.cloudburstmc.protocol.bedrock.netty.codec.batch.BedrockBatchEncoder;
import org.cloudburstmc.protocol.bedrock.netty.codec.packet.BedrockPacketCodec;
import org.geysermc.geyser.GeyserImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;

/**
 * Builds the real NetherNet pipeline on an embedded channel and writes encoded packets in just above the batch encoder.
 */
public class NetherNetChannelInitialiserTest {
    private NetherNetChannelInitialiser initialiser;
    private EmbeddedChannel channel;

    @BeforeEach
    void setUp() {
        initialiser = new NetherNetChannelInitialiser(mock(GeyserImpl.class));
        channel = new EmbeddedChannel(initialiser);
    }

    @AfterEach
    void tearDown() {
        channel.finishAndReleaseAll();
        initialiser.getEventLoopGroup().shutdownGracefully();
    }

    @Test
    void keepsTheBatchEncoder() {
        assertNotNull(channel.pipeline().get(BedrockBatchEncoder.NAME));
    }

    @Test
    void packetsWrittenBetweenFlushesShareOneMessage() {
        ChannelHandlerContext aboveBatchEncoder = channel.pipeline().context(BedrockPacketCodec.NAME);
        for (int marker = 1; marker <= 3; marker++) {
            aboveBatchEncoder.write(encodedPacket(marker));
        }
        aboveBatchEncoder.flush();

        ByteBuf message = channel.readOutbound();
        assertNotNull(message, "the flush sent nothing");
        try {
            // Each packet behind its VarInt length, as BedrockBatchDecoder reads a batch
            assertEquals("020101020202020303", ByteBufUtil.hexDump(message));
        } finally {
            message.release();
        }
        assertNull(channel.readOutbound(), "the three packets went out as more than one message");
    }

    private static BedrockPacketWrapper encodedPacket(int marker) {
        ByteBuf body = Unpooled.buffer(2).writeByte(marker).writeByte(marker);
        return BedrockPacketWrapper.create(0, 0, 0, null, body);
    }
}
