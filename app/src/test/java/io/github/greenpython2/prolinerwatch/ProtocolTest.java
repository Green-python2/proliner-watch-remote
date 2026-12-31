package io.github.greenpython2.prolinerwatch;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ProtocolTest {
    @Test public void shortCommandBytes() {
        byte[][] expected = {{0x30, 0x20, 0}, {0x32, 0x20, 0}, {0x33, 0x20, 0}, {0x35, 0x20, 0}};
        for (int i = 0; i < 4; i++) {
            assertArrayEquals(expected[i], Protocol.command(Protocol.shortCommand(i)));
        }
    }

    @Test public void holdCommandBytes() {
        assertArrayEquals(new byte[]{0x31, 0x20, 0}, Protocol.command(Protocol.holdCommand(0)));
        assertEquals(Protocol.NONE, Protocol.holdCommand(1));
        assertArrayEquals(new byte[]{0x34, 0x20, 0}, Protocol.command(Protocol.holdCommand(2)));
        assertArrayEquals(new byte[]{0x36, 0x20, 0}, Protocol.command(Protocol.holdCommand(3)));
    }

    @Test public void replyBytes() {
        assertArrayEquals(new byte[]{0x33, 0x32, 0x40, 0x37, 0x20, 0}, Protocol.reply(0, "7"));
        assertArrayEquals(new byte[]{0x33, 0x34, 0x40, 0x37, 0x20, 0}, Protocol.reply(2, "7"));
    }

    @Test(expected = IllegalArgumentException.class) public void noneIsNeverSent() {
        Protocol.command(Protocol.NONE);
    }
}
