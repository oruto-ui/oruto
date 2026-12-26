package cloud.oruto.render.cpu.tests;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.*;
import cloud.oruto.render.cpu.*;
import cloud.oruto.scene.*;
import cloud.oruto.scene.tree.*;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static cloud.oruto.render.cpu.tests.RenderFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/// Compares tiled backdrop sampling with a padded reference and full-scene replacements.
@NotNullByDefault
class BackdropDependencyTest {
    /// Non-aligned dimensions exercise the short final column and row.
    private static final int WIDTH = 141, HEIGHT = 77;

    /// A background change reaches an overlapping pair of lenses through an isolated blur.
    private static Scene scene(boolean mark, boolean reference) {
        var list = DisplayList.record(c -> {
            for (int x = 0; x < WIDTH; x += 5) {
                c.fillRect(new Rect(x, 0, 2, HEIGHT), Brush.solid(Color.srgb(0.1f, 0.2f, 0.9f)));
            }
            if (mark) c.fillRect(new Rect(58, 18, 6, 33), Brush.solid(Color.srgb(1, 0, 0)));
            c.withLayer(new LayerSpec(1, BlendMode.SRC_OVER, new Rect(64, 8, 44, 59), 8), v -> {
                v.drawOpticalGlass(RoundedRect.of(58, 21, 43, 32, 7),
                        OpticalGlassSpec.liquid(5, 7, 1.8f, 0.5f, Color.TRANSPARENT));
            });
            c.drawOpticalGlass(RoundedRect.of(72, 17, 53, 43, 5),
                    OpticalGlassSpec.liquid(7.5f, 3.5f, 2, 0, Color.TRANSPARENT));
            c.withClip(new Rect(12, 2, 11, 34), v ->
                    v.withLayer(new LayerSpec(1, BlendMode.SRC_OVER, null, 5), u -> {}));
            if (reference) {
                // With an opaque destination this requests the entire framebuffer without changing it.
                c.withLayer(new LayerSpec(1, BlendMode.DST_OVER, null, WIDTH), v -> {});
            }
        });
        return Scene.of(mark ? 2 : 1, new Size(WIDTH, HEIGHT), 1, Color.WHITE,
                new DisplayListNode(1, Point.ZERO, list));
    }

    /// A fractional filter offset can round to an adjacent byte when the scratch origin changes.
    @Test
    void matchesFullBackdrop() {
        var renderer = new CpuRenderer();
        byte[] expected = new byte[WIDTH * HEIGHT * 4], actual = new byte[expected.length];
        renderer.render(scene(true, true), target(MemorySegment.ofArray(expected), WIDTH, HEIGHT));
        renderer.render(scene(true, false), target(MemorySegment.ofArray(actual), WIDTH, HEIGHT));
        for (int i = 0; i < actual.length; i++) {
            if (Math.abs((expected[i] & 255) - (actual[i] & 255)) > 1)
                fail("Backdrop mismatch at " + (i / 4 % WIDTH) + ", " + (i / 4 / WIDTH));
        }
    }

    /// Updating the background repaints later dependent tiles, including when removing the mark.
    @Test
    void propagatesPartialUpdates() {
        var renderer = new CpuRenderer();
        byte[] clean = new byte[WIDTH * HEIGHT * 4], marked = new byte[clean.length];
        renderer.render(scene(false, false), target(MemorySegment.ofArray(clean), WIDTH, HEIGHT));
        renderer.render(scene(true, false), target(MemorySegment.ofArray(marked), WIDTH, HEIGHT));
        int p = (30 * WIDTH + 65) * 4;
        assertNotEquals(clean[p], marked[p]);
        byte[] retained = clean.clone();
        var output = target(MemorySegment.ofArray(retained), WIDTH, HEIGHT);
        var damage = new Rect(58, 18, 6, 33);
        renderer.render(scene(true, false), output, RenderResources.EMPTY, damage);
        assertArrayEquals(marked, retained);
        renderer.render(scene(false, false), output, RenderResources.EMPTY, damage);
        assertArrayEquals(clean, retained);
    }

    /// Distant filters must not enlarge an unrelated tile or leak margins into the next frame.
    @Test
    void leavesUnrelatedTilesUntouched() {
        var renderer = new CpuRenderer();
        var list = DisplayList.record(c -> {
            c.drawOpticalGlass(RoundedRect.of(92, 5, 40, 30, 8),
                    OpticalGlassSpec.liquid(6, 14, 6, 0.4f, Color.TRANSPARENT));
            c.withLayer(new LayerSpec(1, BlendMode.SRC_OVER, new Rect(102, 46, 37, 29), 20), v -> {});
        });
        byte[] data = new byte[WIDTH * HEIGHT * 4];
        var output = target(MemorySegment.ofArray(data), WIDTH, HEIGHT);
        var scene = Scene.of(1, new Size(WIDTH, HEIGHT), 1, Color.WHITE, new DisplayListNode(1, Point.ZERO, list));
        renderer.render(scene, output, RenderResources.EMPTY, new Rect(31, 31, 1, 1));
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                assertEquals(x < 32 && y < 32 ? 255 : 0, data[(y * WIDTH + x) * 4 + 3] & 255);
            }
        }
    }
}
