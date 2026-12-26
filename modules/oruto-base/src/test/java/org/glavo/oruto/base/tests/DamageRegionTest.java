package org.glavo.oruto.base.tests;

import org.glavo.oruto.base.geometry.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import java.util.BitSet;
import java.util.List;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

/// Checks conservative logical joins and exact physical coverage.
@NotNullByDefault
final class DamageRegionTest {
    /// Gaps do not sample unrelated effects.
    @Test void logical() {
        var a = new Rect(0, 0, 10, 10);
        var b = new Rect(90, 90, 10, 10);
        var damage = DamageRegion.of(List.of(a, b, Rect.EMPTY, new Rect(1, 1, 1, 1)));
        assertEquals(2, damage.size());
        assertEquals(200, damage.totalArea());
        assertFalse(damage.intersects(new Rect(40, 40, 10, 10)));
        assertEquals(DamageRegion.of(a), damage.intersect(a));
        assertEquals(1, DamageRegion.of(a).union(new Rect(8, 8, 20, 20)).size());
        assertEquals(1, DamageRegion.of(a).union(new Rect(10, 0, 10, 9)).size());
        assertEquals(1, DamageRegion.of(a).union(new Rect(11, 0, 10, 10)).size());
        var capped = DamageRegion.builder(2).add(a).add(b).add(new Rect(20, 0, 10, 10)).build();
        assertEquals(List.of(new Rect(0, 0, 30, 10), b), capped.rects());
    }

    /// Subtraction preserves holes and cannot round up.
    @Test void holes() {
        var full = IntDamageRegion.of(new IntRect(0, 0, 100, 100));
        var hole = full.subtract(new IntRect(25, 25, 50, 50));
        assertEquals(4, hole.size());
        assertEquals(7500, hole.totalPixels());
        assertEquals(2, full.subtract(new IntRect(-5, -5, 10, 10)).size());
        assertEquals(full, full.subtract(new IntRect(100, 0, 1, 1)));
        assertEquals(IntDamageRegion.EMPTY, full.subtract(full));
        assertEquals(2500, full.subtract(hole).totalPixels());
        assertEquals(full, hole.union(new IntRect(25, 25, 50, 50)));
    }

    /// Compares arbitrary operations against a pixel mask.
    @Test void randomOperations() {
        var random = new Random(46);
        var region = IntDamageRegion.EMPTY;
        var expected = new BitSet();
        for (int i = 0; i < 300; i++) {
            var r = new IntRect(random.nextInt(32), random.nextInt(32), random.nextInt(16), random.nextInt(16));
            boolean add = random.nextBoolean();
            region = add ? region.union(r) : region.subtract(r);
            for (int y = r.y(); y < r.bottom(); y++) expected.set(y * 48 + r.x(), y * 48 + r.right(), add);
            verify(region, expected, 48);
            var bounded = IntDamageRegion.EMPTY.unionBounded(region, 5);
            assertTrue(bounded.size() <= 5);
            assertTrue(region.subtract(bounded).isEmpty());
        }
    }

    /// Ensures both exact membership and lack of double counting.
    private static void verify(IntDamageRegion region, BitSet expected, int width) {
        var actual = new BitSet();
        for (var r : region.rects()) {
            for (int y = r.y(); y < r.bottom(); y++) actual.set(y * width + r.x(), y * width + r.right());
        }
        assertEquals(expected, actual);
        assertEquals(expected.cardinality(), region.totalPixels());
    }

    /// Runs straddle word boundaries and the final partial column and row.
    @Test void bitmap() {
        int width = 1366, height = 767, pitch = 43, rows = 24;
        for (int mode = 0; mode < 3; mode++) {
            long[] bits = new long[Math.ceilDiv(pitch * rows, 64)];
            var expected = new BitSet();
            for (int y = 0; y < rows; y++) for (int x = 0; x < pitch; x++) {
                int tile = y * pitch + x;
                if (mode == 0 ? tile == 0 || tile == pitch * rows - 1
                        : mode == 1 ? x == 0 || y == rows - 1 : (x + y) % 2 == 0) {
                    bits[tile >>> 6] |= 1L << tile;
                    for (int j = y * 32; j < Math.min(height, y * 32 + 32); j++)
                        expected.set(j * width + x * 32, j * width + Math.min(width, x * 32 + 32));
                }
            }
            var region = IntDamageRegion.fromTileBitmap(bits, pitch, rows, width, height);
            verify(region, expected, width);
            assertEquals(mode == 2 ? 516 : 2, region.size());
        }
    }

