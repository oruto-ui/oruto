package org.glavo.oruto.platform.android.internal;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.glavo.oruto.platform.android.AccessibilityUpdate;
import org.glavo.oruto.platform.android.AndroidHostBridge;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.ime.IMEInputOptions;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/// FFM-backed [AndroidHostBridge] invoking the C `OrutoAndroidCallbacks` function table supplied by JNI.
/// Reading layout constants or descriptors never invokes native code.
@NotNullByDefault
public final class NativeBridgeCallbacks implements AndroidHostBridge, AutoCloseable {
    /// Exact ABI layout for `OrutoAndroidCallbacks` (LP64 = 104 bytes, ILP32 = 64 bytes).
    public static final MemoryLayout ORUTO_ANDROID_CALLBACKS_LAYOUT = MemoryLayout.structLayout(
            ADDRESS.withName("user_data"),
            ADDRESS.withName("show_ime"),
            ADDRESS.withName("hide_ime"),
            ADDRESS.withName("update_ime_selection"),
            ADDRESS.withName("read_clipboard"),
            ADDRESS.withName("write_clipboard"),
            ADDRESS.withName("open_uri"),
            ADDRESS.withName("open_file_dialog"),
            ADDRESS.withName("request_finish"),
            ADDRESS.withName("notify_a11y_changed"),
            JAVA_FLOAT.withName("display_scale"),
            JAVA_INT.withName("refresh_rate_hz"),
            JAVA_INT.withName("initial_color_scheme"),
            JAVA_INT.withName("initial_high_contrast"),
            JAVA_INT.withName("initial_reduced_motion"),
            JAVA_INT.withName("reserved0")
    );
    /// Byte offset of `user_data`.
    public static final long OFFSET_USER_DATA = offset(ORUTO_ANDROID_CALLBACKS_LAYOUT, "user_data");
    /// Byte offset of `show_ime`.
    public static final long OFFSET_SHOW_IME = offset(ORUTO_ANDROID_CALLBACKS_LAYOUT, "show_ime");
    /// Byte offset of `hide_ime`.
    public static final long OFFSET_HIDE_IME = offset(ORUTO_ANDROID_CALLBACKS_LAYOUT, "hide_ime");
    /// Byte offset of `update_ime_selection`.
    public static final long OFFSET_UPDATE_IME_SELECTION = offset(ORUTO_ANDROID_CALLBACKS_LAYOUT, "update_ime_selection");
    /// Byte offset of `read_clipboard`.
    public static final long OFFSET_READ_CLIPBOARD = offset(ORUTO_ANDROID_CALLBACKS_LAYOUT, "read_clipboard");
    /// Byte offset of `write_clipboard`.
    public static final long OFFSET_WRITE_CLIPBOARD = offset(ORUTO_ANDROID_CALLBACKS_LAYOUT, "write_clipboard");
    /// Byte offset of `open_uri`.
    public static final long OFFSET_OPEN_URI = offset(ORUTO_ANDROID_CALLBACKS_LAYOUT, "open_uri");
    /// Byte offset of `open_file_dialog`.
    public static final long OFFSET_OPEN_FILE_DIALOG = offset(ORUTO_ANDROID_CALLBACKS_LAYOUT, "open_file_dialog");
    /// Byte offset of `request_finish`.
    public static final long OFFSET_REQUEST_FINISH = offset(ORUTO_ANDROID_CALLBACKS_LAYOUT, "request_finish");
    /// Byte offset of `notify_a11y_changed`.
    public static final long OFFSET_NOTIFY_A11Y_CHANGED = offset(ORUTO_ANDROID_CALLBACKS_LAYOUT, "notify_a11y_changed");
    /// Byte offset of `display_scale`.
    public static final long OFFSET_DISPLAY_SCALE = offset(ORUTO_ANDROID_CALLBACKS_LAYOUT, "display_scale");
    /// Byte offset of `refresh_rate_hz`.
    public static final long OFFSET_REFRESH_RATE_HZ = offset(ORUTO_ANDROID_CALLBACKS_LAYOUT, "refresh_rate_hz");
    /// Byte offset of `initial_color_scheme`.
    public static final long OFFSET_INITIAL_COLOR_SCHEME = offset(ORUTO_ANDROID_CALLBACKS_LAYOUT, "initial_color_scheme");
    /// Byte offset of `initial_high_contrast`.
    public static final long OFFSET_INITIAL_HIGH_CONTRAST = offset(ORUTO_ANDROID_CALLBACKS_LAYOUT, "initial_high_contrast");
    /// Byte offset of `initial_reduced_motion`.
    public static final long OFFSET_INITIAL_REDUCED_MOTION = offset(ORUTO_ANDROID_CALLBACKS_LAYOUT, "initial_reduced_motion");
    /// Byte offset of `reserved0`.
    public static final long OFFSET_RESERVED0 = offset(ORUTO_ANDROID_CALLBACKS_LAYOUT, "reserved0");

