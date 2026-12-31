package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.EnvironmentKey;
import org.glavo.oruto.core.host.ManagedWindow;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.VirtualOutputSurface;
import org.glavo.oruto.core.host.WindowClosePolicy;
import org.glavo.oruto.core.host.WindowManager;
import org.glavo.oruto.core.host.WindowSpec;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.Surface;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies WindowManager lifecycle coordination, close policies, focus tracking, and cross-window reactive sync.
@NotNullByDefault
class WindowManager34CTest {
    /// Custom environment key used to verify base environment propagation and per-window overrides.
    private static final EnvironmentKey<String> TAG = EnvironmentKey.of(() -> "default");

    /// Creates a shared tracker registering and pinning the test font chain.
    private static ResourceLifecycleTracker trackerWithFonts() {
        var tracker = new ResourceLifecycleTracker();
        for (var font : TestFonts.chain().entries()) {
            var key = ResourceKey.of(font.id());
            tracker.registerBorrowed(key, () -> {});
            tracker.pin(key);
        }
        return tracker;
    }

    /// Creates a fresh CPU surface presenter factory backed by the shared test glyph outlines.
    private static SurfacePresenter cpuPresenter() {
        var cpu = new CPUSurfacePresenter(new SceneRenderResources(ImageResourceResolver.EMPTY, CoreEndToEndRenderTest.OUTLINES));
        return cpu::present;
    }

    /// Creates a basic window descriptor.
    private static WindowDescriptor desc(String title) {
        return new WindowDescriptor(title, new Size(320, 200), true, true);
    }

    /// Mutating a shared signal inside Window A wakes Window B once, coalesces batches, and produces zero idle wakeups.
    @Test void crossWindowSignalAutoWakeupAndCoalescing() {
        var clock = new long[]{100L};
        try (var host = new VirtualOutputHost(() -> clock[0], 1);
             var manager = new WindowManager(host, trackerWithFonts(), s -> cpuPresenter(), RenderThreadingMode.INLINE)) {
            var title = Signal.of("Initial");
            var s1 = Signal.ofInt(0);
            var s2 = Signal.ofInt(0);
            var s3 = Signal.ofInt(0);
            var s4 = Signal.ofInt(0);
            var s5 = Signal.ofInt(0);
            var winBText = new String[]{""};

            var a = manager.open(WindowSpec.of(desc("A"), () -> BoxWidget.create().child(TextWidget.bind(title::get).fonts(TestFonts.chain()))));
            var b = manager.open(WindowSpec.of(desc("B"), () -> ColumnWidget.create().children(
                    TextWidget.bind(() -> {
                        String val = title.get() + ":" + s1.get() + s2.get() + s3.get() + s4.get() + s5.get();
                        winBText[0] = val;
                        return val;
                    }).fonts(TestFonts.chain()))));

            var surfA = (VirtualOutputSurface) a.surface();
            var surfB = (VirtualOutputSurface) b.surface();

            // Settle both windows and drain any mount-time wakeups.
            a.session().commit();
            b.session().commit();
            host.drainPending();
            surfA.resetWakeupCount();
            surfB.resetWakeupCount();
            assertEquals("Initial:00000", winBText[0]);

            // Zero idle wakeups when nothing changes.
            assertEquals(0, host.drainPending());
            assertEquals(0, surfA.wakeupCount());
            assertEquals(0, surfB.wakeupCount());

            // Mutate shared signal inside Window A's event batch without sending any event to Window B.
            clock[0] += 16_000_000L;
            a.runtime().runEventBatch(() -> title.set("Synced"));
            assertTrue(surfB.wakeupCount() >= 1, "Window B must wake up immediately after Window A updates a shared signal");
            assertEquals(1, surfB.wakeupCount(), "Single mutation must coalesce to exactly one wakeup");

            // Drain scheduled wakeup so Window B commits automatically.
            host.drainPending();
            assertEquals("Synced:00000", winBText[0]);

            // Reset counters and verify 5 batched mutations still emit at most 1 wakeup.
            surfA.resetWakeupCount();
            surfB.resetWakeupCount();
            clock[0] += 16_000_000L;
            a.runtime().runEventBatch(() -> Signal.batch(() -> {
                s1.set(1);
                s2.set(2);
                s3.set(3);
                s4.set(4);
                s5.set(5);
            }));
            assertEquals(1, surfB.wakeupCount(), "Five batched mutations must coalesce to at most one wakeup");

            host.drainPending();
            assertEquals("Synced:12345", winBText[0]);

            // After committing cleanly, draining again produces zero additional wakeups.
            surfA.resetWakeupCount();
            surfB.resetWakeupCount();
            assertEquals(0, host.drainPending());
            assertEquals(0, surfA.wakeupCount());
            assertEquals(0, surfB.wakeupCount());
        }
    }

