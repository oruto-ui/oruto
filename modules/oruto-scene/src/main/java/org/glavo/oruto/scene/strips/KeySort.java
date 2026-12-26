package org.glavo.oruto.scene.strips;

import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;

/// Stable ascending sort by the signed upper word, preserving input order for equal keys.
@NotNullByDefault
final class KeySort {
    /// Reusable output for a byte pass.
    private long[] scratch = new long[0];
    /// Frequencies converted to output cursors.
    private final int[] buckets = new int[256];

    /// Sorts a live prefix, skipping uniform bytes and already ordered inputs.
    void sort(long[] keys, int size) {
        if (size <= 48) {
            for (int i = 1; i < size; i++) {
                long key = keys[i];
                int j = i;
                while (j > 0 && (keys[j - 1] >> 32) > (key >> 32)) {
                    keys[j] = keys[j - 1];
                    j--;
                }
                keys[j] = key;
            }
            return;
        }
        int previous = (int) (keys[0] >> 32), changed = 0;
        boolean sorted = true;
        for (int i = 1; i < size; i++) {
            int key = (int) (keys[i] >> 32);
            changed |= key ^ previous;
            sorted &= key >= previous;
            previous = key;
        }
        if (sorted) return;
        if (scratch.length < size) scratch = new long[keys.length];
        long[] from = keys, to = scratch;
        for (int shift = 32; shift < 64; shift += 8) {
            if ((changed & (255 << (shift - 32))) == 0) continue;
            Arrays.fill(buckets, 0);
            int sign = shift == 56 ? 128 : 0;
            for (int i = 0; i < size; i++) buckets[((int) (from[i] >>> shift) & 255) ^ sign]++;
            int offset = 0;
            for (int i = 0; i < 256; i++) {
                int count = buckets[i];
                buckets[i] = offset;
                offset += count;
            }
            for (int i = 0; i < size; i++) {
                long key = from[i];
                to[buckets[((int) (key >>> shift) & 255) ^ sign]++] = key;
            }
            long[] swap = from;
            from = to;
            to = swap;
        }
        if (from != keys) System.arraycopy(from, 0, keys, 0, size);
    }
}
