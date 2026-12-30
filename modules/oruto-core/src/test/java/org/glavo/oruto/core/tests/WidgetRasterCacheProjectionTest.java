package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.RasterCachePolicy;
import org.glavo.oruto.scene.tree.LayerNode;
import org.glavo.oruto.scene.tree.SceneNode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies opt-in {@link RasterCachePolicy} widget properties and `SceneProjector` layer emission.
@NotNullByDefault
final class WidgetRasterCacheProjectionTest {
    /// Ensures default is NONE, opt-in wraps in a `STATIC_SUBTREE` LayerNode, and unchanged frames reuse child identity.
    @Test void projectsStaticCacheAndReusesChild() {
        var box = BoxWidget.create().size(100, 60)
                .style(s -> s.set(StyleKey.BACKGROUND, Brush.solid(Color.srgb(0.2f, 0.4f, 0.8f))));
        assertEquals(RasterCachePolicy.NONE, box.rasterCachePolicy());
        box.cacheStaticRaster(true);
        assertEquals(RasterCachePolicy.STATIC_SUBTREE, box.rasterCachePolicy());

        try (var runtime = new UIRuntime()) {
            runtime.configureViewport(new Size(200, 120), 1f, Color.WHITE);
            runtime.mount(box);
            runtime.commitFrame(1L);
            @Nullable LayerNode first = findCachedLayer(runtime.lastScene().root());
            assertNotNull(first);
            assertEquals(1f, first.spec().opacity());

            // Subsequent unchanged frame reuses the exact same child SceneNode reference for O(1) cache hits.
            runtime.commitFrame(2L);
            @Nullable LayerNode second = findCachedLayer(runtime.lastScene().root());
            assertNotNull(second);
            assertSame(first.child(), second.child());

            // Combines cleanly with widget opacity.
            box.style(s -> s.set(StyleKey.OPACITY, 0.6f));
            runtime.commitFrame(3L);
            @Nullable LayerNode translucent = findCachedLayer(runtime.lastScene().root());
            assertNotNull(translucent);
            assertEquals(0.6f, translucent.spec().opacity(), 1e-4f);
            assertEquals(RasterCachePolicy.STATIC_SUBTREE, translucent.spec().cachePolicy());
        }
    }

    /// Searches a scene tree for the first layer carrying {@link RasterCachePolicy#STATIC_SUBTREE}.
    private static @Nullable LayerNode findCachedLayer(SceneNode node) {
        return switch (node) {
            case LayerNode l -> l.spec().cachePolicy() == RasterCachePolicy.STATIC_SUBTREE
                    ? l : findCachedLayer(l.child());
            case org.glavo.oruto.scene.tree.GroupNode g -> {
                for (var c : g.children()) {
                    var found = findCachedLayer(c);
                    if (found != null) yield found;
                }
                yield null;
            }
            case org.glavo.oruto.scene.tree.TransformNode t -> findCachedLayer(t.child());
            case org.glavo.oruto.scene.tree.ClipNode c -> findCachedLayer(c.child());
            case org.glavo.oruto.scene.tree.ScrollNode s -> findCachedLayer(s.child());
            default -> null;
        };
    }
}