    /// Singleton keyed windows reuse existing live instances and reopen cleanly after closing.
    @Test void singletonKeyedWindowReuse() {
        try (var host = new VirtualOutputHost();
             var manager = new WindowManager(host, trackerWithFonts(), s -> cpuPresenter(), RenderThreadingMode.INLINE)) {
            manager.closePolicy(WindowClosePolicy.MANUAL);
            var primary = manager.open(WindowSpec.of(desc("Main"), BoxWidget::create).key("main"));
            var first = manager.openOrGet("inspector", () -> WindowSpec.of(desc("Inspector"), BoxWidget::create));
            var second = manager.openOrGet("inspector", () -> WindowSpec.of(desc("Duplicate"), BoxWidget::create));

            assertSame(first, second);
            assertEquals(2, manager.windowCount());
            assertSame(first, manager.findWindow("inspector"));
            assertSame(primary, manager.primaryWindow());
            assertThrows(IllegalStateException.class,
                    () -> manager.open(WindowSpec.of(desc("Dup"), BoxWidget::create).key("inspector")));

            first.close();
            assertNull(manager.findWindow("inspector"));
            assertEquals(1, manager.windowCount());

            var third = manager.openOrGet("inspector", () -> WindowSpec.of(desc("Inspector 2"), BoxWidget::create));
            assertNotSame(first, third);
            assertEquals(2, manager.windowCount());
        }
    }

    /// Verifies EXIT_WHEN_LAST_CLOSED, EXIT_WHEN_PRIMARY_CLOSED, ownership cascade, and close veto guards.
    @Test void closePoliciesOwnershipAndVeto() {
        // EXIT_WHEN_LAST_CLOSED + ownership cascade + veto.
        try (var host = new VirtualOutputHost();
             var manager = new WindowManager(host, trackerWithFonts(), s -> cpuPresenter(), RenderThreadingMode.INLINE)) {
            manager.closePolicy(WindowClosePolicy.EXIT_WHEN_LAST_CLOSED);
            var allowClose = new AtomicBoolean(false);
            var main = manager.open(WindowSpec.of(desc("Main"), BoxWidget::create));
            var middle = manager.open(WindowSpec.of(desc("Middle"), BoxWidget::create).owner(main));
            var leaf = manager.open(WindowSpec.of(desc("Leaf"), BoxWidget::create).owner(middle));
            middle.onCloseRequest(allowClose::get);

            middle.requestClose();
            assertTrue(middle.isOpen(), "Vetoed requestClose must keep the window open");
            assertTrue(leaf.isOpen());
            assertFalse(host.isExiting());

            allowClose.set(true);
            middle.requestClose();
            assertFalse(middle.isOpen());
            assertFalse(leaf.isOpen(), "Closing owner must cascade to owned child window");
            assertTrue(main.isOpen());
            assertFalse(host.isExiting(), "Closing secondary windows must not exit when primary remains open");

            main.close();
            assertTrue(host.isExiting(), "Closing final window must request exit under EXIT_WHEN_LAST_CLOSED");
        }

        // EXIT_WHEN_PRIMARY_CLOSED.
        try (var host = new VirtualOutputHost();
             var manager = new WindowManager(host, trackerWithFonts(), s -> cpuPresenter(), RenderThreadingMode.INLINE)) {
            manager.closePolicy(WindowClosePolicy.EXIT_WHEN_PRIMARY_CLOSED);
            var main = manager.open(WindowSpec.of(desc("Main"), BoxWidget::create));
            var aux1 = manager.open(WindowSpec.of(desc("Aux 1"), BoxWidget::create));
            var aux2 = manager.open(WindowSpec.of(desc("Aux 2"), BoxWidget::create));

            assertTrue(main.isPrimary());
            aux1.close();
            assertFalse(host.isExiting());
            assertTrue(aux2.isOpen());

            main.close();
            assertFalse(aux2.isOpen(), "Closing primary must close all remaining windows");
            assertEquals(0, manager.windowCount());
            assertTrue(host.isExiting());
        }
    }

