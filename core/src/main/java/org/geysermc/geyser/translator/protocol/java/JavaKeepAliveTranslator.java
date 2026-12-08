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

import org.geysermc.geyser.session.GeyserSession;
import org.geysermc.geyser.translator.protocol.PacketTranslator;
import org.geysermc.geyser.translator.protocol.Translator;
import org.geysermc.mcprotocollib.protocol.packet.common.clientbound.ClientboundKeepAlivePacket;
import org.geysermc.mcprotocollib.protocol.packet.common.serverbound.ServerboundKeepAlivePacket;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Used to forward the keep alive packet to the client in order to get back a reliable ping.
 * <p>
 * The answer goes to the Java server once the client echoes the ping, or after {@link #ECHO_DEADLINE_SECONDS} if it
 * has not by then, whichever comes first. Everything sent to a client shares one ordered stream, so the ping waits
 * behind whatever is still queued for it: on a slow or lossy link that is longer than the server's keep alive
 * timeout, and a player who is still connected and still sending would be kicked, then kicked again every time the
 * proxy sends them back, as each server switch queues a whole world in front of the next ping. The ping still measures
 * the client's link up to the deadline.
 */
@Translator(packet = ClientboundKeepAlivePacket.class)
public class JavaKeepAliveTranslator extends PacketTranslator<ClientboundKeepAlivePacket> {
    /**
     * How long a forwarded keep alive waits for the client's echo before Geyser answers it itself. A server sends one
     * every 15 seconds and a proxy closes a connection that sent nothing for 25 (Velocity's default read timeout), so
     * answering within 5 seconds keeps every gap between answers under 20.
     */
    static final long ECHO_DEADLINE_SECONDS = 5;

    @Override
    public void translate(GeyserSession session, ClientboundKeepAlivePacket packet) {
        if (!session.getGeyser().config().gameplay().forwardPlayerPing()) {
            return;
        }

        final long javaId = packet.getPingId();
        Runnable answer = once(() -> session.sendDownstreamPacket(new ServerboundKeepAlivePacket(javaId)));
        // ClientboundKeepAlivePacket's are async, hence we won't add additional delay ensuring it's sent in the event loop would add
        session.sendNetworkLatencyStackPacket(false, answer);
        session.scheduleInEventLoop(answer, ECHO_DEADLINE_SECONDS, TimeUnit.SECONDS);
    }

    /**
     * Returns a task that runs {@code action} the first time it is run and does nothing after, from any thread: the
     * client's echo and the deadline may arrive together on different threads, and the server takes one answer.
     */
    static Runnable once(Runnable action) {
        AtomicBoolean answered = new AtomicBoolean();
        return () -> {
            if (answered.compareAndSet(false, true)) {
                action.run();
            }
        };
    }
}
