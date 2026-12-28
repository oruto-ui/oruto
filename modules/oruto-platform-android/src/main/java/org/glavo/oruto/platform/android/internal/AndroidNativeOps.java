package org.glavo.oruto.platform.android.internal;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import org.glavo.oruto.base.geometry.IntRect;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.ValueLayout.JAVA_INT;

/// Seam over Android NDK window, looper, choreographer and logging calls for desktop testing.
@NotNullByDefault
public interface AndroidNativeOps {
    /// Snapshot of a locked `ANativeWindow_Buffer` and its resolved dirty rectangle.
    /// Note that [stridePixels] is expressed in pixels, not bytes.
    @NotNullByDefault
    record LockedNativeBuffer(int width, int height, int stridePixels, int format,
                              MemorySegment bits, IntRect dirtyBounds) {}

    /// Returns the production implementation backed by `libandroid.so` and `liblog.so`.
    static AndroidNativeOps ndk() {
        return new NdkAndroidNativeOps();
    }

    /// Acquires a reference on an `ANativeWindow*`.
    void nativeWindowAcquire(long windowPtr);

    /// Releases a reference on an `ANativeWindow*`.
    void nativeWindowRelease(long windowPtr);

    /// Queries the width of an `ANativeWindow*`.
    int nativeWindowGetWidth(long windowPtr);

    /// Queries the height of an `ANativeWindow*`.
    int nativeWindowGetHeight(long windowPtr);

    /// Configures buffer dimensions and pixel format on an `ANativeWindow*`.
    int nativeWindowSetBuffersGeometry(long windowPtr, int width, int height, int format);

    /// Locks the next drawing buffer, returning null if locking fails or returns invalid geometry.
    @Nullable LockedNativeBuffer nativeWindowLock(long windowPtr, @Nullable IntRect dirtyBounds);

    /// Unlocks and posts the active drawing buffer.
    int nativeWindowUnlockAndPost(long windowPtr);

    /// Prepares the native `ALooper` on the calling thread.
    long looperPrepare(int opts);

    /// Acquires a reference on an `ALooper*`.
    void looperAcquire(long looperPtr);

    /// Releases a reference on an `ALooper*`.
    void looperRelease(long looperPtr);

    /// Polls the calling thread's `ALooper` for events up to `timeoutMillis` (`-1` waits indefinitely).
    int looperPollOnce(int timeoutMillis);

    /// Wakes a blocked `ALooper_pollOnce` call from any thread.
    void looperWake(long looperPtr);

    /// Returns the calling thread's `AChoreographer*` instance, or zero if unavailable.
    long choreographerGetInstance();

    /// Registers a reusable frame callback stub whose arena lives until the returned handle closes.
    AutoCloseable registerChoreographerCallback(LongConsumer onFrame, Consumer<Throwable> onUncaught);

    /// Posts the currently registered one-shot choreographer callback.
    void choreographerPostFrameCallback(long choreographerPtr);

    /// Emits a diagnostic line to Android Logcat.
    void log(int priority, String tag, String message);

    /// Production adapter delegating directly to [AndroidNdk].
    @NotNullByDefault
    final class NdkAndroidNativeOps implements AndroidNativeOps {
        /// Shared stub arena owned by the active registration until loop exit.
        private @Nullable Arena callbackArena;
        /// Native upcall stub corresponding to [callbackArena].
        private MemorySegment callbackStub = MemorySegment.NULL;

        /// Creates a production operations adapter.
        NdkAndroidNativeOps() {}

        /// Acquires an `ANativeWindow*`.
        @Override public void nativeWindowAcquire(long windowPtr) {
            AndroidNdk.nativeWindowAcquire(MemorySegment.ofAddress(windowPtr));
        }

        /// Releases an `ANativeWindow*`.
        @Override public void nativeWindowRelease(long windowPtr) {
            AndroidNdk.nativeWindowRelease(MemorySegment.ofAddress(windowPtr));
        }

        /// Returns the window width in pixels.
        @Override public int nativeWindowGetWidth(long windowPtr) {
            return AndroidNdk.nativeWindowGetWidth(MemorySegment.ofAddress(windowPtr));
        }

        /// Returns the window height in pixels.
        @Override public int nativeWindowGetHeight(long windowPtr) {
            return AndroidNdk.nativeWindowGetHeight(MemorySegment.ofAddress(windowPtr));
        }

        /// Updates the window buffer dimensions and format.
        @Override public int nativeWindowSetBuffersGeometry(long windowPtr, int width, int height, int format) {
            return AndroidNdk.nativeWindowSetBuffersGeometry(MemorySegment.ofAddress(windowPtr), width, height, format);
        }

