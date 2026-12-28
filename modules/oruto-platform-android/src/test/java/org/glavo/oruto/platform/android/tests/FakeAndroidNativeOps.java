package org.glavo.oruto.platform.android.tests;

import java.lang.foreign.MemorySegment;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.platform.android.internal.AndroidNativeOps;
import org.glavo.oruto.platform.android.internal.AndroidNdk;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// In-memory fake implementation of [AndroidNativeOps] for deterministic desktop CI tests.
@NotNullByDefault
final class FakeAndroidNativeOps implements AndroidNativeOps {
    /// Fake window backing store with customizable row stride in pixels.
    @NotNullByDefault
    static final class FakeWindow {
        /// Configured width in pixels.
        int width;
        /// Configured height in pixels.
        int height;
        /// Buffer stride in pixels (`>= width`).
        int stridePixels;
        /// Configured Android pixel format.
        int format;
        /// Backing RGBA8 pixel bytes.
        byte[] bytes;
        /// Segment view over [bytes].
        MemorySegment segment;
        /// Reference count incremented by acquire and decremented by release.
        final AtomicInteger refCount = new AtomicInteger();
        /// Number of `unlockAndPost` calls completed.
        final AtomicInteger postCount = new AtomicInteger();
        /// Optional dirty rectangle override returned from `nativeWindowLock`.
        volatile @Nullable IntRect dirtyOverride;

        /// Creates a fake window with the specified pixel dimensions and row stride in pixels.
        FakeWindow(int width, int height, int stridePixels) {
            this.width = width;
            this.height = height;
            this.stridePixels = stridePixels;
            this.bytes = new byte[Math.multiplyExact(Math.multiplyExact(stridePixels, 4), height)];
            this.segment = MemorySegment.ofArray(bytes);
        }

        /// Reads an unsigned RGBA byte channel at `(x, y)` using `stridePixels * 4`.
        int channel(int x, int y, int channel) {
            return bytes[(y * stridePixels + x) * 4 + channel] & 0xFF;
        }
    }

    /// Lock coordinating simulated `ALooper_pollOnce`, wakeups, and VSync callbacks.
    private final ReentrantLock pollLock = new ReentrantLock();
    /// Signaled on wake, pending VSync, or poll entry.
    private final Condition pollCondition = pollLock.newCondition();
    /// Registered fake `ANativeWindow*` instances.
    private final ConcurrentHashMap<Long, FakeWindow> windows = new ConcurrentHashMap<>();
    /// Ordered trace of acquire, geometry, lock, unlockAndPost, release, and test markers.
    final CopyOnWriteArrayList<String> events = new CopyOnWriteArrayList<>();
    /// Every timeout argument passed to `looperPollOnce`.
    final CopyOnWriteArrayList<Integer> pollTimeouts = new CopyOnWriteArrayList<>();
    /// Log lines recorded via [log(int, String, String)].
    final CopyOnWriteArrayList<String> logs = new CopyOnWriteArrayList<>();
    /// Number of `looperPrepare` calls.
    final AtomicInteger looperPrepareCount = new AtomicInteger();
    /// Number of `looperAcquire` calls.
    final AtomicInteger looperAcquireCount = new AtomicInteger();
    /// Number of `looperRelease` calls.
    final AtomicInteger looperReleaseCount = new AtomicInteger();
    /// Number of `choreographerPostFrameCallback` calls.
    final AtomicInteger choreographerPostCount = new AtomicInteger();
    /// Number of active waiting threads inside `looperPollOnce`.
    private int waitingThreads;
    /// Pending cross-thread wakeup signal.
    private boolean woke;
    /// Pending VSync timestamp to deliver on the looper thread.
    private boolean vsyncPending;
    /// Pending VSync frame timestamp.
    private long pendingVsyncNanos;
    /// Active registered choreographer frame callback.
    private volatile @Nullable LongConsumer frameCallback;
    /// Active registered uncaught handler for choreographer failures.
    private volatile @Nullable Consumer<Throwable> uncaughtHandler;
    /// Whether `choreographerGetInstance` returns a non-zero pointer.
    private final boolean choreographerAvailable;
    /// Tracks whether the fake callback arena is currently open.
    final AtomicBoolean callbackArenaOpen = new AtomicBoolean();
    /// Synthetic non-zero looper pointer.
    private final long looperPtr = 0x1001L;
    /// Synthetic non-zero choreographer pointer.
    private final long choreographerPtr = 0x2001L;
    /// Optional exception injected before delivering a choreographer callback.
    volatile @Nullable RuntimeException injectedCallbackFailure;
    /// Most recent timestamp captured inside the looper poll.
    final AtomicLong lastDeliveredVsyncNanos = new AtomicLong();

