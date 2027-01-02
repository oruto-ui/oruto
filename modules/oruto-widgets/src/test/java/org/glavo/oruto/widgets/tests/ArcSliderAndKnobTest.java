package org.glavo.oruto.widgets.tests;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeMotion;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.ArcDragMode;
import org.glavo.oruto.widgets.ArcSlider;
import org.glavo.oruto.widgets.ArcSliderWidget;
import org.glavo.oruto.widgets.Scale;
import org.glavo.oruto.widgets.ScaleMode;
import org.glavo.oruto.widgets.ScaleSection;
import org.glavo.oruto.widgets.Tone;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link ArcSlider}, {@link ArcSliderWidget}, and rotary knob presets for circular drag math,
/// dead-gap wrap-jump clamping, Shift fine-tuning, hollow-center passthrough, rotary detents,
/// disabled guards, semantics, and reduced-motion zero-ticker behavior.
@NotNullByDefault
final class ArcSliderAndKnobTest {
    /// Creates a pointer event in viewport logical coordinates.
    private static PointerEvent pointer(UIRuntime ui, int id, PointerKind kind, PointerAction action,
                                        float x, float y, int modifiers, long nanos) {
        return new PointerEvent(id, kind, StylusTool.NONE, action, x, y,
                0f, 0f, 0f, false, action == PointerAction.DOWN ? 0 : 0, 1, modifiers,
                nanos, ui.surfaceGeneration(), ui.commitVersion());
    }

