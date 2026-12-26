package org.glavo.oruto.output.spout.tests;

import org.jetbrains.annotations.*;
import java.lang.foreign.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.glavo.oruto.output.spout.internal.Spout2Protocol.*;

/// Wire tests independent of OS handles.
@NotNullByDefault
class Spout2ProtocolTest {
    /// Pins every field including the trailing partner id.
    @Test void layout() {
        byte[] bytes = new byte[280];
        var data = MemorySegment.ofArray(bytes);
        var info = new SharedTextureInfo(0x1234, 1, 2, 87, 4, "Demo", 6);
        writeSharedTextureInfo(data, info);
        assertEquals(info, readSharedTextureInfo(data));
        assertArrayEquals(new int[]{52,18,1,2,87,4,68,0,0,6},
                new int[]{bytes[0],bytes[1],bytes[4],bytes[8],bytes[12],bytes[16],bytes[20],bytes[24],bytes[275],bytes[276]});
        writeSharedTextureInfo(data, new SharedTextureInfo(0,1,1,28,0,"x".repeat(300),0));
        assertEquals("x".repeat(255), readSharedTextureInfo(data).description());
        assertEquals(0, bytes[275]);
    }

    /// Sparse tables preserve order and reject overflow.
    @Test void names() {
        var data = MemorySegment.ofArray(new byte[512]);
        assertTrue(registerSender(data, "A"));
        assertTrue(registerSender(data, "B"));
        assertFalse(registerSender(data, "C"));
        assertTrue(unregisterSender(data, "A"));
        assertTrue(registerSender(data, "B"));
        assertTrue(registerSender(data, "C"));
        assertEquals(List.of("C","B"), listSenders(data));
        writeActiveSender(data, "A");
        assertEquals("A", readActiveSender(data));
        writeActiveSender(data, null);
        assertNull(readActiveSender(data));
        for (var name : List.of("", " ", "a/b", "a\\b", "a\0b", "X".repeat(244), "X".repeat(256)))
            assertThrows(IllegalArgumentException.class, () -> validateSenderName(name));
    }
}