    /// Tracks live window lists and OS focus changes reactively across managed windows.
    @Test void reactiveWindowListAndFocusTracking() {
        try (var host = new VirtualOutputHost();
             var manager = new WindowManager(host, trackerWithFonts(), s -> cpuPresenter(), RenderThreadingMode.INLINE)) {
            manager.closePolicy(WindowClosePolicy.MANUAL);
            var counts = new ArrayList<Integer>();
            var observed = Signal.computed(() -> manager.windows().get().size());
            var a = manager.open(WindowSpec.of(desc("A"), BoxWidget::create));
            counts.add(observed.peek());
            var b = manager.open(WindowSpec.of(desc("B"), BoxWidget::create));
            counts.add(observed.peek());

            var surfA = (VirtualOutputSurface) a.surface();
            var surfB = (VirtualOutputSurface) b.surface();

            surfB.setFocused(false);
            surfA.setFocused(false);
            assertNull(manager.focusedWindow().peek());

            surfA.setFocused(true);
            assertSame(a, manager.focusedWindow().peek());
            assertTrue(a.focused().peek());

            surfA.setFocused(false);
            assertNull(manager.focusedWindow().peek());
            assertFalse(a.focused().peek());

            surfB.setFocused(true);
            assertSame(b, manager.focusedWindow().peek());
            assertTrue(b.focused().peek());

            b.close();
            counts.add(observed.peek());
            assertNull(manager.focusedWindow().peek());
            assertFalse(b.focused().peek());
            assertEquals(List.of(1, 2, 1), counts);
        }
    }

    /// Propagates base environment updates safely and isolates presenter teardown per window.
    @Test void environmentPropagationAndPresenterIsolation() {
        var tracker = trackerWithFonts();
        var disposed = new AtomicInteger();
        var framesA = new AtomicInteger();
        var framesB = new AtomicInteger();

        @NotNullByDefault
        final class TrackingPresenter implements SurfacePresenter, AutoCloseable {
            private final SurfacePresenter delegate = cpuPresenter();
            private final AtomicInteger counter;
            TrackingPresenter(AtomicInteger counter) { this.counter = counter; }
            @Override public boolean present(Surface target, Scene scene,
                                             @Nullable org.glavo.oruto.scene.composition.EvaluatedPose pose,
                                             @Nullable org.glavo.oruto.base.geometry.DamageRegion logicalDamage,
                                             long presentationId) {
                boolean ok = delegate.present(target, scene, pose, logicalDamage, presentationId);
                counter.incrementAndGet();
                return ok;
            }
            @Override public void close() { disposed.incrementAndGet(); }
        }

        try (var host = new VirtualOutputHost();
             var manager = new WindowManager(host, tracker, s -> new TrackingPresenter(framesA), RenderThreadingMode.INLINE)) {
            manager.closePolicy(WindowClosePolicy.MANUAL);
            manager.baseEnvironment(Environment.empty().with(Environment.LOCALE, Locale.ENGLISH).with(TAG, "base"));

            var a = manager.open(WindowSpec.of(desc("A"), BoxWidget::create));
            var b = manager.open(WindowSpec.of(desc("B"), BoxWidget::create)
                    .environment(Environment.empty().with(TAG, "override"))
                    .presenterFactory(s -> new TrackingPresenter(framesB)));

            assertEquals(Locale.ENGLISH, a.runtime().root().environment().get(Environment.LOCALE));
            assertEquals("base", a.runtime().root().environment().get(TAG));
            assertEquals("override", b.runtime().root().environment().get(TAG));
            assertSame(manager, a.runtime().root().environment().get(WindowManager.CURRENT));

            manager.updateBaseEnvironment(env -> env.with(Environment.LOCALE, Locale.JAPANESE));
            a.session().commit();
            b.session().commit();
            assertEquals(Locale.JAPANESE, a.runtime().root().environment().get(Environment.LOCALE));
            assertEquals(Locale.JAPANESE, b.runtime().root().environment().get(Environment.LOCALE));
            assertEquals("override", b.runtime().root().environment().get(TAG));

            // Closing B must release only B's presenter while A continues committing normally.
            int beforeA = framesA.get();
            b.close();
            assertEquals(1, disposed.get());
            assertEquals(SurfaceLifecycleState.CLOSED, b.surface().lifecycleState());
            assertEquals(SurfaceLifecycleState.ACTIVE, a.surface().lifecycleState());

            var ping = Signal.ofInt(0);
            a.session().mount(BoxWidget.create().child(TextWidget.bind(() -> "P" + ping.get()).fonts(TestFonts.chain())));
            a.runtime().runEventBatch(() -> ping.set(1));
            a.session().commit();
            assertTrue(framesA.get() > beforeA);
            assertNull(a.runtime().lastFailure());
        }
        assertEquals(2, disposed.get());
    }
}
