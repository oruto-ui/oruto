package org.glavo.oruto.core.tests;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.scene.composition.*;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.*;
import org.glavo.oruto.spi.surface.PresentationCapabilities;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import java.lang.foreign.ValueLayout;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies finite endpoint delivery, idle behavior and lease recovery on retained output.
@NotNullByDefault
final class IndependentCompositionTest {
    /// A narrow box travels across multiple tile boundaries.
    private static final WindowDescriptor WINDOW = new WindowDescriptor("Fade", new Size(128, 48), false, false);

    /// Opaque reference geometry.
    private static BoxWidget box() {
        return BoxWidget.create().width(20).height(20).style(s -> s.bg(Color.BLACK));
    }

    /// Resolves to the same opaque box after 200 ms.
    private static BoxWidget animated() {
        var box = box();
        var linear = new CompositionCurve.Linear();
        box.animateOpacity(new MotionOpacityTrack(CompositionSlot.allocate().id(),
                new ScalarMotion.Tween(.3f, 1, 0, 200_000_000, linear, CompositionRepeat.ONCE)));
        box.animateTransform(MotionTransformTrack.translation(CompositionSlot.allocate().id(),
                new ScalarMotion.Tween(80, 0, 0, 200_000_000, linear, CompositionRepeat.ONCE),
                new ScalarMotion.Constant(0)));
        return box;
    }

