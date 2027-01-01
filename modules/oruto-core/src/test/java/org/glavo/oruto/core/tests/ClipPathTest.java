package org.glavo.oruto.core.tests;

import java.lang.foreign.ValueLayout;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ClipPath;
import org.glavo.oruto.core.widgets.ClipPathWidget;
import org.glavo.oruto.core.widgets.ClipPaths;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.scene.PathClip;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.tree.ClipNode;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.LayerNode;
import org.glavo.oruto.scene.tree.SceneNode;
import org.glavo.oruto.scene.tree.TransformNode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link ClipPath}, {@link ClipPathWidget}, {@link ClipPaths}, exact untransformed and
/// transformed hit-test containment, and CPU raster masking.
@NotNullByDefault
class ClipPathTest {
    private static void frame(UIRuntime ui, float width, float height) {
        ui.configureViewport(new Size(width, height), 1f, Color.TRANSPARENT);
        ui.commitFrame(1_000_000L);
    }

    private static @Nullable PathClip findPathClip(SceneNode node) {
        return switch (node) {
            case ClipNode c when c.clip() instanceof PathClip pc -> pc;
            case ClipNode c -> findPathClip(c.child());
            case TransformNode t -> findPathClip(t.child());
            case LayerNode l -> findPathClip(l.child());
            case GroupNode g -> {
                for (var child : g.children()) {
                    var found = findPathClip(child);
                    if (found != null) yield found;
                }
                yield null;
            }
            default -> null;
        };
    }

    private static int channel(PixelBuffer pixels, int x, int y, int component) {
        return pixels.segment().get(ValueLayout.JAVA_BYTE, pixels.rowOffset(y) + 4L * x + component) & 255;
    }

    private static PixelBuffer render(UIRuntime ui, int width, int height) {
        var buffer = PixelBuffer.allocateHeap(width, height, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB);
        var scene = Objects.requireNonNull(ui.lastScene());
        new CPURenderer().render(scene, CPURenderTarget.of(buffer.segment(), width, height,
                buffer.strideBytes(), ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB));
        return buffer;
    }

    @Test
    void staticCircleClipEmitsPathClipAndMasksHitTestAndPixels() {
        var child = BoxWidget.create().size(100f, 100f).hitTestPolicy(org.glavo.oruto.core.input.HitTestPolicy.OPAQUE);
        child.style(s -> s.background(Color.srgb8(255, 0, 0, 255)));
        var clip = ClipPathWidget.of(ClipPaths.circle(), child);
        try (var ui = new UIRuntime()) {
            ui.mount(clip);
            frame(ui, 100f, 100f);

            var pathClip = findPathClip(Objects.requireNonNull(ui.lastScene()).root());
            assertNotNull(pathClip);
            assertTrue(pathClip.contains(50f, 50f));
            assertFalse(pathClip.contains(4f, 4f));

            // Untransformed static tree must still enforce exact PathClip hit testing!
            var hit = Objects.requireNonNull(ui.lastHitTestSnapshot());
            assertSame(child, Objects.requireNonNull(hit.hitTest(50f, 50f, PointerKind.MOUSE)).widget());
            assertNull(hit.hitTest(4f, 4f, PointerKind.MOUSE));
            assertNull(hit.hitTest(96f, 4f, PointerKind.MOUSE));
            assertNull(hit.hitTest(4f, 96f, PointerKind.MOUSE));
            assertNull(hit.hitTest(96f, 96f, PointerKind.MOUSE));

            var pixels = render(ui, 100, 100);
            assertEquals(255, channel(pixels, 50, 50, 0));
            assertEquals(255, channel(pixels, 50, 50, 3));
            assertEquals(0, channel(pixels, 4, 4, 3));
            assertEquals(0, channel(pixels, 96, 4, 3));
            assertEquals(0, channel(pixels, 4, 96, 3));
            assertEquals(0, channel(pixels, 96, 96, 3));
        }
    }

