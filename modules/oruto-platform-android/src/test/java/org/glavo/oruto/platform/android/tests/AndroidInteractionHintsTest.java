package org.glavo.oruto.platform.android.tests;

import java.time.Duration;
import org.glavo.oruto.platform.android.internal.AndroidInteractionHints;
import org.glavo.oruto.spi.host.InteractionHints;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests for Android `ViewConfiguration` mapping into {@link InteractionHints}.
@NotNullByDefault
final class AndroidInteractionHintsTest {
    /// Verifies pixel-to-dp scaling and fallback defaults.
    @Test
    void mapsViewConfigurationValues() {
        var hints = AndroidInteractionHints.fromViewConfiguration(300, 24f, 96f, 400, 3f);
        assertEquals(Duration.ofMillis(300), hints.doubleClickInterval());
        assertEquals(8f, hints.touchDragDistanceDp());
        assertEquals(32f, hints.touchDoubleClickDistanceDp());
        assertEquals(Duration.ofMillis(400), hints.longPressDuration());

        var fallback = AndroidInteractionHints.fromViewConfiguration(0, -1f, Float.NaN, 0, 0f);
        assertEquals(InteractionHints.DEFAULT, fallback);
    }
}
