package org.glavo.oruto.core.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.AcceleratorConflictPolicy;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@code ShortcutOverrideEvent} preemption and {@link AcceleratorConflictPolicy}.
@NotNullByDefault
final class ShortcutOverrideTest {
    /// Focused child accepting ShortcutOverride suppresses window accelerator and receives the key event.
    @Test void focusedWidgetPreemptsWindowAccelerator() {
        var windowHits = new AtomicInteger();
        var childKeys = new AtomicInteger();

        var overridingChild = BoxWidget.create();
        overridingChild.fixedSize(80, 40);
        overridingChild.focusable(true);
        overridingChild.onShortcutOverride(event -> {
            if (event.keyEvent().physicalKey() == PhysicalKey.C
                    && (event.keyEvent().modifiersMask() & KeyEvent.CTRL) != 0) {
                event.acceptOverride();
            }
        });
        overridingChild.onKey(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() == KeyAction.DOWN && cx.event().physicalKey() == PhysicalKey.C) {
                childKeys.incrementAndGet();
                cx.preventDefault();
            }
        });

        var otherChild = BoxWidget.create();
        otherChild.fixedSize(80, 40);
        otherChild.focusable(true);

        var root = ColumnWidget.create().children(overridingChild, otherChild);
        root.accelerator(KeyboardAccelerator.primary(PhysicalKey.C), () -> true, windowHits::incrementAndGet);

        var env = Environment.empty().with(Environment.PRIMARY_MODIFIER_MASK, KeyEvent.CTRL);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200, 120), 1f, Color.WHITE);
            ui.mount(new EnvironmentProvider(env, root));
            ui.commitFrame(0L);

            // Focus overridingChild -> ShortcutOverride wins, window accelerator must not fire.
            ui.focusManager().requestFocus(new FocusTarget(overridingChild, null), false);
            var ctrlC = new KeyEvent(KeyAction.DOWN, PhysicalKey.C, null, null, false, null, KeyEvent.CTRL, 0L);
            assertTrue(ui.inputDispatcher().dispatchConsumed(ctrlC));
            assertEquals(0, windowHits.get());
            assertEquals(1, childKeys.get());

            // Move focus to otherChild -> window accelerator fires normally.
            ui.focusManager().requestFocus(new FocusTarget(otherChild, null), false);
            assertTrue(ui.inputDispatcher().dispatchConsumed(ctrlC));
            assertEquals(1, windowHits.get());
            assertEquals(1, childKeys.get());
        }
    }

    /// DISALLOW_AMBIGUOUS notifies the diagnostic listener and invokes neither conflicting action.
    @Test void disallowAmbiguousReportsAndSuppresses() {
        var hitsA = new AtomicInteger();
        var hitsB = new AtomicInteger();
        var reported = new ArrayList<Integer>();

        var a = BoxWidget.create();
        a.fixedSize(60, 40);
        var b = BoxWidget.create();
        b.fixedSize(60, 40);
        a.accelerator(KeyboardAccelerator.primary(PhysicalKey.S), () -> true, hitsA::incrementAndGet);
        b.accelerator(KeyboardAccelerator.primary(PhysicalKey.S), () -> true, hitsB::incrementAndGet);

        var root = ColumnWidget.create().children(a, b);
        var env = Environment.empty().with(Environment.PRIMARY_MODIFIER_MASK, KeyEvent.CTRL);
        try (var ui = new UIRuntime()) {
            ui.setAcceleratorConflictPolicy(AcceleratorConflictPolicy.DISALLOW_AMBIGUOUS);
            ui.addAmbiguousShortcutListener((event, owners) -> reported.add(owners.size()));
            ui.configureViewport(new Size(200, 120), 1f, Color.WHITE);
            ui.mount(new EnvironmentProvider(env, root));
            ui.commitFrame(0L);

            var ctrlS = new KeyEvent(KeyAction.DOWN, PhysicalKey.S, null, null, false, null, KeyEvent.CTRL, 0L);
            assertFalse(ui.inputDispatcher().dispatchConsumed(ctrlS));
            assertEquals(0, hitsA.get());
            assertEquals(0, hitsB.get());
            assertEquals(List.of(2), reported);
        }
    }
}