        /// Locks the window buffer and reinterprets `bits` to `stride * 4 * height` bytes.
        @Override @SuppressWarnings("restricted") public @Nullable LockedNativeBuffer nativeWindowLock(long windowPtr, @Nullable IntRect dirtyBounds) {
            try (var arena = Arena.ofConfined()) {
                var buffer = arena.allocate(AndroidNdk.ANATIVE_WINDOW_BUFFER_LAYOUT);
                var rect = MemorySegment.NULL;
                if (dirtyBounds != null) {
                    rect = arena.allocate(AndroidNdk.ARECT_LAYOUT);
                    rect.set(JAVA_INT, AndroidNdk.OFFSET_RECT_LEFT, dirtyBounds.x());
                    rect.set(JAVA_INT, AndroidNdk.OFFSET_RECT_TOP, dirtyBounds.y());
                    rect.set(JAVA_INT, AndroidNdk.OFFSET_RECT_RIGHT, dirtyBounds.x() + dirtyBounds.width());
                    rect.set(JAVA_INT, AndroidNdk.OFFSET_RECT_BOTTOM, dirtyBounds.y() + dirtyBounds.height());
                }
                int rc = AndroidNdk.nativeWindowLock(MemorySegment.ofAddress(windowPtr), buffer, rect);
                if (rc != 0) return null;
                int width = buffer.get(JAVA_INT, AndroidNdk.OFFSET_BUFFER_WIDTH);
                int height = buffer.get(JAVA_INT, AndroidNdk.OFFSET_BUFFER_HEIGHT);
                int stride = buffer.get(JAVA_INT, AndroidNdk.OFFSET_BUFFER_STRIDE);
                int format = buffer.get(JAVA_INT, AndroidNdk.OFFSET_BUFFER_FORMAT);
                var bits = buffer.get(java.lang.foreign.ValueLayout.ADDRESS, AndroidNdk.OFFSET_BUFFER_BITS);
                if (bits.address() == 0 || width <= 0 || height <= 0 || stride < width) {
                    AndroidNdk.nativeWindowUnlockAndPost(MemorySegment.ofAddress(windowPtr));
                    return null;
                }
                long byteSize = Math.multiplyExact(Math.multiplyExact((long) stride, 4L), height);
                var writable = bits.reinterpret(byteSize);
                IntRect resolvedDirty;
                if (dirtyBounds != null) {
                    int left = Math.clamp(rect.get(JAVA_INT, AndroidNdk.OFFSET_RECT_LEFT), 0, width);
                    int top = Math.clamp(rect.get(JAVA_INT, AndroidNdk.OFFSET_RECT_TOP), 0, height);
                    int right = Math.clamp(rect.get(JAVA_INT, AndroidNdk.OFFSET_RECT_RIGHT), left, width);
                    int bottom = Math.clamp(rect.get(JAVA_INT, AndroidNdk.OFFSET_RECT_BOTTOM), top, height);
                    resolvedDirty = new IntRect(left, top, right - left, bottom - top);
                } else {
                    resolvedDirty = new IntRect(0, 0, width, height);
                }
                return new LockedNativeBuffer(width, height, stride, format, writable, resolvedDirty);
            }
        }

        /// Unlocks and posts the active buffer.
        @Override public int nativeWindowUnlockAndPost(long windowPtr) {
            return AndroidNdk.nativeWindowUnlockAndPost(MemorySegment.ofAddress(windowPtr));
        }

        /// Prepares the calling thread's native looper.
        @Override public long looperPrepare(int opts) {
            return AndroidNdk.looperPrepare(opts).address();
        }

        /// Acquires a native looper reference.
        @Override public void looperAcquire(long looperPtr) {
            AndroidNdk.looperAcquire(MemorySegment.ofAddress(looperPtr));
        }

        /// Releases a native looper reference.
        @Override public void looperRelease(long looperPtr) {
            AndroidNdk.looperRelease(MemorySegment.ofAddress(looperPtr));
        }

        /// Polls the native looper once.
        @Override public int looperPollOnce(int timeoutMillis) {
            return AndroidNdk.looperPollOnce(timeoutMillis);
        }

        /// Wakes the native looper.
        @Override public void looperWake(long looperPtr) {
            AndroidNdk.looperWake(MemorySegment.ofAddress(looperPtr));
        }

        /// Obtains the calling thread's choreographer pointer.
        @Override public long choreographerGetInstance() {
            return AndroidNdk.choreographerGetInstance().address();
        }

        /// Allocates a shared arena holding the guarded upcall stub until closed.
        @Override public AutoCloseable registerChoreographerCallback(LongConsumer onFrame,
                                                                     Consumer<Throwable> onUncaught) {
            var arena = Arena.ofShared();
            var stub = AndroidNdk.createChoreographerStub(arena, onFrame, onUncaught);
            callbackArena = arena;
            callbackStub = stub;
            return () -> {
                if (callbackArena == arena) {
                    callbackArena = null;
                    callbackStub = MemorySegment.NULL;
                }
                arena.close();
            };
        }

        /// Posts the registered frame callback stub on the supplied choreographer.
        @Override public void choreographerPostFrameCallback(long choreographerPtr) {
            var stub = callbackStub;
            if (choreographerPtr == 0 || stub.address() == 0) return;
            AndroidNdk.choreographerPostFrameCallback(MemorySegment.ofAddress(choreographerPtr), stub);
        }

        /// Forwards diagnostics to Logcat.
        @Override public void log(int priority, String tag, String message) {
            AndroidNdk.logWrite(priority, tag, message);
        }
    }
}
