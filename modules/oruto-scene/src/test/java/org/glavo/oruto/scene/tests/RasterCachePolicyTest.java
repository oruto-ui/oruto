package org.glavo.oruto.scene.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.LayerSpec;
import org.glavo.oruto.scene.RasterCachePolicy;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.LayerNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.scene.tree.SceneDamage;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link RasterCachePolicy}, {@link LayerSpec} compatibility, and {@link DisplayList#hasExternalSurfaces()}.
@NotNullByDefault
final class RasterCachePolicyTest {
    /// Verifies 4-arg compatibility constructor, factories, and equality.
    @Test void layerSpecPolicies() {
        var compat = new LayerSpec(0.5f, BlendMode.MULTIPLY, new Rect(0, 0, 10, 10), 2f);
        assertEquals(RasterCachePolicy.NONE, compat.cachePolicy());

        var cached = LayerSpec.staticCache();
        assertEquals(1f, cached.opacity());
        assertEquals(BlendMode.SRC_OVER, cached.blendMode());
        assertNull(cached.bounds());
        assertEquals(0f, cached.backdropBlurRadius());
        assertEquals(RasterCachePolicy.STATIC_SUBTREE, cached.cachePolicy());

        var bounded = LayerSpec.staticCache(new Rect(1, 2, 3, 4));
        assertEquals(new Rect(1, 2, 3, 4), bounded.bounds());
        assertEquals(RasterCachePolicy.STATIC_SUBTREE, bounded.cachePolicy());

        assertEquals(RasterCachePolicy.STATIC_SUBTREE, compat.withCachePolicy(RasterCachePolicy.STATIC_SUBTREE).cachePolicy());

        // SceneDamage notices cache-policy transitions on identical child trees.
        var child = new DisplayListNode(1, Point.ZERO, DisplayList.record(c ->
                c.fillRect(new Rect(0, 0, 10, 10), Brush.solid(Color.BLACK))));
        var prev = new LayerNode(2, LayerSpec.opacity(1f), child);
        var next = new LayerNode(2, LayerSpec.staticCache(), child);
        var prevScene = Scene.of(1, new Size(20, 20), 1f, Color.WHITE, prev);
        var nextScene = Scene.of(2, new Size(20, 20), 1f, Color.WHITE, next);
        assertNotEquals(prev.spec(), next.spec());
        assertFalse(SceneDamage.computeDamageRegion(prevScene, nextScene).isEmpty());
    }

    /// Verifies `hasExternalSurfaces()` propagates through nested `drawDisplayList` calls.
    @Test void externalSurfaceFlagPropagation() {
        var plain = DisplayList.record(c -> c.fillRect(new Rect(0, 0, 10, 10),
                org.glavo.oruto.scene.Brush.solid(org.glavo.oruto.base.color.Color.BLACK)));
        assertFalse(plain.hasExternalSurfaces());

        var leaf = DisplayList.record(c -> c.drawExternalSurface(new ExternalSurfaceId(1), 1L, new Rect(0, 0, 20, 20)));
        assertTrue(leaf.hasExternalSurfaces());

        var wrapper = DisplayList.record(c -> c.drawDisplayList(leaf));
        assertTrue(wrapper.hasExternalSurfaces());
    }
}
