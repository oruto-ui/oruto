package org.glavo.oruto.theme.material3.tests;

import java.time.Duration;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.ActivityMode;
import org.glavo.oruto.core.widgets.ActivityWidget;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.material3.M3ProgressStyle;
import org.glavo.oruto.theme.material3.M3Styles;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.widgets.ProgressBarWidget;
import org.glavo.oruto.widgets.ProgressRingWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies wavy linear and circular progress measurement bounds, amplitude tapering, reduced-motion fallback,
/// and zero active tickers when disabled, unmounted, or hidden inside {@link ActivityMode#HIDDEN}.
@NotNullByDefault
final class M3WavyProgressTest {
    /// Checks wavy linear and circular preferred block extents expand to fit peaks without clipping.
    @Test
    void wavyMeasurementBounds() {
        var flatBar = ProgressBarWidget.of(0.5f);
        var wavyBar = ProgressBarWidget.of(0.5f);
        wavyBar.use(M3Styles.progressStyle(M3ProgressStyle.WAVY));

        try (var h = HeadlessTestPlatform.create(new Size(320f, 120f), 1f, Color.WHITE)) {
            h.mount(org.glavo.oruto.core.widgets.ColumnWidget.create()
                    .crossAxisAlignment(org.glavo.oruto.core.widgets.CrossAxisAlignment.START)
                    .children(flatBar), Material3Theme.light().environment());
            assertEquals(4f, Objects.requireNonNull(flatBar.layoutGeometry()).logicalBounds().height(), 0.1f);
        }
        try (var h = HeadlessTestPlatform.create(new Size(320f, 120f), 1f, Color.WHITE)) {
            h.mount(org.glavo.oruto.core.widgets.ColumnWidget.create()
                    .crossAxisAlignment(org.glavo.oruto.core.widgets.CrossAxisAlignment.START)
                    .children(wavyBar), Material3Theme.light().environment());
            // Default linear stroke (4dp) + 2 * amplitude (3dp) + 2dp = 12dp.
            assertEquals(12f, Objects.requireNonNull(wavyBar.layoutGeometry()).logicalBounds().height(), 0.1f);
        }

        var wavyRing = ProgressRingWidget.of(0.5f);
        wavyRing.use(M3Styles.progressStyle(M3ProgressStyle.WAVY));
        try (var h = HeadlessTestPlatform.create(new Size(120f, 120f), 1f, Color.WHITE)) {
            h.mount(org.glavo.oruto.core.widgets.ColumnWidget.create()
                    .crossAxisAlignment(org.glavo.oruto.core.widgets.CrossAxisAlignment.START)
                    .children(wavyRing), Material3Theme.light().environment());
            // Default circular diameter 40dp + 2 * amplitude (1.6dp) = 43.2dp.
            assertEquals(43.2f, Objects.requireNonNull(wavyRing.layoutGeometry()).logicalBounds().height(), 0.2f);
        }
    }

    /// Checks determinate wavy progress renders cleanly at `0.0`, `0.5`, and `1.0` and keeps zero tickers at endpoints.
    @Test
    void determinateTaperingAndEndpointTickers() {
        var progress = Signal.ofFloat(0.0f);
        var bar = ProgressBarWidget.controlled(progress);
        bar.use(M3Styles.progressStyle(M3ProgressStyle.WAVY));
        try (var h = HeadlessTestPlatform.create(new Size(320f, 80f), 1f, Color.WHITE)) {
            h.mount(BoxWidget.create().width(240f).child(bar), Material3Theme.light().environment());
            assertEquals(0, h.runtime().activeTickers());

            progress.set(0.5f);
            h.commit();
            assertTrue(h.runtime().activeTickers() > 0);
            h.advanceTime(Duration.ofMillis(100));
            h.commit();
            assertNotNull(h.runtime().lastScene());

            progress.set(1.0f);
            h.commit();
            assertEquals(0, h.runtime().activeTickers());
        }
    }

    /// Checks wavy indeterminate linear and circular progress register zero tickers under reduced motion or disabled.
    @Test
    void reducedMotionAndDisabledRegisterZeroTickers() {
        var reducedEnv = Material3Theme.builder()
                .motion(Material3MotionScheme.REDUCED)
                .build()
                .environment()
                .with(Environment.REDUCED_MOTION, true);

        var bar = ProgressBarWidget.indeterminate();
        bar.use(M3Styles.progressStyle(M3ProgressStyle.WAVY));
        try (var h = HeadlessTestPlatform.create(new Size(320f, 80f), 1f, Color.WHITE)) {
            h.mount(BoxWidget.create().width(240f).child(bar), reducedEnv);
            assertEquals(0, h.runtime().activeTickers());
            assertNotNull(h.runtime().lastScene());
        }

        var ring = ProgressRingWidget.indeterminate();
        ring.use(M3Styles.progressStyle(M3ProgressStyle.WAVY));
        ring.disabled(true);
        try (var h = HeadlessTestPlatform.create(new Size(120f, 120f), 1f, Color.WHITE)) {
            h.mount(BoxWidget.create().child(ring), Material3Theme.light().environment());
            assertEquals(0, h.runtime().activeTickers());
            assertNotNull(h.runtime().lastScene());
        }
    }

    /// Checks switching an ancestor {@link ActivityWidget} to {@link ActivityMode#HIDDEN} suspends wavy tickers.
    @Test
    void hiddenActivitySuspendsWavyTickers() {
        var mode = Signal.of(ActivityMode.VISIBLE);
        var ring = ProgressRingWidget.indeterminate();
        ring.use(M3Styles.progressStyle(M3ProgressStyle.WAVY));
        var activity = ActivityWidget.of(mode, BoxWidget.create().child(ring));

        try (var h = HeadlessTestPlatform.create(new Size(120f, 120f), 1f, Color.WHITE)) {
            h.mount(activity, Material3Theme.light().environment());
            assertTrue(h.runtime().activeTickers() > 0);

            mode.set(ActivityMode.HIDDEN);
            h.commit();
            assertEquals(0, h.runtime().activeTickers());

            mode.set(ActivityMode.VISIBLE);
            h.commit();
            assertTrue(h.runtime().activeTickers() > 0);
        }
    }
}
