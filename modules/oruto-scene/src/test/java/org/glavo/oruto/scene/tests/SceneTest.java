package org.glavo.oruto.scene.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.tree.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Spatial composition, dependency snapshots and viewport damage.
@NotNullByDefault
class SceneTest {
    /// Local footprint shared by the test fragments.
    private static final Rect BOX = new Rect(0, 0, 10, 12);
    /// A reusable fragment.
    private static final DisplayList LIST = DisplayList.record(c -> c.fillRect(BOX, Brush.solid(Color.BLACK)));
    /// Logical viewport.
    private static final Size SIZE = new Size(100, 80);

    /// Creates a leaf at the requested position.
    private static DisplayListNode leaf(long id, float x, float y) {
        return new DisplayListNode(id, new Point(x, y), LIST);
    }

    /// Creates a snapshot with standard frame settings.
    private static Scene scene(SceneNode root) {
        return Scene.of(1, SIZE, 1, Color.WHITE, root);
    }

    /// Composition bounds respect clipping, fixed viewports and child order snapshots.
    @Test
    void bounds() {
        var children = new ArrayList<SceneNode>();
        children.add(leaf(3, 10, 10));
        children.add(leaf(4, 0, 2));
        var group = new GroupNode(2, children);
        children.clear();
        assertEquals(new Rect(0, 2, 20, 20), group.localBounds());
        assertThrows(UnsupportedOperationException.class, () -> group.children().clear());
        var transform = new TransformNode(1, Affine.scale(-2, 3), group);
        assertEquals(new Rect(-40, 6, 40, 60), transform.localBounds());
        var clip = new ClipNode(5, new RoundedRectClip(RoundedRect.of(-20, 0, 40, 40, 4)), transform);
        assertEquals(new Rect(-20, 6, 20, 34), clip.localBounds());
        var layer = new LayerNode(6, new LayerSpec(1, BlendMode.SRC, new Rect(-10, 20, 20, 30), 0), clip);
        assertEquals(new Rect(-10, 20, 10, 20), layer.localBounds());
        var scroll = new ScrollNode(7, BOX, 20_000_000.5, -21.25, layer);
        assertEquals(BOX, scroll.localBounds());
        assertEquals(20_000_000.5, scroll.scrollX());
        assertThrows(IllegalArgumentException.class, () -> new ScrollNode(7, BOX, 0, Double.NaN, layer));
        assertThrows(IllegalArgumentException.class, () -> Scene.of(-1, SIZE, 1, Color.WHITE, layer));
        assertThrows(IllegalArgumentException.class, () -> Scene.of(1, SIZE, 0, Color.WHITE, layer));
    }

    /// All referenced resources stay reachable even while scrolled outside the viewport.
    @Test
    void resources() {
        var font = new FontResourceId(24);
        var image = new ImageResourceId(23);
        var run = GlyphRun.of(font, 10, new int[]{1}, new float[]{0}, new float[]{0}, BOX);
        var child = DisplayList.record(c -> {
            c.drawGlyphRun(run, 1, 2, Brush.solid(Color.BLACK));
            c.drawImage(image, BOX);
        });
        var list = DisplayList.record(c -> c.drawDisplayList(child));
        var root = new ScrollNode(7, BOX, 2000, 3000, new DisplayListNode(8, Point.ZERO, list));
        var scene = scene(root);
        assertEquals(Set.of(image), scene.imageDependencies());
        assertEquals(Set.of(font), scene.fontDependencies());
        assertThrows(UnsupportedOperationException.class, () -> scene.imageDependencies().clear());
    }

    /// Versions alone are invisible. Frame settings invalidate the current viewport.
    @Test
    void frameSettings() {
        var leaf = leaf(1, 30, 40);
        var old = scene(leaf);
        var full = new Rect(0, 0, 100, 80);
        assertEquals(Rect.EMPTY, SceneDamage.computeDamage(old, old));
        assertEquals(Rect.EMPTY, SceneDamage.computeDamage(old, Scene.of(2, SIZE, 1, Color.WHITE, leaf)));
        assertEquals(full, SceneDamage.computeDamage(old, Scene.of(2, SIZE, 2, Color.WHITE, leaf)));
        assertEquals(full, SceneDamage.computeDamage(old, Scene.of(2, SIZE, 1, Color.BLACK, leaf)));
        assertEquals(new Rect(0, 0, 80, 60), SceneDamage.computeDamage(old,
                Scene.of(2, new Size(80, 60), 1, Color.WHITE, leaf)));
    }

