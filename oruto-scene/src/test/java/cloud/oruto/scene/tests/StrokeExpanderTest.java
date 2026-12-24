package cloud.oruto.scene.tests;

import cloud.oruto.base.geometry.Rect;
import cloud.oruto.scene.LineCap;
import cloud.oruto.scene.LineJoin;
import cloud.oruto.scene.Path;
import cloud.oruto.scene.Stroke;
import cloud.oruto.scene.geometry.StrokeExpander;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Stroke geometry under degenerate and dashed inputs.
@NotNullByDefault
class StrokeExpanderTest {
    /// Finite vertices are enforced by the receiving path builder.
    private static Path expand(Path p, Stroke s) {
        var out = Path.builder();
        StrokeExpander.expand(p, s, 0.01f, out);
        var path = out.build();
        float reach = s.conservativeOutset();
        var limit = p.controlBounds().outset(reach, reach);
        var box = path.controlBounds();
        assertTrue(path.isEmpty() || box.intersect(limit).equals(box));
        return path;
    }

    /// Covers each cap, join, dash phase and closing seam.
    @Test
    void joins() {
        var b = Path.builder();
        b.lineTo(10, 0);
        b.lineTo(2, 6);
        var open = b.build();
        b.closePath();
        var closed = b.build();
        for (var cap : LineCap.values()) {
            for (var join : LineJoin.values()) {
                var s = Stroke.width(2).cap(cap).join(join);
                assertFalse(expand(open, s).isEmpty());
                assertFalse(expand(closed, s).isEmpty());
                var dash = s.dashed(3, 1, 2);
                assertEquals(expand(closed, dash.dashOffset(-1)), expand(closed, dash.dashOffset(11)));
            }
        }
        assertEquals(expand(open, Stroke.width(2).joinBevel()), expand(open, Stroke.width(2).miterLimit(1)));
        assertNotEquals(expand(open, Stroke.width(2).joinBevel()), expand(open, Stroke.width(2)));
    }

    /// Isolated points produce only round or square caps.
    @Test
    void points() {
        var b = Path.builder();
        b.moveTo(3, 3);
        b.lineTo(3, 3);
        b.closePath();
        assertTrue(expand(b.build(), Stroke.width(2)).isEmpty());
        assertEquals(new Rect(2, 2, 2, 2), expand(b.build(), Stroke.width(2).capSquare()).controlBounds());
        assertTrue(expand(b.build(), Stroke.width(2).capRound()).verbCount() > 10);
    }

    /// Zero-length leading dash segments do not stall or skip when dash offset is zero.
    @Test
    void zeroLeadingDash() {
        var b = Path.builder();
        b.moveTo(0, 0);
        b.lineTo(40, 0);
        var expanded = expand(b.build(), Stroke.width(2).dashed(0f, 20f));
        assertTrue(expanded.isEmpty());
    }
}
