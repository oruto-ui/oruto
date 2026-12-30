package org.glavo.oruto.core.tests;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.animation.Easing;
import org.glavo.oruto.core.animation.KeyframePlayer;
import org.glavo.oruto.core.animation.KeyframeTimeline;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests zero-reflection {@link KeyframeTimeline} sampling and {@link KeyframePlayer} playback.
@NotNullByDefault
final class KeyframeTimelineTest {
    /// Sample immutable Java record assembled without reflection.
    private record Pose(float scale, float offsetY, Color tint) {}

    /// Multi-track sampling handles linear, eased, spring, hold, shorter tracks, and OKLab color.
    @Test void multiTrackSamplingAndHold() {
        var accent = Color.srgb(0.2f, 0.5f, 1.0f);
        var b = KeyframeTimeline.<Pose>builder();
        var scale = b.floatTrack(1.0f, t -> t
                .eased(1.2f, Duration.ofMillis(100), Easing.EASE_OUT)
                .spring(1.0f, Duration.ofMillis(300), SpringSpec.SNAPPY));
        var offsetY = b.floatTrack(0f, t -> t
                .linear(-10f, Duration.ofMillis(100))
                .hold(Duration.ofMillis(100)));
        var tint = b.colorTrack(Color.WHITE, t -> t
                .linear(accent, Duration.ofMillis(200))
                .linear(Color.BLACK, Duration.ofMillis(200)));

        var timeline = b.build(s -> new Pose(s.get(scale), s.get(offsetY), s.get(tint)));
        assertEquals(Duration.ofMillis(400), timeline.totalDuration());

        var p0 = timeline.sample(0f);
        assertEquals(1.0f, p0.scale(), 1e-4f);
        assertEquals(0f, p0.offsetY(), 1e-4f);
        assertEquals(Color.WHITE, p0.tint());

        var pMid = timeline.sampleAt(Duration.ofMillis(200));
        assertEquals(-10f, pMid.offsetY(), 1e-4f);
        assertEquals(accent.toSRGB().c0(), pMid.tint().toSRGB().c0(), 1e-3f);

        var pEnd = timeline.sample(1f);
        assertEquals(1.0f, pEnd.scale(), 1e-2f);
        // Shorter offsetY track holds its final value through totalDuration.
        assertEquals(-10f, pEnd.offsetY(), 1e-4f);
        assertEquals(Color.BLACK.toSRGB().c0(), pEnd.tint().toSRGB().c0(), 1e-3f);
    }

    /// KeyframePlayer finishes cleanly with zero idle wakeups and snaps under reduced motion.
    @Test void playerLifecycleAndReducedMotion() {
        var b = KeyframeTimeline.<Float>builder();
        var x = b.floatTrack(0f, t -> t.linear(100f, Duration.ofMillis(200)));
        var timeline = b.build(s -> s.get(x));
        var reduced = new AtomicBoolean(false);
        var trigger = Signal.of(0);
        var root = BoxWidget.create();

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100, 100), 1f, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(0L);

            var player = new KeyframePlayer<>(ui, root.mountScope(), timeline, reduced::get)
                    .bindTrigger(trigger);
            assertFalse(player.isPlaying());
            assertEquals(0f, player.currentValue(), 1e-4f);

            player.play();
            assertTrue(player.isPlaying());
            player.tick(0L);
            player.tick(100_000_000L);
            assertEquals(50f, player.currentValue(), 1e-3f);
            assertTrue(player.isActive());

            player.tick(250_000_000L);
            assertEquals(100f, player.currentValue(), 1e-3f);
            assertFalse(player.isPlaying());
            assertFalse(player.isActive());

            // Reduced motion jumps straight to completion.
            reduced.set(true);
            player.reset();
            assertEquals(0f, player.currentValue(), 1e-4f);
            player.play();
            assertEquals(100f, player.currentValue(), 1e-3f);
            assertFalse(player.isPlaying());
        }
    }
}
