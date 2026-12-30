package org.glavo.oruto.platform.macos.tests;

import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.platform.macos.internal.MacOSWindowPolicy;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Pure AppKit value mappings.
@NotNullByDefault
class MacOSWindowPolicyTest {
    /// Verifies bounds, attention and stylus units.
    @Test void values() {
        assertEquals(10, MacOSWindowPolicy.attention(AttentionUrgency.INFORMATIONAL));
        assertEquals(0, MacOSWindowPolicy.attention(AttentionUrgency.CRITICAL));
        assertEquals(Double.MAX_VALUE, MacOSWindowPolicy.maximum(0));
        var event = MacOSWindowPolicy.tablet(new HostPointerEvent(2, HostPointerKind.PEN, HostPointerAction.MOVE,
                0, 0, 0, 0, 0, 0, 0, 0), true, .42f, 1, -.5, 90);
        assertEquals(HostStylusTool.ERASER, event.stylusTool());
        assertEquals(-Math.PI / 4, event.tiltYRadians(), .0001);
        assertEquals(Math.PI / 2, event.twistRadians(), .0001);
    }
}
