package org.glavo.oruto.core.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.*;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.widgets.ImageWidget;
import org.glavo.oruto.spi.resource.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies native scene replication independently of OS-specific graphics.
@NotNullByDefault
final class MirroringSurfacePresenterTest {
    /// The mirror lease survives both native unmount and removal of its own logical pins.
    @Test void independentlyLeasedFrame() throws InterruptedException {
        var host = new WindowHostSessionTest.Host();
        var tracker = new ResourceLifecycleTracker();
        var image = new ImageResourceId(55);
        var viewers = new AtomicBoolean(true);
        var started = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        var returned = new AtomicInteger();
        tracker.registerBorrowed(ResourceKey.of(image), returned::incrementAndGet);
        try (var mirror = new MirroringSurfacePresenter(host, (_, _, _, _, _) -> true,
                new WindowHostSessionTest.Host(), (s, f, pose, d, id) -> {
                    started.countDown();
                    try { return resume.await(5, TimeUnit.SECONDS); }
                    catch (InterruptedException ex) { throw new AssertionError(ex); }
                }, tracker, viewers::get)) {
            try {
                try (var session = new WindowHostSession(host, host, new UIRuntime(), mirror, tracker,
                        RenderThreadingMode.INLINE)) {
                    session.mount(ImageWidget.of(image, new Size(10, 10)));
                    assertTrue(started.await(5, TimeUnit.SECONDS));
                }
                viewers.set(false);
                mirror.requestMirrorRefresh();
                tracker.collectReclaimable();
                assertEquals(0, returned.get());
                assertEquals(1, tracker.pendingReclamationCount());
            } finally { resume.countDown(); }
        }
        assertEquals(1, returned.get());
        assertEquals(0, tracker.activeResourceCount());
    }

    /// A blocked mirror must not delay the native owner.
    @Test void idleJoinAndBackpressure() throws InterruptedException {
        var host = new WindowHostSessionTest.Host();
        var tracker = new ResourceLifecycleTracker();
        var image = new ImageResourceId(22);
        var viewers = new AtomicBoolean();
        var frames = new LinkedBlockingQueue<Long>();
        var release = new CountDownLatch(1);
        var primary = new AtomicInteger();
        var ui = new UIRuntime();
        tracker.registerBorrowed(ResourceKey.of(image), () -> {});
        SurfacePresenter slow = (surface, scene, pose, damage, id) -> {
            frames.add(scene.commitVersion());
            try {
                assertTrue(release.await(5, TimeUnit.SECONDS));
            } catch (InterruptedException interrupted) { throw new AssertionError(interrupted); }
            return true;
        };
        try (var mirror = new MirroringSurfacePresenter(host, (surface, scene, pose, damage, id) -> {
            primary.incrementAndGet();
            return true;
        }, new WindowHostSessionTest.Host(), slow, tracker, viewers::get);
             var session = new WindowHostSession(host, host, ui, mirror, tracker, RenderThreadingMode.INLINE)) {
            session.mount(ImageWidget.of(image, new Size(10, 10)));
            for (int i = 1; i < 10; i++) {
                ui.requestCommit(DirtyDomain.PAINT);
                session.commit();
            }
            assertEquals(10, primary.get());
            assertTrue(frames.isEmpty());
            viewers.set(true);
            mirror.requestMirrorRefresh();
            assertEquals(10L, frames.poll(5, TimeUnit.SECONDS));
            try {
                for (int i = 0; i < 5; i++) {
                    ui.requestCommit(DirtyDomain.PAINT);
                    session.commit();
                }
                assertEquals(15, primary.get());
                assertTrue(frames.isEmpty());
                viewers.set(false);
                mirror.requestMirrorRefresh();
                viewers.set(true);
                mirror.requestMirrorRefresh();
            } finally { release.countDown(); }
            assertEquals(15L, frames.poll(5, TimeUnit.SECONDS));
            mirror.requestMirrorRefresh();
            assertEquals(15L, frames.poll(5, TimeUnit.SECONDS));
            assertEquals(15, primary.get());
        }
        assertEquals(0, tracker.activeResourceCount());
    }
}
