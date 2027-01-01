package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Random;
import org.glavo.oruto.core.data.ListChange;
import org.glavo.oruto.core.data.ListDelta;
import org.glavo.oruto.core.scroll.VariableExtentIndex;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Slice 110B incremental tail appends and Fenwick prefix sums on {@link VariableExtentIndex}.
@NotNullByDefault
final class VariableExtentIndexAppendTest {
    @Test
    void appendTwentyThousandAndUpdateRandomMatchesLinearPrefixSums() {
        int n = 20_000;
        double[] expected = new double[n];
        var index = VariableExtentIndex.EMPTY;
        var rng = new Random(42L);

        for (int i = 0; i < n; i++) {
            float est = 20f + (i % 5) * 12f;
            expected[i] = est;
            index = index.append("k" + i, est);
        }
        assertEquals(n, index.size());

        for (int u = 0; u < 500; u++) {
            int pos = rng.nextInt(n);
            float next = 10f + rng.nextInt(150);
            expected[pos] = next;
            index.setMeasuredExtent(pos, next);
        }

        double prefix = 0d;
        for (int i = 0; i < n; i++) {
            assertEquals(prefix, index.top(i), 1e-4, "top mismatch at " + i);
            if (i % 997 == 0) {
                assertEquals(i, index.indexAt(prefix + 0.01d), "indexAt mismatch at " + i);
            }
            prefix += expected[i];
        }
        assertEquals(prefix, index.totalExtent(), 1e-3);
        assertEquals(n - 1, index.indexAt(prefix - 0.5d));
    }

    /// Rejects duplicate keys in tail-only batches atomically without mutating the index.
    @Test
    void applyDeltaRejectsDuplicateKeysInTailOnlyBatchAtomically() {
        var index = VariableExtentIndex.EMPTY
                .append("k0", 20f)
                .append("k1", 20f);
        var colliding = new ListDelta<>(
                1L, 2L,
                List.of(new ListChange.Inserted<>(2, List.of("k2", "k0"))),
                List.of("k0", "k1", "k2", "k0"));
        assertNull(VariableExtentIndex.applyDelta(index, colliding, colliding.snapshot(), k -> k, 20f));
        assertEquals(2, index.size());
        assertNull(index.indexOf("k2"));
        assertEquals(List.of("k0", "k1"), index.keys());

        var intraBatchDup = new ListDelta<>(
                1L, 2L,
                List.of(new ListChange.Inserted<>(2, List.of("k2", "k2"))),
                List.of("k0", "k1", "k2", "k2"));
        assertNull(VariableExtentIndex.applyDelta(index, intraBatchDup, intraBatchDup.snapshot(), k -> k, 20f));
        assertEquals(2, index.size());
        assertNull(index.indexOf("k2"));
        assertEquals(List.of("k0", "k1"), index.keys());
    }
}