    /// Exact ABI layout for `OrutoAndroidMotionBatch` (LP64 = 80 bytes).
    public static final MemoryLayout ORUTO_ANDROID_MOTION_BATCH_LAYOUT = MemoryLayout.structLayout(
            JAVA_INT.withName("action_masked"),
            JAVA_INT.withName("action_index"),
            JAVA_INT.withName("pointer_count"),
            JAVA_INT.withName("button_state"),
            JAVA_INT.withName("meta_state"),
            JAVA_FLOAT.withName("scroll_x"),
            JAVA_FLOAT.withName("scroll_y"),
            JAVA_INT.withName("reserved0"),
            JAVA_LONG.withName("event_time_nanos"),
            ADDRESS.withName("pointer_ids"),
            ADDRESS.withName("tool_types"),
            ADDRESS.withName("xs"),
            ADDRESS.withName("ys"),
            ADDRESS.withName("pressures")
    );
    /// Byte offset of `action_masked` in `OrutoAndroidMotionBatch`.
    public static final long OFFSET_MOTION_ACTION_MASKED = offset(ORUTO_ANDROID_MOTION_BATCH_LAYOUT, "action_masked");
    /// Byte offset of `event_time_nanos` in `OrutoAndroidMotionBatch`.
    public static final long OFFSET_MOTION_EVENT_TIME_NANOS = offset(ORUTO_ANDROID_MOTION_BATCH_LAYOUT, "event_time_nanos");
    /// Byte offset of `pointer_ids` in `OrutoAndroidMotionBatch`.
    public static final long OFFSET_MOTION_POINTER_IDS = offset(ORUTO_ANDROID_MOTION_BATCH_LAYOUT, "pointer_ids");
    /// Byte offset of `tool_types` in `OrutoAndroidMotionBatch`.
    public static final long OFFSET_MOTION_TOOL_TYPES = offset(ORUTO_ANDROID_MOTION_BATCH_LAYOUT, "tool_types");
    /// Byte offset of `xs` in `OrutoAndroidMotionBatch`.
    public static final long OFFSET_MOTION_XS = offset(ORUTO_ANDROID_MOTION_BATCH_LAYOUT, "xs");
    /// Byte offset of `ys` in `OrutoAndroidMotionBatch`.
    public static final long OFFSET_MOTION_YS = offset(ORUTO_ANDROID_MOTION_BATCH_LAYOUT, "ys");
    /// Byte offset of `pressures` in `OrutoAndroidMotionBatch`.
    public static final long OFFSET_MOTION_PRESSURES = offset(ORUTO_ANDROID_MOTION_BATCH_LAYOUT, "pressures");

