package org.glavo.oruto.platform.android.internal;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/// Lazy FFM bindings for Android NDK API 26+ system libraries (`libandroid.so` and `liblog.so`).
/// Reading layouts or [metadata()] never loads native libraries.
@NotNullByDefault
public final class AndroidNdk {
    /// Android `WINDOW_FORMAT_RGBA_8888`.
    public static final int WINDOW_FORMAT_RGBA_8888 = 1;
    /// Android `ALOOPER_PREPARE_ALLOW_NON_CALLBACKS`.
    public static final int ALOOPER_PREPARE_ALLOW_NON_CALLBACKS = 1;
    /// `ALooper_pollOnce` returned after `ALooper_wake`.
    public static final int ALOOPER_POLL_WAKE = -1;
    /// `ALooper_pollOnce` dispatched one or more registered callbacks.
    public static final int ALOOPER_POLL_CALLBACK = -2;
    /// `ALooper_pollOnce` timed out with no pending events.
    public static final int ALOOPER_POLL_TIMEOUT = -3;
    /// `ALooper_pollOnce` encountered an error.
    public static final int ALOOPER_POLL_ERROR = -4;
    /// Android Logcat debug priority.
    public static final int ANDROID_LOG_DEBUG = 3;
    /// Android Logcat info priority.
    public static final int ANDROID_LOG_INFO = 4;
    /// Android Logcat warning priority.
    public static final int ANDROID_LOG_WARN = 5;
    /// Android Logcat error priority.
    public static final int ANDROID_LOG_ERROR = 6;

    /// Exact ABI layout for `ANativeWindow_Buffer` (width @ 0, height @ 4, stride @ 8, format @ 12, bits @ 16).
    public static final MemoryLayout ANATIVE_WINDOW_BUFFER_LAYOUT = MemoryLayout.structLayout(
            JAVA_INT.withName("width"),
            JAVA_INT.withName("height"),
            JAVA_INT.withName("stride"),
            JAVA_INT.withName("format"),
            ADDRESS.withName("bits"),
            MemoryLayout.sequenceLayout(6, JAVA_INT).withName("reserved")
    );
    /// Byte offset of `width` in `ANativeWindow_Buffer`.
    public static final long OFFSET_BUFFER_WIDTH = ANATIVE_WINDOW_BUFFER_LAYOUT.byteOffset(
            MemoryLayout.PathElement.groupElement("width"));
    /// Byte offset of `height` in `ANativeWindow_Buffer`.
    public static final long OFFSET_BUFFER_HEIGHT = ANATIVE_WINDOW_BUFFER_LAYOUT.byteOffset(
            MemoryLayout.PathElement.groupElement("height"));
    /// Byte offset of `stride` (in pixels) in `ANativeWindow_Buffer`.
    public static final long OFFSET_BUFFER_STRIDE = ANATIVE_WINDOW_BUFFER_LAYOUT.byteOffset(
            MemoryLayout.PathElement.groupElement("stride"));
    /// Byte offset of `format` in `ANativeWindow_Buffer`.
    public static final long OFFSET_BUFFER_FORMAT = ANATIVE_WINDOW_BUFFER_LAYOUT.byteOffset(
            MemoryLayout.PathElement.groupElement("format"));
    /// Byte offset of `bits` in `ANativeWindow_Buffer`.
    public static final long OFFSET_BUFFER_BITS = ANATIVE_WINDOW_BUFFER_LAYOUT.byteOffset(
            MemoryLayout.PathElement.groupElement("bits"));

    /// Exact ABI layout for `ARect`.
    public static final MemoryLayout ARECT_LAYOUT = MemoryLayout.structLayout(
            JAVA_INT.withName("left"),
            JAVA_INT.withName("top"),
            JAVA_INT.withName("right"),
            JAVA_INT.withName("bottom")
    );
    /// Byte offset of `left` in `ARect`.
    public static final long OFFSET_RECT_LEFT = ARECT_LAYOUT.byteOffset(
            MemoryLayout.PathElement.groupElement("left"));
    /// Byte offset of `top` in `ARect`.
    public static final long OFFSET_RECT_TOP = ARECT_LAYOUT.byteOffset(
            MemoryLayout.PathElement.groupElement("top"));
    /// Byte offset of `right` in `ARect`.
    public static final long OFFSET_RECT_RIGHT = ARECT_LAYOUT.byteOffset(
            MemoryLayout.PathElement.groupElement("right"));
    /// Byte offset of `bottom` in `ARect`.
    public static final long OFFSET_RECT_BOTTOM = ARECT_LAYOUT.byteOffset(
            MemoryLayout.PathElement.groupElement("bottom"));

