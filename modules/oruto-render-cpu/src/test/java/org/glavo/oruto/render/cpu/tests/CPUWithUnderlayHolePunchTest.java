package org.glavo.oruto.render.cpu.tests;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.GlyphColorResolver;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies that {@link CPURenderer} punches `alpha = 0` inside assigned underlay holes while
/// keeping overlapping UI chrome crisp and premultiplied above them.
@NotNullByDefault
class CPUWithUnderlayHolePunchTest {
    /// Reads the unsigned alpha byte at `(x, y)` from a packed 4-byte-per-pixel RGBA buffer.
    private static int alphaAt(MemorySegment buf, int width, int x, int y) {
        return Byte.toUnsignedInt(buf.get(ValueLayout.JAVA_BYTE, ((long) y * width + x) * 4L + 3L));
    }

    /// Reads the unsigned red byte at `(x, y)` from a packed 4-byte-per-pixel RGBA buffer.
    private static int redAt(MemorySegment buf, int width, int x, int y) {
        return Byte.toUnsignedInt(buf.get(ValueLayout.JAVA_BYTE, ((long) y * width + x) * 4L));
    }

    /// An external surface matched by an underlay hole-punch rect writes `alpha = 0`, while
    /// a translucent/opaque subtitle control rendered after it stays crisp and premultiplied above.
    @Test
    void punchesTransparentHoleUnderCrispOverlayUI() {
        var videoId = new ExternalSurfaceId(42);
        var list = DisplayList.record(c -> {
            c.fillRect(new Rect(0, 0, 96, 96), Brush.solid(Color.BLACK));
            c.drawExternalSurface(videoId, 1L, new Rect(16, 16, 64, 48));
            // Subtitle / transport control overlapping the center of the video hole.
            c.fillRect(new Rect(36, 40, 24, 12), Brush.solid(Color.WHITE));
        });
        var scene = Scene.of(1L, new Size(96, 96), 1f, Color.BLACK, new DisplayListNode(1L, Point.ZERO, list));
        var fallbackRed = MemorySegment.ofArray(new byte[]{0, 0, -1, -1});
        var resources = new SceneRenderResources(
                SceneRenderResources.EMPTY.images(),
                SceneRenderResources.EMPTY.glyphs(),
                GlyphColorResolver.EMPTY,
                id -> new SceneImageView(fallbackRed, 1, 1, 4,
                        ScenePixelFormat.BGRA8_UNORM, SceneAlphaMode.PREMULTIPLIED, ColorSpace.SRGB));

        var pixels = MemorySegment.ofArray(new byte[96 * 96 * 4]);
        var target = CPURenderTarget.of(pixels, 96, 96, 96 * 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.PREMULTIPLIED, ColorSpace.SRGB);

        var renderer = new CPURenderer(1);
        renderer.setUnderlayHolePunchRects(List.of(new IntRect(16, 16, 64, 48)));
        renderer.render(scene, target, resources);

        // Outside the hole: opaque black background.
        assertEquals(255, alphaAt(pixels, 96, 4, 4));
        assertEquals(0, redAt(pixels, 96, 4, 4));

        // Inside the unobstructed video hole: punched to transparent alpha = 0 (no fallback video copy).
        assertEquals(0, alphaAt(pixels, 96, 20, 20));
        assertEquals(0, redAt(pixels, 96, 20, 20));

        // Overlapping subtitle bar above the video hole: crisp opaque white.
        assertEquals(255, alphaAt(pixels, 96, 48, 46));
        assertEquals(255, redAt(pixels, 96, 48, 46));
    }

    /// Clearing an unmatched hole rect still punches `alpha = 0` inside the hole while keeping UI chrome above.
    @Test
    void clearsUnmatchedHoleRectBeforeDrawingUI() {
        var list = DisplayList.record(c -> {
            // Translucent overlay bar inside the hole.
            c.fillRect(new Rect(20, 20, 20, 10), Brush.solid(Color.srgb(1f, 0f, 0f, 0.5f)));
        });
        var scene = Scene.of(1L, new Size(64, 64), 1f, Color.BLACK, new DisplayListNode(1L, Point.ZERO, list));
        var pixels = MemorySegment.ofArray(new byte[64 * 64 * 4]);
        var target = CPURenderTarget.of(pixels, 64, 64, 64 * 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.PREMULTIPLIED, ColorSpace.SRGB);

        var renderer = new CPURenderer(1);
        renderer.setUnderlayHolePunchRects(List.of(new IntRect(8, 8, 48, 48)));
        renderer.render(scene, target, SceneRenderResources.EMPTY);

        // Outside hole stays opaque black.
        assertEquals(255, alphaAt(pixels, 64, 2, 2));
        // Unobstructed hole is transparent.
        assertEquals(0, alphaAt(pixels, 64, 12, 12));
        // Semi-transparent UI control above the punched hole retains premultiplied alpha ~128.
        int a = alphaAt(pixels, 64, 28, 24);
        assertTrue(a >= 120 && a <= 136, "Expected ~128 premultiplied alpha, got " + a);
        assertTrue(redAt(pixels, 64, 28, 24) >= 120);
    }
}
