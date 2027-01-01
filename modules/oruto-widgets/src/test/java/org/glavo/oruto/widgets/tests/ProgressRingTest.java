package org.glavo.oruto.widgets.tests;

import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.ActivityMode;
import org.glavo.oruto.core.widgets.ActivityWidget;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeMotion;
import org.glavo.oruto.widgets.DefaultWidgetSkins;
import org.glavo.oruto.widgets.ProgressRing;
import org.glavo.oruto.widgets.ProgressRingWidget;
import org.glavo.oruto.widgets.Tone;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests determinate and indeterminate {@link ProgressRing} and {@link ProgressRingWidget}.
@NotNullByDefault
final class ProgressRingTest {
    private static Environment baseEnv(boolean reducedMotion) {
        return DefaultWidgetSkins.apply(Theme.from(Environment.empty())).environment()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Environment.LOCALE, Locale.ENGLISH)
                .with(Environment.REDUCED_MOTION, reducedMotion);
    }

    private static boolean hasNonUniformPixels(HeadlessTestPlatform h) {
        try (var px = h.renderPixels(SceneRenderResources.EMPTY)) {
            var seg = px.segment();
            var intLayout = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);
            int first = seg.get(intLayout, 0);
            for (long i = 4; i < seg.byteSize(); i += 4) {
                if (seg.get(intLayout, i) != first) return true;
            }
        }
        return false;
    }

    @Test
    void determinateRingValidatesUpdatesSemanticsAndZeroIdleCost() {
        assertThrows(IllegalArgumentException.class, () -> ProgressRingWidget.of(-0.1f));
        assertThrows(IllegalArgumentException.class, () -> ProgressRingWidget.of(1.1f));
        assertThrows(IllegalArgumentException.class, () -> ProgressRingWidget.of(Float.NaN));

        var progress = Signal.ofFloat(0.25f);
        var ring = (ProgressRingWidget) ProgressRing.controlled(progress)
                .size(ControlSize.L)
                .strokeWidth(4f)
                .tone(Tone.POSITIVE)
                .label("Uploading")
                .center(Text.of("25%"))
                .testTag("ring")
                .materialize();

        try (var h = HeadlessTestPlatform.create(new Size(80f, 80f), 1f, Color.WHITE)) {
            h.mount(org.glavo.oruto.core.widgets.FlexWidget.create(
                    org.glavo.oruto.core.widgets.FlexDirection.ROW).children(ring), baseEnv(true));
            assertEquals(0, h.runtime().activeTickers(), "Determinate ring must keep zero active tickers");
            assertEquals(48f, Objects.requireNonNull(ring.layoutGeometry()).logicalBounds().width(), 0.01f);
            assertEquals(SemanticRole.PROGRESS_BAR, ring.semanticRole());
            assertEquals(0.0, ring.semanticValueMin());
            assertEquals(1.0, ring.semanticValueMax());
            assertEquals(0.25, ring.semanticValueNow());
            assertTrue(hasNonUniformPixels(h));

            progress.set(0.75f);
            h.commit();
            assertEquals(0.75, ring.semanticValueNow());
            assertEquals(0, ring.measureCount(), "Value updates must be paint-only without relayout");
            assertEquals(0, h.runtime().activeTickers());
        }
    }

    @Test
    void indeterminateRingRespectsReducedMotionAndHibernation() {
        var mode = Signal.of(ActivityMode.VISIBLE);
        var ring = ProgressRingWidget.indeterminate();
        var activity = ActivityWidget.of(mode, ring);

        try (var h = HeadlessTestPlatform.create(new Size(64f, 64f), 1f, Color.WHITE)) {
            h.mount(activity, baseEnv(false));
            assertEquals(0, h.runtime().activeTickers(),
                    "Default skin indeterminate ring uses compositor rotation with zero UI tickers");
            assertTrue(hasNonUniformPixels(h));

            // Hibernating stops independent composition cleanly.
            mode.set(ActivityMode.HIDDEN);
            h.commit();
            assertEquals(0, h.runtime().activeTickers());

            // Reduced motion also keeps zero tickers and paints a static fallback arc.
            h.mount(ProgressRingWidget.indeterminate(), baseEnv(true));
            assertEquals(0, h.runtime().activeTickers());
            assertTrue(hasNonUniformPixels(h));
        }

        // Verify explicit diameter/track visibility options across themes.
        for (boolean track : List.of(true, false)) {
            try (var h = HeadlessTestPlatform.create(new Size(64f, 64f), 1f, Color.WHITE)) {
                var r = ProgressRing.of(0.6f).diameter(36f).trackVisible(track).materialize();
                h.mount(org.glavo.oruto.core.widgets.FlexWidget.create(
                        org.glavo.oruto.core.widgets.FlexDirection.ROW).children(r), baseEnv(true));
                assertEquals(36f, Objects.requireNonNull(r.layoutGeometry()).logicalBounds().width(), 0.01f);
                assertTrue(hasNonUniformPixels(h));
            }
        }
    }
}
