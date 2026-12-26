package org.glavo.oruto.core.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies presenter affinity, damage invalidation and exception isolation.
@NotNullByDefault
class FramePumpPresentBarrierTest {
    /// A failed transition must leave the owner available for the next generation.
    @Test void barriers() {
        for (var mode : RenderThreadingMode.values()) {
            var owner = new AtomicReference<Thread>();
            var count = new AtomicInteger();
            var busy = new AtomicBoolean();
            SurfacePresenter presenter = (surface, scene, damage) -> {
                assertFalse(busy.getAndSet(true));
                owner.compareAndSet(null, Thread.currentThread());
                assertSame(owner.get(), Thread.currentThread());
                assertNull(damage);
                count.incrementAndGet();
                busy.set(false);
                return true;
            };
            try (var host = new VirtualOutputHost();
                 var session = new WindowHostSession(host, host.createWindow(
                         new WindowDescriptor("Barrier", new Size(80, 60), false, false)), new UiRuntime(),
                         presenter, new ResourceLifecycleTracker(), mode)) {
                session.mount(Box.create());
                session.runtime().runEventBatch(() -> assertThrows(IllegalStateException.class,
                        () -> session.runOnPresentBarrier(() -> fail("Unexpected mutation"))));
                session.runOnPresentBarrier(() -> {
                    assertEquals(1, count.get());
                    assertFalse(busy.get());
                    assertSame(owner.get(), Thread.currentThread());
                });
                session.commit();
                var expected = new IllegalArgumentException();
                assertSame(expected, assertThrows(IllegalArgumentException.class, () ->
                        session.runOnPresentBarrier(() -> { throw expected; })));
                session.commit();
                session.runOnPresentBarrier(() -> assertEquals(3, count.get()));
            }
        }
    }
}
