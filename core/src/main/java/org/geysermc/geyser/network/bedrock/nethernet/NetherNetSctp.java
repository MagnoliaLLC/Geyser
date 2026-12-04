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

import org.cloudburstmc.netty.channel.nethernet.NetherNetNative;
import tel.schich.libdatachannel.LibDataChannel;
import tel.schich.libdatachannel.SctpSettings;

/**
 * The SCTP settings every NetherNet data channel runs on.
 * <p>
 * libdatachannel gives an association up when its retransmission timer expires a sixth time in a row with nothing
 * acknowledged, the timer doubling from at least 400 ms up to ten seconds, so 22 seconds or more in which no
 * acknowledgement reached Geyser ended the session as "Bedrock client timed out", which the client shows as
 * Terracotta. A link that came back was also left waiting up to ten seconds for the next retransmission, with every
 * new packet held behind it. Google's WebRTC, whose 400 ms minimum the client and BDS share, never gives an
 * association up for retransmissions and caps the doubling at three seconds: it leaves a dead link to ICE, whose
 * consent check gives up after thirty seconds without an answer. These settings cap the doubling at three seconds as WebRTC does, and retransmit for
 * longer than ICE's consent check lasts, so a stall on the player's link is retried within three seconds of it
 * clearing and ICE is what decides a link is dead. {@code -DGeyser.NetherNetSctpPatience=false} keeps the network
 * library's own settings.
 */
public final class NetherNetSctp {
    /**
     * The network library's own minimum: the client holds a SACK up to 200 ms, so a lower one retransmits data whose
     * SACK is still on its way.
     */
    static final int MIN_RETRANSMIT_TIMEOUT_MS = 400;
    /**
     * WebRTC's cap on the retransmission timer's backoff, so a link that recovers is retried within three seconds.
     */
    static final int MAX_RETRANSMIT_TIMEOUT_MS = 3000;
    /**
     * Enough that retransmitting at the minimum timeout, the shortest way through them, outlasts ICE's consent check.
     */
    static final int MAX_RETRANSMIT_ATTEMPTS = 20;
    /**
     * RFC 7675's consent expiry, after which libjuice reports the link lost.
     */
    static final long ICE_CONSENT_TIMEOUT_MS = 30_000;

    static final SctpSettings SETTINGS = SctpSettings.builder()
        .minRetransmitTimeoutMs(MIN_RETRANSMIT_TIMEOUT_MS)
        .maxRetransmitTimeoutMs(MAX_RETRANSMIT_TIMEOUT_MS)
        .maxRetransmitAttempts(MAX_RETRANSMIT_ATTEMPTS)
        .build();

    private static final boolean PATIENT = Boolean.parseBoolean(System.getProperty("Geyser.NetherNetSctpPatience", "true"));

    private NetherNetSctp() {
    }

    /**
     * Applies these settings before any peer exists. The network library sets its own once, on first use, and each
     * setting replaces the last whole, so it is started first: the server channel's own start then finds it done.
     *
     * @throws LinkageError if the native library is not available
     */
    public static void apply() {
        NetherNetNative.initialize();
        if (PATIENT) {
            LibDataChannel.setSctpSettings(SETTINGS);
        }
    }

    /**
     * Returns how long an association retransmits before it is given up when every timer starts at the minimum, the
     * shortest it can take.
     */
    static long shortestRetransmitBudgetMs() {
        long budget = 0;
        long timeout = MIN_RETRANSMIT_TIMEOUT_MS;
        for (int attempt = 0; attempt <= MAX_RETRANSMIT_ATTEMPTS; attempt++) {
            budget += timeout;
            timeout = Math.min(timeout * 2, MAX_RETRANSMIT_TIMEOUT_MS);
        }
        return budget;
    }
}