    /// Exact overhead threshold, transitive 3-rect absorption, hard limits, validation and fragmentation guard.
    @Test void coalesceForTransfer() {
        var left = new IntRect(0, 0, 32, 32);
        var right = new IntRect(64, 0, 32, 32);
        var twoTiles = IntDamageRegion.of(List.of(left, right));
        assertEquals(List.of(new IntRect(0, 0, 96, 32)), twoTiles.coalesceForTransfer(1024, Integer.MAX_VALUE).rects());
        assertEquals(List.of(left, right), twoTiles.coalesceForTransfer(1023, Integer.MAX_VALUE).rects());
        assertEquals(List.of(new IntRect(0, 0, 96, 32)), twoTiles.coalesceForTransfer(0, 1).rects());

        // Joining left and farRight transitively absorbs middle (k = 3, saving 2 transfers).
        var middle = new IntRect(40, 20, 24, 24);
        var farRight = new IntRect(72, 0, 32, 32);
        var triple = IntDamageRegion.of(List.of(left, middle, farRight));
        // (left, middle) and (middle, farRight) each waste 1216 px (k = 2).
        // (left, farRight) absorbs middle into 104x44 = 4576 px, covered = 2624 px, waste = 1952 px (k = 3).
        // At overhead 976: score(k=3) = 1952 - 2 * 976 = 0 (merges). At 975: all scores > 0 (stays 3).
        assertEquals(List.of(new IntRect(0, 0, 104, 44)), triple.coalesceForTransfer(976, Integer.MAX_VALUE).rects());
        assertEquals(3, triple.coalesceForTransfer(975, Integer.MAX_VALUE).size());

        // Hard transfer limits prevent merging even when overhead or maxRegions would otherwise collapse.
        assertEquals(2, twoTiles.coalesceForTransfer(100_000, 1, 64, 64, Long.MAX_VALUE).size());
        assertEquals(2, twoTiles.coalesceForTransfer(100_000, 1, 128, 31, Long.MAX_VALUE).size());
        assertEquals(2, twoTiles.coalesceForTransfer(100_000, 1, 128, 64, 3071).size());
        assertEquals(1, twoTiles.coalesceForTransfer(100_000, 1, 96, 32, 3072).size());

        // Signed-long overflow guard when overhead is near Long.MAX_VALUE.
        assertEquals(1, triple.coalesceForTransfer(Long.MAX_VALUE, Integer.MAX_VALUE).size());

        // Parameter validation.
        assertThrows(IllegalArgumentException.class, () -> twoTiles.coalesceForTransfer(-1, 1));
        assertThrows(IllegalArgumentException.class, () -> twoTiles.coalesceForTransfer(0, 0));
        assertThrows(IllegalArgumentException.class, () -> twoTiles.coalesceForTransfer(0, 1, 0, 32, 1024));
        assertThrows(IllegalArgumentException.class, () -> twoTiles.coalesceForTransfer(0, 1, 32, 0, 1024));
        assertThrows(IllegalArgumentException.class, () -> twoTiles.coalesceForTransfer(0, 1, 32, 32, 0));

        // Fragmentation guard on a 200-rect checkerboard keeps invariants intact.
        var checker = new java.util.ArrayList<IntRect>();
        for (int row = 0; row < 20; row++) {
            for (int col = 0; col < 10; col++) {
                checker.add(new IntRect((col * 2 + (row & 1)) * 16, row * 16, 16, 16));
            }
        }
        var dense = IntDamageRegion.of(checker);
        assertEquals(200, dense.size());
        var coalesced = dense.coalesceForTransfer(256, 32);
        assertTrue(coalesced.size() <= 32);
        assertTrue(dense.subtract(coalesced).isEmpty());
        verifyDisjointRowMajor(coalesced);

        // Fragmentation guard with maxRegions >= 64 avoids collapsing to full bounds.
        var bounded = dense.coalesceForTransfer(0, 80);
        assertTrue(bounded.size() <= 80);
        assertTrue(dense.subtract(bounded).isEmpty());
        verifyDisjointRowMajor(bounded);
    }

    /// Asserts strict pairwise disjointness and row-major ordering.
    private static void verifyDisjointRowMajor(IntDamageRegion region) {
        var list = region.rects();
        long sum = 0;
        for (int i = 0; i < list.size(); i++) {
            var a = list.get(i);
            sum += (long) a.width() * a.height();
            if (i > 0) {
                var prev = list.get(i - 1);
                assertTrue(prev.y() < a.y() || (prev.y() == a.y() && prev.x() < a.x()));
            }
            for (int j = i + 1; j < list.size(); j++) {
                assertFalse(a.intersects(list.get(j)));
            }
        }
        assertEquals(sum, region.totalPixels());
    }
}
