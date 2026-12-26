package org.glavo.oruto.scene.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.tree.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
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