    /// Function descriptor for `show_ime` and `update_ime_selection`.
    static final FunctionDescriptor VOID_PTR_4INT =
            FunctionDescriptor.ofVoid(ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT);
    /// Function descriptor for `hide_ime` and `request_finish`.
    static final FunctionDescriptor VOID_PTR = FunctionDescriptor.ofVoid(ADDRESS);
    /// Function descriptor for `read_clipboard`.
    static final FunctionDescriptor VOID_PTR_LONG = FunctionDescriptor.ofVoid(ADDRESS, JAVA_LONG);
    /// Function descriptor for `write_clipboard`.
    static final FunctionDescriptor VOID_PTR_PTR = FunctionDescriptor.ofVoid(ADDRESS, ADDRESS);
    /// Function descriptor for `open_uri`.
    static final FunctionDescriptor VOID_PTR_LONG_PTR = FunctionDescriptor.ofVoid(ADDRESS, JAVA_LONG, ADDRESS);
    /// Function descriptor for `open_file_dialog`.
    static final FunctionDescriptor VOID_PTR_LONG_INT_2PTR =
            FunctionDescriptor.ofVoid(ADDRESS, JAVA_LONG, JAVA_INT, ADDRESS, ADDRESS);
    /// Function descriptor for `notify_a11y_changed`.
    static final FunctionDescriptor VOID_PTR_LONG_PTR_INT_LONG =
            FunctionDescriptor.ofVoid(ADDRESS, JAVA_LONG, ADDRESS, JAVA_INT, JAVA_LONG);

    /// Seam allowing desktop unit tests to intercept outgoing C callback invocations without raw function pointers.
    @NotNullByDefault
    public interface Invoker {
        /// Calls `show_ime`.
        void showIME(long fn, long userData, int mode, int multiline, int autocorrect, int autocapitalize);
        /// Calls `hide_ime`.
        void hideIME(long fn, long userData);
        /// Calls `update_ime_selection`.
        void updateIMESelection(long fn, long userData, int start, int end, int compStart, int compEnd);
        /// Calls `read_clipboard`.
        void readClipboard(long fn, long userData, long requestId);
        /// Calls `write_clipboard`.
        void writeClipboard(long fn, long userData, String utf8);
        /// Calls `open_uri`.
        void openURI(long fn, long userData, long requestId, String utf8);
        /// Calls `open_file_dialog`.
        void openFileDialog(long fn, long userData, long requestId, int mode, String titleUtf8, @Nullable String defaultNameUtf8);
        /// Calls `request_finish`.
        void requestFinish(long fn, long userData);
        /// Calls `notify_a11y_changed`.
        void notifyA11yChanged(long fn, long userData, long commitVersion, long[] changedIds, long focusedNodeId);
    }

    /// Snapshot of copied callback pointers and initial host configuration.
    private final long userData;
    /// Cached `show_ime` function pointer.
    private final long fnShowIme;
    /// Cached `hide_ime` function pointer.
    private final long fnHideIme;
    /// Cached `update_ime_selection` function pointer.
    private final long fnUpdateImeSelection;
    /// Cached `read_clipboard` function pointer.
    private final long fnReadClipboard;
    /// Cached `write_clipboard` function pointer.
    private final long fnWriteClipboard;
    /// Cached `open_uri` function pointer.
    private final long fnOpenUri;
    /// Cached `open_file_dialog` function pointer.
    private final long fnOpenFileDialog;
    /// Cached `request_finish` function pointer.
    private final long fnRequestFinish;
    /// Cached `notify_a11y_changed` function pointer.
    private final long fnNotifyA11yChanged;
    /// Initial display density scale factor copied from the C struct.
    private volatile float displayScale;
    /// Initial display refresh rate in hertz copied from the C struct.
    private volatile int refreshRateHz;
    /// Initial appearance snapshot copied from the C struct.
    private volatile SystemAppearance initialAppearance;
    /// Native or test callback invoker.
    private final Invoker invoker;
    /// Monotonic request identifier generator.
    private final AtomicLong nextRequestId = new AtomicLong(1L);
    /// Pending asynchronous clipboard read futures.
    private final ConcurrentHashMap<Long, CompletableFuture<@Nullable String>> clipboardRequests = new ConcurrentHashMap<>();
    /// Pending asynchronous file dialog futures.
    private final ConcurrentHashMap<Long, CompletableFuture<@Unmodifiable List<Path>>> fileDialogRequests = new ConcurrentHashMap<>();
    /// Pending asynchronous URI launch futures.
    private final ConcurrentHashMap<Long, CompletableFuture<Boolean>> openUriRequests = new ConcurrentHashMap<>();
    /// Set once [close()] completes all pending requests and prevents new invocations.
    private volatile boolean closed;

