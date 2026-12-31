package org.glavo.oruto.platform.wasm;

import org.glavo.oruto.spi.surface.HostStylusTool;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.wasm.internal.WasmAppearanceBinding;
import org.glavo.oruto.platform.wasm.internal.WasmDesktopLaunchBinding;
import org.glavo.oruto.platform.wasm.internal.WasmDisplayBinding;
import org.glavo.oruto.platform.wasm.internal.WasmFileTransferBinding;
import org.glavo.oruto.platform.wasm.internal.WasmFileTransferBrowserDriver;
import org.glavo.oruto.platform.wasm.internal.WasmPWABinding;
import org.glavo.oruto.platform.wasm.internal.WasmPlatformBehaviorBinding;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.ime.IMEEventKind;
import org.glavo.oruto.spi.surface.HostKeyAction;
import org.glavo.oruto.spi.surface.HostKeyEvent;
import org.glavo.oruto.spi.surface.HostPointerAction;
import org.glavo.oruto.spi.surface.HostPointerEvent;
import org.glavo.oruto.spi.surface.HostScrollPhase;
import org.glavo.oruto.spi.surface.HostScrollSource;
import org.glavo.oruto.spi.surface.HostPointerKind;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSObject;
import org.graalvm.webimage.api.JSString;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.util.Objects;
import java.util.function.Consumer;

/// Binds a browser canvas to one window in a GraalVM Web Image.
/// Give the canvas explicit CSS dimensions independent of its backing store.
/// Close this binding before replacing the canvas or unmounting the application.
@NotNullByDefault
public final class WasmCanvas implements AutoCloseable {
    /// Packed words have red in the low byte and alpha in the high byte.
    private static final ValueLayout.OfInt RGBA = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
    /// One bounded transfer band, reused synchronously across frames.
    private int @Nullable [] packed;
    /// DOM canvas retained while the application is mounted.
    private JSObject element;
    /// Canvas-local drawing context and reusable ImageData.
    private @Nullable JSObject output;
    /// Last requested GPU generation, including pending negotiation.
    private @Nullable WasmBrowserGPU gpu;
    /// Single-threaded platform owning this canvas.
    private final WasmPlatformHost host;
    /// Window receiving DOM input.
    private final WasmWindowSurface window;
    /// Keyboard and editor binding for this canvas.
    private final WasmIME ime;
    /// Accessible DOM projection shared by all renderer generations.
    private final WasmAccessibility accessibility;
    /// Clipboard snapshot shared by browser edit events and application commands.
    private final WasmClipboard clipboard = new WasmClipboard();
    /// Progressive Web App lifecycle bridge bound to `window.__orutoPwa`.
    private final WasmPWABinding pwa;
    /// System appearance and accessibility preferences from CSS media queries.
    private final WasmAppearanceBinding appearance;
    /// Host OS interaction conventions detected from `navigator`.
    private final WasmPlatformBehaviorBinding platformBehavior;
    /// Display gamut and dynamic-range probes from CSS media queries.
    private final WasmDisplayBinding displays;
    /// Browser external URI launcher.
    private final WasmDesktopLaunchBinding desktopLaunch;
    /// Browser file picker and download bridge.
    private final WasmFileTransferBinding fileTransfer;
    /// Optional listener receiving canvas file drops and image pastes.
    private @Nullable WasmFileDropListener fileDropListener;
    /// Maximum accepted file size for canvas drops and image pastes.
    private int fileDropMaxBytes;
    /// Detaches the active canvas's file-drop and paste listeners.
    private @Nullable JSObject detachFileDrop;
    /// Embedded documents survive a change of canvas graphics context.
    private final WasmNativeViewHost nativeViews;
    /// Removes the DOM listeners and observers.
    private JSObject detach;
    /// Prevents callbacks during teardown.
    private boolean closed;

    /// Opens an existing canvas by element ID on the browser main thread.
    public static WasmCanvas open(String id) {
        return new WasmCanvas(find(JSString.of(id)));
    }

