package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.scene.composition.*;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import java.util.ArrayList;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.junit.jupiter.api.Assertions.*;

/// Exercises mailbox fairness, pacing and barriers on shared platform threads.
@NotNullByDefault
@Timeout(20)
final class RenderExecutorTest {
    /// Small independent output target.
    private static final WindowDescriptor WINDOW = new WindowDescriptor("Pooled", new Size(80, 40), false, false);

    /// Holds the first two workers while all eight surfaces publish superseding versions.
    @Test void boundedAndSerial() throws InterruptedException {
        assertThrows(IllegalArgumentException.class, () -> RenderExecutor.sharedPool(0));
        var threads = ConcurrentHashMap.<Thread>newKeySet();
        var started = new CountDownLatch(2);
        var release = new CountDownLatch(1);
        try (var host = new VirtualOutputHost(); var pool = RenderExecutor.sharedPool(2)) {
            var sessions = new ArrayList<WindowHostSession>();
            try {
                for (int i = 0; i < 8; i++) {
                    var busy = new AtomicBoolean();
                    var version = new AtomicLong();
                    SurfacePresenter presenter = (surface, scene, pose, damage, id) -> {
                        assertTrue(busy.compareAndSet(false, true));
                        try {
                            var thread = Thread.currentThread();
                            assertTrue(thread.isDaemon() && !thread.isVirtual());
                            assertTrue(thread.getName().startsWith("Oruto-RenderPool-"));
                            threads.add(thread);
                            assertTrue(version.getAndSet(scene.commitVersion()) < scene.commitVersion());
                            started.countDown();
                            assertTrue(release.await(10, TimeUnit.SECONDS));
                            return true;
                        } catch (InterruptedException interrupted) {
                            throw new AssertionError(interrupted);
                        } finally {
                            busy.set(false);
                        }
                    };
                    var session = new WindowHostSession(host, host.createWindow(WINDOW), new UIRuntime(),
                            presenter, new ResourceLifecycleTracker(), pool);
                    sessions.add(session);
                    var root = BoxWidget.create();
                    session.mount(root);
                    for (int j = 1; j <= 16; j++) {
                        root.width(j);
                        session.commit();
                    }
                }
                assertTrue(started.await(5, TimeUnit.SECONDS));
                release.countDown();
                for (var session : sessions) {
                    session.runOnPresentBarrier(() -> threads.add(Thread.currentThread()));
                    assertEquals(session.runtime().commitVersion(), session.presentedCommitVersion());
                    assertTrue(session.coalescedFrameCount() > 0);
                }
                assertEquals(2, threads.size());
            } finally {
                release.countDown();
                for (var session : sessions) session.close();
            }
        }
    }

    /// A real timer drives the final sample. Neither paused nor settled surfaces poll the host clock.
    @Test void timerStopsAtRestAndOnPause() throws InterruptedException {
        var now = new AtomicLong();
        var reads = new AtomicInteger();
        var presented = new CountDownLatch(2);
        try (var host = new VirtualOutputHost(() -> {
            reads.incrementAndGet();
            return now.get();
        }, 1); var pool = RenderExecutor.sharedPool(1)) {
            var surface = host.createWindow(WINDOW);
            var session = new WindowHostSession(host, surface, new UIRuntime(), (target, scene, pose, damage, id) -> {
                presented.countDown();
                return true;
            }, new ResourceLifecycleTracker(), pool);
            long finalVersion;
            try (session) {
                var box = BoxWidget.create().style(style -> style.bg(Color.BLACK));
                box.animateOpacity(new MotionOpacityTrack(1,
                        new ScalarMotion.Tween(0, 1, 0, 200_000_000, new CompositionCurve.Linear(), CompositionRepeat.ONCE)));
                session.mount(box);
                session.runOnPresentBarrier(() -> {});
                now.set(210_000_000);
                assertTrue(presented.await(5, TimeUnit.SECONDS));
                session.runOnPresentBarrier(() -> {});
                assertIdle(reads);
                box.animateOpacity(new MotionOpacityTrack(2,
                        new ScalarMotion.Tween(0, 1, now.get(), 500_000_000, new CompositionCurve.Linear(), CompositionRepeat.ONCE)));
                session.commit();
                session.runOnPresentBarrier(() -> {});
                surface.setLifecycleState(SurfaceLifecycleState.OCCLUDED);
                session.runOnPresentBarrier(() -> {});
                assertIdle(reads);
                surface.setLifecycleState(SurfaceLifecycleState.ACTIVE);
                session.commit();
                assertThrows(IllegalArgumentException.class, () -> session.runOnPresentBarrier(() -> {
                    throw new IllegalArgumentException("Barrier failed");
                }));
                session.commit();
                finalVersion = session.runtime().commitVersion();
            }
            assertEquals(finalVersion, session.presentedCommitVersion());
            assertIdle(reads);
        }
    }

    /// Samples across several nominal frame intervals without driving the UI loop.
    private static void assertIdle(AtomicInteger reads) throws InterruptedException {
        int before = reads.get();
        Thread.sleep(80);
        assertEquals(before, reads.get());
    }

    /// Explicit scheduling takes precedence over legacy window and manager defaults.
    @Test void executorOverride() {
        try (var host = new VirtualOutputHost(); var pool = RenderExecutor.sharedPool(1);
             var manager = new WindowManager(host, new ResourceLifecycleTracker(),
                     surface -> (_, _, _, _, _) -> true, RenderThreadingMode.INLINE)) {
            manager.renderExecutor(pool);
            assertSame(pool, manager.open(WindowSpec.of(WINDOW, BoxWidget::create)).session().renderExecutor());
            var spec = WindowSpec.of(WINDOW, BoxWidget::create).renderThreadingMode(RenderThreadingMode.DEDICATED_RENDER_THREAD)
                    .renderExecutor(RenderExecutor.inline());
            assertSame(RenderExecutor.inline(), manager.open(spec).session().renderExecutor());
        }
    }
}