    /// Creates fake ops with `AChoreographer` enabled.
    FakeAndroidNativeOps() {
        this(true);
    }

    /// Creates fake ops with configurable `AChoreographer` availability.
    FakeAndroidNativeOps(boolean choreographerAvailable) {
        this.choreographerAvailable = choreographerAvailable;
    }

    /// Registers a fake native window pointer with explicit dimensions and stride in pixels.
    FakeWindow registerWindow(long ptr, int width, int height, int stridePixels) {
        var win = new FakeWindow(width, height, stridePixels);
        windows.put(ptr, win);
        return win;
    }

    /// Returns a registered fake window.
    FakeWindow window(long ptr) {
        var win = windows.get(ptr);
        if (win == null) throw new IllegalStateException("Unknown fake window: " + ptr);
        return win;
    }

    /// Records an acquire call.
    @Override
    public void nativeWindowAcquire(long windowPtr) {
        window(windowPtr).refCount.incrementAndGet();
        events.add("ACQUIRE:" + windowPtr);
    }

    /// Records a release call.
    @Override
    public void nativeWindowRelease(long windowPtr) {
        window(windowPtr).refCount.decrementAndGet();
        events.add("RELEASE:" + windowPtr);
    }

    /// Returns the window width in pixels.
    @Override
    public int nativeWindowGetWidth(long windowPtr) {
        return window(windowPtr).width;
    }

    /// Returns the window height in pixels.
    @Override
    public int nativeWindowGetHeight(long windowPtr) {
        return window(windowPtr).height;
    }

    /// Records a buffer geometry update without altering the configured pixel stride.
    @Override
    public int nativeWindowSetBuffersGeometry(long windowPtr, int width, int height, int format) {
        var win = window(windowPtr);
        win.width = width;
        win.height = height;
        win.format = format;
        if (win.stridePixels < width) {
            win.stridePixels = width;
            win.bytes = new byte[Math.multiplyExact(Math.multiplyExact(win.stridePixels, 4), height)];
            win.segment = MemorySegment.ofArray(win.bytes);
        }
        events.add("GEOMETRY:" + windowPtr + ":" + width + "x" + height + ":" + format);
        return 0;
    }

    /// Locks the fake window buffer and returns the resolved dirty rectangle.
    @Override
    public @Nullable LockedNativeBuffer nativeWindowLock(long windowPtr, @Nullable IntRect dirtyBounds) {
        var win = window(windowPtr);
        events.add("LOCK:" + windowPtr);
        IntRect resolved = win.dirtyOverride != null ? win.dirtyOverride
                : dirtyBounds != null ? dirtyBounds : new IntRect(0, 0, win.width, win.height);
        return new LockedNativeBuffer(win.width, win.height, win.stridePixels, win.format, win.segment, resolved);
    }

    /// Records a buffer unlock and post.
    @Override
    public int nativeWindowUnlockAndPost(long windowPtr) {
        window(windowPtr).postCount.incrementAndGet();
        events.add("UNLOCK_AND_POST:" + windowPtr);
        return 0;
    }

    /// Prepares the fake looper.
    @Override
    public long looperPrepare(int opts) {
        looperPrepareCount.incrementAndGet();
        return looperPtr;
    }

    /// Acquires the fake looper.
    @Override
    public void looperAcquire(long ptr) {
        looperAcquireCount.incrementAndGet();
    }

    /// Releases the fake looper.
    @Override
    public void looperRelease(long ptr) {
        looperReleaseCount.incrementAndGet();
    }