    /// Circular drag clamps strictly at 100% when crossing the bottom dead gap instead of jumping to 0%.
    @Test void circularDragProtectsAgainstGapWrapJump() {
        var slider = ArcSliderWidget.of(0.0, 100.0, 0.0)
                .dragMode(ArcDragMode.CIRCULAR)
                .angleRange(135f, 270f);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200, 200), 1f, Color.WHITE);
            ui.mount(slider);
            ui.commitFrame(0L);
            var entry = ui.lastHitTestSnapshot().entry(slider, ArcSliderWidget.TRACK);
            assertNotNull(entry);
            float cx = entry.worldBounds().centerX();
            float cy = entry.worldBounds().centerY();
            float r = slider.resolvedRadius(entry.worldBounds(), 6f);

            // Click near 95% (slightly before end angle 405° = 45°).
            double nearEnd = Math.toRadians(135.0 + 270.0 * 0.95);
            ui.inputDispatcher().dispatch(pointer(ui, 1, PointerKind.MOUSE, PointerAction.DOWN,
                    cx + (float) Math.cos(nearEnd) * r, cy + (float) Math.sin(nearEnd) * r, 0, 1_000_000L));
            assertTrue(slider.value() > 90.0 && slider.value() < 100.0,
                    "Expected initial click near 95%, got " + slider.value());

            // Drag clockwise into the dead gap (60° -> 100° -> past start at 140°): MUST stay clamped at 100%.
            for (double deg : new double[]{60.0, 90.0, 115.0, 140.0}) {
                double rad = Math.toRadians(deg);
                ui.inputDispatcher().dispatch(pointer(ui, 1, PointerKind.MOUSE, PointerAction.MOVE,
                        cx + (float) Math.cos(rad) * r, cy + (float) Math.sin(rad) * r, 0, 2_000_000L));
                assertEquals(100.0, slider.value(), 1e-6,
                        "Crossing dead gap at " + deg + " deg must clamp at max (never jump to 0)");
            }

            // Drag back counter-clockwise onto active arc at 35° (~96%).
            double backRad = Math.toRadians(35.0);
            ui.inputDispatcher().dispatch(pointer(ui, 1, PointerKind.MOUSE, PointerAction.MOVE,
                    cx + (float) Math.cos(backRad) * r, cy + (float) Math.sin(backRad) * r, 0, 3_000_000L));
            assertTrue(slider.value() > 90.0 && slider.value() < 100.0,
                    "Dragging back onto active arc should smoothly resume, got " + slider.value());

            ui.inputDispatcher().dispatch(pointer(ui, 1, PointerKind.MOUSE, PointerAction.UP,
                    cx + (float) Math.cos(backRad) * r, cy + (float) Math.sin(backRad) * r, 0, 4_000_000L));
        }
    }

    /// VERTICAL_LINEAR drag adjusts value smoothly and applies 0.1x precision while Shift is held.
    @Test void verticalLinearDragSupportsShiftFineTuning() {
        var knob = ArcSliderWidget.knob(0.0, 100.0, 50.0);
        assertEquals(ArcDragMode.VERTICAL_LINEAR, knob.dragMode());
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(160, 160), 1f, Color.WHITE);
            ui.mount(knob);
            ui.commitFrame(0L);
            var entry = ui.lastHitTestSnapshot().entry(knob, null);
            assertNotNull(entry);
            float cx = entry.worldBounds().centerX();
            float cy = entry.worldBounds().centerY();

            // Drag up 75px without Shift -> +50% (50 -> 100).
            ui.inputDispatcher().dispatch(pointer(ui, 1, PointerKind.MOUSE, PointerAction.DOWN,
                    cx, cy, 0, 1_000_000L));
            ui.inputDispatcher().dispatch(pointer(ui, 1, PointerKind.MOUSE, PointerAction.MOVE,
                    cx, cy - 75f, 0, 2_000_000L));
            assertEquals(100.0, knob.value(), 1e-3);
            ui.inputDispatcher().dispatch(pointer(ui, 1, PointerKind.MOUSE, PointerAction.UP,
                    cx, cy - 75f, 0, 3_000_000L));

            // Reset via double-click or direct move; test Shift fine-tuning from 50.
            var fineKnob = ArcSliderWidget.knob(0.0, 100.0, 50.0);
            ui.mount(fineKnob);
            ui.commitFrame(4_000_000L);
            var e2 = ui.lastHitTestSnapshot().entry(fineKnob, null);
            assertNotNull(e2);
            ui.inputDispatcher().dispatch(pointer(ui, 2, PointerKind.MOUSE, PointerAction.DOWN,
                    e2.worldBounds().centerX(), e2.worldBounds().centerY(), 0, 5_000_000L));
            ui.inputDispatcher().dispatch(pointer(ui, 2, PointerKind.MOUSE, PointerAction.MOVE,
                    e2.worldBounds().centerX(), e2.worldBounds().centerY() - 75f, KeyEvent.SHIFT, 6_000_000L));
            assertEquals(55.0, fineKnob.value(), 1e-3);
            ui.inputDispatcher().dispatch(pointer(ui, 2, PointerKind.MOUSE, PointerAction.UP,
                    e2.worldBounds().centerX(), e2.worldBounds().centerY() - 75f, KeyEvent.SHIFT, 7_000_000L));
        }
    }

    /// Ring slider HitShape.annulus passes hollow-center clicks through to behind siblings and centerContent.
    @Test void ringSliderPassesHollowCenterClicksThrough() {
        var centerClicks = new AtomicInteger();
        var behind = BoxWidget.create().fixedSize(140f, 140f).hitTestPolicy(HitTestPolicy.OPAQUE);
        var ring = ArcSliderWidget.of(0.0, 100.0, 40.0);
        ring.fixedSize(140f, 140f);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(140, 140), 1f, Color.WHITE);
            ui.mount(StackWidget.create().children(behind, ring));
            ui.commitFrame(0L);
            var hits = ui.lastHitTestSnapshot();
            assertNotNull(hits);
            assertSame(behind, hits.hitTest(70f, 70f, PointerKind.MOUSE).widget(),
                    "Hollow center must pass through ring slider to behind sibling");
            assertSame(ring, hits.hitTest(70f, 10f, PointerKind.MOUSE).widget(),
                    "Top of arc ring must resolve to ArcSliderWidget");
        }

        // Interactive centerContent receives clicks inside the hollow center.
        var button = ActionButtonWidget.of("Mute", centerClicks::incrementAndGet);
        var withCenter = ArcSlider.of(0.0, 100.0, 50.0)
                .centerContent(() -> button)
                .scale(Scale.of(0.0, 100.0).mode(ScaleMode.ROUND_OUTER).showLabels(false))
                .materialize();
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(160, 160), 1f, Color.WHITE);
            ui.mount(withCenter);
            ui.commitFrame(0L);
            var hits = ui.lastHitTestSnapshot();
            assertNotNull(hits);
            var bEntry = hits.entry(button, null);
            assertNotNull(bEntry);
            assertSame(button, hits.hitTest(bEntry.worldBounds().centerX(), bEntry.worldBounds().centerY(),
                    PointerKind.MOUSE).widget());
        }
    }

    /// Rotary detents, centered origin, disabled guard, semantics, and reduced-motion zero tickers.
    @Test void rotaryCenteredDisabledSemanticsAndZeroTickers() {
        var value = Signal.ofDouble(0.0);
        var slider = ArcSliderWidget.controlled(-12.0, 12.0, value, value::set)
                .centered(true)
                .step(0.5)
                .sections(List.of(ScaleSection.ofTone(-12, 0, Tone.INFORMATIVE), ScaleSection.ofTone(0, 12, Tone.POSITIVE)))
                .showValueLabel(true)
                .doubleClickReset(0.0);

        assertTrue(slider.isCentered());
        assertEquals(0.0, slider.origin());
        assertEquals(SemanticRole.SLIDER, slider.semanticRole());
        assertEquals(-12.0, slider.semanticValueMin());
        assertEquals(12.0, slider.semanticValueMax());
        assertEquals(0.0, slider.semanticValueNow());

        var base = Themes.light();
        var reducedTheme = new Theme(base.appearance(), base.palette(), base.density(),
                base.metrics(), ThemeMotion.REDUCED, base.skins());
        try (var h = HeadlessTestPlatform.create(new Size(160, 160), 1f, Color.WHITE)) {
            h.mount(slider, reducedTheme.environment().with(Environment.REDUCED_MOTION, true));
            h.commit();
            assertEquals(0, h.runtime().activeTickers());

            assertTrue(slider.handleRotaryDelta(null, 3.0f));
            assertEquals(1.5, value.peek(), 1e-6);
            assertTrue(slider.performAction(null, SemanticAction.INCREMENT, null));
            assertEquals(2.0, value.peek(), 1e-6);
            assertTrue(slider.performAction(null, SemanticAction.DECREMENT, null));
            assertEquals(1.5, value.peek(), 1e-6);

            // Disabled guard blocks edits and rotary adjustments.
            slider.disabled(true);
            h.commit();
            assertFalse(slider.supportsEditMode(null));
            assertFalse(slider.handleRotaryDelta(null, 5.0f));
            assertEquals(1.5, value.peek(), 1e-6);
            h.renderFrame();
            assertEquals(0, h.runtime().activeTickers());
        }
    }
}