    /// Reads an `OrutoAndroidCallbacks` struct at [callbacksPtr] and binds production FFM downcall handles.
    @SuppressWarnings("restricted")
    public static NativeBridgeCallbacks fromNativeAddress(long callbacksPtr) {
        if (callbacksPtr == 0L) throw new IllegalArgumentException("Null OrutoAndroidCallbacks pointer");
        var struct = MemorySegment.ofAddress(callbacksPtr).reinterpret(ORUTO_ANDROID_CALLBACKS_LAYOUT.byteSize());
        return fromSegment(struct, FfmInvoker.INSTANCE);
    }

    /// Reads an `OrutoAndroidCallbacks` snapshot from [struct] using the supplied [invoker].
    public static NativeBridgeCallbacks fromSegment(MemorySegment struct, Invoker invoker) {
        Objects.requireNonNull(struct);
        Objects.requireNonNull(invoker);
        return new NativeBridgeCallbacks(struct, invoker);
    }

    /// Copies all function pointers and initial display/appearance values out of [struct].
    private NativeBridgeCallbacks(MemorySegment struct, Invoker invoker) {
        this.invoker = invoker;
        userData = struct.get(ADDRESS, OFFSET_USER_DATA).address();
        fnShowIme = struct.get(ADDRESS, OFFSET_SHOW_IME).address();
        fnHideIme = struct.get(ADDRESS, OFFSET_HIDE_IME).address();
        fnUpdateImeSelection = struct.get(ADDRESS, OFFSET_UPDATE_IME_SELECTION).address();
        fnReadClipboard = struct.get(ADDRESS, OFFSET_READ_CLIPBOARD).address();
        fnWriteClipboard = struct.get(ADDRESS, OFFSET_WRITE_CLIPBOARD).address();
        fnOpenUri = struct.get(ADDRESS, OFFSET_OPEN_URI).address();
        fnOpenFileDialog = struct.get(ADDRESS, OFFSET_OPEN_FILE_DIALOG).address();
        fnRequestFinish = struct.get(ADDRESS, OFFSET_REQUEST_FINISH).address();
        fnNotifyA11yChanged = struct.get(ADDRESS, OFFSET_NOTIFY_A11Y_CHANGED).address();
        float scale = struct.get(JAVA_FLOAT, OFFSET_DISPLAY_SCALE);
        displayScale = Float.isFinite(scale) && scale > 0f ? scale : 1f;
        int hz = struct.get(JAVA_INT, OFFSET_REFRESH_RATE_HZ);
        refreshRateHz = hz > 0 ? hz : 60;
        var scheme = struct.get(JAVA_INT, OFFSET_INITIAL_COLOR_SCHEME) == 1 ? ColorScheme.DARK : ColorScheme.LIGHT;
        boolean highContrast = struct.get(JAVA_INT, OFFSET_INITIAL_HIGH_CONTRAST) != 0;
        boolean reducedMotion = struct.get(JAVA_INT, OFFSET_INITIAL_REDUCED_MOTION) != 0;
        int accentArgb = struct.get(JAVA_INT, OFFSET_RESERVED0);
        var accent = accentArgb != 0 ? org.glavo.oruto.base.color.Color.argb8(0xFF000000 | accentArgb) : null;
        initialAppearance = new SystemAppearance(scheme, highContrast, reducedMotion, accent, 1.0f, true, false);
    }

    /// Returns all unique FFM downcall descriptors required for `reachability-metadata.json`.
    static @Unmodifiable List<FunctionDescriptor> downcallDescriptors() {
        return List.of(
                VOID_PTR_4INT,
                VOID_PTR,
                VOID_PTR_LONG,
                VOID_PTR_PTR,
                VOID_PTR_LONG_PTR,
                VOID_PTR_LONG_INT_2PTR,
                VOID_PTR_LONG_PTR_INT_LONG);
    }

