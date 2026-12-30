package org.glavo.oruto.platform.xdg.tests;

import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.platform.xdg.internal.XDGWindowPolicy;
import org.glavo.oruto.spi.host.WindowRole;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies X11 window-type atom mapping and Wayland {@code xdg-dialog-v1} graceful fallback logic.
@NotNullByDefault
final class XDGWindowModalityPolicyTest {
    @Test
    void x11WindowTypeAtomMatchesWindowRole() {
        assertEquals("_NET_WM_WINDOW_TYPE_NORMAL", XDGWindowPolicy.x11WindowTypeAtom(WindowRole.NORMAL));
        assertEquals("_NET_WM_WINDOW_TYPE_DIALOG", XDGWindowPolicy.x11WindowTypeAtom(WindowRole.DIALOG));
        assertEquals("_NET_WM_WINDOW_TYPE_UTILITY", XDGWindowPolicy.x11WindowTypeAtom(WindowRole.UTILITY));
    }

    @Test
    void waylandModalDialogProtocolFallsBackGracefullyWhenAbsent() {
        assertEquals("xdg_wm_dialog_v1", XDGWindowPolicy.XDG_DIALOG_GLOBAL);
        assertFalse(XDGWindowPolicy.supportsWaylandModalDialog(false, true));
        assertFalse(XDGWindowPolicy.supportsWaylandModalDialog(true, false));
        assertTrue(XDGWindowPolicy.supportsWaylandModalDialog(true, true));
    }
}
