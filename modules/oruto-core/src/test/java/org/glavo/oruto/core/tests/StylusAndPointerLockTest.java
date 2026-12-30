package org.glavo.oruto.core.tests;

import java.util.ArrayList;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Exercises device data through the session and routed input.
@NotNullByDefault
class StylusAndPointerLockTest {
    /// Preserves eraser data across copies and unlocks on focus loss.
    @Test void deviceInput() {
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Test", new Size(400, 300), true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(), (surface, scene, damage) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var events = new ArrayList<PointerEvent>();
            session.mount(BoxWidget.create().onPointer(EventPhase.AT_TARGET, cx -> events.add(cx.event())));
            session.onPointerEvent(new HostPointerEvent(7, HostPointerKind.PEN, HostPointerAction.DOWN,
                    50, 50, 0, 0, 1, 1, 0, 12)
                    .withStylusAxes(HostStylusTool.ERASER, .42f, -.2f, .3f, .9f).withRelativeDelta(3, -4));
            var sample = events.getFirst().withGestureValues(1, 0).withPredictedScrollEpoch(5)
                    .withScrollMetadata(ScrollSource.UNKNOWN, ScrollPhase.NONE, false, false).snapshot();
            assertEquals(StylusTool.ERASER, sample.tool());
            assertEquals(.42f, sample.pressure());
            assertEquals(-.2f, sample.tiltXRadians());
            assertEquals(.3f, sample.tiltYRadians());
            assertEquals(.9f, sample.twistRadians());
            assertEquals(3, sample.relativeDeltaX());
            assertEquals(-4, sample.relativeDeltaY());
            assertTrue(session.setPointerLocked(true));
            assertTrue(session.isPointerLocked());
            window.setFocused(false);
            assertFalse(session.isPointerLocked());
            assertFalse(session.setPointerLocked(true));
        }
    }
}
