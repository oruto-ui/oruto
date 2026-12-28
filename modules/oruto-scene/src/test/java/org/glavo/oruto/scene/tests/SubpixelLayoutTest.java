package org.glavo.oruto.scene.tests;

import org.glavo.oruto.scene.SubpixelLayout;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

/// Cached and streaming masks use the same triangular filter for unresolved LCD samples.
@NotNullByDefault
final class SubpixelLayoutTest {
    /// The middle tap has twice the weight of each neighbor.
    @Test void aperture() {
        byte[] bytes = {0, 0, -1, 0, 0};
        float[] samples = {0, 0, 1, 0, 0};
        for (int i = 1; i <= 3; i++) {
            assertEquals(i == 2 ? 128 : 64, SubpixelLayout.filter(bytes, i));
            assertEquals(i == 2 ? 128 : 64, SubpixelLayout.filter(samples, i));
        }
    }

    /// Every possible coverage sum rounds to the same byte on both paths.
    @Test void rounding() {
        for (int sum = 0; sum <= 1020; sum++) {
            int b = Math.min(sum / 2, 255), a = Math.min(sum - 2 * b, 255), c = sum - a - 2 * b;
            int actual = SubpixelLayout.filter(new byte[]{(byte) a, (byte) b, (byte) c}, 1);
            assertEquals((sum + 2) / 4, actual);
            assertEquals(actual, SubpixelLayout.filter(new float[]{a / 255f, b / 255f, c / 255f}, 1));
        }
    }
}
