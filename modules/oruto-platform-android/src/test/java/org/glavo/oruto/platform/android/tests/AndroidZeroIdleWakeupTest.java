package org.glavo.oruto.platform.android.tests;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.android.AndroidActivityState;
import org.glavo.oruto.platform.android.AndroidPlatformHost;
import org.glavo.oruto.platform.android.internal.AndroidHostTesting;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.SurfaceEventListener;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies zero idle polling, alarm cancellation, and native upcall exception isolation.
@NotNullByDefault
final class AndroidZeroIdleWakeupTest {
    /// Idle, hibernated, and occluded states never arm `AChoreographer`, and single frames return to `-1`.
    @Test
    void noIdleChoreographerWakeups() throws Exception {
        var ops = new FakeAndroidNativeOps();
        ops.registerWindow(0xA001L, 1080, 2400, 1080);
        var bridge = new MockAndroidHostBridge();
        var host = AndroidHostTesting.withOverrides(ops, null, () -> new AndroidPlatformHost(bridge));
        var paints = new AtomicInteger();
        var uncaught = new CopyOnWriteArrayList<Throwable>();
        host.setUncaughtUpcallHandler(uncaught::add);

        var window = host.createWindow(new WindowDescriptor("Idle", new Size(360, 800), true, true));
        window.setEventListener(new SurfaceEventListener() {
            @Override public void onPaintRequested() {
                paints.incrementAndGet();
            }
        });

        var uiThread = host.startUiThread(() -> host.eventLoop().runLoop());
        try {
            assertTrue(ops.awaitWaiting(2_000L));
            assertEquals(-1, ops.lastPollTimeout());
            assertEquals(0, ops.choreographerPostCount.get());

            // Wakeups while HIBERNATED must not arm choreographer.
            window.requestWakeup();
            Thread.sleep(25L);
            assertEquals(0, ops.choreographerPostCount.get());

            // Attaching a surface while PAUSED stays OCCLUDED with zero choreographer posts.
            host.onActivityLifecycle(AndroidActivityState.PAUSED);
            host.onSurfaceCreated(0xA001L, 1080, 2400, 3.0f, Rect.EMPTY);
            assertTrue(ops.awaitWaiting(2_000L));
            window.requestWakeup();
            Thread.sleep(25L);
            assertEquals(SurfaceLifecycleState.OCCLUDED, window.lifecycleState());
            assertEquals(0, ops.choreographerPostCount.get());

            // Resuming schedules exactly one on-demand choreographer frame and returns to indefinite wait.
            host.onActivityLifecycle(AndroidActivityState.RESUMED);
            assertTrue(ops.awaitChoreographerPosts(1, 2_000L));
            assertTrue(ops.awaitWaiting(2_000L));
            assertEquals(-1, ops.lastPollTimeout());
            assertEquals(0, paints.get());

            ops.triggerVsync(1_000_000L);
            long deadline = System.nanoTime() + 2_000_000_000L;
            while (paints.get() < 1 && System.nanoTime() < deadline) {
                Thread.sleep(2L);
            }
            assertEquals(1, paints.get());
            assertTrue(ops.awaitWaiting(2_000L));
            assertEquals(-1, ops.lastPollTimeout());
            assertEquals(1, ops.choreographerPostCount.get());

            // Exceptions thrown inside a native choreographer upcall must be caught without unwinding.
            window.requestWakeup();
            assertTrue(ops.awaitChoreographerPosts(2, 2_000L));
            ops.injectedCallbackFailure = new RuntimeException("boom in upcall");
            ops.triggerVsync(2_000_000L);
            deadline = System.nanoTime() + 2_000_000_000L;
            while (uncaught.isEmpty() && System.nanoTime() < deadline) {
                Thread.sleep(2L);
            }
            assertEquals(1, uncaught.size());
            assertEquals("boom in upcall", uncaught.getFirst().getMessage());
            assertTrue(uiThread.isAlive());
        } finally {
            host.close();
            uiThread.join(3_000L);
            assertFalse(uiThread.isAlive());
            assertFalse(ops.callbackArenaOpen.get());
            assertEquals(ops.looperAcquireCount.get(), ops.looperReleaseCount.get());
        }
    }

    /// Alarms bound poll timeout while armed, restore `-1` when cancelled, and never fire after close.
    @Test
    void alarmBoundsTimeoutAndCancelsOnClose() throws Exception {
        var ops = new FakeAndroidNativeOps();
        var bridge = new MockAndroidHostBridge();
        var host = AndroidHostTesting.withOverrides(ops, null, () -> new AndroidPlatformHost(bridge));
        var fired = new AtomicInteger();
        var cancelRef = new java.util.concurrent.atomic.AtomicReference<Runnable>(() -> {});

        var uiThread = host.startUiThread(() -> host.eventLoop().runLoop());
        try {
            assertTrue(ops.awaitWaiting(2_000L));
            assertEquals(-1, ops.lastPollTimeout());

            host.eventLoop().post(() ->
                    cancelRef.set(host.eventLoop().scheduleAt(
                            host.nanoTime() + 60_000_000_000L, fired::incrementAndGet)));
            long deadline = System.nanoTime() + 2_000_000_000L;
            while (ops.pollTimeouts.stream().noneMatch(t -> t > 0) && System.nanoTime() < deadline) {
                Thread.sleep(2L);
            }
            assertTrue(ops.pollTimeouts.stream().anyMatch(t -> t > 0));

            host.eventLoop().post(() -> cancelRef.get().run());
            deadline = System.nanoTime() + 2_000_000_000L;
            while (ops.lastPollTimeout() != -1 && System.nanoTime() < deadline) {
                Thread.sleep(2L);
            }
            assertEquals(-1, ops.lastPollTimeout());

            // Arm a second alarm and close immediately; it must never fire.
            host.eventLoop().post(() -> host.eventLoop().scheduleAt(
                    host.nanoTime() + 500_000_000L, fired::incrementAndGet));
            Thread.sleep(15L);
        } finally {
            host.close();
            uiThread.join(3_000L);
        }
        assertEquals(0, fired.get());
    }
}
