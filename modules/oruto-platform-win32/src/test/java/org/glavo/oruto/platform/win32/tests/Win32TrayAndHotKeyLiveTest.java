package org.glavo.oruto.platform.win32.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.platform.win32.Win32PlatformHost;
import org.glavo.oruto.spi.shortcut.*;
import org.glavo.oruto.spi.tray.*;
import java.util.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/// Temporary desktop registrations with mandatory cleanup.
@NotNullByDefault
class Win32TrayAndHotKeyLiveTest {
    /// Registers an uncommon chord, checks conflict and immediate reuse.
    @Test void registration() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        GlobalShortcutHandle retained;
        try (var host=new Win32PlatformHost()) {
            var keys=Objects.requireNonNull(host.queryCapability(GlobalShortcutCapability.class));
            var request=new GlobalShortcut("test","Test",7,ShortcutKey.F9);
            var key=Objects.requireNonNull(keys.registerShortcut(request,()->{}).join());
            assertTrue(key.isActive());
            assertNull(keys.registerShortcut(request,()->{}).join());
            key.close();
            assertFalse(key.isActive());
            retained=Objects.requireNonNull(keys.registerShortcut(request,()->{}).join());
            var tray=Objects.requireNonNull(host.queryCapability(TrayCapability.class));
            byte[] rgba=new byte[16*16*4];
            Arrays.fill(rgba,(byte)255);
            var image=new TrayIconImage(16,16,rgba);
            try (var icon=tray.createTrayIcon(new TrayIconSpec("test","Oruto test",image,List.of(),null))) {
                if (org.glavo.oruto.platform.win32.internal.Win32EventLoop.interactiveDesktop()) assertTrue(icon.ready().join());
                icon.setTooltip("Updated");
                icon.setMenu(List.of(new TrayMenuItem.Action("test","Test",false,true,()->{})));
                icon.setIcon(image);
            }
        }
        assertFalse(retained.isActive());
    }
}
