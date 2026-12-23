package cloud.oruto.platform.macos.tests;

import org.jetbrains.annotations.*;
import cloud.oruto.spi.surface.*;
import cloud.oruto.base.geometry.*;
import cloud.oruto.platform.macos.internal.*;
import java.lang.foreign.*;
import static java.lang.foreign.ValueLayout.*;
import static cloud.oruto.platform.macos.internal.MacosObjc.*;
import static cloud.oruto.platform.macos.internal.MacosStructs.*;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// LP64 offsets and multi-screen popup placement.
@NotNullByDefault
class MacosPopupAndStructsTest {
    /// Tests nested structure offsets directly.
    @Test void layout() {
        assertEquals(16,POINT.byteSize());
        assertEquals(16,SIZE.byteSize());
        assertEquals(32,RECT.byteSize());
        assertEquals(16,RANGE.byteSize());
        try (var a=Arena.ofConfined()) {
            var rect=box(a,1,2,3,4);
            for (int i=0;i<4;i++) assertEquals(i+1,rect.get(JAVA_DOUBLE,i*8L));
            var span=a.allocate(RANGE);
            span.set(JAVA_LONG,8,42);
            assertEquals(42,span.getAtIndex(JAVA_LONG,1));
        }
    }
    /// Independent horizontal and vertical constraints on a negative-origin screen.
    @Test void flips() {
        var screen=new Rect(-100,0,100,100);
        for (var rule:PopupFlipRule.values()) {
            var anchor=new PopupAnchor(new Rect(85,85,10,10),Point.ZERO,rule);
            var r=MacosPopupPositioner.position(anchor,new Size(20,20),screen,screen);
            assertEquals(rule==PopupFlipRule.FLIP_BOTH || rule==PopupFlipRule.FLIP_HORIZONTAL ? -25 : -20,r.x());
            assertEquals(rule==PopupFlipRule.FLIP_BOTH || rule==PopupFlipRule.FLIP_VERTICAL ? 15 : 0,r.y());
        }
    }
}
