package org.glavo.oruto.core.tests;

import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests AltGr-safe KeyTip activation, prefix filtering, scope drill-down, and badge collision avoidance.
@NotNullByDefault
final class AccessKeyManagerTest {
    /// Standalone Alt toggles KeyTips; Alt+Tab and Ctrl+Alt+E (AltGr) do not.
    @Test void standaloneAltOnlyActivation() {
        var b1 = BoxWidget.create().fixedSize(40f, 20f).accessKey("F");
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 100f), 1f, Color.WHITE);
            ui.mount(b1);
            ui.commitFrame(0L);
            var ak = ui.accessKeyManager();

            // Alt+Tab must NOT activate.
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.ALT_LEFT, null, null, false, "", KeyEvent.ALT, 1L));
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.TAB, null, null, false, "", KeyEvent.ALT, 2L));
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.UP, PhysicalKey.ALT_LEFT, null, null, false, "", 0, 3L));
            assertFalse(ak.isActive());

            // Ctrl+Alt+E (AltGr) must NOT activate.
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.ALT_LEFT, null, null, false, "", KeyEvent.CTRL | KeyEvent.ALT, 4L));
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.UP, PhysicalKey.ALT_LEFT, null, null, false, "", KeyEvent.CTRL, 5L));
            assertFalse(ak.isActive());

            // Standalone Alt down+up activates.
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.ALT_LEFT, null, null, false, "", KeyEvent.ALT, 6L));
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.UP, PhysicalKey.ALT_LEFT, null, null, false, "", 0, 7L));
            assertTrue(ak.isActive());
            assertEquals(1, ak.activeTips().size());

            // Escape exits.
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.ESCAPE, null, null, false, "", 0, 8L));
            assertFalse(ak.isActive());
        }
    }

    /// Multi-character prefix filtering, Backspace rollback, and nested scope drill-down.
    @Test void prefixFilteringAndNestedScope() {
        var faCount = new AtomicInteger();
        var fbCount = new AtomicInteger();
        var innerCount = new AtomicInteger();

        var fa = BoxWidget.create().fixedSize(40f, 20f).accessKey("FA").onAccessKeyInvoked(faCount::incrementAndGet);
        var fb = BoxWidget.create().fixedSize(40f, 20f).accessKey("FB").onAccessKeyInvoked(fbCount::incrementAndGet);
        var innerBtn = BoxWidget.create().fixedSize(40f, 20f).accessKey("X").onAccessKeyInvoked(innerCount::incrementAndGet);
        var scope = BoxWidget.create().child(innerBtn);
        scope.fixedSize(40f, 20f).accessKey("S").accessKeyScope(true);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(300f, 120f), 1f, Color.WHITE);
            ui.mount(FlexWidget.create(FlexDirection.INLINE).children(fa, fb, scope));
            ui.commitFrame(0L);
            var ak = ui.accessKeyManager();

            ak.activate();
            assertEquals(3, ak.activeTips().size());

            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.F, null, null, false, "f", 0, 1L));
            assertEquals("F", ak.prefixSignal().peek());
            assertEquals(2, ak.activeTips().size());

            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.BACKSPACE, null, null, false, "", 0, 2L));
            assertEquals("", ak.prefixSignal().peek());
            assertEquals(3, ak.activeTips().size());

            // Drill into nested scope via "S", then invoke "X".
            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.S, null, null, false, "s", 0, 3L));
            ui.commitFrame(16_000_000L);
            assertTrue(ak.isActive());
            assertEquals(1, ak.activeTips().size());
            assertEquals("X", ak.activeTips().getFirst().sequence());

            ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.X, null, null, false, "x", 0, 4L));
            assertEquals(1, innerCount.get());
            assertFalse(ak.isActive());
        }
    }

    /// Adjacent narrow buttons produce non-overlapping KeyTip badge bounds clamped inside viewport.
    @Test void collisionAvoidanceKeepsBadgesSeparate() {
        var b1 = BoxWidget.create().fixedSize(8f, 20f).accessKey("A");
        var b2 = BoxWidget.create().fixedSize(8f, 20f).accessKey("B");
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(120f, 60f), 1f, Color.WHITE);
            ui.mount(FlexWidget.create(FlexDirection.INLINE).children(b1, b2));
            ui.commitFrame(0L);
            var ak = ui.accessKeyManager();
            ak.activate();
            assertEquals(2, ak.activeTips().size());
            var r1 = ak.activeTips().get(0).badgeBounds();
            var r2 = ak.activeTips().get(1).badgeBounds();
            assertFalse(r1.intersects(r2), "Adjacent KeyTip badges must not overlap: " + r1 + " vs " + r2);
            assertTrue(r1.x() >= 0f && r1.maxX() <= 120f && r1.y() >= 0f && r1.maxY() <= 60f);
            assertTrue(r2.x() >= 0f && r2.maxX() <= 120f && r2.y() >= 0f && r2.maxY() <= 60f);
        }
    }
}