    /// Forwards soft keyboard display options to JNI.
    @Override
    public void showSoftKeyboard(IMEInputOptions options) {
        if (closed || fnShowIme == 0L) return;
        invoker.showIME(fnShowIme, userData, options.mode().ordinal(),
                options.multiline() ? 1 : 0, options.autocorrect() ? 1 : 0, options.autocapitalize() ? 1 : 0);
    }

    /// Forwards soft keyboard dismissal to JNI.
    @Override
    public void hideSoftKeyboard() {
        if (closed || fnHideIme == 0L) return;
        invoker.hideIME(fnHideIme, userData);
    }

    /// Forwards current UTF-16 selection and composing range to JNI.
    @Override
    public void updateIMESelection(int start, int end, int compStart, int compEnd) {
        if (closed || fnUpdateImeSelection == 0L) return;
        invoker.updateIMESelection(fnUpdateImeSelection, userData, start, end, compStart, compEnd);
    }

    /// Initiates an asynchronous clipboard text read completed by [completeClipboardRead].
    @Override
    public CompletableFuture<@Nullable String> readClipboardText() {
        if (closed || fnReadClipboard == 0L) return CompletableFuture.completedFuture(null);
        long reqId = nextRequestId.getAndIncrement();
        var future = new CompletableFuture<@Nullable String>();
        clipboardRequests.put(reqId, future);
        invoker.readClipboard(fnReadClipboard, userData, reqId);
        return future;
    }

    /// Forwards clipboard text writes to JNI.
    @Override
    public void writeClipboardText(String text) {
        if (closed || fnWriteClipboard == 0L) return;
        invoker.writeClipboard(fnWriteClipboard, userData, Objects.requireNonNull(text));
    }

    /// Initiates an external URI intent completed by [completeOpenURI].
    @Override
    public CompletableFuture<Boolean> openURI(URI uri) {
        if (closed || fnOpenUri == 0L) return CompletableFuture.completedFuture(false);
        long reqId = nextRequestId.getAndIncrement();
        var future = new CompletableFuture<Boolean>();
        openUriRequests.put(reqId, future);
        invoker.openURI(fnOpenUri, userData, reqId, uri.toString());
        return future;
    }

    /// Initiates a SAF file dialog completed by [completeFileDialog].
    @Override
    public CompletableFuture<@Unmodifiable List<Path>> openFileDialog(FileDialogRequest request) {
        if (closed || fnOpenFileDialog == 0L) return CompletableFuture.completedFuture(List.of());
        long reqId = nextRequestId.getAndIncrement();
        var future = new CompletableFuture<@Unmodifiable List<Path>>();
        fileDialogRequests.put(reqId, future);
        invoker.openFileDialog(fnOpenFileDialog, userData, reqId,
                request.mode().ordinal(), request.title(), request.defaultFileName());
        return future;
    }

    /// Forwards incremental accessibility tree invalidations to JNI.
    @Override
    public void updateAccessibilityTree(AccessibilityUpdate update) {
        if (closed || fnNotifyA11yChanged == 0L) return;
        var list = update.changedIds();
        long[] ids = new long[list.size()];
        for (int i = 0; i < list.size(); i++) ids[i] = list.get(i);
        long focused = update.focusedNodeId() == null ? -1L : update.focusedNodeId();
        invoker.notifyA11yChanged(fnNotifyA11yChanged, userData, update.commitVersion(), ids, focused);
    }

    /// Requests Activity finish on Android's Main thread.
    @Override
    public void requestFinish() {
        if (closed || fnRequestFinish == 0L) return;
        invoker.requestFinish(fnRequestFinish, userData);
    }

    /// Returns the display density scale factor supplied at session startup.
    @Override
    public float currentDisplayScale() {
        return displayScale;
    }

    /// Returns the refresh rate in hertz supplied at session startup.
    @Override
    public int currentRefreshRateHz() {
        return refreshRateHz;
    }

