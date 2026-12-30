package org.glavo.oruto.platform.win32.tests;

import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.win32.internal.Win32WindowPolicy;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.host.WindowRole;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies pure-Java Win32 window style bitmask mapping for Slice 111C roles.
@NotNullByDefault
final class Win32WindowRoleStyleTest {
    private static final int WS_EX_TOOLWINDOW = 0x00000080;
    private static final int WS_MINIMIZEBOX = 0x00020000;
    private static final int WS_MAXIMIZEBOX = 0x00010000;
    private static final int WS_THICKFRAME = 0x00040000;
    private static final int WS_CLIPCHILDREN = 0x02000000;

    @Test
    void utilityRoleSetsToolWindowExtendedStyle() {
        var desc = new WindowDescriptor("Palette", new Size(200, 300), true, true)
                .withRole(WindowRole.UTILITY);
        assertEquals(WS_EX_TOOLWINDOW, Win32WindowPolicy.extendedWindowStyle(desc) & WS_EX_TOOLWINDOW);
        assertNotEquals(0, Win32WindowPolicy.windowStyle(desc) & WS_CLIPCHILDREN);
    }

    @Test
    void dialogRoleOmitsMinAndMaxBoxesWhileKeepingResizeFrame() {
        var resizableDialog = new WindowDescriptor("Settings", new Size(400, 300), true, true)
                .withRole(WindowRole.DIALOG);
        int style = Win32WindowPolicy.windowStyle(resizableDialog);
        assertEquals(0, style & WS_MINIMIZEBOX);
        assertEquals(0, style & WS_MAXIMIZEBOX);
        assertNotEquals(0, style & WS_THICKFRAME);
        assertEquals(0, Win32WindowPolicy.extendedWindowStyle(resizableDialog) & WS_EX_TOOLWINDOW);

        var fixedDialog = resizableDialog.withModality(org.glavo.oruto.spi.host.WindowModality.WINDOW_MODAL);
        assertEquals(0, Win32WindowPolicy.extendedWindowStyle(fixedDialog) & WS_EX_TOOLWINDOW);
    }

    @Test
    void normalWindowRetainsStandardStyles() {
        var normal = new WindowDescriptor("Main", new Size(800, 600), true, true);
        int style = Win32WindowPolicy.windowStyle(normal);
        assertNotEquals(0, style & WS_MINIMIZEBOX);
        assertNotEquals(0, style & WS_MAXIMIZEBOX);
        assertNotEquals(0, style & WS_THICKFRAME);
        assertEquals(0, Win32WindowPolicy.extendedWindowStyle(normal));
    }
}
