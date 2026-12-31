package org.glavo.oruto.widgets.tests;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.editor.PieceTableDocument;
import org.glavo.oruto.widgets.editor.TextEditorWidget;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.spi.surface.HostPointerAction.*;
import static org.glavo.oruto.spi.surface.HostPointerAction.MOVE;
import static org.glavo.oruto.spi.surface.CursorShape.*;
import static org.junit.jupiter.api.Assertions.*;

/// Exercises committed cursor resolution through the platform listener.
@NotNullByDefault
final class CursorResolutionTest {
    /// In-memory surface with synchronous presentation.
    @NotNullByDefault
    private static final class Host implements PlatformHost, HostEventLoop, WindowSurface, CursorCapability {
        /// Shape transitions including any redundant calls.
        private final List<CursorShape> changes = new ArrayList<>();

        /// Offers pointer feedback only.
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            return type == CursorCapability.class ? type.cast(this) : null;
        }
        /// Records each host request.
        @Override public void setCursor(CursorShape shape) { changes.add(shape); }
        /// Identifies this test host.
        @Override public String name() { return "Memory"; }
        /// Inline loop.
        @Override public HostEventLoop eventLoop() { return this; }
        /// Single target.
        @Override public WindowSurface createWindow(WindowDescriptor descriptor) { return this; }
        /// Host clock.
        @Override public long nanoTime() { return System.nanoTime(); }
        /// Test thread only.
        @Override public boolean isPlatformThread() { return true; }
        /// Rejects unexpected reentry.
        @Override public void post(Runnable task) { throw new AssertionError(); }
        /// No native wait.
        @Override public void wakeUp() {}
        /// No native loop.
        @Override public void runLoop() {}
        /// No native exit.
        @Override public void requestExit() {}
        /// Stable logical identity.
        @Override public long surfaceId() { return 1; }
        /// Single lifetime.
        @Override public long surfaceGeneration() { return 1; }
        /// Always active.
        @Override public SurfaceLifecycleState lifecycleState() { return SurfaceLifecycleState.ACTIVE; }
        /// Room for all controls.
        @Override public SurfaceMetrics metrics() {
            return new SurfaceMetrics(new Size(400, 600), new IntSize(400, 600), 1, Rect.EMPTY);
        }
        /// No pacing.
        @Override public void setFramePacing(FramePacingConfig config) {}
        /// Explicit commits.
        @Override public void requestWakeup() {}
        /// No window title.
        @Override public void setTitle(String title) {}
        /// No window visibility.
        @Override public void setVisible(boolean visible) {}
        /// No popups.
        @Override public PopupSurface createPopup(PopupAnchor anchor, Size size) { throw new AssertionError(); }
        /// No native resources.
        @Override public void close() {}
    }

    /// A retained control re-resolves accessibility colors when its environment changes.
    @Test void liveContrast() {
        var host = new Host();
        var ui = new UIRuntime();
        try (var session = new WindowHostSession(host, host, ui, (surface, scene, pose, damage, id) -> true,
                new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var button = ActionButtonWidget.of("Save");
            session.mount(button);
            var id = button.mountId();
            ui.updateEnvironment(button.environment().with(Environment.HIGH_CONTRAST, true));
            session.commit();
            assertEquals(ThemeAppearance.HIGH_CONTRAST, button.theme().appearance());
            assertEquals(id, button.mountId());
        }
    }

    /// Routes a sample at the center of a committed target.
    private static void send(WindowHostSession session, HostPointerAction action, Rect box) {
        session.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, action, box.centerX(), box.centerY(),
                0, 0, 1, action == DOWN ? 1 : 0, 0, System.nanoTime()));
        session.commit();
    }

    /// Capture overrides hover until release and style changes refresh a stationary pointer.
    @Test void resolvesCursor() {
        var host = new Host();
        var ui = new UIRuntime();
        try (var session = new WindowHostSession(host, host, ui, (surface, scene, pose, damage, id) -> true,
                new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var button = ActionButtonWidget.of("Save");
            button.style(s -> s.opacity(.9f));
            var field = new TextInput("");
            var slider = new RangeSlider(0, 100, 1, 25, 75);
            var editor = new TextEditorWidget(new PieceTableDocument());
            var link = BoxWidget.create().size(40, 20).focusable(true).style(s -> s.cursor(POINTER));
            var child = BoxWidget.create().size(50, 25).focusable(true);
            var parent = BoxWidget.create().child(child).style(s -> s.cursor(CROSSHAIR));
            session.mount(ColumnWidget.create().children(button, field, slider, parent, editor, link));
            var hits = ui.lastHitTestSnapshot();
            assertNotNull(hits);
            var save = hits.entry(button, null).worldBounds();
            var thumb = hits.entry(slider, RangeSlider.LOWER_THUMB).worldBounds();
            assertEquals(DEFAULT, button.cursorShape(false, false));
            assertEquals(CROSSHAIR, child.presented(StyleKey.CURSOR));
            send(session, ENTER, save);
            send(session, MOVE, save);
            button.disabled(true);
            session.commit();
            button.style(s -> s.cursor(WAIT));
            session.commit();
            send(session, MOVE, hits.entry(child, null).worldBounds());
            send(session, MOVE, hits.entry(field, null).worldBounds());
            send(session, MOVE, thumb);
            send(session, DOWN, thumb);
            send(session, MOVE, save);
            send(session, UP, save);
            send(session, MOVE, hits.entry(editor, null).worldBounds());
            send(session, MOVE, hits.entry(link, null).worldBounds());
            send(session, LEAVE, save);
            assertEquals(List.of(NOT_ALLOWED, WAIT, CROSSHAIR, TEXT, GRAB, GRABBING, WAIT, TEXT, POINTER, DEFAULT),
                    host.changes);
        }
    }
}