    /// Installs listeners after applying the initial device scale.
    private WasmCanvas(JSObject element) {
        this.element = element;
        host = new WasmPlatformHost(() -> (long) (now() * 1_000_000), WasmCanvas::schedule,
                this::present, this::presentRegion, WasmCanvas::scheduleTimeout);
        host.bindClipboard(clipboard);
        pwa = WasmPWABinding.browser(host::checkThread);
        host.bindPWA(pwa);
        appearance = WasmAppearanceBinding.browser(host::checkThread);
        host.bindAppearance(appearance);
        platformBehavior = WasmPlatformBehaviorBinding.browser(host::checkThread);
        host.bindPlatformBehavior(platformBehavior);
        displays = WasmDisplayBinding.browser(host::checkThread);
        host.bindDisplays(displays);
        desktopLaunch = WasmDesktopLaunchBinding.browser(host::checkThread);
        host.bindDesktopLaunch(desktopLaunch);
        fileTransfer = WasmFileTransferBinding.browser(host::checkThread);
        host.bindFileTransfer(fileTransfer);
        window = host.createWindow(new WindowDescriptor("", size(), true, false));
        resize();
        ime = new WasmIME(element, this::dispatch);
        nativeViews = new WasmNativeViewHost(element);
        accessibility = new WasmAccessibility(element);
        window.bindDom(ime, nativeViews, accessibility);
        window.bindControls(enabled -> fullscreen(element, enabled), enabled -> pointerLock(element, enabled));
        host.bindWake(enabled -> wake(element, enabled));
        detach = listen(element, ime.binding, this::dispatch);
    }

    /// Returns the browser-driven host. Return from main after mounting the UI.
    public WasmPlatformHost host() { return host; }

    /// Returns the window associated with this canvas.
    public WasmWindowSurface window() { return window; }

    /// Returns the Progressive Web App lifecycle capability bound to this canvas.
    public WasmPWACapability pwa() { return pwa; }

    /// Registers or clears the listener for files dropped onto or images pasted into the active canvas.
    /// Automatically re-binds across canvas replacements during GPU backend transitions.
    public void setFileDropListener(int maxBytes, @Nullable WasmFileDropListener listener) {
        host.checkThread();
        if (closed) return;
        detachFileDropListener();
        if (listener == null) {
            fileDropListener = null;
            fileDropMaxBytes = 0;
            return;
        }
        if (maxBytes <= 0) throw new IllegalArgumentException("maxBytes must be positive");
        fileDropListener = listener;
        fileDropMaxBytes = maxBytes;
        attachFileDropListener(element, maxBytes, listener);
    }

    /// Subscribes drag/drop and image paste handlers directly to `canvas`.
    private void attachFileDropListener(JSObject canvas, int maxBytes, WasmFileDropListener listener) {
        detachFileDrop = listenFileDrop(canvas,
                file -> readCanvasFile(file, false, maxBytes, listener),
                file -> readCanvasFile(file, true, maxBytes, listener));
    }

    /// Removes active drag/drop and paste subscriptions if present.
    private void detachFileDropListener() {
        var current = detachFileDrop;
        detachFileDrop = null;
        if (current != null) current.invoke();
    }

    /// Validates and reads a dropped or pasted browser `File` before notifying the active listener.
    private void readCanvasFile(JSObject file, boolean pasted, int maxBytes, WasmFileDropListener listener) {
        WasmFileTransferBrowserDriver.readBrowserFile(file, maxBytes,
                payload -> {
                    if (!closed && fileDropListener == listener) listener.onFile(payload, pasted);
                },
                name -> {
                    if (!closed && fileDropListener == listener) listener.onRejected(name);
                });
    }

    /// Requests WebGPU before mounting or while presenting software frames. The asset directory
    /// URL must end in a slash and contain webgpu.js and oruto-shaders.json. Only one request or
    /// live device is allowed. The callback receives null on failure or a ten-second timeout
    /// and is suppressed after close. Request a full repaint on redraw and after changing devices.
    ///
    /// Software presentation remains available while retrying. Changing context types replaces the
    /// DOM canvas, preserving its attributes and Oruto input. Failed retries leave the canvas intact.
    public void requestWebGPU(String baseURL, Consumer<@Nullable GPUDevice> ready, Runnable redraw) {
        requestGPU("webgpu", baseURL, ready, redraw, () -> {});
    }

    /// Requests WebGL2 with the same lifetime and callbacks as [#requestWebGPU].
    /// The asset directory must contain webgl2.js and oruto-webgl2-shaders.json.
    public void requestWebGL2(String baseURL, Consumer<@Nullable GPUDevice> ready, Runnable redraw) {
        requestWebGL2(baseURL, ready, redraw, () -> {});
    }