    /// Blocks until woken, a VSync callback fires, or `timeoutMillis` elapses.
    @Override
    public int looperPollOnce(int timeoutMillis) {
        pollTimeouts.add(timeoutMillis);
        pollLock.lock();
        try {
            if (vsyncPending) {
                return deliverPendingVsyncLocked();
            }
            if (woke) {
                woke = false;
                return AndroidNdk.ALOOPER_POLL_WAKE;
            }
            waitingThreads++;
            pollCondition.signalAll();
            try {
                if (timeoutMillis < 0) {
                    while (!woke && !vsyncPending) {
                        pollCondition.await();
                    }
                } else {
                    long remaining = TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
                    while (!woke && !vsyncPending && remaining > 0L) {
                        remaining = pollCondition.awaitNanos(remaining);
                    }
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                return AndroidNdk.ALOOPER_POLL_WAKE;
            } finally {
                waitingThreads--;
            }
            if (vsyncPending) {
                return deliverPendingVsyncLocked();
            }
            if (woke) {
                woke = false;
                return AndroidNdk.ALOOPER_POLL_WAKE;
            }
            return AndroidNdk.ALOOPER_POLL_TIMEOUT;
        } finally {
            pollLock.unlock();
        }
    }

    /// Delivers the pending choreographer callback on the looper thread using the production exception guard.
    private int deliverPendingVsyncLocked() {
        vsyncPending = false;
        long nanos = pendingVsyncNanos;
        @Nullable var cb = frameCallback;
        @Nullable var err = uncaughtHandler;
        @Nullable var injected = injectedCallbackFailure;
        injectedCallbackFailure = null;
        pollLock.unlock();
        try {
            if (cb != null && err != null) {
                lastDeliveredVsyncNanos.set(nanos);
                AndroidNdk.dispatchGuardedFrame(t -> {
                    if (injected != null) throw injected;
                    cb.accept(t);
                }, err, nanos);
            }
        } finally {
            pollLock.lock();
        }
        return AndroidNdk.ALOOPER_POLL_CALLBACK;
    }

    /// Wakes a waiting fake looper thread.
    @Override
    public void looperWake(long ptr) {
        pollLock.lock();
        try {
            woke = true;
            pollCondition.signalAll();
        } finally {
            pollLock.unlock();
        }
    }

    /// Returns the fake choreographer pointer or zero when disabled.
    @Override
    public long choreographerGetInstance() {
        return choreographerAvailable ? choreographerPtr : 0L;
    }

    /// Stores the choreographer callback and simulates its stub arena lifetime.
    @Override
    public AutoCloseable registerChoreographerCallback(LongConsumer onFrame, Consumer<Throwable> onUncaught) {
        frameCallback = onFrame;
        uncaughtHandler = onUncaught;
        callbackArenaOpen.set(true);
        return () -> {
            frameCallback = null;
            uncaughtHandler = null;
            callbackArenaOpen.set(false);
        };
    }

    /// Records a one-shot choreographer post request.
    @Override
    public void choreographerPostFrameCallback(long ptr) {
        choreographerPostCount.incrementAndGet();
        events.add("VSYNC_POST");
    }

    /// Records a diagnostic log entry.
    @Override
    public void log(int priority, String tag, String message) {
        logs.add(priority + ":" + tag + ":" + message);
    }

    /// Triggers delivery of one VSync frame callback on the looper thread.
    void triggerVsync(long frameTimeNanos) {
        pollLock.lock();
        try {
            vsyncPending = true;
            pendingVsyncNanos = frameTimeNanos;
            pollCondition.signalAll();
        } finally {
            pollLock.unlock();
        }
    }

    /// Waits until the event loop thread is parked inside `looperPollOnce`.
    boolean awaitWaiting(long timeoutMillis) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        pollLock.lock();
        try {
            while (waitingThreads == 0) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0L) return false;
                pollCondition.awaitNanos(remaining);
            }
            return true;
        } finally {
            pollLock.unlock();
        }
    }

    /// Waits until at least [expected] choreographer posts have occurred.
    boolean awaitChoreographerPosts(int expected, long timeoutMillis) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        while (choreographerPostCount.get() < expected) {
            if (System.nanoTime() >= deadline) return false;
            Thread.sleep(2L);
        }
        return true;
    }

    /// Returns the most recent timeout passed to `looperPollOnce`.
    int lastPollTimeout() {
        return pollTimeouts.getLast();
    }
}
