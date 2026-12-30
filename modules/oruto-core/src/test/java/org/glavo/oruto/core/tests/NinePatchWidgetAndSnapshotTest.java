package org.glavo.oruto.core.tests;

import java.util.List;
import java.util.Set;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.SubtreeSnapshotOptions;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.WidgetSnapshot;
import org.glavo.oruto.core.dnd.DragEffect;
import org.glavo.oruto.core.dnd.DragPreview;
import org.glavo.oruto.core.dnd.DragPayload;
import org.glavo.oruto.core.dnd.DragStartRequest;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.ImageWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.NinePatch;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.scene.tree.LayerNode;
import org.glavo.oruto.scene.tree.SceneNode;
import org.glavo.oruto.scene.tree.TransformNode;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests 9-patch widget layout/projection, subtree snapshots, and frozen drag preview capture.
@NotNullByDefault
final class NinePatchWidgetAndSnapshotTest {
    /// Verifies `ImageWidget.ninePatch(...)` stretches freely and `Box.ninePatchBackground(...)` projects cleanly.
    @Test void ninePatchWidgetsLayoutAndProject() {
        var imgId = new ImageResourceId(9);
        var patch = NinePatch.of(imgId, new Size(20, 20), 4);
        var image = ImageWidget.ofNinePatch(patch);
        assertEquals(patch, image.ninePatch());
        assertThrows(IllegalArgumentException.class,
                () -> image.ninePatch(NinePatch.of(new ImageResourceId(99), new Size(20, 20), 4)));

        var bgId = new ImageResourceId(10);
        var bgPatch = NinePatch.of(bgId, new Size(16, 16), 3);
        var card = BoxWidget.create().size(120, 40).ninePatchBackground(bgPatch, ImageSampling.NEAREST).child(image);
        assertEquals(bgPatch, card.ninePatchBackground());
        assertEquals(ImageSampling.NEAREST, card.ninePatchSampling());

        try (var runtime = new UIRuntime()) {
            runtime.configureViewport(new Size(300, 200), 1f, Color.WHITE);
            runtime.mount(card);
            runtime.commitFrame(1L);
            var scene = runtime.lastScene();
            assertNotNull(scene);
            assertTrue(scene.imageDependencies().contains(imgId));
            assertTrue(scene.imageDependencies().contains(bgId));
        }
    }

    /// Verifies origin shifting inside a scrolled viewport, overflow/padding expansion, and error guards.
    @Test void subtreeSnapshotIsolationOverflowAndGuards() {
        var targetImg = new ImageResourceId(1);
        var siblingImg = new ImageResourceId(2);
        var target = BoxWidget.create().size(80, 40)
                .style(s -> s.set(StyleKey.BACKGROUND, Brush.solid(Color.srgb(0.2f, 0.5f, 0.9f)))
                        .set(StyleKey.SHADOW, Shadow.outer(0, 4, 8, Color.argb8(0x66000000))))
                .child(ImageWidget.ofNinePatch(NinePatch.of(targetImg, new Size(16, 16), 4)));
        var sibling = ImageWidget.of(siblingImg, new Size(80, 180));
        var content = FlexWidget.create(FlexDirection.BLOCK).gap(12).children(sibling, target);
        var scroll = ScrollViewWidget.of(content);

        var unmounted = BoxWidget.create();
        try (var runtime = new UIRuntime(); var foreign = new UIRuntime()) {
            foreign.configureViewport(new Size(200, 200), 1f, Color.WHITE);
            var foreignChild = BoxWidget.create().size(20, 20);
            foreign.mount(foreignChild);
            foreign.commitFrame(1L);

            assertThrows(IllegalArgumentException.class, () -> runtime.captureSubtreeScene(unmounted));
            assertThrows(IllegalArgumentException.class, () -> runtime.captureSubtreeScene(foreignChild));

            runtime.configureViewport(new Size(200, 120), 2f, Color.WHITE);
            runtime.mount(scroll);
            assertThrows(IllegalArgumentException.class, () -> runtime.captureSubtreeScene(target));
            runtime.commitFrame(10L);

            // Scroll down so target is shifted inside the viewport.
            scroll.scrollBy(0, 100);
            runtime.commitFrame(20L);

            WidgetSnapshot tight = runtime.captureSubtreeScene(target);
            assertFalse(tight.isEmpty());
            assertEquals(2f, tight.scaleFactor());
            assertEquals(160, tight.physicalWidth());
            assertEquals(80, tight.physicalHeight());
            assertFalse(tight.scene().hasCompositionTracks());
            assertTrue(tight.scene().imageDependencies().contains(targetImg));
            assertFalse(tight.scene().imageDependencies().contains(siblingImg));

            WidgetSnapshot overflow = runtime.captureSubtreeScene(target,
                    SubtreeSnapshotOptions.visualOverflow().withPadding(4f));
            assertTrue(overflow.captureBounds().width() > tight.captureBounds().width());
            assertTrue(overflow.captureBounds().height() > tight.captureBounds().height());

            // DragPreview.snapshot captures a frozen vector overlay node without mutating the source.
            target.dragSource((w, ev) -> DragStartRequest.of(
                    DragPayload.EMPTY, Set.of(DragEffect.COPY), DragPreview.snapshot(target, new Point(10, 10))));
            runtime.commitFrame(30L);
            var entry = runtime.lastHitTestSnapshot().entry(target, null);
            assertNotNull(entry);
            var bounds = entry.worldBounds();
            runtime.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    bounds.centerX(), bounds.centerY(), 30L, runtime.surfaceGeneration(), runtime.commitVersion()));
            runtime.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.MOVE,
                    bounds.centerX() + 20f, bounds.centerY(), 40L, runtime.surfaceGeneration(), runtime.commitVersion()));
            assertTrue(runtime.dragManager().isDragging().peek());
            assertNotNull(runtime.dragManager().overlayNode());
            assertNotNull(runtime.dragManager().overlayOffset());
            runtime.commitFrame(50L);
            SceneNode root = runtime.lastScene().root();
            assertTrue(containsNodeType(root, LayerNode.class));
            assertTrue(containsNodeType(root, TransformNode.class));
            runtime.dragManager().cancel();
        }
    }

    /// Walks a scene tree checking for a node class.
    private static boolean containsNodeType(SceneNode node, Class<? extends SceneNode> type) {
        if (type.isInstance(node)) return true;
        return switch (node) {
            case org.glavo.oruto.scene.tree.GroupNode g -> g.children().stream().anyMatch(c -> containsNodeType(c, type));
            case TransformNode t -> containsNodeType(t.child(), type);
            case LayerNode l -> containsNodeType(l.child(), type);
            case org.glavo.oruto.scene.tree.ClipNode c -> containsNodeType(c.child(), type);
            case org.glavo.oruto.scene.tree.ScrollNode s -> containsNodeType(s.child(), type);
            default -> false;
        };
    }
}
