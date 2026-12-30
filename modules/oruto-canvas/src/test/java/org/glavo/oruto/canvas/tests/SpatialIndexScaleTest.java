package org.glavo.oruto.canvas.tests;

import java.util.ArrayList;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.canvas.SpatialIndex;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link SpatialIndex} correctness and culling accuracy across 100,000 items.
@NotNullByDefault
final class SpatialIndexScaleTest {
    /// Inserts 100,000 items across a 100,000 x 100,000 space, queries a small frustum, updates, and removes.
    @Test void handlesOneHundredThousandItems() {
        var index = new SpatialIndex<Integer>();
        int side = 316; // 316 * 316 = 99,856; add 144 more to reach 100,000
        float cell = 100f;
        var boxes = new Rect[100_000];
        for (int i = 0; i < 100_000; i++) {
            int gx = i % side;
            int gy = i / side;
            var box = new Rect(gx * cell, gy * cell, 40f, 40f);
            boxes[i] = box;
            index.insert(i, box);
        }
        assertEquals(100_000, index.size());
        assertFalse(index.totalBounds().isEmpty());

        // Query a 500 x 500 viewport covering 5x5 = 25 cells (0..4, 0..4).
        var hits = new ArrayList<Integer>();
        index.queryRect(new Rect(0f, 0f, 430f, 430f), hits);
        assertEquals(25, hits.size());

        // Update 1,000 items and remove 1,000 items.
        for (int i = 0; i < 1_000; i++) {
            var next = new Rect(boxes[i].x() + 50_000f, boxes[i].y() + 50_000f, 40f, 40f);
            index.update(i, boxes[i], next);
            boxes[i] = next;
        }
        hits.clear();
        index.queryRect(new Rect(0f, 0f, 430f, 430f), hits);
        // Indices 0..999 cover rows 0..3 (side = 316); row 4 (indices 1264..1268) remains inside the query box.
        assertEquals(5, hits.size(), "Moved items must leave no stale hits");

        for (int i = 1_000; i < 2_000; i++) {
            assertTrue(index.remove(i, boxes[i]));
        }
        assertEquals(99_000, index.size());
    }
}
