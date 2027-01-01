package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextMarqueeConfig;
import org.glavo.oruto.core.widgets.TextMarqueeMode;
import org.glavo.oruto.core.widgets.TextMarqueeTrigger;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.composition.CompositionRepeat;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.composition.MotionTransformTrack;
import org.glavo.oruto.scene.composition.ScalarMotion;
import org.glavo.oruto.scene.tree.ClipNode;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.scene.tree.SceneNode;
import org.glavo.oruto.scene.tree.TransformNode;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/// Verifies compositor-driven zero-commit single-line marquee playback, zero idle cost,
/// writing-mode direction handling, and reduced-motion / e-paper degradation.
@NotNullByDefault
final class TextMarqueeTest {
    /// Creates an environment with synthetic test fonts.
    private static Environment env() {
        return Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
    }

    /// Samples horizontal translation for {@code slotId} at {@code nowNanos}.
    private static float txAt(Scene scene, long slotId, long nowNanos) {
        var pose = EvaluatedPose.sample(scene, nowNanos);
        int idx = pose.indexOf(slotId);
        assertTrue(idx >= 0, "Missing slotId in EvaluatedPose: " + slotId);
        return pose.m02(idx);
    }

    /// Finds the first {@link DisplayListNode} nested under a {@link TransformNode} inside a {@link ClipNode}.
    private static @Nullable DisplayListNode findMarqueeDisplayList(SceneNode node) {
        if (node instanceof ClipNode clip && clip.child() instanceof TransformNode tf
                && tf.child() instanceof DisplayListNode dl) {
            return dl;
        }
        return switch (node) {
            case GroupNode g -> {
                for (var child : g.children()) {
                    var found = findMarqueeDisplayList(child);
                    if (found != null) yield found;
                }
                yield null;
            }
            case ClipNode c -> findMarqueeDisplayList(c.child());
            case TransformNode t -> findMarqueeDisplayList(t.child());
            default -> null;
        };
    }

    /// Typography and common modifiers preserve the complete marquee configuration.
    @Test void specRetainsMarqueeAcrossModifiers() {
        var config = TextMarqueeConfig.of(TextMarqueeMode.CIRCULAR, TextMarqueeTrigger.ALWAYS,
                32f, Duration.ZERO, 20f);
        var base = Text.of("Long");
        var label = base.marquee(config).fontSize(14f).color(Color.WHITE).maxLines(1)
                .firstLineIndent(2f).testTag("ticker");

        assertEquals(config, ((TextWidget) label.materialize()).marqueeConfig());
        assertEquals(TextMarqueeConfig.NONE, ((TextWidget) base.materialize()).marqueeConfig());
    }

    /// Non-overflowing text installs zero tracks even when configured for continuous circular marquee.
    @Test void nonOverflowingTextInstallsZeroTracks() {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(400, 60), 1f, Color.WHITE);
        var text = TextWidget.of("Hi").maxLines(1).marquee(
                TextMarqueeConfig.of(TextMarqueeMode.CIRCULAR, TextMarqueeTrigger.ALWAYS,
                        48f, Duration.ZERO, 40f));
        ui.mount(BoxWidget.create().child(text).fixedSize(300f, 30f), env());
        ui.commitFrame(1_000_000L);

