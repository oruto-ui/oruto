package org.glavo.oruto.scene.tests;

import org.glavo.oruto.scene.SubpixelLayout;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

/// Cached and streaming masks cover the same one-pixel aperture.
@NotNullByDefault
final class SubpixelLayoutTest {
    /// Each third contributes the same energy, including unsigned high samples.
    @Test void aperture() {
        byte[] bytes = {0, 0, -1, 0, 0};
        float[] samples = {0, 0, 1, 0, 0};
        for (int i = 1; i <= 3; i++) {
            assertEquals(85, SubpixelLayout.filter(bytes, i));
            assertEquals(85, SubpixelLayout.filter(samples, i));
        }
    }

    /// Every possible coverage sum rounds to the same byte on both paths.
    @Test void rounding() {
        for (int sum = 0; sum <= 765; sum++) {
            int a = Math.min(sum, 255), b = Math.min(sum - a, 255), c = sum - a - b;
            int actual = SubpixelLayout.filter(new byte[]{(byte) a, (byte) b, (byte) c}, 1);
            assertEquals((sum + 1) / 3, actual);
            assertEquals(actual, SubpixelLayout.filter(new float[]{a / 255f, b / 255f, c / 255f}, 1));
        }
    }
}
