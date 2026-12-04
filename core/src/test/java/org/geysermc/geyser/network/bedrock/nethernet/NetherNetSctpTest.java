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
import org.junit.jupiter.api.Test;
import tel.schich.libdatachannel.LibDataChannel;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class NetherNetSctpTest {

    @Test
    void retransmitsOutlastIceConsent() {
        long budget = NetherNetSctp.shortestRetransmitBudgetMs();
        assertTrue(budget > NetherNetSctp.ICE_CONSENT_TIMEOUT_MS,
            "SCTP gives up after " + budget + " ms, before ICE's consent check would");
    }

    @Test
    void backoffIsCappedAsWebRtcCapsIt() {
        assertEquals(3000, NetherNetSctp.MAX_RETRANSMIT_TIMEOUT_MS);
    }

    @Test
    void settingsSurviveTheServerChannelStartingTheNetworkLibrary() throws ReflectiveOperationException {
        NetherNetSctp.apply();
        NetherNetNative.initialize();

        assertSame(NetherNetSctp.SETTINGS, appliedSettings());
    }

    private static Object appliedSettings() throws ReflectiveOperationException {
        Field field = LibDataChannel.class.getDeclaredField("sctpSettings");
        field.setAccessible(true);
        return field.get(null);
    }
}