    @Test
    void starClipMasksConcaveNotchInHitTestAndPixels() {
        var star = ClipPath.star(5, Box.create().size(100f, 100f)).materialize();
        var child = star.children().getFirst();
        child.hitTestPolicy(org.glavo.oruto.core.input.HitTestPolicy.OPAQUE);
        child.style(s -> s.background(Color.srgb8(0, 128, 255, 255)));
        try (var ui = new UIRuntime()) {
            ui.mount(star);
            frame(ui, 100f, 100f);

            double notchAngle = -Math.PI * 0.5 + Math.PI / 5.0;
            float nx = 50f + (float) (Math.cos(notchAngle) * 35.0);
            float ny = 50f + (float) (Math.sin(notchAngle) * 35.0);
            var hit = Objects.requireNonNull(ui.lastHitTestSnapshot());
            assertSame(child, Objects.requireNonNull(hit.hitTest(50f, 50f, PointerKind.MOUSE)).widget());
            assertSame(child, Objects.requireNonNull(hit.hitTest(50f, 6f, PointerKind.MOUSE)).widget());
            assertNull(hit.hitTest(nx, ny, PointerKind.MOUSE));

            var pixels = render(ui, 100, 100);
            assertEquals(255, channel(pixels, 50, 50, 3));
            assertEquals(255, channel(pixels, 50, 6, 3));
            assertEquals(0, channel(pixels, Math.round(nx), Math.round(ny), 3));
        }
    }

    @Test
    void transformedClipPathEnforcesExactHitInVisualSpace() {
        var child = BoxWidget.create().size(100f, 100f).hitTestPolicy(org.glavo.oruto.core.input.HitTestPolicy.OPAQUE);
        child.style(s -> s.background(Color.srgb8(0, 200, 0, 255)));
        var clip = ClipPathWidget.of(ClipPaths.circle(), child);
        clip.style(s -> s.transformOrigin(0f, 0f).scale(2f));
        var root = org.glavo.oruto.core.widgets.FlexWidget.create(org.glavo.oruto.core.widgets.FlexDirection.ROW)
                .children(clip);
        try (var ui = new UIRuntime()) {
            ui.mount(root);
            frame(ui, 240f, 240f);

            var hit = Objects.requireNonNull(ui.lastHitTestSnapshot());
            // Scaled 2x from origin: circle center is (100, 100), clipped corner is (8, 8).
            assertSame(child, Objects.requireNonNull(hit.hitTest(100f, 100f, PointerKind.MOUSE)).widget());
            assertNull(hit.hitTest(8f, 8f, PointerKind.MOUSE));
            assertNull(hit.hitTest(192f, 8f, PointerKind.MOUSE));
        }
    }

    @Test
    void clipHitTestCanBeDisabledAndBuiltInFactoriesGenerateValidPaths() {
        var child = BoxWidget.create().size(100f, 100f);
        var clip = ClipPath.circle(Box.create().size(100f, 100f)).clipHitTest(false).materialize();
        clip.children().getFirst().hitTestPolicy(org.glavo.oruto.core.input.HitTestPolicy.OPAQUE);
        try (var ui = new UIRuntime()) {
            ui.mount(clip);
            frame(ui, 100f, 100f);
            assertNotNull(findPathClip(Objects.requireNonNull(ui.lastScene()).root()));
            var hit = Objects.requireNonNull(ui.lastHitTestSnapshot());
            assertNotNull(hit.hitTest(4f, 4f, PointerKind.MOUSE));
        }
        assertNotNull(child);

        var rect = new Rect(0f, 0f, 80f, 60f);
        assertFalse(ClipPaths.oval().apply(rect).isEmpty());
        assertFalse(ClipPaths.roundedRect(CornerRadii.all(10f)).apply(rect).isEmpty());
        assertFalse(ClipPaths.regularPolygon(6, 0f).apply(rect).isEmpty());
        assertFalse(ClipPaths.beveledRect(8f).apply(rect).isEmpty());
    }
}
