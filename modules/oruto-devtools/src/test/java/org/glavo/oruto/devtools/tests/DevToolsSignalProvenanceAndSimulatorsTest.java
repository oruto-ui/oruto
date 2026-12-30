package org.glavo.oruto.devtools.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.devtools.DevToolsClock;
import org.glavo.oruto.devtools.DevToolsSession;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Live signal and simulator controls in a mounted workspace.
@NotNullByDefault
class DevToolsSignalProvenanceAndSimulatorsTest {
    /// One style binding receives the new value and dirties its frame.
    @Test void provenance() {
        var opacity = Signal.of(1f, "clip.opacity");
        var app = ActionButtonWidget.of("Clip").style(style -> style.opacity(opacity::get));
        try (var test = HeadlessTestPlatform.create(new Size(900, 680), 1, Color.WHITE);
             var session = DevToolsSession.attach(test.runtime(), (surface, scene, damage) -> true, () -> app)) {
            test.mount(session.rootWidget());
            session.setOpen(true);
            test.commit();
            test.runtime().runEventBatch(() -> opacity.set(.75f));
            var write = session.telemetry().signals().stream().filter(w -> "clip.opacity".equals(w.label()))
                    .findFirst().orElseThrow();
            assertTrue(write.sourceId() > 0);
            assertEquals(1, write.revision());
            assertEquals(1, write.affectedObservers());
            var commit = Objects.requireNonNull(test.commit());
            assertEquals(.75f, app.target(StyleKey.OPACITY));
            var frame = session.telemetry().frames().getFirst();
            assertEquals(commit.commitVersion(), frame.version());
            assertEquals(commit.dirtyMaskProcessed(), frame.dirtyMask());
            assertNotEquals(0, frame.dirtyMask());
            assertTrue(frame.nodes() > 0);
            for (int i = 0; i < 100; i++) opacity.set(i / 100f);
            var log = session.telemetry().signals();
            assertEquals(64, log.size());
            assertEquals(101, log.getFirst().revision());
            assertEquals(write.sourceId(), log.getFirst().sourceId());
        }
    }

    /// Clearing simulator values recovers the host's explicit settings.
    @Test void environmentOverrides() {
        var app = ActionButtonWidget.of("Direction");
        var host = Environment.empty().with(Environment.TEXT_DIRECTION, TextDirection.LTR)
                .with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB)
                .with(Environment.HIGH_CONTRAST, false).with(Environment.REDUCED_MOTION, false);
        try (var test = HeadlessTestPlatform.create(new Size(900, 680), 1, Color.WHITE);
             var session = DevToolsSession.attach(test.runtime(), (surface, scene, damage) -> true, () -> app)) {
            test.mount(session.rootWidget(), host);
            session.setOpen(true);
            session.setTextDirectionOverride(TextDirection.RTL);
            session.setWritingModeOverride(WritingMode.VERTICAL_LR);
            session.setHighContrastOverride(true);
            session.setReducedMotionOverride(true);
            test.commit();
            assertEquals(TextDirection.RTL, app.environment().get(Environment.TEXT_DIRECTION));
            assertEquals(WritingMode.VERTICAL_LR, app.environment().get(Environment.WRITING_MODE));
            assertTrue(app.environment().get(Environment.HIGH_CONTRAST));
            assertTrue(app.environment().get(Environment.REDUCED_MOTION));
            session.setTextDirectionOverride(null);
            session.setWritingModeOverride(null);
            session.setHighContrastOverride(null);
            session.setReducedMotionOverride(null);
            test.commit();
            assertEquals(TextDirection.LTR, app.environment().get(Environment.TEXT_DIRECTION));
            assertEquals(WritingMode.HORIZONTAL_TB, app.environment().get(Environment.WRITING_MODE));
            assertFalse(app.environment().get(Environment.HIGH_CONTRAST));
            assertFalse(app.environment().get(Environment.REDUCED_MOTION));
        }
    }

    /// Speed changes apply to future deltas without changing the accumulated origin.
    @Test void monotonicClock() {
        var clock = new DevToolsClock();
        assertEquals(1000, clock.applyAsLong(1000));
        assertEquals(1100, clock.applyAsLong(1100));
        clock.setTimeScale(0.1f);
        assertEquals(1110, clock.applyAsLong(1200));
        clock.setTimeScale(0.25f);
        assertEquals(1135, clock.applyAsLong(1300));
        assertEquals(1135, clock.applyAsLong(1200));
        clock.setTimeScale(1);
        assertEquals(1235, clock.applyAsLong(1400));
    }
}