        assertFalse(text.isMarqueeOverflowing());
        assertFalse(text.isMarqueeActive());
        assertTrue(ui.lastScene().compositionTracks().isEmpty());
    }

    /// Default ON_FOCUS_OR_HOVER stays idle until focus or hover enters the nearest interactive ancestor.
    @Test void defaultTriggerInstallsTrackOnlyOnHoverOrFocus() {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(120, 60), 1f, Color.WHITE);
        var text = TextWidget.of("A very long single line title that overflows").maxLines(1)
                .marquee(TextMarqueeMode.PING_PONG);
        var row = BoxWidget.create().child(text).fixedSize(100f, 30f);
        row.focusable(true);
        ui.mount(row, env());
        ui.commitFrame(1_000_000L);

        assertTrue(text.isMarqueeOverflowing());
        assertFalse(text.isMarqueeActive());
        assertTrue(ui.lastScene().compositionTracks().isEmpty(), "Idle overflowing text must install zero tracks");

        // Hovering the interactive row installs the compositor track.
        row.setPseudoState(PseudoState.HOVERED, true);
        ui.commitFrame(2_000_000L);
        assertTrue(text.isMarqueeActive());
        assertEquals(1, ui.lastScene().compositionTracks().size());

        // Leaving hover removes the track immediately.
        row.setPseudoState(PseudoState.HOVERED, false);
        ui.commitFrame(3_000_000L);
        assertFalse(text.isMarqueeActive());
        assertTrue(ui.lastScene().compositionTracks().isEmpty());

        // Focusing the interactive row activates marquee again.
        assertTrue(ui.focusManager().requestFocus(new FocusTarget(row), FocusOrigin.GAMEPAD));
        ui.commitFrame(4_000_000L);
        assertTrue(text.isMarqueeActive());
        assertEquals(1, ui.lastScene().compositionTracks().size());

        ui.focusManager().clearFocus();
        ui.commitFrame(5_000_000L);
        assertTrue(ui.lastScene().compositionTracks().isEmpty());
    }

    /// PING_PONG pauses at start, translates linearly across overflow distance, pauses at end, and reverses.
    @Test void pingPongSamplesDwellAndReverseOnCompositorClock() {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(120, 60), 1f, Color.WHITE);
        var text = TextWidget.of("ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789").maxLines(1)
                .marquee(TextMarqueeConfig.of(TextMarqueeMode.PING_PONG, TextMarqueeTrigger.ALWAYS,
                        100f, Duration.ofMillis(500), 40f));
        ui.mount(BoxWidget.create().child(text).fixedSize(80f, 30f), env());
        long t0 = 1_000_000L;
        ui.commitFrame(t0);

        var scene = ui.lastScene();
        assertEquals(1, scene.compositionTracks().size());
        var track = assertInstanceOf(MotionTransformTrack.class, scene.compositionTracks().tracks().getFirst());
        var motion = assertInstanceOf(ScalarMotion.Keyframes.class, track.translateX());
        assertEquals(CompositionRepeat.PING_PONG, motion.repeat());

        float distance = text.marqueeNaturalInline() - text.marqueeViewportInline();
        assertTrue(distance > 0f);
        long dwellNanos = 500_000_000L;
        long scrollNanos = Math.round((distance / 100f) * 1e9);
        long halfNanos = dwellNanos + scrollNanos + dwellNanos;

        // Start dwell stays at 0.
        assertEquals(0f, txAt(scene, track.slotId(), t0), 0.5f);
        assertEquals(0f, txAt(scene, track.slotId(), t0 + dwellNanos / 2), 0.5f);
        // Mid-scroll is halfway to -distance.
        assertEquals(-distance * 0.5f, txAt(scene, track.slotId(), t0 + dwellNanos + scrollNanos / 2), 1.5f);
        // End dwell holds at -distance.
        assertEquals(-distance, txAt(scene, track.slotId(), t0 + dwellNanos + scrollNanos + dwellNanos / 2), 1f);
        // Reverse traversal returns smoothly to 0 at 2 * halfNanos.
        assertEquals(0f, txAt(scene, track.slotId(), t0 + halfNanos * 2), 1f);
    }

    /// CIRCULAR records two spaced glyph copies and loops seamlessly across cycleDistance = naturalInline + gap.
    @Test void circularRecordsTwoCopiesAndLoopsCleanly() {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(120, 60), 1f, Color.WHITE);
        var text = TextWidget.of("Scrolling circular marquee label text").maxLines(1)
                .marquee(TextMarqueeConfig.of(TextMarqueeMode.CIRCULAR, TextMarqueeTrigger.ALWAYS,
                        100f, Duration.ZERO, 40f));
        ui.mount(BoxWidget.create().child(text).fixedSize(80f, 30f), env());
        long t0 = 1_000_000L;
        ui.commitFrame(t0);

        var scene = ui.lastScene();
        assertEquals(1, scene.compositionTracks().size());
        var track = assertInstanceOf(MotionTransformTrack.class, scene.compositionTracks().tracks().getFirst());
        var motion = assertInstanceOf(ScalarMotion.Keyframes.class, track.translateX());
        assertEquals(CompositionRepeat.LOOP, motion.repeat());

        float cycle = text.marqueeNaturalInline() + 40f;
        assertEquals(-cycle, motion.stops().getLast().value(), 0.5f);
        var dlNode = findMarqueeDisplayList(scene.root());
        assertNotNull(dlNode);
        assertTrue(dlNode.displayList().commandCount() >= 2,
                "Circular marquee DisplayList must contain both spaced glyph copies");
        long cycleNanos = motion.durationNanos();
        assertEquals(0f, txAt(scene, track.slotId(), t0 + cycleNanos), 0.5f);
    }

    /// RTL scrolls in +X and VERTICAL_RL scrolls along the Y axis.
    @Test void rtlAndVerticalWritingModeScrollAxes() {
        var rtlUi = new UIRuntime();
        rtlUi.configureViewport(new Size(120, 60), 1f, Color.WHITE);
        var rtlText = TextWidget.of("ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789").maxLines(1)
                .marquee(TextMarqueeConfig.of(TextMarqueeMode.PING_PONG, TextMarqueeTrigger.ALWAYS,
                        100f, Duration.ZERO, 20f));
        rtlUi.mount(BoxWidget.create().child(rtlText).fixedSize(80f, 30f),
                env().with(Environment.TEXT_DIRECTION, TextDirection.RTL));
        rtlUi.commitFrame(1_000_000L);
        var rtlTrack = assertInstanceOf(MotionTransformTrack.class,
                rtlUi.lastScene().compositionTracks().tracks().getFirst());
        assertTrue(assertInstanceOf(ScalarMotion.Keyframes.class, rtlTrack.translateX())
                .stops().getLast().value() > 0f, "RTL marquee must scroll toward +X");

        var vertUi = new UIRuntime();
        vertUi.configureViewport(new Size(60, 120), 1f, Color.WHITE);
        var vertText = TextWidget.of("ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789").maxLines(1)
                .marquee(TextMarqueeConfig.of(TextMarqueeMode.PING_PONG, TextMarqueeTrigger.ALWAYS,
                        100f, Duration.ZERO, 20f));
        vertUi.mount(BoxWidget.create().child(vertText).fixedSize(30f, 80f),
                env().with(Environment.WRITING_MODE, WritingMode.VERTICAL_RL));
        vertUi.commitFrame(1_000_000L);
        var vertTrack = assertInstanceOf(MotionTransformTrack.class,
                vertUi.lastScene().compositionTracks().tracks().getFirst());
        assertTrue(assertInstanceOf(ScalarMotion.Keyframes.class, vertTrack.translateY())
                .stops().getLast().value() < 0f, "Vertical marquee must scroll along Y axis");
    }

    /// REDUCED_MOTION and E_PAPER suppress marquee tracks and degrade cleanly to static ELLIPSIS.
    @Test void reducedMotionAndEPaperSuppressMarquee() {
        var rmUi = new UIRuntime();
        rmUi.configureViewport(new Size(120, 60), 1f, Color.WHITE);
        var rmText = TextWidget.of("ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789").maxLines(1)
                .marquee(TextMarqueeConfig.of(TextMarqueeMode.CIRCULAR, TextMarqueeTrigger.ALWAYS,
                        48f, Duration.ZERO, 40f));
        rmUi.mount(BoxWidget.create().child(rmText).fixedSize(80f, 30f),
                env().with(Environment.REDUCED_MOTION, true));
        rmUi.commitFrame(1L);
        assertFalse(rmText.isMarqueeActive());
        assertTrue(rmUi.lastScene().compositionTracks().isEmpty());

        var epUi = new UIRuntime();
        epUi.configureViewport(new Size(120, 60), 1f, Color.WHITE);
        var epText = TextWidget.of("ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789").maxLines(1)
                .marquee(TextMarqueeConfig.of(TextMarqueeMode.CIRCULAR, TextMarqueeTrigger.ALWAYS,
                        48f, Duration.ZERO, 40f));
        epUi.mount(BoxWidget.create().child(epText).fixedSize(80f, 30f),
                env().with(Environment.DISPLAY_MEDIUM, DisplayMedium.E_PAPER));
        epUi.commitFrame(1L);
        assertFalse(epText.isMarqueeActive());
        assertTrue(epUi.lastScene().compositionTracks().isEmpty());
    }
}
