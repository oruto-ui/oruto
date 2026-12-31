package org.glavo.oruto.widgets.tests;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.spi.host.PlatformBehavior;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.theme.ActionRole;
import org.glavo.oruto.widgets.ButtonBarItem;
import org.glavo.oruto.widgets.ButtonBarWidget;
import org.glavo.oruto.widgets.ContextMenuWidget;
import org.glavo.oruto.widgets.DialogWidget;
import org.glavo.oruto.widgets.MenuItem;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies reactive platform conventions in {@link ButtonBarWidget}, {@link DialogWidget}, and {@link ContextMenuWidget}.
@NotNullByDefault
final class PlatformBehaviorWidgetsTest {
    /// Finds the first descendant matching {@code type}.
    private static <T extends Widget> @Nullable T find(Widget root, Class<T> type) {
        if (type.isInstance(root)) return type.cast(root);
        for (var child : root.activeChildren()) {
            var found = find(child, type);
            if (found != null) return found;
        }
        return null;
    }

    /// Dispatches one pointer event at the specified position and button mask.
    private static void pointer(UIRuntime ui, int id, PointerAction action, float x, float y,
                                int button, int buttonsMask, int modifiers, long nanos) {
        ui.inputDispatcher().dispatch(new PointerEvent(id, PointerKind.MOUSE, StylusTool.NONE, action,
                x, y, 1f, 0f, 0f, false, button, buttonsMask, modifiers, nanos,
                ui.surfaceGeneration(), ui.commitVersion()));
        ui.commitFrame(nanos);
    }