    /// Also signals when a lost WebGL2 context becomes available for a new device request.
    /// Another request or closing the window suppresses this notification.
    public void requestWebGL2(String baseURL, Consumer<@Nullable GPUDevice> ready, Runnable redraw, Runnable restored) {
        requestGPU("webgl2", baseURL, ready, redraw, Objects.requireNonNull(restored));
    }

    /// Negotiates one device generation without disturbing a live software frame.
    private void requestGPU(String api, String baseURL, Consumer<@Nullable GPUDevice> ready, Runnable redraw,
                            Runnable restored) {
        host.checkThread();
        if (closed || window.lifecycleState() == SurfaceLifecycleState.CLOSED
                || (gpu != null && !gpu.isClosed())) {
            throw new IllegalStateException("Canvas closed or GPU already requested");
        }
        Objects.requireNonNull(ready);
        // Validate the next device offscreen so the current canvas stays interactive on failure.
        boolean replace = output != null || gpu != null;
        var target = replace ? cloneCanvas(element) : element;
        gpu = new WasmBrowserGPU(window, target, Objects.requireNonNull(baseURL), api, device -> {
            if (device != null && replace) {
                replaceCanvas(target);
                output = null;
                packed = null;
                window.releaseSoftwareFrames();
            }
            ready.accept(device);
        }, Objects.requireNonNull(redraw), generation -> {
            if (gpu == generation && !closed && window.lifecycleState() != SurfaceLifecycleState.CLOSED) restored.run();
        });
        window.bindGPU(gpu);
    }

    /// Layout uses CSS pixels, independently of the physical backing store.
    private Size size() {
        return new Size(element.get("clientWidth", Integer.class), element.get("clientHeight", Integer.class));
    }

    /// Updates the logical viewport and the device pixel ratio together.
    private void resize() {
        var before = window.metrics();
        Size currentSize = size();
        float currentScale = scale();
        window.resize(currentSize, currentScale);
        displays.updateMetrics(currentSize, currentScale);
        window.setVisible(visible());
        if (before != window.metrics() || window.lifecycleState() != SurfaceLifecycleState.ACTIVE) packed = null;
    }

    /// Routes normalized browser events synchronously on the UI writer.
    private void dispatch(JSObject event) {
        if (closed) return;
        switch (event.get("type", String.class)) {
            case "resize" -> resize();
            case "pointer_lock_change" -> window.pointerLockChanged(event.get("locked", Boolean.class));
            case "fullscreen_change" -> window.fullscreenChanged(event.get("fullscreen", Boolean.class));
            case "focus" -> window.setFocused(event.get("focused", Boolean.class));
            case "close" -> close();
            case "clipboard" -> clipboard.copied(event.get("text", String.class));
            case "ime" -> ime.accept(IMEEventKind.valueOf(event.get("kind", String.class)),
                    event.get("text", String.class));
            case "pointer" -> {
                var action = HostPointerAction.valueOf(event.get("action", String.class));
                boolean scroll = action == HostPointerAction.SCROLL
                        || action == HostPointerAction.MAGNIFY || action == HostPointerAction.ROTATE;
                var kind = HostPointerKind.valueOf(event.get("kind", String.class));
                var tool = kind != HostPointerKind.PEN ? HostStylusTool.NONE
                        : event.get("eraser", Boolean.class) ? HostStylusTool.ERASER : HostStylusTool.TIP;
                window.pointer(new HostPointerEvent(event.get("id", Integer.class), kind, action,
                        event.get("x", Float.class), event.get("y", Float.class),
                        event.get("dx", Float.class), event.get("dy", Float.class),
                        event.get("button", Integer.class), event.get("buttons", Integer.class),
                        event.get("modifiers", Integer.class), host.nanoTime(),
                        scroll && JSObject.hasOwn(event, "scrollSource")
                                ? HostScrollSource.valueOf(event.get("scrollSource", String.class)) : HostScrollSource.UNKNOWN,
                        scroll && JSObject.hasOwn(event, "scrollPhase")
                                ? HostScrollPhase.valueOf(event.get("scrollPhase", String.class)) : HostScrollPhase.NONE,
                        scroll && JSObject.hasOwn(event, "preciseScroll") && event.get("preciseScroll", Boolean.class),
                        scroll && JSObject.hasOwn(event, "momentumScroll") && event.get("momentumScroll", Boolean.class),
                        scroll && JSObject.hasOwn(event, "gestureScale") ? event.get("gestureScale", Float.class) : 1f,
                        scroll && JSObject.hasOwn(event, "gestureRotationRadians")
                                ? event.get("gestureRotationRadians", Float.class) : 0f,
                        tool, event.get("pressure", Float.class),
                        (float) Math.toRadians(event.get("tiltX", Float.class)),
                        (float) Math.toRadians(event.get("tiltY", Float.class)),
                        (float) Math.toRadians(event.get("twist", Float.class)),
                        event.get("movementX", Float.class), event.get("movementY", Float.class)));
            }
            case "key" -> {
                String text = event.get("text", String.class);
                int hid = JSObject.hasOwn(event, "hidUsageCode") ? event.get("hidUsageCode", Integer.class) : 0;
                @Nullable String logical = JSObject.hasOwn(event, "logicalCharacter")
                        ? event.get("logicalCharacter", String.class) : null;
                @Nullable String shifted = JSObject.hasOwn(event, "shiftedLogicalCharacter")
                        ? event.get("shiftedLogicalCharacter", String.class) : null;
                boolean altGraph = JSObject.hasOwn(event, "altGraph") && event.get("altGraph", Boolean.class);
                window.key(new HostKeyEvent(HostKeyAction.valueOf(event.get("action", String.class)),
                        event.get("code", Integer.class), 0, text.isEmpty() ? null : text,
                        event.get("modifiers", Integer.class), host.nanoTime(),
                        hid, logical != null && !logical.isEmpty() ? logical : null,
                        shifted != null && !shifted.isEmpty() ? shifted : null, altGraph));
            }
        }
    }

