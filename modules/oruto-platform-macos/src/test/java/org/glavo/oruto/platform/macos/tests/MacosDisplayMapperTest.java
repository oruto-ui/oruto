package org.glavo.oruto.platform.macos.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.platform.macos.internal.MacosDisplayMapper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Screens on each side of the primary and Retina placement.
@NotNullByDefault
class MacosDisplayMapperTest {
    /// Off-screen origins remain signed.
    @Test void desktop() {
        var mapper = new MacosDisplayMapper(900);
        for (int x : new int[]{-1200,0,1200}) for (int y : new int[]{-900,0,900}) {
            var frame = new Rect(x,y,1200,900);
            assertEquals(new Rect(x,-y,1200,900),mapper.flip(frame));
            assertEquals(frame,mapper.flip(mapper.flip(frame)));
            assertEquals(new IntRect(x*2,-y*2,2400,1800),mapper.physical(frame,2));
        }
        assertEquals(new Rect(10,730,200,150),mapper.flip(new Rect(10,20,200,150)));
    }
}
