package org.glavo.oruto.platform.win32.tests;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.ImageWidget;
import org.glavo.oruto.platform.win32.Win32PlatformHost;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.HostKeyEvent;
import org.glavo.oruto.spi.surface.HostPointerEvent;
import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.SurfaceEventListener;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import java.util.ArrayList;
import java.util.Objects;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// Exercises real, initially hidden native windows.
@NotNullByDefault
class Win32HostLifecycleTest {
    /// Avoid loading native symbols on other platforms.
    @BeforeEach
    void requireWindows() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"));
    }

    /// The mailbox serializes cross-thread work on the window owner.
    @Test
    void crossThreadWakeup() throws InterruptedException {
        try (var host = new Win32PlatformHost()) {
            var loop = host.eventLoop();
            var caller = new AtomicReference<@Nullable Thread>();
            var sender = Thread.ofPlatform().start(() -> loop.post(() -> {
                caller.set(Thread.currentThread());
                loop.requestExit();
            }));
            loop.runLoop();
            sender.join();
            assertSame(Thread.currentThread(), caller.get());
        }
    }

    /// Real HWND dispatch retains every function key without producing text.
    @Test
    void functionRow() {
        try (var host = new Win32PlatformHost()) {
            var window = host.createWindow(new WindowDescriptor("Keyboard", new Size(120, 60), false, false));
            long hwnd = Objects.requireNonNull(window.queryCapability(NativeHandleCapability.class)).nativeHandle();
            var events = new ArrayList<HostKeyEvent>();
            window.setEventListener(new SurfaceEventListener() {
                /// Record both transitions.
                @Override public void onKeyEvent(HostKeyEvent event) { events.add(event); }
            });
            for (int code = 112; code <= 123; code++) {
                host.sendMessage(hwnd, 0x0100, code, 1);
                host.sendMessage(hwnd, 0x0101, code, 0xc0000001L);
            }
            assertEquals(24, events.size());
            for (int i = 0; i < events.size(); i++) {
                assertEquals(112 + i / 2, events.get(i).virtualKeyCode());
                assertNull(events.get(i).text());
            }
        }
    }

    /// A self-requested frame must leave a full queue turn for input and its posted work.
    @Test
    void playbackDoesNotOvertakePendingInputWork() {
        try (var host = new Win32PlatformHost()) {
            var window = host.createWindow(new WindowDescriptor("Playback", new Size(120, 60), false, false));
            long hwnd = Objects.requireNonNull(window.queryCapability(NativeHandleCapability.class)).nativeHandle();
            var order = new ArrayList<String>();
            window.setEventListener(new SurfaceEventListener() {
                /// Model an animation requesting another frame before the next click arrives.
                @Override public void onPaintRequested() {
                    order.add("frame");
                    if (order.size() == 1) {
                        window.requestWakeup();
                        host.eventLoop().post(() -> {
                            host.postMessage(hwnd, 0x0201, 1, 0);
                            host.postMessage(hwnd, 0x0202, 0, 0);
                        });
                    } else {
                        host.eventLoop().requestExit();
                    }
                }

                /// Both transitions must be serviced before rendering resumes.
                @Override public void onPointerEvent(HostPointerEvent event) {
                    order.add(event.action().name());
                }
            });
            window.requestWakeup();
            host.eventLoop().runLoop();
            assertEquals(java.util.List.of("frame", "DOWN", "UP", "frame"), order);
        }
    }

    /// An animation must yield to input even when the next frame was already posted.
    @Test
    void animatedWindowYieldsToInputAndExit() {
        try (var host = new Win32PlatformHost()) {
            var window = host.createWindow(new WindowDescriptor("Animation", new Size(120, 60), false, false));
            long hwnd = Objects.requireNonNull(window.queryCapability(NativeHandleCapability.class)).nativeHandle();
            var order = new ArrayList<String>();
            window.setEventListener(new SurfaceEventListener() {
                /// Simulate continuous animation, with an upper limit in case of starvation.
                @Override
                public void onPaintRequested() {
                    order.add("frame");
                    if (order.size() == 8) {
                        host.eventLoop().requestExit();
                        return;
                    }
                    window.requestWakeup();
                    if (order.size() == 1) host.postMessage(hwnd, 0x100, 0x24, 1);
                }

                /// Stop the animation without dispatching another queued frame.
                @Override
                public void onKeyEvent(HostKeyEvent event) {
                    order.add("key");
                    host.eventLoop().requestExit();
                }
            });
            window.requestWakeup();
            host.eventLoop().runLoop();
            assertEquals(java.util.List.of("frame", "key"), order);
        }
    }

    /// Even a throwing observer must not unwind a WNDPROC upcall.
    @Test
    void callbackBarrier() {
        var observed = new ArrayList<Throwable>();
        var keys = new ArrayList<Integer>();
        var failure = new IllegalStateException("Deliberate listener failure");
        try (var host = new Win32PlatformHost()) {
            var window = host.createWindow(new WindowDescriptor("Barrier", new Size(120, 60), false, false));
            host.setUncaughtUpcallHandler(error -> {
                observed.add(error);
                throw new AssertionError("Deliberate observer failure");
            });
            window.setEventListener(new SurfaceEventListener() {
                /// Fail the first native key callback, then accept the next one.
                @Override
                public void onKeyEvent(HostKeyEvent event) {
                    if (event.virtualKeyCode() == 0x24) throw failure;
                    keys.add(event.virtualKeyCode());
                }
            });
            long hwnd = Objects.requireNonNull(window.queryCapability(NativeHandleCapability.class)).nativeHandle();
            host.postMessage(hwnd, 0x100, 0x24, 1);
            host.postMessage(hwnd, 0x100, 0x23, 1);
            host.eventLoop().post(host.eventLoop()::requestExit);
            host.eventLoop().runLoop();
            assertEquals(1, observed.size());
            assertSame(failure, observed.getFirst());
            assertEquals(0x23, keys.getFirst());
        }
    }

    /// Closing inside a callback must defer stub retirement until the callback returns.
    @Test
    void reentrantClose() {
        var errors = new ArrayList<Throwable>();
        var failure = new IllegalArgumentException("Retirement callback failed");
        try (var host = new Win32PlatformHost()) {
            host.setUncaughtUpcallHandler(errors::add);
            var descriptor = new WindowDescriptor("Close", new Size(80, 64), true, true);
            var first = host.createWindow(descriptor);
            var second = host.createWindow(descriptor);
            first.setEventListener(new SurfaceEventListener() {
                /// Other windows must still be destroyed.
                @Override
                public void onLifecycleChanged(SurfaceLifecycleState state) {
                    if (state == SurfaceLifecycleState.CLOSED) throw failure;
                }
            });
            host.eventLoop().post(host::close);
            host.eventLoop().runLoop();
            assertEquals(SurfaceLifecycleState.CLOSED, first.lifecycleState());
            assertEquals(SurfaceLifecycleState.CLOSED, second.lifecycleState());
            assertEquals(1, errors.size());
            assertSame(failure, errors.getFirst());
            assertThrows(IllegalStateException.class, () -> host.createWindow(descriptor));
        }
    }

    /// Shutdown drains a queued frame before releasing logical pins and destroying the HWND.
    @Test
    void finalFence() throws InterruptedException {
        var tracker = new ResourceLifecycleTracker();
        var id = new ImageResourceId(12);
        var frames = new LinkedBlockingQueue<Long>();
        var states = new ArrayList<SurfaceLifecycleState>();
        var cpu = new CPUSurfacePresenter();
        try (var host = new Win32PlatformHost()) {
            var window = host.createWindow(new WindowDescriptor("Fence", new Size(96, 64), false, true));
            tracker.registerOwned(ResourceKey.of(id), () -> states.add(window.lifecycleState()));
            var ui = new UIRuntime();
            var session = new WindowHostSession(host, window, ui,
                    (target, scene, pose, damage, presentationId) -> {
                        if (!cpu.present(target, scene, pose, damage, presentationId)) return false;
                        frames.add(scene.commitVersion());
                        return true;
                    }, tracker, RenderThreadingMode.DEDICATED_RENDER_THREAD);
            long last;
            try (session) {
                session.mount(ImageWidget.of(id, new Size(8, 8)));
                for (int i = 0; i < 2; i++) {
                    assertEquals(ui.commitVersion(), frames.poll(10, TimeUnit.SECONDS));
                    assertTrue(states.isEmpty());
                    ui.requestCommit(DirtyDomain.PAINT);
                    session.commit();
                }
                last = ui.commitVersion();
            }
            assertEquals(last, session.presentedCommitVersion());
            assertEquals(last, frames.remove());
            assertEquals(1, states.size());
            assertEquals(SurfaceLifecycleState.ACTIVE, states.getFirst());
            assertEquals(1, tracker.totalReclaimedCount());
            assertEquals(0, tracker.activeResourceCount());
            assertEquals(SurfaceLifecycleState.CLOSED, window.lifecycleState());
        }
    }
}