    /// Obtains the canvas context and bounded word buffer on first software use.
    private int[] transferBuffer() {
        if (output == null) {
            if (gpu != null) {
                // A replacement GPU may already be negotiating on a detached canvas.
                if (!gpu.isPending()) gpu.close();
                if (!supportsSoftware(element)) {
                    replaceCanvas(cloneCanvas(element));
                }
            }
            output = createOutput(element);
        }
        if (packed == null) packed = new int[RegionCanvasFrames.BUDGET / 4];
        return packed;
    }

    /// Sends region-local rows to their absolute location in the retaining canvas.
    private void presentRegion(long id, int fullWidth, int fullHeight, IntRect region, int stride, MemorySegment pixels) {
        int[] band = transferBuffer();
        int w = region.width(), h = region.height();
        for (int row = 0; row < h; row++) {
            MemorySegment.copy(pixels, RGBA, (long) row * stride, band, row * w, w);
        }
        put(Objects.requireNonNull(output), fullWidth, fullHeight, w, h, region.x(), region.y(), w, h, band);
    }

    /// Sends only damaged pixels from a legacy full-frame lease.
    private void present(long id, int width, int height, int stride, boolean bgra,
                         MemorySegment pixels, @Nullable IntRect damage) {
        int[] band = transferBuffer();
        int bandWidth = Math.min(width, band.length);
        int bandHeight = Math.min(height, band.length / bandWidth);
        int left = damage == null ? 0 : damage.x();
        int top = damage == null ? 0 : damage.y();
        int right = damage == null ? width : damage.right();
        int bottom = damage == null ? height : damage.bottom();
        for (int y = top; y < bottom; y += bandHeight) {
            int h = Math.min(bandHeight, bottom - y);
            for (int x = left; x < right; x += bandWidth) {
                int w = Math.min(bandWidth, right - x);
                for (int row = 0; row < h; row++) {
                    long offset = (long) (y + row) * stride + x * 4L;
                    MemorySegment.copy(pixels, RGBA, offset, band, row * w, w);
                }
                put(Objects.requireNonNull(output), width, height, bandWidth, bandHeight, x, y, w, h, band);
            }
        }
    }

    /// Unsubscribes from browser events and closes the window and host once.
    @Override public void close() {
        if (closed) return;
        closed = true;
        packed = null;
        output = null;
        try {
            detachFileDropListener();
            fileDropListener = null;
            detach.invoke();
        } finally {
            try {
                pwa.close();
            } finally {
                try {
                    appearance.close();
                } finally {
                    try {
                        platformBehavior.close();
                    } finally {
                        try {
                            displays.close();
                        } finally {
                            try {
                                fileTransfer.close();
                            } finally {
                                host.close();
                            }
                        }
                    }
                }
            }
        }
    }