    /// ButtonBarWidget reorders existing materialized buttons live across WINDOWS -> MACOS -> LINUX_GNOME.
    @Test
    void buttonBarReordersInPlaceWithoutRecreatingButtons() {
        var tracker = new ResourceLifecycleTracker();
        var size = new Size(420, 120);
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Bar", size, true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(),
                     (_, _, _, _, _) -> true, tracker, RenderThreadingMode.INLINE)) {
            host.setPlatformBehavior(PlatformBehavior.WINDOWS);
            var bar = ButtonBarWidget.of(
                    new ButtonBarItem("ok", "OK", ActionRole.PRIMARY, () -> {}, null, null),
                    new ButtonBarItem("cancel", "Cancel", ActionRole.CANCEL, () -> {}, null, null));
            session.mount(bar);
            session.runtime().commitFrame(1_000L);

            var winButtons = bar.orderedButtons();
            assertEquals(2, winButtons.size());
            var okButton = winButtons.get(0);
            var cancelButton = winButtons.get(1);
            assertEquals("OK", okButton.label());
            assertEquals("Cancel", cancelButton.label());
            var snap = Objects.requireNonNull(session.runtime().lastHitTestSnapshot());
            assertTrue(Objects.requireNonNull(snap.entry(okButton, null)).worldBounds().x()
                    < Objects.requireNonNull(snap.entry(cancelButton, null)).worldBounds().x());

            // Focus OK button and switch live to MACOS.
            session.runtime().focusManager().requestFocus(new FocusTarget(okButton), FocusOrigin.KEYBOARD);
            host.setPlatformBehavior(PlatformBehavior.MACOS);
            session.runtime().commitFrame(2_000L);

            var macButtons = bar.orderedButtons();
            assertSame(cancelButton, macButtons.get(0));
            assertSame(okButton, macButtons.get(1));
            assertSame(okButton, Objects.requireNonNull(session.runtime().focusManager().currentFocus()).widget());
            snap = Objects.requireNonNull(session.runtime().lastHitTestSnapshot());
            assertTrue(Objects.requireNonNull(snap.entry(cancelButton, null)).worldBounds().x()
                    < Objects.requireNonNull(snap.entry(okButton, null)).worldBounds().x());

            // Switch live to LINUX_GNOME: still cancel before OK, same button instances.
            host.setPlatformBehavior(PlatformBehavior.LINUX_GNOME);
            session.runtime().commitFrame(3_000L);
            var gnomeButtons = bar.orderedButtons();
            assertSame(cancelButton, gnomeButtons.get(0));
            assertSame(okButton, gnomeButtons.get(1));
            snap = Objects.requireNonNull(session.runtime().lastHitTestSnapshot());
            assertTrue(Objects.requireNonNull(snap.entry(cancelButton, null)).worldBounds().x()
                    < Objects.requireNonNull(snap.entry(okButton, null)).worldBounds().x());
        }
        assertEquals(0, tracker.activeResourceCount());
    }

    /// DialogWidget footer reorders live across WINDOWS -> MACOS without recreating footer buttons.
    @Test
    void dialogFooterReordersDynamically() {
        var tracker = new ResourceLifecycleTracker();
        var size = new Size(640, 480);
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Dialog", size, true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(),
                     (_, _, _, _, _) -> true, tracker, RenderThreadingMode.INLINE)) {
            host.setPlatformBehavior(PlatformBehavior.WINDOWS);
            var dialog = DialogWidget.of("Confirm", BoxWidget.create().size(120, 40));
            session.mount(dialog);
            dialog.open();
            session.runtime().commitFrame(1_000L);

            var bar = Objects.requireNonNull(find(dialog, ButtonBarWidget.class));
            var winButtons = bar.orderedButtons();
            var okButton = winButtons.get(0);
            var cancelButton = winButtons.get(1);
            assertEquals("OK", okButton.label());
            assertEquals("Cancel", cancelButton.label());

            host.setPlatformBehavior(PlatformBehavior.MACOS);
            session.runtime().commitFrame(2_000L);
            var macButtons = bar.orderedButtons();
            assertSame(cancelButton, macButtons.get(0));
            assertSame(okButton, macButtons.get(1));
        }
        assertEquals(0, tracker.activeResourceCount());
    }

    /// ContextMenuWidget honors ON_RELEASE, ON_PRESS, ON_PRESS_WITH_CTRL_CLICK, and keyboard triggers.
    @Test
    void contextMenuFollowsPlatformTriggerAndKeyboardShortcuts() {
        var tracker = new ResourceLifecycleTracker();
        var size = new Size(400, 300);
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Menu", size, true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(),
                     (_, _, _, _, _) -> true, tracker, RenderThreadingMode.INLINE)) {
            host.setPlatformBehavior(PlatformBehavior.WINDOWS);
            var content = BoxWidget.create().size(200, 120);
            content.focusable(true);
            var context = new ContextMenuWidget(content, List.of(MenuItem.of("Rename", () -> {})));
            session.mount(context);
            session.runtime().commitFrame(1_000L);

            // WINDOWS (ON_RELEASE): right DOWN does not open; dragging away cancels open on UP.
            pointer(session.runtime(), 1, PointerAction.DOWN, 40, 40, 2, 2, 0, 2_000L);
            assertFalse(context.menu().isExpanded());
            pointer(session.runtime(), 1, PointerAction.UP, 60, 40, 2, 0, 0, 3_000L);
            assertFalse(context.menu().isExpanded());

            // WINDOWS (ON_RELEASE): right DOWN + UP within slop opens menu.
            pointer(session.runtime(), 2, PointerAction.DOWN, 40, 40, 2, 2, 0, 4_000L);
            assertFalse(context.menu().isExpanded());
            pointer(session.runtime(), 2, PointerAction.UP, 42, 42, 2, 0, 0, 5_000L);
            assertTrue(context.menu().isExpanded());
            context.menu().close();
            session.runtime().commitFrame(6_000L);

            // LINUX_GNOME (ON_PRESS): right DOWN opens immediately; Ctrl+Left does not.
            host.setPlatformBehavior(PlatformBehavior.LINUX_GNOME);
            session.runtime().commitFrame(7_000L);
            pointer(session.runtime(), 3, PointerAction.DOWN, 40, 40, 1, 1, KeyEvent.CTRL, 8_000L);
            assertFalse(context.menu().isExpanded());
            pointer(session.runtime(), 4, PointerAction.DOWN, 40, 40, 2, 2, 0, 9_000L);
            assertTrue(context.menu().isExpanded());
            context.menu().close();
            session.runtime().commitFrame(10_000L);

            // MACOS (ON_PRESS_WITH_CTRL_CLICK): right DOWN and Ctrl+Left DOWN both open.
            host.setPlatformBehavior(PlatformBehavior.MACOS);
            session.runtime().commitFrame(11_000L);
            pointer(session.runtime(), 5, PointerAction.DOWN, 40, 40, 1, 1, KeyEvent.CTRL, 12_000L);
            assertTrue(context.menu().isExpanded());
            context.menu().close();
            session.runtime().commitFrame(13_000L);

            pointer(session.runtime(), 6, PointerAction.DOWN, 40, 40, 2, 2, 0, 14_000L);
            assertTrue(context.menu().isExpanded());
            context.menu().close();
            session.runtime().commitFrame(15_000L);

            // Keyboard CONTEXT_MENU and Shift+F10 open on any platform.
            session.runtime().focusManager().requestFocus(new FocusTarget(content), FocusOrigin.KEYBOARD);
            session.runtime().inputDispatcher().dispatchConsumed(
                    new KeyEvent(KeyAction.DOWN, PhysicalKey.CONTEXT_MENU, null, null, false, null, 0, 16_000L));
            assertTrue(context.menu().isExpanded());
            context.menu().close();
            session.runtime().commitFrame(17_000L);

            session.runtime().inputDispatcher().dispatchConsumed(
                    new KeyEvent(KeyAction.DOWN, PhysicalKey.F10, null, null, false, null, KeyEvent.SHIFT, 18_000L));
            assertTrue(context.menu().isExpanded());
        }
        assertEquals(0, tracker.activeResourceCount());
    }
}
