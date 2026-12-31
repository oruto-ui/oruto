package org.glavo.oruto.platform.win32.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.platform.win32.internal.*;
import org.glavo.oruto.spi.shortcut.*;
import org.glavo.oruto.spi.tray.*;
import java.lang.foreign.*;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static java.lang.foreign.ValueLayout.*;
import static org.junit.jupiter.api.Assertions.*;

/// Portable verification of notification area and virtual key ABIs.
@NotNullByDefault
class Win32TrayAndShortcutMappingTest {
    /// The 128th code unit must remain a terminator.
    @Test void layout() {
        try (var a=Arena.ofConfined()) {
            var icon=a.allocate(8);
            var owner=a.allocate(8);
            var data=Win32TrayLayout.pack(a,owner,7,0x8019,icon,"x".repeat(150));
            boolean wide = ADDRESS.byteSize() == 8;
            assertEquals(wide ? 976 : 956, data.byteSize());
            assertEquals(data.byteSize(), data.get(JAVA_INT, 0));
            assertEquals(owner.address(), data.get(ADDRESS, wide ? 8 : 4).address());
            assertEquals(7, data.get(JAVA_INT, wide ? 16 : 8));
            assertEquals(7, data.get(JAVA_INT, wide ? 20 : 12));
            assertEquals(0x8019, data.get(JAVA_INT, wide ? 24 : 16));
            assertEquals(icon.address(), data.get(ADDRESS, wide ? 32 : 20).address());
            assertEquals("x".repeat(127), data.getString(wide ? 40 : 24, StandardCharsets.UTF_16LE));
            assertEquals(0, data.get(JAVA_SHORT, wide ? 294 : 278));
            var xp = Win32TrayLayout.pack(a, owner, 7, 0x8019, icon, "XP", false);
            assertEquals(wide ? 968 : 952, xp.get(JAVA_INT, 0));
            assertEquals("XP", xp.getString(wide ? 40 : 24, StandardCharsets.UTF_16LE));
        }
    }

    /// Each bit maps independently.
    @Test void keys() {
        for (var key:ShortcutKey.values()) for (int m=0;m<16;m++) {
            var map=Win32ShortcutMapper.map(new GlobalShortcut("test","Test",m,key));
            assertEquals(((m&1)!=0?4:0)|((m&4)!=0?1:0)|(m&10)|0x4000,map.modifiers());
            assertTrue(map.vk()>0 && map.vk()<=226);
        }
        assertEquals(44, Win32ShortcutMapper.virtualKey(ShortcutKey.PRINT_SCREEN));
        assertEquals(123, Win32ShortcutMapper.virtualKey(ShortcutKey.F12));
        assertEquals(135, Win32ShortcutMapper.virtualKey(ShortcutKey.F24));
        assertEquals(0x46, ShortcutKey.PRINT_SCREEN.hidUsageCode());
        assertEquals(0x45, ShortcutKey.F12.hidUsageCode());
        assertEquals(0x73, ShortcutKey.F24.hidUsageCode());
    }

    /// The caller cannot mutate a published image.
    @Test void image() {
        byte[] pixels={1,2,3,4};
        var image=new TrayIconImage(1,1,pixels);
        pixels[0]=5;
        var copy=image.rgba8Pixels();
        copy[1]=5;
        assertArrayEquals(new byte[]{1,2,3,4},image.rgba8Pixels());
        assertThrows(IllegalArgumentException.class,()->new TrayIconImage(Integer.MAX_VALUE,2,pixels));
        assertThrows(IllegalArgumentException.class,()->new GlobalShortcut("x","X",16,ShortcutKey.A));
    }
}