    /// Looks up the canvas without selecting its graphics context.
    @JS(args = {"id"}, value = """
            const canvas = document.getElementById(id);
            if (!(canvas instanceof HTMLCanvasElement)) throw new Error("No canvas with ID " + id);
            return canvas;
            """)
    private static native JSObject find(JSString id);

    /// Monotonic time in milliseconds.
    @JS.Coerce
    @JS("return performance.now();")
    private static native double now();

    /// Physical pixels per CSS pixel.
    @JS.Coerce
    @JS("return window.devicePixelRatio || 1;")
    private static native float scale();

    /// Page visibility independent of the viewport dimensions.
    @JS.Coerce
    @JS("return !document.hidden;")
    private static native boolean visible();

    /// Schedules exactly one tick without passing the browser timestamp to Runnable.
    @JS(args = {"tick"}, value = "requestAnimationFrame(() => tick());")
    private static native void schedule(Runnable tick);

    /// Returns a cancellation action independent of animation frame delivery.
    private static Runnable scheduleTimeout(long delayMillis, Runnable callback) {
        var cancel = timeout((int) delayMillis, callback);
        return () -> cancel.invoke();
    }

    /// Keeps the browser timeout ID in JavaScript until cancellation.
    @JS(args = {"delay", "callback"}, value = """
            const id = setTimeout(() => callback(), Number(delay));
            return () => clearTimeout(id);
            """)
    private static native JSObject timeout(int delay, Runnable callback);

    /// Creates a detached canvas without inheriting the previous graphics context.
    @JS(args = {"canvas"}, value = "return canvas.cloneNode(true);")
    private static native JSObject cloneCanvas(JSObject canvas);

    /// Moves input and sizing observers with the new presentation context.
    private void replaceCanvas(JSObject next) {
        detach.invoke();
        detachFileDropListener();
        WasmIME.replaceCanvas(ime.binding, next);
        nativeViews.replaceCanvas(next);
        accessibility.replaceCanvas(next);
        element = next;
        detach = listen(element, ime.binding, this::dispatch);
        window.resetControls();
        if (host.keepAwake()) wake(element, true);
        if (!closed && fileDropListener != null) {
            attachFileDropListener(element, fileDropMaxBytes, fileDropListener);
        }
    }

    /// A failed adapter request normally leaves the original canvas unclaimed.
    @JS.Coerce
    @JS(args = {"canvas"}, value = "return !!canvas.getContext('2d');")
    private static native boolean supportsSoftware(JSObject canvas);

    /// Keeps the reusable transfer image private to the binding.
    @JS(args = {"canvas"}, value = """
            const context = canvas.getContext("2d");
            if (!context) throw new Error("Canvas 2D unavailable");
            canvas.dataset.renderer = "cpu";
            return {context, image: null};
            """)
    private static native JSObject createOutput(JSObject canvas);

    /// Converts one premultiplied sRGB band to straight RGBA, clipping unused edge pixels.
    @JS.Coerce
    @JS(args = {"output", "width", "height", "bandWidth", "bandHeight", "x", "y", "w", "h", "data"}, value = """
            const canvas = output.context.canvas;
            if (canvas.width !== width) canvas.width = width;
            if (canvas.height !== height) canvas.height = height;
            if (!output.image || output.image.width !== bandWidth || output.image.height !== bandHeight) {
                output.image = new ImageData(bandWidth, bandHeight);
            }
            const bytes = output.image.data;
            const padding = (bandWidth - w) * 4;
            const end = bandWidth * h * 4;
            let i = 0, column = 0;
            // Iteration avoids a proxy property lookup for each numeric array index.
            for (const pixel of data) {
                const a = pixel >>> 24;
                const multiplier = a === 255 ? 1 : a ? 255 / a : 0;
                bytes[i++] = (pixel & 255) * multiplier;
                bytes[i++] = ((pixel >>> 8) & 255) * multiplier;
                bytes[i++] = ((pixel >>> 16) & 255) * multiplier;
                bytes[i++] = a;
                if (++column === w) {
                    column = 0;
                    i += padding;
                    if (i === end) break;
                }
            }
            output.context.putImageData(output.image, x, y, 0, 0, w, h);
            """)
    private static native void put(JSObject output, int width, int height, int bandWidth, int bandHeight,
                                   int x, int y, int w, int h, int[] data);

