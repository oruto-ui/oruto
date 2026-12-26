package org.glavo.oruto.scene.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.scene.*;
import java.util.ArrayList;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Path encoding, stroke validation and paint values.
@NotNullByDefault
class PathStyleTest {
    /// All five operations survive replay and snapshots are independent.
    @Test
    void verbs() {
        var builder = Path.builder();
        builder.moveTo(1, 2);
        builder.lineTo(3, 4);
        builder.quadTo(-5, 6, 7, 8);
        builder.cubicTo(9, -10, 11, 12, 13, 14);
        builder.closePath();
        builder.closePath();
        var path = builder.build();
        assertEquals(5, path.verbCount());
        assertEquals(Rect.ofLTRB(-5, -10, 13, 14), path.controlBounds());
        var copy = Path.builder();
        path.forEach(copy);
        assertEquals(path, copy.build());
        assertEquals(path.hashCode(), copy.build().hashCode());
        builder.lineTo(0, 0);
        assertEquals(7, builder.build().verbCount());
        assertEquals(5, path.verbCount());
        assertEquals(Rect.ofLTRB(-23, -26, 13, 46),
                path.transformed(Affine.translate(3, 4).multiply(Affine.scale(-2, 3))).controlBounds());
        var implicit = Path.builder();
        implicit.lineTo(1, 1);
        assertEquals(2, implicit.build().verbCount());
        assertEquals(new Rect(0, 0, 1, 1), implicit.build().controlBounds());
        assertThrows(IllegalArgumentException.class, () -> implicit.lineTo(1, Float.NaN));
        assertSame(Path.EMPTY, Path.builder().build());
    }

    /// Control bounds enclose the normalized cubic corner approximations.
    @Test
    void shapes() {
        var rect = new Rect(2, 4, 10, 12);
        var box = Path.builder().addRect(rect).build();
        assertEquals(rect, box.controlBounds());
        assertEquals(5, box.verbCount());
        var rounded = Path.builder().addRoundedRect(RoundedRect.of(2, 4, 10, 12, 30)).build();
        assertEquals(rect, rounded.controlBounds());
        assertEquals(10, rounded.verbCount());
        var circle = Path.builder().addCircle(4, 5, 3).build();
        assertEquals(new Rect(1, 2, 6, 6), circle.controlBounds());
        assertEquals(6, circle.verbCount());
        assertThrows(IllegalArgumentException.class, () -> Path.builder().addCircle(0, 0, -1));
    }

    /// Fluent changes preserve earlier styles and isolate caller-owned patterns.
    @Test
    void strokes() {
        float[] pattern = {1, 0, 4};
        var solid = Stroke.width(2);
        var style = solid.capSquare().joinBevel().dashed(pattern).dashOffset(-2);
        pattern[0] = 6;
        assertFalse(solid.isDashed());
        assertEquals(LineCap.BUTT, solid.cap());
        assertEquals(4, solid.conservativeOutset());
        assertEquals(Math.sqrt(2), style.conservativeOutset(), 1e-6);
        assertEquals(1, style.dashLength(0));
        assertEquals(3, style.dashCount());
        assertEquals(-2, style.dashOffset());
        assertEquals(LineJoin.ROUND, style.joinRound().join());
        assertThrows(IllegalArgumentException.class, () -> Stroke.width(0));
        assertThrows(IllegalArgumentException.class, () -> style.dashed(0, 0));
        assertThrows(IllegalArgumentException.class, () -> style.dashed(-1));
        assertThrows(IllegalArgumentException.class, () -> style.miterLimit(0.99f));
        assertThrows(IllegalArgumentException.class, () -> style.dashOffset(Float.NaN));
    }

    /// Stops allow hard edges and reject reversed offsets.
    @Test
    void gradients() {
        var linear = Gradient.linearOklab(0, 0, 1, 1, Color.BLACK, Color.WHITE);
        assertEquals(GradientInterpolation.OKLAB, linear.interpolation());
        var stops = new ArrayList<>(linear.stops());
        stops.add(new ColorStop(1, Color.BLACK));
        var radial = Gradient.radial(Point.ZERO, 2, stops, GradientSpread.REPEAT, GradientInterpolation.LINEAR_SRGB);
        stops.clear();
        assertEquals(3, radial.stops().size());
        assertThrows(UnsupportedOperationException.class, () -> radial.stops().clear());
        assertThrows(IllegalArgumentException.class, () -> Gradient.linear(Point.ZERO, Point.ZERO,
                linear.stops().reversed(), GradientSpread.CLAMP, GradientInterpolation.SRGB));
        assertThrows(IllegalArgumentException.class, () -> Gradient.radial(1, 2, -1, Color.BLACK, Color.WHITE));
        assertThrows(IllegalArgumentException.class, () -> new ColorStop(Float.NaN, Color.BLACK));
        assertThrows(IllegalArgumentException.class, () -> LayerSpec.opacity(1.1f));
    }

    /// Outer shadows include the shifted footprint while inset shadows stay inside.
    @Test
    void shadows() {
        var box = new Rect(0, 0, 10, 20);
        assertEquals(new Rect(-3, -8, 22, 32), Shadow.outer(3, -2, 1.1f, 2, Color.BLACK).expandBounds(box));
        assertSame(box, Shadow.inset(3, -2, 1, 5, Color.BLACK).expandBounds(box));
        assertThrows(IllegalArgumentException.class, () -> Shadow.outer(0, 0, -1, Color.WHITE));
    }
}