    /// Returns the latest known system appearance snapshot.
    @Override
    public SystemAppearance currentAppearance() {
        return initialAppearance;
    }

    /// Updates cached scale factor after surface metric updates.
    public void updateDisplayScale(float scale) {
        if (Float.isFinite(scale) && scale > 0f) displayScale = scale;
    }

    /// Updates cached appearance snapshot after configuration changes.
    public void updateAppearance(SystemAppearance appearance) {
        initialAppearance = Objects.requireNonNull(appearance);
    }

    /// Completes a pending clipboard read request.
    public void completeClipboardRead(long requestId, @Nullable String text) {
        @Nullable var future = clipboardRequests.remove(requestId);
        if (future != null) future.complete(text);
    }

    /// Completes a pending file dialog request.
    public void completeFileDialog(long requestId, @Unmodifiable List<Path> paths) {
        @Nullable var future = fileDialogRequests.remove(requestId);
        if (future != null) future.complete(List.copyOf(paths));
    }

    /// Completes a pending external URI launch request.
    public void completeOpenURI(long requestId, boolean opened) {
        @Nullable var future = openUriRequests.remove(requestId);
        if (future != null) future.complete(opened);
    }

    /// Marks the bridge closed and completes all outstanding async requests with safe fallback values.
    @Override
    public void close() {
        closed = true;
        clipboardRequests.forEach((id, future) -> {
            if (clipboardRequests.remove(id, future)) future.complete(null);
        });
        fileDialogRequests.forEach((id, future) -> {
            if (fileDialogRequests.remove(id, future)) future.complete(List.of());
        });
        openUriRequests.forEach((id, future) -> {
            if (openUriRequests.remove(id, future)) future.complete(false);
        });
    }

    /// Resolves a named struct field offset.
    private static long offset(MemoryLayout layout, String name) {
        return layout.byteOffset(MemoryLayout.PathElement.groupElement(name));
    }

    /// Production FFM invoker caching unbound downcall handles once.
    @NotNullByDefault
    private static final class FfmInvoker implements Invoker {
        /// Shared singleton instance.
        static final FfmInvoker INSTANCE = new FfmInvoker();
        /// Cached downcall for `void(void*, int, int, int, int)`.
        private static final MethodHandle CALL_4INT = downcall(VOID_PTR_4INT);
        /// Cached downcall for `void(void*)`.
        private static final MethodHandle CALL_VOID_PTR = downcall(VOID_PTR);
        /// Cached downcall for `void(void*, long long)`.
        private static final MethodHandle CALL_LONG = downcall(VOID_PTR_LONG);
        /// Cached downcall for `void(void*, void*)`.
        private static final MethodHandle CALL_PTR = downcall(VOID_PTR_PTR);
        /// Cached downcall for `void(void*, long long, void*)`.
        private static final MethodHandle CALL_LONG_PTR = downcall(VOID_PTR_LONG_PTR);
        /// Cached downcall for `void(void*, long long, int, void*, void*)`.
        private static final MethodHandle CALL_LONG_INT_2PTR = downcall(VOID_PTR_LONG_INT_2PTR);
        /// Cached downcall for `void(void*, long long, void*, int, long long)`.
        private static final MethodHandle CALL_A11Y = downcall(VOID_PTR_LONG_PTR_INT_LONG);

        /// Creates an unbound cached downcall handle accepting the target function pointer as argument 0.
        @SuppressWarnings("restricted")
        private static MethodHandle downcall(FunctionDescriptor descriptor) {
            return Linker.nativeLinker().downcallHandle(descriptor);
        }

        /// Calls `show_ime`.
        @Override
        public void showIME(long fn, long userData, int mode, int multiline, int autocorrect, int autocapitalize) {
            try {
                CALL_4INT.invokeExact(MemorySegment.ofAddress(fn), MemorySegment.ofAddress(userData),
                        mode, multiline, autocorrect, autocapitalize);
            } catch (Throwable failure) {
                throw new IllegalStateException("show_ime callback failed", failure);
            }
        }