    /// Suppresses file navigation on the active canvas while leaving text paste to the focused editor.
    @JS(args = {"canvas", "dropped", "pasted"}, value = """
            const controller = new AbortController();
            const options = {signal: controller.signal};
            for (const type of ["dragover", "drop"]) {
                canvas.addEventListener(type, event => {
                    if (!event.dataTransfer?.types.includes("Files")) return;
                    event.preventDefault();
                    if (type === "dragover") event.dataTransfer.dropEffect = "copy";
                    else if (event.dataTransfer.files.length) dropped(event.dataTransfer.files[0]);
                }, options);
            }
            canvas.addEventListener("paste", event => {
                if (!event.clipboardData) return;
                const image = Array.from(event.clipboardData.files).find(file => file.type.startsWith("image/"));
                if (image) pasted(image);
            }, options);
            return () => controller.abort();
            """)
    private static native JSObject listenFileDrop(JSObject canvas, Consumer<JSObject> dropped, Consumer<JSObject> pasted);

    /// Observes canvas state and pointer input.
    @JS(args = {"canvas", "keyboard", "dispatch"}, value = """
            const controller = new AbortController();
            const options = {signal: controller.signal};
            const resize = () => { keyboard.place(); dispatch({type: "resize"}); };
            const observer = new ResizeObserver(resize);
            observer.observe(canvas);
            function browserControls(canvas, report) {
                const listeners = new AbortController();
                const options = {signal: listeners.signal};
                let wantLock = false, wantFull = false, awake = false, sentinel = null, pendingWake = false;
                const locked = () => document.pointerLockElement === canvas;
                const full = () => document.fullscreenElement === canvas;
                function pointerState() {
                    if (locked() && !wantLock) document.exitPointerLock();
                    else report("pointer_lock_change", {locked: locked()});
                }
                function fullState() {
                    if (full() && !wantFull) document.exitFullscreen().catch(() => {});
                    else report("fullscreen_change", {fullscreen: full()});
                }
                function pointerLock(enabled) {
                    wantLock = enabled;
                    try {
                        if (!enabled || locked()) pointerState();
                        else if (!canvas.requestPointerLock) {
                            pointerState();
                            return false;
                        } else canvas.requestPointerLock()?.catch(pointerState);
                        return true;
                    } catch {
                        pointerState();
                        return false;
                    }
                }
                function fullscreen(enabled) {
                    wantFull = enabled;
                    if (!enabled || full() || !canvas.requestFullscreen) fullState();
                    else canvas.requestFullscreen().catch(fullState);
                }
                async function refreshWake() {
                    if (!awake || document.hidden) {
                        const old = sentinel;
                        sentinel = null;
                        if (old) await old.release().catch(() => {});
                    } else if (!sentinel && !pendingWake && navigator.wakeLock) {
                        pendingWake = true;
                        try {
                            const next = await navigator.wakeLock.request("screen");
                            if (!awake || document.hidden) await next.release();
                            else {
                                sentinel = next;
                                next.addEventListener("release", () => {
                                    if (sentinel === next) sentinel = null;
                                }, {once: true});
                            }
                        } catch {
                            // Permissions and power policy may prohibit inhibition.
                        } finally {
                            pendingWake = false;
                        }
                    }
                }
                function wake(enabled) {
                    awake = enabled;
                    refreshWake();
                }
                document.addEventListener("visibilitychange", refreshWake, options);
                document.addEventListener("fullscreenchange", fullState, options);
                document.addEventListener("pointerlockchange", pointerState, options);
                document.addEventListener("pointerlockerror", pointerState, options);
                window.addEventListener("blur", () => {
                    if (wantLock || locked()) pointerLock(false);
                }, options);
                return {pointerLock, fullscreen, wake, close() {
                    listeners.abort();
                    wake(false);
                    wantLock = wantFull = false;
                    if (locked()) document.exitPointerLock();
                    if (full()) document.exitFullscreen().catch(() => {});
                }};
            }
            const controls = browserControls(canvas, (type, data) => dispatch({type, ...data}));
            canvas.orutoControls = controls;
            const watchScale = () => {
                const query = matchMedia("(resolution: " + devicePixelRatio + "dppx)");
                query.addEventListener("change", () => { watchScale(); resize(); }, {...options, once: true});
            };
            watchScale();
            document.addEventListener("visibilitychange", resize, options);
            window.addEventListener("pagehide", e => {
                if (!e.persisted) dispatch({type: "close"});
            }, options);
            const modifiers = e => +e.shiftKey | e.ctrlKey << 1 | e.altKey << 2 | e.metaKey << 3;
            const actions = {pointerdown: "DOWN", pointermove: "MOVE", pointerup: "UP",
                pointercancel: "CANCEL", pointerenter: "ENTER", pointerleave: "LEAVE", wheel: "SCROLL"};
            const active = new Map();
            const pointer = e => {
                if (e.type === "pointerdown") {
                    e.preventDefault();
                    keyboard.focus();
                    if (e.isTrusted) canvas.setPointerCapture(e.pointerId);
                }
                if (e.type === "wheel") e.preventDefault();
                const rect = canvas.getBoundingClientRect();
                if (!rect.width || !rect.height) return;
                const factor = e.deltaMode === 1 ? 16 : e.deltaMode === 2 ? canvas.clientHeight : 1;
                const event = {type: "pointer", action: actions[e.type], id: e.pointerId ?? 1,
                    kind: e.pointerType === "touch" ? "TOUCH" : e.pointerType === "pen" ? "PEN" : "MOUSE",
                    x: (e.clientX - rect.left) * canvas.clientWidth / rect.width,
                    y: (e.clientY - rect.top) * canvas.clientHeight / rect.height,
                    dx: (e.deltaX || 0) * factor, dy: (e.deltaY || 0) * factor,
                    button: e.type === "pointerdown" || e.type === "pointerup" ? ([1, 4, 2, 8, 16][e.button] ?? 0) : 0,
                    pressure: e.pressure ?? (e.buttons ? 1 : 0),
                    tiltX: e.tiltX || 0, tiltY: e.tiltY || 0, twist: e.twist || 0,
                    eraser: (e.buttons & 32) !== 0 || e.button === 5,
                    movementX: (e.movementX || 0) * canvas.clientWidth / (rect.width || 1),
                    movementY: (e.movementY || 0) * canvas.clientHeight / (rect.height || 1),
                    buttons: e.buttons, modifiers: modifiers(e)};
                if (e.type === "wheel" && e.ctrlKey) {
                    event.action = "MAGNIFY";
                    event.dx = event.dy = 0;
                    event.gestureScale = Math.max(0.25, Math.min(4, Math.exp(-e.deltaY * factor * 0.01)));
                    event.gestureRotationRadians = 0;
                    event.scrollSource = "TRACKPAD";
                    event.scrollPhase = "CHANGED";
                    event.preciseScroll = true;
                    event.momentumScroll = false;
                } else if (e.type === "wheel") {
                    event.scrollSource = e.deltaMode === 0 ? "UNKNOWN" : "WHEEL";
                    event.preciseScroll = e.deltaMode === 0;
                    event.scrollPhase = "NONE";
                    event.momentumScroll = false;
                }
                if (e.type === "pointerdown" || (e.type === "pointermove" && active.has(event.id))) {
                    active.set(event.id, event);
                } else if (e.type === "pointerup" || e.type === "pointercancel") {
                    active.delete(event.id);
                }
                dispatch(event);
            };
            for (const type of Object.keys(actions)) canvas.addEventListener(type, pointer, options);
            return () => {
                controls.close();
                delete canvas.orutoControls;
                observer.disconnect();
                controller.abort();
                // A replacement canvas cannot inherit captures. End drags after the present callback.
                for (const event of active.values()) {
                    queueMicrotask(() => dispatch({...event, action: "CANCEL", button: 0, buttons: 0}));
                }
                active.clear();
            };
            """)
    private static native JSObject listen(JSObject canvas, JSObject keyboard, Consumer<JSObject> dispatch);

    /// Returns whether the browser accepted a pointer lock request.
    @JS.Coerce
    @JS(args = {"canvas", "enabled"}, value = "return !!canvas.orutoControls?.pointerLock(!!enabled);")
    private static native boolean pointerLock(JSObject canvas, boolean enabled);

    /// Requests a browser fullscreen transition.
    @JS.Coerce
    @JS(args = {"canvas", "enabled"}, value = "canvas.orutoControls?.fullscreen(!!enabled);")
    private static native void fullscreen(JSObject canvas, boolean enabled);

    /// Updates the screen wake lock on the current canvas.
    @JS.Coerce
    @JS(args = {"canvas", "enabled"}, value = "canvas.orutoControls?.wake(!!enabled);")
    private static native void wake(JSObject canvas, boolean enabled);
}
