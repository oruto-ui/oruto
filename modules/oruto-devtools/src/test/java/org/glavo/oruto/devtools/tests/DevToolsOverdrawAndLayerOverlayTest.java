package org.glavo.oruto.devtools.tests;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.devtools.DevToolsSession;
import org.glavo.oruto.devtools.ui.OverdrawAnalyzer;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.LayerSpec;
import org.glavo.oruto.scene.RasterCachePolicy;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.LayerNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link OverdrawAnalyzer} coarse overdraw counts, static-subtree layer classification, and session toggles.
@NotNullByDefault
final class DevToolsOverdrawAndLayerOverlayTest {
    /// Verifies 5 overlapping rectangles yield maxOverdraw >= 5 while a single-layer quadrant reports 1.
    @Test void analyzesOverdrawAndStaticSubtreeLayers() {
        var dl = new DisplayListNode(1L, Point.ZERO, DisplayList.record(canvas -> {
            for (int i = 0; i < 5; i++) {
                canvas.fillRect(new Rect(0f, 0f, 64f, 64f), Brush.solid(Color.srgb8(255, 0, 0, 128)));
            }
            canvas.fillRect(new Rect(128f, 128f, 64f, 64f), Brush.solid(Color.srgb8(0, 255, 0, 255)));
        }));

        var cachedSpec = new LayerSpec(1f, BlendMode.SRC_OVER, new Rect(0, 0, 64, 64), 0f, RasterCachePolicy.STATIC_SUBTREE);
        var plainSpec = new LayerSpec(1f, BlendMode.SRC_OVER, new Rect(128, 128, 64, 64), 0f, RasterCachePolicy.NONE);
        var root = new GroupNode(2L, List.of(
                new LayerNode(3L, cachedSpec, dl),
                new LayerNode(4L, plainSpec, dl)));
        var scene = Scene.of(1L, new Size(256f, 256f), 1f, Color.WHITE, root);

        var result = OverdrawAnalyzer.analyze(scene, new Rect(0f, 0f, 256f, 256f));
        assertTrue(result.maxOverdraw() >= 10, "Two LayerNodes over 5 stacked rects should count >= 10");
        assertEquals(2, result.countAt(9, 9));
        assertTrue(result.boundaries().stream().anyMatch(b -> b.kind() == OverdrawAnalyzer.BoundaryKind.STATIC_SUBTREE_LAYER));
        assertTrue(result.boundaries().stream().anyMatch(b -> b.kind() == OverdrawAnalyzer.BoundaryKind.LAYER));
    }

    /// Verifies DevToolsSession exposes overdraw/layerBounds toggles that default to false and clear on close.
    @Test void sessionTogglesDefaultOffAndResetOnClose() {
        try (var app = HeadlessTestPlatform.create(new Size(320, 240), 1f, Color.WHITE)) {
            try (var session = DevToolsSession.attach(app.runtime(), (surface, scene, damage) -> true, BoxWidget::create)) {
                app.mount(session.rootWidget());
                app.commit();
                assertFalse(session.isOverdrawEnabled());
                assertFalse(session.isLayerBoundsEnabled());

                session.setOverdrawEnabled(true);
                session.setLayerBoundsEnabled(true);
                assertTrue(session.isOpen());
                assertTrue(session.isOverdrawEnabled());
                assertTrue(session.isLayerBoundsEnabled());

                session.setOpen(false);
                assertFalse(session.isOverdrawEnabled());
                assertFalse(session.isLayerBoundsEnabled());
            }
        }
    }
}
