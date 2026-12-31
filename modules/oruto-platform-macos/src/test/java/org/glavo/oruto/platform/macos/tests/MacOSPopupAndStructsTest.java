package org.glavo.oruto.platform.macos.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.platform.macos.internal.*;
import java.lang.foreign.*;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.macos.internal.MacOSObjc.*;
import static org.glavo.oruto.platform.macos.internal.MacOSStructs.*;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// LP64 offsets and multi-screen popup placement.
@NotNullByDefault
class MacOSPopupAndStructsTest {
    /// Tests CGRect packing used by AppKit frame calls.
    @Test void layout() {
        try (var a=Arena.ofConfined()) {
            var rect=box(a,-10,20,300,400);
            assertEquals(-10.0,rect.get(JAVA_DOUBLE,0));
            assertEquals(20.0,rect.get(JAVA_DOUBLE,8));
            assertEquals(300.0,rect.get(JAVA_DOUBLE,16));
            assertEquals(400.0,rect.get(JAVA_DOUBLE,24));
        }
    }
    /// Independent horizontal and vertical constraints on a negative-origin screen.
    @Test void flips() {
        var screen=new Rect(-100,0,100,100);
        for (var rule:PopupFlipRule.values()) {
            var anchor=new PopupAnchor(new Rect(85,85,10,10),Point.ZERO,rule);
            var r = PopupPositioner.position(anchor, new Size(20, 20), screen, screen, true);
            assertEquals(rule==PopupFlipRule.FLIP_BOTH || rule==PopupFlipRule.FLIP_HORIZONTAL ? -25 : -20,r.x());
            assertEquals(rule==PopupFlipRule.FLIP_BOTH || rule==PopupFlipRule.FLIP_VERTICAL ? 15 : 0,r.y());
        }
    }
}