    /// Builds a viewport-relative subtree with an unrelated sibling and a large scroll origin.
    private static Scene scrolled(float x, DisplayList list) {
        var node = new DisplayListNode(5, new Point(x, 3), list);
        var clip = new RectClip(new Rect(12, 0, 26, 30));
        var viewport = new Rect(10, 4, 45, 50);
        var scroll = new ScrollNode(3, viewport, 20_000_000.5, 1.25, node);
        var group = new GroupNode(2, List.of(new ClipNode(4, clip, scroll), leaf(6, 40, 28)));
        return scene(new TransformNode(1, Affine.scale(2, 2), group));
    }

    /// Large offsets cancel before conversion to float, preserving fractional viewport positions.
    @Test
    void preciseDamage() {
        var old = scrolled(20_000_000, LIST);
        var moved = scrolled(20_000_012, LIST);
        assertEquals(new Rect(24, 11.5f, 39, 24), SceneDamage.computeDamage(old, moved));
        var white = DisplayList.record(c -> c.fillRect(BOX, Brush.solid(Color.WHITE)));
        assertEquals(new Rect(43, 11.5f, 20, 24), SceneDamage.computeDamage(moved, scrolled(20_000_012, white)));
        assertEquals(Rect.EMPTY, SceneDamage.computeDamage(moved, scrolled(20_000_012,
                DisplayList.record(c -> c.fillRect(BOX, Brush.solid(Color.BLACK))))));
        assertEquals(Rect.EMPTY, SceneDamage.computeDamage(scrolled(0, LIST), scrolled(1, white)));
    }

    /// Insertion and removal leave unchanged siblings clean, while reordering may affect overlap.
    @Test
    void siblings() {
        var a = leaf(1, 20, 20);
        var b = leaf(2, 22, 24);
        var end = leaf(3, 95, 76);
        var first = scene(new GroupNode(0, List.of(a, b)));
        var second = scene(new GroupNode(0, List.of(end, a, b)));
        var reversed = scene(new GroupNode(0, List.of(b, a)));
        assertEquals(new Rect(95, 76, 5, 4), SceneDamage.computeDamage(first, second));
        assertEquals(new Rect(95, 76, 5, 4), SceneDamage.computeDamage(second, first));
        assertEquals(new Rect(20, 20, 12, 16), SceneDamage.computeDamage(first, reversed));
    }

    /// Moving a leaf between scroll parents damages both visible positions.
    @Test
    void reparenting() {
        var box = new Rect(0, 0, 90, 70);
        var leaf = leaf(7, 30, 20);
        var empty = new GroupNode(9, List.of());
        var old = scene(new GroupNode(0, List.of(new ScrollNode(1, box, 10, 10, leaf),
                new ScrollNode(2, box, 5, 3, empty))));
        var next = scene(new GroupNode(0, List.of(new ScrollNode(1, box, 10, 10, empty),
                new ScrollNode(2, box, 5, 3, leaf))));
        assertEquals(new Rect(20, 10, 15, 19), SceneDamage.computeDamage(old, next));
    }

    /// Backdrop-blur layers damage their clipped bounds even without child drawing, and unbounded lenses propagate.
    @Test
    void backdropBlurLayerAndUnboundedLens() {
        var bounds = new Rect(10, 10, 30, 20);
        var empty = new GroupNode(2, List.of());
        var blur = new LayerNode(1, new LayerSpec(1, BlendMode.SRC_OVER, bounds, 6), empty);
        assertEquals(bounds, SceneDamage.computeDamage(scene(empty), scene(blur)));
        var lensList = DisplayList.record(c -> c.withLayer(new LayerSpec(1, BlendMode.SRC_OVER, null, 4), inner -> {}));
        assertTrue(lensList.hasUnboundedLens());
        var before = scene(new GroupNode(0, List.of(leaf(1, 0, 0), new DisplayListNode(2, Point.ZERO, lensList))));
        var after = scene(new GroupNode(0, List.of(leaf(1, 5, 0), new DisplayListNode(2, Point.ZERO, lensList))));
        assertEquals(new Rect(0, 0, 100, 80), SceneDamage.computeDamage(before, after));
    }