        /// Calls `hide_ime`.
        @Override
        public void hideIME(long fn, long userData) {
            try {
                CALL_VOID_PTR.invokeExact(MemorySegment.ofAddress(fn), MemorySegment.ofAddress(userData));
            } catch (Throwable failure) {
                throw new IllegalStateException("hide_ime callback failed", failure);
            }
        }

        /// Calls `update_ime_selection`.
        @Override
        public void updateIMESelection(long fn, long userData, int start, int end, int compStart, int compEnd) {
            try {
                CALL_4INT.invokeExact(MemorySegment.ofAddress(fn), MemorySegment.ofAddress(userData),
                        start, end, compStart, compEnd);
            } catch (Throwable failure) {
                throw new IllegalStateException("update_ime_selection callback failed", failure);
            }
        }

        /// Calls `read_clipboard`.
        @Override
        public void readClipboard(long fn, long userData, long requestId) {
            try {
                CALL_LONG.invokeExact(MemorySegment.ofAddress(fn), MemorySegment.ofAddress(userData), requestId);
            } catch (Throwable failure) {
                throw new IllegalStateException("read_clipboard callback failed", failure);
            }
        }

        /// Calls `write_clipboard`.
        @Override
        public void writeClipboard(long fn, long userData, String utf8) {
            try (var arena = Arena.ofConfined()) {
                var cStr = arena.allocateFrom(utf8);
                CALL_PTR.invokeExact(MemorySegment.ofAddress(fn), MemorySegment.ofAddress(userData), cStr);
            } catch (Throwable failure) {
                throw new IllegalStateException("write_clipboard callback failed", failure);
            }
        }

        /// Calls `open_uri`.
        @Override
        public void openURI(long fn, long userData, long requestId, String utf8) {
            try (var arena = Arena.ofConfined()) {
                var cUri = arena.allocateFrom(utf8);
                CALL_LONG_PTR.invokeExact(MemorySegment.ofAddress(fn), MemorySegment.ofAddress(userData),
                        requestId, cUri);
            } catch (Throwable failure) {
                throw new IllegalStateException("open_uri callback failed", failure);
            }
        }

        /// Calls `open_file_dialog`.
        @Override
        public void openFileDialog(long fn, long userData, long requestId, int mode,
                                   String titleUtf8, @Nullable String defaultNameUtf8) {
            try (var arena = Arena.ofConfined()) {
                var cTitle = arena.allocateFrom(titleUtf8);
                var cName = defaultNameUtf8 == null ? MemorySegment.NULL : arena.allocateFrom(defaultNameUtf8);
                CALL_LONG_INT_2PTR.invokeExact(MemorySegment.ofAddress(fn), MemorySegment.ofAddress(userData),
                        requestId, mode, cTitle, cName);
            } catch (Throwable failure) {
                throw new IllegalStateException("open_file_dialog callback failed", failure);
            }
        }

        /// Calls `request_finish`.
        @Override
        public void requestFinish(long fn, long userData) {
            try {
                CALL_VOID_PTR.invokeExact(MemorySegment.ofAddress(fn), MemorySegment.ofAddress(userData));
            } catch (Throwable failure) {
                throw new IllegalStateException("request_finish callback failed", failure);
            }
        }

        /// Calls `notify_a11y_changed`.
        @Override
        public void notifyA11yChanged(long fn, long userData, long commitVersion, long[] changedIds, long focusedNodeId) {
            try (var arena = Arena.ofConfined()) {
                var ids = changedIds.length == 0 ? MemorySegment.NULL : arena.allocateFrom(JAVA_LONG, changedIds);
                CALL_A11Y.invokeExact(MemorySegment.ofAddress(fn), MemorySegment.ofAddress(userData),
                        commitVersion, ids, changedIds.length, focusedNodeId);
            } catch (Throwable failure) {
                throw new IllegalStateException("notify_a11y_changed callback failed", failure);
            }
        }
    }
}
