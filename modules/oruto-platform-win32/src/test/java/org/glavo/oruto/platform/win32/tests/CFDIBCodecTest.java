package org.glavo.oruto.platform.win32.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.platform.win32.internal.CFDIBCodec;
import java.nio.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Packed bitmap orientation, padding and alpha.
@NotNullByDefault
class CfDIBCodecTest {
    /// Two rows with distinct colors.
    static byte[] png() {
        var dib = ByteBuffer.allocate(48).order(ByteOrder.LITTLE_ENDIAN);
        dib.putInt(40).putInt(1).putInt(-2).putShort((short) 1).putShort((short) 32);
        dib.position(40).putInt(0x80123456).putInt(0xffaabbcc);
        return java.util.Objects.requireNonNull(CFDIBCodec.decodeDIBToPNG(dib.array()));
    }

    /// Round trips top-down BI_RGB via bottom-up V5.
    @Test void alpha() {
        var bytes = CFDIBCodec.encodeDIBV5FromPNG(png());
        var dib = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(124, dib.getInt());
        assertEquals(2, dib.getInt(8));
        assertEquals(0xff000000, dib.getInt(52));
        assertEquals(0xffaabbcc, dib.getInt(124));
        assertEquals(0x80123456, dib.getInt(128));
        assertArrayEquals(png(), CFDIBCodec.decodeDIBToPNG(bytes));
    }

    /// BGR padding must never become alpha.
    @Test void paddingAndTruncation() {
        var dib = ByteBuffer.allocate(48).order(ByteOrder.LITTLE_ENDIAN);
        dib.putInt(40).putInt(1).putInt(2).putShort((short) 1).putShort((short) 24);
        dib.position(40).putInt(0x00123456).putInt(0x01aabbcc);
        var bytes = CFDIBCodec.encodeDIBV5FromPNG(CFDIBCodec.decodeDIBToPNG(dib.array()));
        assertEquals(0xff123456, ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(124));
        for (int i = 0; i < 48; i++)
            assertNull(CFDIBCodec.decodeDIBToPNG(java.util.Arrays.copyOf(dib.array(),i)));
        dib.putInt(4,Integer.MAX_VALUE);
        assertNull(CFDIBCodec.decodeDIBToPNG(dib.array()));
    }
}
