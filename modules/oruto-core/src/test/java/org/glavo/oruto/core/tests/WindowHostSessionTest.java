package org.glavo.oruto.core.tests;

import java.util.function.BooleanSupplier;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.spi.host.SystemBackCapability;
import org.glavo.oruto.base.geometry.IntSize;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.spi.ime.IMEAnchor;
import org.glavo.oruto.spi.ime.IMEEvent;
import org.glavo.oruto.spi.ime.IMEInputCapability;
import org.glavo.oruto.spi.ime.IMEInputMode;
import org.glavo.oruto.spi.surface.HostKeyAction;
import org.glavo.oruto.spi.surface.HostKeyEvent;
import org.glavo.oruto.core.widgets.ImageWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.spi.host.HostEventLoop;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.HostPointerAction;
import org.glavo.oruto.spi.surface.HostPointerEvent;
import org.glavo.oruto.spi.surface.HostPointerKind;
import org.glavo.oruto.spi.surface.HostScrollPhase;
import org.glavo.oruto.spi.surface.HostScrollSource;
import org.glavo.oruto.spi.surface.HostStylusTool;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.ScrollPhase;
import org.glavo.oruto.core.input.ScrollSource;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.spi.surface.PopupAnchor;
import org.glavo.oruto.spi.surface.PopupFlipRule;
import org.glavo.oruto.spi.surface.PopupSurface;
import org.glavo.oruto.spi.surface.SurfaceEventListener;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import org.glavo.oruto.spi.surface.SurfaceMetrics;
import org.glavo.oruto.spi.surface.WindowSurface;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Exercises platform synchronization without requiring an operating system window.
@NotNullByDefault
final class WindowHostSessionTest {
    /// Supplies system navigation and nonzero initial safe insets.
    @NotNullByDefault
    private static final class MobileHost extends Host implements SystemBackCapability {
        /// Installed navigation handler.
        private @Nullable BooleanSupplier back;

        /// Exposes system navigation on the host.
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            return type == SystemBackCapability.class ? type.cast(this) : null;
        }

        /// Tracks registration and teardown.
        @Override public void setBackHandler(@Nullable BooleanSupplier handler) { back = handler; }

