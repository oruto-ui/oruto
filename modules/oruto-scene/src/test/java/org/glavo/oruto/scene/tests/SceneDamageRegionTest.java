package org.glavo.oruto.scene.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.tree.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/// Checks sample dependencies across separated changes.
@NotNullByDefault
final class SceneDamageRegionTest {
    /// A fixed blurred layer between two changing corners.
    private static Scene scene(Color ink, int x) {
        var square = DisplayList.record(c -> c.fillRect(new Rect(0, 0, 8, 8), Brush.solid(ink)));
        var layer = new LayerNode(3, new LayerSpec(1, BlendMode.SRC_OVER, new Rect(40, 40, 20, 20), 6),
                new GroupNode(4, List.of()));
        return Scene.of(1, new Size(100, 100), 1, Color.WHITE, new GroupNode(0, List.of(
                new DisplayListNode(1, new Point(x, x), square),
                new DisplayListNode(2, new Point(92, 92), square), layer)));
    }

    /// Captures a wide row of disjoint siblings.
    private static Scene row(List<SceneNode> children) {
        return Scene.of(1, new Size(2048, 10), 1, Color.WHITE, new GroupNode(0, children));
    }

    /// Insertions and removals preserve the relative order of retained siblings.
    @Test void signedSiblingIds() {
        var tape = DisplayList.record(c -> c.fillRect(new Rect(0, 0, 2, 2), Brush.solid(Color.BLACK)));
        var nodes = new ArrayList<SceneNode>();
        for (int i = 1; i <= 256; i++) nodes.add(new DisplayListNode(i, new Point(i * 4, 0), tape));
        for (long id : new long[]{0, -1, Long.MIN_VALUE, Long.MAX_VALUE}) {
            var before = row(nodes);
            nodes.add(10, new DisplayListNode(id, new Point(1100 + (nodes.size() - 256) * 40, 0), tape));
            var after = row(nodes);
            var expected = nodes.get(10).localBounds();
            assertEquals(expected, SceneDamage.computeDamage(before, after));
            assertEquals(expected, SceneDamage.computeDamage(after, before));
        }

        var before = row(nodes);
        Collections.swap(nodes, 10, 13);
        var reordered = row(nodes);
        assertEquals(2, SceneDamage.computeDamageRegion(before, reordered).size());
        assertEquals(nodes.get(10).localBounds().union(nodes.get(13).localBounds()),
                SceneDamage.computeDamage(before, reordered));
        nodes.add(new DisplayListNode(0, new Point(1500, 0), tape));
        var duplicate = row(nodes);
        assertEquals(duplicate.root().localBounds(), SceneDamage.computeDamage(reordered, duplicate));
        assertEquals(duplicate.root().localBounds(), SceneDamage.computeDamage(duplicate, reordered));
    }

    /// The bounding rectangle alone must not trigger the center effect.
    @Test void corners() {
        var before = scene(Color.WHITE, 0);
        var after = scene(Color.BLACK, 0);
        var damage = SceneDamage.computeDamageRegion(before, after);
        assertEquals(2, damage.size());
        assertFalse(damage.intersects(new Rect(40, 40, 20, 20)));
        assertEquals(new Rect(0, 0, 100, 100), SceneDamage.computeDamage(before, after));
        assertTrue(SceneDamage.computeDamageRegion(scene(Color.WHITE, 30), scene(Color.BLACK, 30))
                .intersects(new Rect(50, 50, 1, 1)));
    }
}