    /// Downcall descriptor shared by acquire, release, and wake routines.
    private static final FunctionDescriptor VOID_PTR = FunctionDescriptor.ofVoid(ADDRESS);
    /// Downcall descriptor shared by width, height, and unlockAndPost routines.
    private static final FunctionDescriptor INT_PTR = FunctionDescriptor.of(JAVA_INT, ADDRESS);
    /// Downcall descriptor for `ANativeWindow_setBuffersGeometry`.
    private static final FunctionDescriptor SET_GEOMETRY =
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT);
    /// Downcall descriptor for `ANativeWindow_lock`.
    private static final FunctionDescriptor LOCK_WINDOW = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS);
    /// Downcall descriptor for `ALooper_prepare`.
    private static final FunctionDescriptor LOOPER_PREPARE = FunctionDescriptor.of(ADDRESS, JAVA_INT);
    /// Downcall descriptor for `ALooper_pollOnce`.
    private static final FunctionDescriptor LOOPER_POLL_ONCE =
            FunctionDescriptor.of(JAVA_INT, JAVA_INT, ADDRESS, ADDRESS, ADDRESS);
    /// Downcall descriptor for `AChoreographer_getInstance`.
    private static final FunctionDescriptor CHOREOGRAPHER_GET = FunctionDescriptor.of(ADDRESS);
    /// Downcall descriptor for `AChoreographer_postFrameCallback` and `AChoreographer_postFrameCallback64`.
    private static final FunctionDescriptor CHOREOGRAPHER_POST =
            FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS);
    /// Downcall descriptor for `__android_log_write`.
    private static final FunctionDescriptor LOG_WRITE = FunctionDescriptor.of(JAVA_INT, JAVA_INT, ADDRESS, ADDRESS);

    /// Upcall descriptor for 64-bit `AChoreographer_frameCallback64` and LP64 `AChoreographer_frameCallback`.
    static final FunctionDescriptor CHOREOGRAPHER_CALLBACK_64 = FunctionDescriptor.ofVoid(JAVA_LONG, ADDRESS);
    /// Upcall descriptor for ILP32 `AChoreographer_frameCallback`.
    static final FunctionDescriptor CHOREOGRAPHER_CALLBACK_32 = FunctionDescriptor.ofVoid(JAVA_INT, ADDRESS);

    /// Static bindings container only.
    private AndroidNdk() {}

    /// Returns whether the optional API 29+ 64-bit choreographer entry point is bound.
    static boolean hasPostFrameCallback64() {
        return Native.INSTANCE.postFrameCallback64 != null;
    }

    /// Acquires a reference on an `ANativeWindow`.
    static void nativeWindowAcquire(MemorySegment window) {
        try {
            Native.INSTANCE.windowAcquire.invokeExact(window);
        } catch (Throwable failure) {
            throw new IllegalStateException("ANativeWindow_acquire", failure);
        }
    }

    /// Releases a reference on an `ANativeWindow`.
    static void nativeWindowRelease(MemorySegment window) {
        try {
            Native.INSTANCE.windowRelease.invokeExact(window);
        } catch (Throwable failure) {
            throw new IllegalStateException("ANativeWindow_release", failure);
        }
    }

    /// Queries the current buffer width of an `ANativeWindow`.
    static int nativeWindowGetWidth(MemorySegment window) {
        try {
            return (int) Native.INSTANCE.windowGetWidth.invokeExact(window);
        } catch (Throwable failure) {
            throw new IllegalStateException("ANativeWindow_getWidth", failure);
        }
    }

    /// Queries the current buffer height of an `ANativeWindow`.
    static int nativeWindowGetHeight(MemorySegment window) {
        try {
            return (int) Native.INSTANCE.windowGetHeight.invokeExact(window);
        } catch (Throwable failure) {
            throw new IllegalStateException("ANativeWindow_getHeight", failure);
        }
    }

    /// Configures buffer geometry and pixel format on an `ANativeWindow`.
    static int nativeWindowSetBuffersGeometry(MemorySegment window, int width, int height, int format) {
        try {
            return (int) Native.INSTANCE.windowSetBuffersGeometry.invokeExact(window, width, height, format);
        } catch (Throwable failure) {
            throw new IllegalStateException("ANativeWindow_setBuffersGeometry", failure);
        }
    }

    /// Locks the next drawing buffer and optionally updates the dirty bounds rectangle.
    static int nativeWindowLock(MemorySegment window, MemorySegment outBuffer, MemorySegment inOutDirtyBounds) {
        try {
            return (int) Native.INSTANCE.windowLock.invokeExact(window, outBuffer, inOutDirtyBounds);
        } catch (Throwable failure) {
            throw new IllegalStateException("ANativeWindow_lock", failure);
        }
    }

    /// Unlocks and posts the previously locked buffer.
    static int nativeWindowUnlockAndPost(MemorySegment window) {
        try {
            return (int) Native.INSTANCE.windowUnlockAndPost.invokeExact(window);
        } catch (Throwable failure) {
            throw new IllegalStateException("ANativeWindow_unlockAndPost", failure);
        }
    }

    /// Prepares the native `ALooper` associated with the calling thread.
    static MemorySegment looperPrepare(int opts) {
        try {
            return (MemorySegment) Native.INSTANCE.looperPrepare.invokeExact(opts);
        } catch (Throwable failure) {
            throw new IllegalStateException("ALooper_prepare", failure);
        }
    }

    /// Acquires a reference on an `ALooper`.
    static void looperAcquire(MemorySegment looper) {
        try {
            Native.INSTANCE.looperAcquire.invokeExact(looper);
        } catch (Throwable failure) {
            throw new IllegalStateException("ALooper_acquire", failure);
        }
    }

    /// Releases a reference on an `ALooper`.
    static void looperRelease(MemorySegment looper) {
        try {
            Native.INSTANCE.looperRelease.invokeExact(looper);
        } catch (Throwable failure) {
            throw new IllegalStateException("ALooper_release", failure);
        }
    }

    /// Blocks until an event, wakeup, or timeout occurs on the calling thread's `ALooper`.
    static int looperPollOnce(int timeoutMillis) {
        try {
            return (int) Native.INSTANCE.looperPollOnce.invokeExact(
                    timeoutMillis, MemorySegment.NULL, MemorySegment.NULL, MemorySegment.NULL);
        } catch (Throwable failure) {
            throw new IllegalStateException("ALooper_pollOnce", failure);
        }
    }

    /// Wakes a blocked `ALooper_pollOnce` call from any thread.
    static void looperWake(MemorySegment looper) {
        try {
            Native.INSTANCE.looperWake.invokeExact(looper);
        } catch (Throwable failure) {
            throw new IllegalStateException("ALooper_wake", failure);
        }
    }

    /// Returns the thread-local `AChoreographer` instance.
    static MemorySegment choreographerGetInstance() {
        try {
            return (MemorySegment) Native.INSTANCE.choreographerGetInstance.invokeExact();
        } catch (Throwable failure) {
            throw new IllegalStateException("AChoreographer_getInstance", failure);
        }
    }

    /// Posts a one-shot frame callback using API 29+ `postFrameCallback64` when available.
    static void choreographerPostFrameCallback(MemorySegment choreographer, MemorySegment callbackStub) {
        try {
            @Nullable MethodHandle post64 = Native.INSTANCE.postFrameCallback64;
            if (post64 != null) {
                post64.invokeExact(choreographer, callbackStub, MemorySegment.NULL);
            } else {
                Native.INSTANCE.postFrameCallback.invokeExact(choreographer, callbackStub, MemorySegment.NULL);
            }
        } catch (Throwable failure) {
            throw new IllegalStateException("AChoreographer_postFrameCallback", failure);
        }
    }

    /// Writes a message to Android Logcat when `liblog.so` is available.
    static void logWrite(int priority, String tag, String message) {
        try {
            @Nullable MethodHandle write = Native.tryLogWrite();
            if (write == null) return;
            try (var arena = Arena.ofConfined()) {
                var cTag = arena.allocateFrom(tag);
                var cMsg = arena.allocateFrom(message);
                int ignored = (int) write.invokeExact(priority, cTag, cMsg);
            }
        } catch (Throwable ignored) {
            // Diagnostics must never fail caller control flow or unwind into native frames.
        }
    }

    /// Creates a native upcall stub that catches every [Throwable] before returning to `libandroid.so`.
    @SuppressWarnings("restricted")
    static MemorySegment createChoreographerStub(Arena arena, LongConsumer callback, Consumer<Throwable> uncaught) {
        boolean wide = hasPostFrameCallback64() || ValueLayout.ADDRESS.byteSize() == 8;
        var descriptor = wide ? CHOREOGRAPHER_CALLBACK_64 : CHOREOGRAPHER_CALLBACK_32;
        var receiver = new GuardedFrameCallback(callback, uncaught);
        try {
            var method = MethodHandles.lookup().findVirtual(
                    GuardedFrameCallback.class, wide ? "onFrame64" : "onFrame32", descriptor.toMethodType());
            return Linker.nativeLinker().upcallStub(method.bindTo(receiver), descriptor, arena);
        } catch (NoSuchMethodException | IllegalAccessException impossible) {
            throw new AssertionError(impossible);
        }
    }

    /// Invokes a Java frame callback while swallowing any failure at the native boundary.
    public static void dispatchGuardedFrame(LongConsumer callback, Consumer<Throwable> uncaught, long frameTimeNanos) {
        try {
            callback.accept(frameTimeNanos);
        } catch (Throwable failure) {
            try {
                uncaught.accept(failure);
            } catch (Throwable secondary) {
                logWrite(ANDROID_LOG_ERROR, "OrutoAndroid", "Uncaught choreographer handler failed: " + secondary);
            }
        }
    }

    /// Returns canonical GraalVM 25 foreign metadata matching all NDK and callback bridge signatures.
    public static String metadata() {
        var down = new LinkedHashSet<String>();
        for (var descriptor : List.of(
                VOID_PTR,
                INT_PTR,
                SET_GEOMETRY,
                LOCK_WINDOW,
                LOOPER_PREPARE,
                LOOPER_POLL_ONCE,
                CHOREOGRAPHER_GET,
                CHOREOGRAPHER_POST,
                LOG_WRITE)) {
            down.add(entry(descriptor));
        }
        for (var descriptor : NativeBridgeCallbacks.downcallDescriptors()) {
            down.add(entry(descriptor));
        }
        var up = List.of(CHOREOGRAPHER_CALLBACK_64, CHOREOGRAPHER_CALLBACK_32).stream()
                .map(AndroidNdk::entry)
                .toList();
        return "{\n  \"foreign\": {\n    \"downcalls\": [\n" + String.join(",\n", down)
                + "\n    ],\n    \"upcalls\": [\n" + String.join(",\n", up) + "\n    ]\n  }\n}\n";
    }

    /// Formats a descriptor entry using canonical GraalVM 25 C ABI names.
    private static String entry(FunctionDescriptor descriptor) {
        var params = descriptor.argumentLayouts().stream()
                .map(AndroidNdk::abiType)
                .map(t -> "\"" + t + "\"")
                .collect(Collectors.joining(", "));
        String ret = descriptor.returnLayout().map(AndroidNdk::abiType).orElse("void");
        return "      {\"returnType\": \"" + ret + "\", \"parameterTypes\": [" + params + "]}";
    }

    /// Maps FFM value layouts to canonical GraalVM ABI token names.
    private static String abiType(MemoryLayout layout) {
        if (layout.equals(ADDRESS)) return "void*";
        if (layout.equals(JAVA_INT)) return "int";
        if (layout.equals(JAVA_LONG)) return "long long";
        throw new AssertionError("Unsupported layout: " + layout);
    }

    /// Upcall receiver isolating exceptions from native frames.
    @NotNullByDefault
    private static final class GuardedFrameCallback {
        /// Frame delivery callback.
        private final LongConsumer callback;
        /// Failure sink invoked when [callback] throws.
        private final Consumer<Throwable> uncaught;

        /// Stores callback targets for the lifetime of the stub arena.
        GuardedFrameCallback(LongConsumer callback, Consumer<Throwable> uncaught) {
            this.callback = callback;
            this.uncaught = uncaught;
        }

        /// LP64 and API 29+ 64-bit choreographer callback entry point.
        void onFrame64(long frameTimeNanos, MemorySegment data) {
            dispatchGuardedFrame(callback, uncaught, frameTimeNanos);
        }

        /// ILP32 API 26–28 choreographer callback entry point.
        void onFrame32(int frameTimeNanos, MemorySegment data) {
            dispatchGuardedFrame(callback, uncaught, Integer.toUnsignedLong(frameTimeNanos));
        }
    }

    /// Lazy native symbol table loaded only when real Android NDK calls are executed.
    @NotNullByDefault
    private static final class Native {
        /// Singleton initialized on first native call.
        static final Native INSTANCE = new Native();
        /// Optional log binding loaded independently so Logcat works even in diagnostics.
        private static final @Nullable MethodHandle LOG_WRITE_HANDLE = loadLogWrite();

        /// `ANativeWindow_acquire`.
        final MethodHandle windowAcquire;
        /// `ANativeWindow_release`.
        final MethodHandle windowRelease;
        /// `ANativeWindow_getWidth`.
        final MethodHandle windowGetWidth;
        /// `ANativeWindow_getHeight`.
        final MethodHandle windowGetHeight;
        /// `ANativeWindow_setBuffersGeometry`.
        final MethodHandle windowSetBuffersGeometry;
        /// `ANativeWindow_lock`.
        final MethodHandle windowLock;
        /// `ANativeWindow_unlockAndPost`.
        final MethodHandle windowUnlockAndPost;
        /// `ALooper_prepare`.
        final MethodHandle looperPrepare;
        /// `ALooper_acquire`.
        final MethodHandle looperAcquire;
        /// `ALooper_release`.
        final MethodHandle looperRelease;
        /// `ALooper_pollOnce`.
        final MethodHandle looperPollOnce;
        /// `ALooper_wake`.
        final MethodHandle looperWake;
        /// `AChoreographer_getInstance`.
        final MethodHandle choreographerGetInstance;
        /// API 24+ `AChoreographer_postFrameCallback`.
        final MethodHandle postFrameCallback;
        /// Optional API 29+ `AChoreographer_postFrameCallback64`.
        final @Nullable MethodHandle postFrameCallback64;

        /// Resolves all required `libandroid.so` entry points once.
        @SuppressWarnings("restricted")
        private Native() {
            var linker = Linker.nativeLinker();
            var android = SymbolLookup.libraryLookup("libandroid.so", Arena.global());
            windowAcquire = bind(linker, android, "ANativeWindow_acquire", VOID_PTR);
            windowRelease = bind(linker, android, "ANativeWindow_release", VOID_PTR);
            windowGetWidth = bind(linker, android, "ANativeWindow_getWidth", INT_PTR);
            windowGetHeight = bind(linker, android, "ANativeWindow_getHeight", INT_PTR);
            windowSetBuffersGeometry = bind(linker, android, "ANativeWindow_setBuffersGeometry", SET_GEOMETRY);
            windowLock = bind(linker, android, "ANativeWindow_lock", LOCK_WINDOW);
            windowUnlockAndPost = bind(linker, android, "ANativeWindow_unlockAndPost", INT_PTR);
            looperPrepare = bind(linker, android, "ALooper_prepare", LOOPER_PREPARE);
            looperAcquire = bind(linker, android, "ALooper_acquire", VOID_PTR);
            looperRelease = bind(linker, android, "ALooper_release", VOID_PTR);
            looperPollOnce = bind(linker, android, "ALooper_pollOnce", LOOPER_POLL_ONCE);
            looperWake = bind(linker, android, "ALooper_wake", VOID_PTR);
            choreographerGetInstance = bind(linker, android, "AChoreographer_getInstance", CHOREOGRAPHER_GET);
            postFrameCallback = bind(linker, android, "AChoreographer_postFrameCallback", CHOREOGRAPHER_POST);
            postFrameCallback64 = bindOptional(linker, android, "AChoreographer_postFrameCallback64", CHOREOGRAPHER_POST);
        }

        /// Returns the cached `__android_log_write` handle when `liblog.so` is present.
        static @Nullable MethodHandle tryLogWrite() {
            return LOG_WRITE_HANDLE;
        }

        /// Binds `__android_log_write` opportunistically without failing on desktop hosts.
        @SuppressWarnings("restricted")
        private static @Nullable MethodHandle loadLogWrite() {
            try {
                var liblog = SymbolLookup.libraryLookup("liblog.so", Arena.global());
                return bindOptional(Linker.nativeLinker(), liblog, "__android_log_write", LOG_WRITE);
            } catch (IllegalArgumentException | LinkageError unavailable) {
                return null;
            }
        }

        /// Resolves a required symbol and caches its downcall handle.
        @SuppressWarnings("restricted")
        private static MethodHandle bind(Linker linker, SymbolLookup lookup, String name, FunctionDescriptor desc) {
            var symbol = lookup.find(name).orElseThrow(() ->
                    new UnsatisfiedLinkError("Missing Android NDK symbol: " + name));
            return linker.downcallHandle(symbol, desc);
        }

        /// Resolves an optional symbol and caches its downcall handle when present.
        @SuppressWarnings("restricted")
        private static @Nullable MethodHandle bindOptional(Linker linker, SymbolLookup lookup, String name,
                                                           FunctionDescriptor desc) {
            var symbol = lookup.find(name);
            return symbol.isPresent() ? linker.downcallHandle(symbol.get(), desc) : null;
        }
    }
}
