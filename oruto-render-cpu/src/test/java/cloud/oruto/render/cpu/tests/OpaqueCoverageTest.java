package cloud.oruto.render.cpu.tests;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.*;
import cloud.oruto.render.cpu.*;
import cloud.oruto.scene.*;
import java.lang.foreign.MemorySegment;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static cloud.oruto.render.cpu.tests.RenderFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/// Compares root occlusion with the same draws inside a full-surface clip.
@NotNullByDefault
class OpaqueCoverageTest {
    /// Open scopes, fractional boundaries and filters must preserve the destination they read.
    @Test
    void nestedDrawsAndPartialTiles() {
        var extent = new Rect(0, 0, 121, 75);
        var renderer = new CpuRenderer();
        byte[] data = new byte[121 * 75 * 4], expected = new byte[data.length];
        for (int i = 0; i < 9; i++) {
            int mode = i;
            var draws = DisplayList.record(c -> {
                c.fillRect(extent, Gradient.linearOklab(0, 0, 121, 75, Color.BLACK, Color.srgb(1, 0, 0)));
                c.withClip(new Rect(4, 2, 100, 60), v ->
                        v.withOpacity(0.4f, q -> q.fillRect(extent, WHITE)));
                switch (mode) {
                    case 0 -> c.fillRect(extent, WHITE);
                    case 1 -> c.fillRoundedRect(RoundedRect.of(0, 0, 121, 75, 16), WHITE);
                    case 2 -> c.withOpacity(0.7f, v -> v.fillRect(extent, WHITE));
                    case 3 -> c.withClip(new Rect(32.3f, 19, 62, 55), v -> v.fillRect(extent, WHITE));
                    case 4 -> c.fillRect(new Rect(32.25f, 0, 80, 75), WHITE);
                    case 5 -> c.fillRect(extent, Gradient.linearOklab(10, 3, 131, 75, Color.WHITE, Color.BLACK));
                    case 6 -> c.fillRoundedRect(RoundedRect.of(0, 0, 121, 75, 8),
                            Gradient.radial(61, 47, 40, Color.WHITE, Color.BLACK));
                    case 7 -> c.fillRect(extent, Gradient.linear(Point.ZERO, new Point(121, 75),
                            List.of(new ColorStop(0, Color.WHITE), new ColorStop(0.5f, Color.TRANSPARENT),
                                    new ColorStop(1, Color.BLACK)), GradientSpread.REFLECT, GradientInterpolation.SRGB));
                    default -> {
                        c.fillRect(new Rect(32, 0, 32, 75), WHITE);
                        c.withLayer(new LayerSpec(1, BlendMode.SRC_OVER, new Rect(34, 0, 42, 42), 13), v -> {});
                    }
                }
                c.withLayer(new LayerSpec(0.75f, BlendMode.MULTIPLY, new Rect(23, 18, 82, 54), 0),
                        v -> v.fillRect(extent, Brush.solid(Color.srgb(0.25f, 0.6f, 0.8f))));
            });
            var wrapped = DisplayList.record(c -> c.withClip(extent, v -> v.drawDisplayList(draws)));
            renderer.renderDisplayList(wrapped, Color.TRANSPARENT, 1,
                    target(MemorySegment.ofArray(expected), 121, 75), RenderResources.EMPTY);
            renderer.renderDisplayList(draws, Color.TRANSPARENT, 1,
                    target(MemorySegment.ofArray(data), 121, 75), RenderResources.EMPTY);
            assertArrayEquals(expected, data, "Mode " + mode);
        }
    }
}
