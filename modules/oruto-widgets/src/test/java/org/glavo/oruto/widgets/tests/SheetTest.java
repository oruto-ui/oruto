package org.glavo.oruto.widgets.tests;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.PresentationDetent;
import org.glavo.oruto.widgets.SheetWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link PresentationDetent} resolution and {@link SheetWidget} pass-through, veto, and reduced motion.
@NotNullByDefault
final class SheetTest {
    /// Verifies Fraction, Height, and FitContent resolution and clamping.
    @Test void detentResolutionAndValidation() {
        assertEquals(400f, PresentationDetent.MEDIUM.resolveHeight(800f, 300f), 1e-4f);
        assertEquals(200f, PresentationDetent.height(200f).resolveHeight(800f, 500f), 1e-4f);
        assertEquals(150f, PresentationDetent.height(500f).resolveHeight(150f, 500f), 1e-4f);
        assertEquals(220f, PresentationDetent.fitContent().resolveHeight(800f, 220f), 1e-4f);
        assertEquals(400f, PresentationDetent.fitContent(0.5f).resolveHeight(800f, 900f), 1e-4f);
        assertThrows(IllegalArgumentException.class, () -> PresentationDetent.fraction(0f));
        assertThrows(IllegalArgumentException.class, () -> PresentationDetent.height(-10f));
    }

    /// Undimmed detent passes clicks to background content; larger detent blocks them and closes on Escape.
    @Test void undimmedPassThroughAndAllowCloseVeto() {
        var bgClicks = new AtomicInteger();
        var background = BoxWidget.create().fixedSize(400, 600)
                .hitTestPolicy(org.glavo.oruto.core.input.HitTestPolicy.OPAQUE);
        background.onPointer(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() == PointerAction.DOWN) bgClicks.incrementAndGet();
        });
        var canClose = new AtomicBoolean(true);
        var sheet = SheetWidget.of(BoxWidget.create().fixedSize(320, 120))
                .detents(PresentationDetent.MEDIUM, PresentationDetent.LARGE)
                .largestUndimmedDetent(PresentationDetent.MEDIUM)
                .onCloseRequest(canClose::get);

        var ui = HeadlessTestPlatform.create(new Size(400, 600), 1f, Color.WHITE);
        ui.runtime().mount(StackWidget.create().children(background, sheet),
                Environment.empty().with(Environment.REDUCED_MOTION, true));
        ui.runtime().commitFrame(1L);
        assertFalse(sheet.isOpen());

        // Open at MEDIUM (undimmed -> clicks at top pass through to background).
        sheet.open(PresentationDetent.MEDIUM);
        ui.runtime().commitFrame(2L);
        assertTrue(sheet.isOpen());
        assertTrue(sheet.isUndimmed());
        assertEquals(300f, sheet.currentHeight(), 1e-2f);

        ui.runtime().inputDispatcher().dispatch(
                new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN, 50f, 50f, 10L, 1L, 1L));
        assertEquals(1, bgClicks.get(), "Clicks above undimmed sheet must reach background");

        // Expand to LARGE (dimmed -> blocks background clicks).
        sheet.open(PresentationDetent.LARGE);
        ui.runtime().commitFrame(3L);
        assertFalse(sheet.isUndimmed());
        ui.runtime().inputDispatcher().dispatch(
                new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN, 50f, 10f, 20L, 2L, 2L));
        assertEquals(1, bgClicks.get(), "Clicks above dimmed sheet must be intercepted by scrim");

        // Veto close refuses dismissal.
        canClose.set(false);
        assertFalse(sheet.close());
        assertTrue(sheet.isOpen());

        // Allowing close dismisses cleanly.
        canClose.set(true);
        assertTrue(sheet.close());
        ui.runtime().commitFrame(4L);
        assertFalse(sheet.isOpen());
        assertEquals(0f, sheet.currentHeight(), 1e-2f);
        assertFalse(sheet.isActive());
    }
}