        /// Simulates a display cutout.
        @Override public SurfaceMetrics metrics() {
            return new SurfaceMetrics(new Size(100, 100), new IntSize(100, 100), 1, new Rect(1, 2, 3, 4));
        }
    }

    /// An elevated input branch with an Escape shortcut.
    @NotNullByDefault
    private static final class Overlay extends org.glavo.oruto.core.component.ContainerWidget {
        /// Keeps the overlay in the hit snapshot.
        @Override public boolean isOverlay() { return true; }
    }

    /// A consumed overlay dismissal must not reach application navigation.
    @Test void overlayBack() {
        var host = new MobileHost();
        var ui = new UIRuntime();
        try (var session = new WindowHostSession(host, host, ui, (_, _, _, _, _) -> true,
                new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var overlay = new Overlay();
            overlay.children(Button.of("Dismiss"));
            session.mount(StackWidget.create().children(overlay));
            session.setBackHandler(() -> fail("Back reached application"));
            ui.inputDispatcher().setKeyFilter(key -> key.physicalKey() == org.glavo.oruto.core.input.PhysicalKey.ESCAPE);
            assertTrue(Objects.requireNonNull(host.back).getAsBoolean());
        }
    }

    /// Insets can change independently of scale, and Back dismisses popups before navigating.
    @Test void mobileSession() {
        var host = new MobileHost();
        var root = BoxWidget.create();
        try (var session = new WindowHostSession(host, host, new UIRuntime(), (_, _, _, _, _) -> true,
                new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            session.mount(root);
            assertEquals(host.metrics().safeInsets(), root.environment().get(Environment.SAFE_INSETS));
            var keyboard = new Rect(1, 2, 3, 40);
            host.listener().onMetricsChanged(new SurfaceMetrics(new Size(100, 100), new IntSize(100, 100), 1, keyboard));
            session.commit();
            assertEquals(keyboard, root.environment().get(Environment.SAFE_INSETS));
            var back = Objects.requireNonNull(host.back);
            assertFalse(back.getAsBoolean());
            var calls = new AtomicInteger();
            session.setBackHandler(() -> calls.incrementAndGet() == 1);
            var anchor = new PopupAnchor(Rect.EMPTY, Point.ZERO, PopupFlipRule.NONE);
            var first = session.openPopup(anchor, new Size(40, 40), Button.of("First"));
            var second = session.openPopup(anchor, new Size(40, 40), Button.of("Second"));
            assertTrue(back.getAsBoolean());
            assertTrue(((Host) second.surface()).closed);
            assertFalse(((Host) first.surface()).closed);
            assertTrue(back.getAsBoolean());
            assertEquals(0, calls.get());
            assertTrue(back.getAsBoolean());
            assertFalse(back.getAsBoolean());
            session.setBackHandler(null);
            assertFalse(back.getAsBoolean());
            assertEquals(2, calls.get());
        }
        assertNull(host.back);
    }

    /// Native precision, phase and momentum survive hosting and speculative copies.
    @Test void scrollMetadata() {
        var host = new Host();
        var received = new ArrayList<PointerEvent>();
        try (var session = new WindowHostSession(host, host, new UIRuntime(), (_, _, _, _, _) -> true,
                new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            session.mount(BoxWidget.create().onPointer(EventPhase.AT_TARGET, cx -> received.add(cx.event())));
            host.listener().onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, HostPointerAction.SCROLL,
                    50, 50, 1, 2, 0, 0, 0, host.nanoTime(), HostScrollSource.TRACKPAD, HostScrollPhase.CHANGED, true, true));
            var sample = received.getFirst().withPredictedScrollEpoch(12).snapshot();
            assertEquals(ScrollSource.TRACKPAD, sample.scrollSource());
            assertEquals(ScrollPhase.CHANGED, sample.scrollPhase());
            assertTrue(sample.preciseScroll());
            assertTrue(sample.momentumScroll());
            host.pointer(HostPointerAction.SCROLL);
            assertEquals(2, received.size());
            var legacy = received.getLast();
            assertEquals(ScrollSource.UNKNOWN, legacy.scrollSource());
            assertEquals(ScrollPhase.NONE, legacy.scrollPhase());
            assertFalse(legacy.preciseScroll());
            assertFalse(legacy.momentumScroll());
            assertEquals(1, legacy.gestureScale());
            assertEquals(0, legacy.gestureRotationRadians());
            for (var action : List.of(HostPointerAction.MAGNIFY, HostPointerAction.ROTATE)) {
                float scale = action == HostPointerAction.MAGNIFY ? 1.5f : 1;
                float radians = action == HostPointerAction.ROTATE ? -0.25f : 0;
                host.listener().onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, action,
                        50, 50, 0, 0, 0, 0, 0, host.nanoTime(), HostScrollSource.TRACKPAD, HostScrollPhase.CHANGED,
                        true, false, scale, radians, HostStylusTool.NONE, 0f, 0f, 0f, 0f, 0f, 0f));
                var gesture = received.getLast().snapshot().withPredictedScrollEpoch(13);
                PointerAction expected = switch (action) {
                    case MAGNIFY -> PointerAction.MAGNIFY;
                    case ROTATE -> PointerAction.ROTATE;
                    case SCROLL -> PointerAction.SCROLL;
                    default -> throw new AssertionError("Unexpected action: " + action);
                };
                assertEquals(expected, gesture.action());
                assertEquals(ScrollSource.TRACKPAD, gesture.scrollSource());
                assertEquals(ScrollPhase.CHANGED, gesture.scrollPhase());
                assertEquals(scale, gesture.gestureScale());
                assertEquals(radians, gesture.withScrollMetadata(ScrollSource.UNKNOWN, ScrollPhase.NONE, false, false)
                        .gestureRotationRadians());
            }
            assertThrows(IllegalArgumentException.class, () -> sample.withGestureValues(0, 0));
            assertThrows(IllegalArgumentException.class, () -> sample.withGestureValues(1, Float.NaN));
        }
    }

    /// Inline work stays on the UI thread. Occlusion suppresses presentation, including for logical updates.
    @Test
    void inlineAndOcclusion() {
        var host = new Host();
        var ui = new UIRuntime();
        var clicks = new AtomicInteger();
        var frames = new ArrayList<Long>();
        try (var session = new WindowHostSession(host, host, ui, (surface, scene, pose, damage, id) -> {
            assertTrue(host.isPlatformThread());
            frames.add(scene.commitVersion());
            return true;
        }, new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            session.mount(Button.of("Test", clicks::incrementAndGet));
            assertEquals(1, session.presentedCommitVersion());
            assertEquals(7, ui.surfaceGeneration());
            host.pointer(HostPointerAction.DOWN);
            host.pointer(HostPointerAction.UP);
            assertEquals(1, clicks.get());
            host.listener().onLifecycleChanged(SurfaceLifecycleState.OCCLUDED);
            int before = host.wakeups;
            host.listener().onMetricsChanged(new SurfaceMetrics(new Size(80, 80), new IntSize(100, 100),
                    1.25f, Rect.EMPTY));
            ui.requestCommit(DirtyDomain.PAINT);
            session.commit();
            host.listener().onPaintRequested();
            assertEquals(2, ui.commitVersion());
            assertEquals(before, host.wakeups);
            assertEquals(List.of(1L), frames);
            host.listener().onLifecycleChanged(SurfaceLifecycleState.ACTIVE);
            assertTrue(host.wakeups > before);
            host.listener().onPaintRequested();
            assertEquals(List.of(1L, 3L), frames);
            assertEquals(1.25f, Objects.requireNonNull(ui.lastScene()).scaleFactor());
            assertNull(session.commit());
        }
        assertTrue(host.closed);
        assertNull(host.listener);
    }

    /// A blocked consumer never prevents submission. Closing drains the newest delta before releasing resources.
    @Test
    void dedicatedCoalescesAndDrains() throws InterruptedException {
        var host = new Host();
        var ui = new UIRuntime();
        var tracker = new ResourceLifecycleTracker();
        var running = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var frames = new ArrayList<Long>();
        var owned = new ImageResourceId(1);
        var borrowed = new ImageResourceId(2);
        var frees = new AtomicInteger();
        var returns = new AtomicInteger();
        var root = StackWidget.create().children(
                ImageWidget.of(owned, new Size(20, 20)), ImageWidget.of(borrowed, new Size(10, 10)));
        tracker.registerOwned(ResourceKey.of(owned), () -> {
            assertFalse(host.closed);
            assertFalse(root.isMounted());
            assertEquals(List.of(1L, 61L), frames);
            frees.incrementAndGet();
        });
        tracker.registerBorrowed(ResourceKey.of(borrowed), returns::incrementAndGet);
        var session = new WindowHostSession(host, host, ui, (surface, scene, pose, damage, id) -> {
            assertFalse(host.isPlatformThread());
            assertFalse(host.closed);
            assertEquals(2, scene.imageDependencies().size());
            frames.add(scene.commitVersion());
            if (frames.size() == 1) {
                running.countDown();
                await(release);
            }
            return true;
        }, tracker, RenderThreadingMode.DEDICATED_RENDER_THREAD);
        try (session) {
            try {
                session.mount(root);
                assertTrue(running.await(10, TimeUnit.SECONDS));
                for (int i = 0; i < 60; i++) {
                    ui.requestCommit(DirtyDomain.PAINT);
                    assertNotNull(session.commit());
                }
                assertEquals(0, session.presentedCommitVersion());
                assertEquals(59, session.coalescedFrameCount());
                assertEquals(0, tracker.collectReclaimable());
                root.mountScope().onDispose(() -> {
                    assertEquals(61, session.presentedCommitVersion());
                    assertEquals(0, frees.get());
                    assertEquals(0, returns.get());
                });
            } finally {
                release.countDown();
            }
        }
        session.close();
        assertTrue(host.closed);
        assertEquals(1, frees.get());
        assertEquals(1, returns.get());
        assertEquals(0, tracker.activeResourceCount());
        assertEquals(2, tracker.totalReclaimedCount());
    }

    /// A failed presenter cannot strand the submitted frame, worker or platform surface.
    @Test
    void failedSubmission() {
        var host = new Host();
        var tracker = new ResourceLifecycleTracker();
        var image = new ImageResourceId(42);
        var releases = new AtomicInteger();
        tracker.registerOwned(ResourceKey.of(image), releases::incrementAndGet);
        var session = new WindowHostSession(host, host, new UIRuntime(), (surface, scene, pose, damage, id) -> {
            throw new IllegalStateException("Presentation failed");
        }, tracker, RenderThreadingMode.DEDICATED_RENDER_THREAD);
        session.mount(ImageWidget.of(image, new Size(10, 10)));
        var failure = assertThrows(IllegalStateException.class, session::close);
        assertEquals("Presentation failed", failure.getCause().getMessage());
        assertEquals(0, session.presentedCommitVersion());
        assertEquals(1, releases.get());
        assertTrue(host.closed);
    }

    /// An asynchronous popup failure must not prevent sibling or owner retirement.
    @Test
    void popupFailureDoesNotLeakSiblings() {
        var host = new Host();
        var anchor = new PopupAnchor(Rect.EMPTY, Point.ZERO, PopupFlipRule.NONE);
        var size = new Size(20, 20);
        var session = new WindowHostSession(host, host, new UIRuntime(), (surface, scene, pose, damage, id) -> {
            if (surface instanceof PopupSurface) throw new IllegalStateException("Popup failed");
            return true;
        }, new ResourceLifecycleTracker(), RenderThreadingMode.DEDICATED_RENDER_THREAD);
        session.mount(Button.of("Root"));
        var first = session.openPopup(anchor, size, Button.of("First"));
        var second = session.openPopup(anchor, size, Button.of("Second"));
        var failure = assertThrows(IllegalStateException.class, session::close);
        assertEquals(1, failure.getSuppressed().length);
        assertTrue(((Host) first.surface()).closed);
        assertTrue(((Host) second.surface()).closed);
        assertTrue(host.closed);
    }

    /// Pressing Escape inside a popup with a focused non-consuming button dismisses the popup.
    @Test
    void popupEscapeDismissesWithFocusedControl() {
        var posted = new java.util.ArrayDeque<Runnable>();
        var host = new Host() {
            @Override public void post(Runnable task) { posted.addLast(task); }
        };
        var anchor = new PopupAnchor(new Rect(0, 0, 10, 10), Point.ZERO, PopupFlipRule.NONE);
        var session = new WindowHostSession(host, host, new UIRuntime(), (_, _, _, _, _) -> true,
                new ResourceLifecycleTracker(), RenderThreadingMode.INLINE);
        session.mount(Button.of("Root"));
        var button = Button.of("PopupBtn");
        var popup = session.openPopup(anchor, new Size(60, 40), button);
        popup.runtime().focusManager().requestFocus(new org.glavo.oruto.core.focus.FocusTarget(button), true);
        ((Host) popup.surface()).listener().onKeyEvent(
                new org.glavo.oruto.spi.surface.HostKeyEvent(org.glavo.oruto.spi.surface.HostKeyAction.DOWN, 27, 1, null, 0, host.nanoTime(), 0x29, null, null, false));
        while (!posted.isEmpty()) posted.removeFirst().run();
        assertTrue(((Host) popup.surface()).closed);
        session.close();
    }

    /// Owner keystrokes route to the frontmost popup while owner IME suspends and resumes on popup close.
    @Test
    void ownerKeysRouteToPopupAndSuspendOwnerIME() {
        var posted = new java.util.ArrayDeque<Runnable>();
        var ownerImeActive = new boolean[1];
        var ownerImeTransitions = new ArrayList<Boolean>();
        var host = new Host() {
            @Override public void post(Runnable task) { posted.addLast(task); }
            @Override public <C> @Nullable C queryCapability(Class<C> type) {
                if (type == IMEInputCapability.class) {
                    IMEInputCapability ime = new IMEInputCapability() {
                        @Override public void setActive(boolean active, IMEInputMode mode) {
                            ownerImeActive[0] = active;
                            ownerImeTransitions.add(active);
                        }
                        @Override public void updateAnchor(IMEAnchor anchor) {}
                        @Override public void cancelComposition() {}
                        @Override public void setListener(@Nullable Consumer<IMEEvent> listener) {}
                    };
                    return type.cast(ime);
                }
                return null;
            }
        };
        var ownerField = TextInput.create();
        var popupField = TextInput.create();
        var anchor = new PopupAnchor(new Rect(0, 0, 10, 10), Point.ZERO, PopupFlipRule.NONE);
        try (var session = new WindowHostSession(host, host, new UIRuntime(), (_, _, _, _, _) -> true,
                new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            session.mount(ownerField);
            session.runtime().runEventBatch(() ->
                    assertTrue(session.runtime().focusManager().requestFocus(new FocusTarget(ownerField), true)));
            session.commit();
            assertTrue(ownerImeActive[0]);

            var popup = session.openPopup(anchor, new Size(80, 40), popupField);
            assertFalse(ownerImeActive[0]);
            popup.runtime().runEventBatch(() ->
                    assertTrue(popup.runtime().focusManager().requestFocus(new FocusTarget(popupField), true)));
            popup.commit();

            long now = host.nanoTime();
            host.listener().onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, 0, 0, "a", 0, now, 0, "a", null, false));
            host.listener().onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, 0, 0, "b", 0, now, 0, "b", null, false));
            host.listener().onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, 8, 14, null, 0, now, 0x2A, null, null, false));
            assertEquals("a", popupField.text());
            assertEquals("", ownerField.text());

            host.listener().onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, 27, 1, null, 0, now, 0x29, null, null, false));
            while (!posted.isEmpty()) posted.removeFirst().run();
            assertTrue(((Host) popup.surface()).closed);
            assertTrue(ownerImeActive[0]);

            host.listener().onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, 0, 0, "z", 0, now, 0, "z", null, false));
            assertEquals("z", ownerField.text());
            assertEquals("a", popupField.text());
        }
    }

    /// Bounds the artificial stall so a test failure cannot strand the worker.
    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(10, TimeUnit.SECONDS));
        } catch (InterruptedException ex) {
            throw new AssertionError(ex);
        }
    }

    /// Single hidden target with an explicitly advanced message queue.
    @NotNullByDefault
    static class Host implements PlatformHost, WindowSurface, HostEventLoop {
        /// Thread owning the UI runtime.
        private final Thread owner = Thread.currentThread();
        /// Listener retired before close.
        private @Nullable SurfaceEventListener listener;
        /// Scheduled paint count.
        private int wakeups;
        /// Native retirement marker.
        private volatile boolean closed;

        /// Current listener.
        SurfaceEventListener listener() {
            return Objects.requireNonNull(listener);
        }

        /// Clicks the center of the viewport.
        void pointer(HostPointerAction action) {
            listener().onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, action,
                    50, 50, 0, 0, 1, action == HostPointerAction.DOWN ? 1 : 0, 0, nanoTime()));
        }

        /// Records the session subscription.
        @Override public void setEventListener(@Nullable SurfaceEventListener value) { listener = value; }
        /// In-memory host name.
        @Override public String name() { return "Memory"; }
        /// Merged UI loop.
        @Override public HostEventLoop eventLoop() { return this; }
        /// Single target.
        @Override public WindowSurface createWindow(WindowDescriptor descriptor) { return this; }
        /// Host clock.
        @Override public long nanoTime() { return System.nanoTime(); }
        /// Thread identity.
        @Override public boolean isPlatformThread() { return Thread.currentThread() == owner; }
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
        /// Distinct from the default UI generation.
        @Override public long surfaceGeneration() { return 7; }
        /// Initial state.
        @Override public SurfaceLifecycleState lifecycleState() { return SurfaceLifecycleState.ACTIVE; }
        /// Initial dimensions.
        @Override public SurfaceMetrics metrics() {
            return new SurfaceMetrics(new Size(100, 100), new IntSize(100, 100), 1, Rect.EMPTY);
        }
        /// No pacing.
        @Override public void setFramePacing(FramePacingConfig config) {}
        /// Records visual demand.
        @Override public void requestWakeup() { wakeups++; }
        /// No window title.
        @Override public void setTitle(String title) {}
        /// No window visibility.
        @Override public void setVisible(boolean visible) {}
        /// Creates an independent target for popup tests.
        @Override public PopupSurface createPopup(PopupAnchor anchor, Size size) { return new Popup(anchor); }
        /// Retires the target.
        @Override public void close() { closed = true; }
    }

    /// Hidden owned surface.
    @NotNullByDefault
    private static final class Popup extends Host implements PopupSurface {
        /// Most recent requested placement.
        private PopupAnchor anchor;

        /// Initial placement.
        Popup(PopupAnchor anchor) { this.anchor = anchor; }

        /// Requested owner-relative position.
        @Override public PopupAnchor anchor() { return anchor; }

        /// Changes the recorded anchor.
        @Override public void reposition(PopupAnchor value, Size size) { anchor = value; }
    }
}
