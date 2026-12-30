package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Random;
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
}
