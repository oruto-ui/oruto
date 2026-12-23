package cloud.oruto.render.cpu.tests;

import cloud.oruto.base.color.ColorSpace;
import cloud.oruto.base.geometry.Affine;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.image.*;
import cloud.oruto.render.cpu.internal.strips.*;
import cloud.oruto.scene.FillRule;
import cloud.oruto.scene.Path;
import cloud.oruto.scene.Stroke;
import cloud.oruto.scene.geometry.PathFlattener;
import cloud.oruto.scene.geometry.StrokeExpander;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static org.junit.jupiter.api.Assertions.*;

/// Numerical checks of signed coverage, winding and clip backdrops.
@NotNullByDefault
class SparseStripsTest {
    /// Renders the path into a unit coverage grid.
    private static float[] draw(Path p, Affine matrix, FillRule rule) {
        var lines = new LineBuffer();
        lines.reset(0, 0, 100, 100);
        PathFlattener.flatten(p, matrix, 0.01f, true, lines);
        var strips = new StripRasterizer();
        strips.append(lines, rule);
        float[] mask = new float[10000];
        strips.copy(0, strips.size(), 0, 0, 100, 100, mask);
        return mask;
    }

    /// Integrates raster coverage.
    private static double area(float[] mask) {
        double sum = 0;
        for (float value : mask) sum += value;
        return sum;
    }

    /// Compares axis-aligned and rotated areas with analytic geometry.
    @Test
    void areas() {
        var rect = Path.builder().addRect(new Rect(10.25f, 10.5f, 20.5f, 15.25f)).build();
        assertEquals(20.5*15.25, area(draw(rect, Affine.IDENTITY, FillRule.NON_ZERO)), 0.05);
        var rot = Affine.translate(40, 5).multiply(Affine.rotate((float) Math.toRadians(37)));
        assertEquals(20.5*15.25, area(draw(rect, rot, FillRule.NON_ZERO)), 1.5);
        var left = Path.builder().addRect(new Rect(-20, 0, 40, 60)).build();
        var mask = draw(left, Affine.IDENTITY, FillRule.NON_ZERO);
        assertEquals(1200, area(mask));
        assertEquals(1, mask[0]);
        var circle = Path.builder().addCircle(50, 50, 40).build();
        assertEquals(Math.PI * 1600, area(draw(circle, Affine.IDENTITY, FillRule.NON_ZERO)), 25);
    }

    /// Both winding rules distinguish holes and opposite contours.
    @Test
    void rings() {
        var b = Path.builder().addCircle(50, 50, 40);
        var inner = Path.builder().addCircle(50, 50, 20).build();
        inner.forEach(b);
        assertEquals(0, draw(b.build(), Affine.IDENTITY, FillRule.EVEN_ODD)[5050]);
        assertEquals(1, draw(b.build(), Affine.IDENTITY, FillRule.NON_ZERO)[5050]);
        b = Path.builder().addCircle(50, 50, 40);
        inner.transformed(new Affine(-1, 0, 100, 0, 1, 0)).forEach(b);
        assertEquals(0, draw(b.build(), Affine.IDENTITY, FillRule.NON_ZERO)[5050]);
    }

    /// Rasterizes a stroke outline.
    private static float[] stroke(Path p, Stroke style) {
        var out = Path.builder();
        StrokeExpander.expand(p, style, 0.01f, out);
        return draw(out.build(), Affine.IDENTITY, FillRule.NON_ZERO);
    }

    /// Checks stroke areas and round-trips the ring through the PNG codec.
    @Test
    void strokes() {
        var b = Path.builder();
        b.moveTo(10, 20);
        b.lineTo(90, 20);
        assertEquals(320, area(stroke(b.build(), Stroke.width(4))), 0.1);
        assertEquals(160, area(stroke(b.build(), Stroke.width(4).dashed(5, 5))), 0.1);
        b.lineTo(90, 70);
        assertEquals(520, area(stroke(b.build(), Stroke.width(4))), 0.1);
        var mask = stroke(Path.builder().addCircle(50, 50, 30).build(), Stroke.width(4));
        assertEquals(240 * Math.PI, area(mask), 3);
        for (int i = 0; i < 10000; i++) assertEquals(mask[i], mask[9999-i], 0.01);
        try (var image = PixelBuffer.allocateHeap(100, 100, PixelFormat.R8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB)) {
            for (int i = 0; i < mask.length; i++) image.segment().set(JAVA_BYTE, i, (byte) Math.round(mask[i]*255));
            var codecs = ImageCodecRegistry.withBuiltins();
            var bytes = codecs.encodeToBytes(ImageFormat.PNG, image, EncodeOptions.defaults());
            try (var decoded = codecs.decode(MemorySegment.ofArray(bytes))) {
                assertEquals(-1, image.segment().mismatch(decoded.segment()));
                assertNotEquals(0, decoded.segment().get(JAVA_BYTE, 5080));
            }
        }
    }
}