    /// Adding or removing an unbounded layer must repaint its whole destination, even for an empty body.
    @Test
    void unboundedDisplayListWrites() {
        var viewport = new Rect(0, 0, 100, 80);
        var clip = new Rect(7, 9, 40, 20);
        var empty = new DisplayListNode(1, Point.ZERO, DisplayList.EMPTY);
        for (var spec : List.of(LayerSpec.blend(BlendMode.CLEAR), LayerSpec.blend(BlendMode.SRC),
                LayerSpec.blend(BlendMode.DST_IN), new LayerSpec(1, BlendMode.SRC_OVER, null, 6))) {
            var child = DisplayList.record(c -> c.withLayer(spec, v -> {}));
            var nested = DisplayList.record(c -> c.withTransform(Affine.translate(200, 100),
                    v -> v.drawDisplayList(child)));
            var layer = new DisplayListNode(1, Point.ZERO, nested);
            assertTrue(nested.hasUnboundedWrites());
            assertEquals(viewport, SceneDamage.computeDamage(scene(empty), scene(layer)));
            assertEquals(viewport, SceneDamage.computeDamage(scene(layer), scene(empty)));
            var bounded = DisplayList.record(c -> c.withClip(clip, v -> v.drawDisplayList(child)));
            assertFalse(bounded.hasUnboundedWrites());
            assertEquals(clip, bounded.bounds());
            assertFalse(bounded.hasUnboundedLens());
            if (spec.backdropBlurRadius() > 0) assertEquals(clip.outset(6, 6), bounded.lensArea());
            var externalClip = new ClipNode(2, new RectClip(clip), layer);
            assertEquals(clip, SceneDamage.computeDamage(scene(externalClip), scene(empty)));
        }
        var over = DisplayList.record(c -> c.withOpacity(0.5f, v -> {}));
        assertFalse(over.hasUnboundedWrites());
    }

    /// Clipped unbounded backdrop blur layers report their clip bounds and preserve unclipped halo detection.
    @Test
    void clippedBackdropBlurAndUnclippedLensHalo() {
        var clipBox = new Rect(10, 10, 30, 20);
        var clipped = DisplayList.record(c -> c.withClip(clipBox, inner ->
                inner.withLayer(new LayerSpec(1, BlendMode.SRC_OVER, null, 8), body -> {})));
        assertFalse(clipped.hasUnboundedLens());
        assertEquals(clipBox, clipped.bounds());
        assertEquals(new Rect(2, 2, 46, 36), clipped.lensArea());
        var lensNode = new ClipNode(2, new RectClip(clipBox), new DisplayListNode(3, Point.ZERO, clipped));
        var before = scene(new GroupNode(0, List.of(leaf(1, 0, 0), lensNode)));
        var after = scene(new GroupNode(0, List.of(leaf(1, 4, 0), lensNode)));
        // Change inside the unclipped halo (x=4..9) must expand damage to cover the clipped blur surface.
        var damage = SceneDamage.computeDamage(before, after);
        assertTrue(damage.maxX() >= 40f, "Expected damage to cover clipped blur surface, got " + damage);
    }

    /// Aggregates wide-gamut and HDR color flags from both group descendants and scene background.
    @Test
    void sceneColorFlagsPropagation() {
        var sdrScene = scene(leaf(1, 0, 0));
        assertFalse(sdrScene.hasWideGamutContent());
        assertFalse(sdrScene.hasHDRContent());

        var bgHdr = Scene.of(2, SIZE, 1f,
                Color.of(org.glavo.oruto.base.color.ColorSpace.EXTENDED_LINEAR_SRGB, 2.5f, 2.5f, 2.5f, 1f),
                leaf(1, 0, 0));
        assertTrue(bgHdr.hasHDRContent());
        assertEquals(2.5f, bgHdr.peakLuminance(), 1e-5f);

        var p3List = DisplayList.record(c -> c.fillRect(BOX,
                Brush.solid(Color.of(org.glavo.oruto.base.color.ColorSpace.DISPLAY_P3, 1f, 0f, 0f, 1f))));
        var group = new GroupNode(10, List.of(new DisplayListNode(11, Point.ZERO, p3List)));
        var nested = Scene.of(3, SIZE, 1f, Color.WHITE, new GroupNode(12, List.of(group)));
        assertTrue(nested.hasWideGamutContent());
        assertFalse(nested.hasHDRContent());
    }
}