    /// Independent full draw of the final geometry.
    private static byte[] reference(VirtualOutputHost host) {
        var surface = host.createWindow(WINDOW);
        try (var session = new WindowHostSession(host, surface, new UIRuntime(),
                SurfacePresenter.of(new CPUSurfacePresenter()), new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            session.mount(RowWidget.create().children(box()));
            return surface.lastPresentedPixels().toArray(ValueLayout.JAVA_BYTE);
        }
    }

    /// Tests crossing the endpoint between callbacks and settling immediately with reduced motion.
    @Test void settlesAndParks() {
        var clock = new AtomicLong();
        try (var host = new VirtualOutputHost(clock::get, 1)) {
            var expected = reference(host);
            for (boolean reduced : new boolean[]{false, true}) {
                clock.set(0);
                var surface = host.createWindow(WINDOW);
                var ui = new UIRuntime();
                try (var session = new WindowHostSession(host, surface, ui,
                        SurfacePresenter.of(new CPUSurfacePresenter()), new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                    session.mount(RowWidget.create().children(animated()), Environment.empty().with(Environment.REDUCED_MOTION, reduced));
                    assertEquals(PresentationCapabilities.INLINE_ONLY, session.presentationCapabilities());
                    long version = ui.commitVersion();
                    if (!reduced) {
                        assertFalse(Arrays.equals(expected, surface.lastPresentedPixels().toArray(ValueLayout.JAVA_BYTE)));
                        clock.set(105_000_000);
                        host.drainPending();
                        clock.set(210_000_000);
                        host.drainPending();
                    }
                    assertArrayEquals(expected, surface.lastPresentedPixels().toArray(ValueLayout.JAVA_BYTE));
                    assertEquals(reduced ? 1 : 3, session.presentationCount());
                    surface.resetWakeupCount();
                    clock.addAndGet(200_000_000);
                    host.drainPending();
                    assertEquals(0, surface.wakeupCount());
                    assertEquals(reduced ? 1 : 3, session.presentationCount());
                    assertEquals(version, ui.commitVersion());
                }
            }
        }
    }

    /// A step plateau needs a future callback but no redundant submission.
    @Test void skipsUnchangedSamples() {
        var clock = new AtomicLong();
        try (var host = new VirtualOutputHost(clock::get, 1)) {
            var surface = host.createWindow(WINDOW);
            var ui = new UIRuntime();
            try (var session = new WindowHostSession(host, surface, ui,
                    SurfacePresenter.of(new CPUSurfacePresenter()), new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                var box = box();
                box.animateOpacity(new MotionOpacityTrack(1,
                        new ScalarMotion.Tween(0, 1, 0, 200_000_000, new CompositionCurve.Step(2, false),
                                CompositionRepeat.ONCE)));
                session.mount(RowWidget.create().children(box));
                clock.set(50_000_000);
                host.drainPending();
                assertEquals(1, session.presentationCount());
                clock.set(150_000_000);
                host.drainPending();
                assertEquals(2, session.presentationCount());
                box.animateOpacity(null);
                session.commit();
                assertFalse(Objects.requireNonNull(ui.lastScene()).hasCompositionTracks());
                clock.set(250_000_000);
                host.drainPending();
                assertEquals(3, session.presentationCount());
            }
        }
    }

    /// No timer or submission survives delivery of the first sample beyond the endpoint.
    @Test void dedicatedSettlement() throws InterruptedException {
        var clock = new AtomicLong();
        var reads = new AtomicInteger();
        try (var host = new VirtualOutputHost(() -> {
            reads.incrementAndGet();
            return clock.get();
        }, 1)) {
            var expected = reference(host);
            var surface = host.createWindow(WINDOW);
            var first = new CountDownLatch(1);
            var last = new CountDownLatch(1);
            surface.setFrameSink((id, w, h, stride, bgra, pixels, damage) -> {
                if (id == 1) first.countDown();
                if (id == 2) last.countDown();
            });
            try (var session = new WindowHostSession(host, surface, new UIRuntime(),
                    SurfacePresenter.of(new CPUSurfacePresenter()), new ResourceLifecycleTracker(),
                    RenderThreadingMode.DEDICATED_RENDER_THREAD)) {
                session.mount(RowWidget.create().children(animated()));
                assertTrue(first.await(5, TimeUnit.SECONDS));
                clock.set(220_000_000);
                assertTrue(last.await(5, TimeUnit.SECONDS));
                assertArrayEquals(expected, surface.lastPresentedPixels().toArray(ValueLayout.JAVA_BYTE));
                int count = reads.get();
                Thread.sleep(200);
                assertEquals(count, reads.get());
                assertEquals(2, session.presentationCount());
            }
        }
    }

    /// A queued replacement can drop the resource between two leases on the older render base.
    @Test void pinBetweenPresentations() throws InterruptedException {
        var tracker = new ResourceLifecycleTracker();
        var image = new ImageResourceId(2);
        tracker.registerOwned(ResourceKey.of(image), () -> {});
        var ui = Thread.currentThread();
        var between = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        var samples = new AtomicInteger();
        try (var host = new VirtualOutputHost(() -> {
            if (Thread.currentThread() != ui && samples.incrementAndGet() == 2) {
                between.countDown();
                try {
                    assertTrue(resume.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException interrupted) {
                    throw new AssertionError(interrupted);
                }
            }
            return 0;
        }, 1)) {
            var surface = host.createWindow(WINDOW);
            var replaced = new CountDownLatch(1);
            surface.setFrameSink((id, w, h, stride, bgra, pixels, damage) -> {
                if (id == 2) replaced.countDown();
            });
            try (var session = new WindowHostSession(host, surface, new UIRuntime(),
                    SurfacePresenter.of(new CPUSurfacePresenter()), tracker, RenderThreadingMode.DEDICATED_RENDER_THREAD)) {
                var root = RowWidget.create().children(animated(), ImageWidget.of(image, new Size(10, 10)));
                session.mount(root);
                try {
                    assertTrue(between.await(5, TimeUnit.SECONDS));
                    root.children(box());
                    session.commit();
                    assertEquals(0, tracker.collectReclaimable());
                    assertEquals(1, tracker.activeResourceCount());
                } finally {
                    resume.countDown();
                }
                assertTrue(replaced.await(5, TimeUnit.SECONDS));
                tracker.collectReclaimable();
                assertEquals(0, tracker.activeResourceCount());
            }
        }
    }

    /// A failed middle frame must not become the damage baseline or strand a resource lease.
    @Test void failureRecovery() {
        var clock = new AtomicLong();
        var tracker = new ResourceLifecycleTracker();
        var image = new ImageResourceId(1);
        tracker.registerOwned(ResourceKey.of(image), () -> {});
        try (var host = new VirtualOutputHost(clock::get, 1)) {
            var expected = reference(host);
            var surface = host.createWindow(WINDOW);
            var ui = new UIRuntime();
            var cpu = new CPUSurfacePresenter();
            SurfacePresenter.Sampled flaky = (target, scene, pose, damage, id) -> {
                if (id == 2) {
                    assertNotNull(damage);
                    return false;
                }
                if (id == 3) assertNull(damage);
                return cpu.present(target, scene, pose, damage);
            };
            try (var session = new WindowHostSession(host, surface, ui, flaky, tracker, RenderThreadingMode.INLINE)) {
                var root = RowWidget.create().children(animated(), ImageWidget.of(image, new Size(10, 10)));
                session.mount(root);
                clock.set(90_000_000);
                host.drainPending();
                assertEquals(1, session.presentationCount());
                clock.set(200_000_000);
                host.drainPending();
                assertEquals(3, session.lastPresentationId());
                assertEquals(2, session.presentationCount());
                assertArrayEquals(expected, surface.lastPresentedPixels().toArray(ValueLayout.JAVA_BYTE));
                assertEquals(0, tracker.collectReclaimable());
                root.children(box());
                session.commit();
                assertFalse(Objects.requireNonNull(ui.lastScene()).hasCompositionTracks());
                tracker.collectReclaimable();
                assertEquals(0, tracker.activeResourceCount());
            }
        }
    }
}
