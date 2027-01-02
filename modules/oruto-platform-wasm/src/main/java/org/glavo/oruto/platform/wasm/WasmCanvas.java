package org.glavo.oruto.platform.wasm;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.wasm.internal.WasmActivationBinding;
import org.glavo.oruto.platform.wasm.internal.WasmAppearanceBinding;
import org.glavo.oruto.platform.wasm.internal.WasmDesktopLaunchBinding;
import org.glavo.oruto.platform.wasm.internal.WasmDisplayBinding;
import org.glavo.oruto.platform.wasm.internal.WasmFileTransferBinding;
import org.glavo.oruto.platform.wasm.internal.WasmInputPaneBinding;
import org.glavo.oruto.platform.wasm.internal.WasmStorageBinding;
import org.glavo.oruto.platform.wasm.internal.WasmPWABinding;
import org.glavo.oruto.platform.wasm.internal.WasmPlatformBehaviorBinding;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSObject;
import org.graalvm.webimage.api.JSString;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.Consumer;

/// Binds a browser canvas to one window in a GraalVM Web Image.
/// Give the canvas explicit CSS dimensions independent of its backing store.
/// Close this binding before replacing the canvas or unmounting the application.
@NotNullByDefault
public final class WasmCanvas implements AutoCloseable {
    /// Context and transfer storage used only by CPU rendering.
    private final WasmSoftwareOutput software = new WasmSoftwareOutput(this::softwareCanvas);
    /// DOM canvas retained while the application is mounted.
    private JSObject element;
    /// Last requested GPU generation, including pending negotiation.
    private @Nullable WasmBrowserGPU gpu;
    /// Single-threaded platform owning this canvas.
    private final WasmPlatformHost host;
    /// Window receiving DOM input.
    private final WasmWindowSurface window;
    /// Browser input and viewport subscriptions.
    private final WasmCanvasEvents events;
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
    /// Browser File System Access storage capability.
    private final WasmStorageBinding storage;
    /// Virtual-keyboard occlusion bridge observing `window.visualViewport`.
    private final WasmInputPaneBinding inputPane;
    /// Browser location URI and visibility activation bridge.
    private final WasmActivationBinding activation;
    /// Embedded documents survive a change of canvas graphics context.
    private final WasmNativeViewHost nativeViews;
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
                software::present, software::presentRegion, WasmCanvas::scheduleTimeout);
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
        storage = WasmStorageBinding.browser(host::checkThread);
        host.bindStorage(storage);
        inputPane = WasmInputPaneBinding.browser(host::checkThread);
        host.bindInputPane(inputPane);
        activation = WasmActivationBinding.browser(host::checkThread);
        host.bindActivation(activation);
        window = host.createWindow(new WindowDescriptor("", size(), true, false));
        resize();
        events = new WasmCanvasEvents(element, host, window, clipboard, this::resize, this::close);
        nativeViews = new WasmNativeViewHost(element);
        accessibility = new WasmAccessibility(element);
        window.bindDom(events.ime, nativeViews, accessibility);
        window.bindControls(enabled -> fullscreen(element, enabled), enabled -> pointerLock(element, enabled));
        host.bindWake(enabled -> wake(element, enabled));
        events.attach(element);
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
        if (!closed) events.setFileDropListener(element, maxBytes, listener);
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
        boolean replace = software.hasContext() || gpu != null;
        var target = replace ? cloneCanvas(element) : element;
        gpu = new WasmBrowserGPU(window, target, Objects.requireNonNull(baseURL), api, device -> {
            if (device != null && replace) {
                replaceCanvas(target);
                software.release();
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
        if (before != window.metrics() || window.lifecycleState() != SurfaceLifecycleState.ACTIVE) software.discardBand();
    }

    /// Prepares the active canvas for its first software frame after GPU negotiation.
    private JSObject softwareCanvas() {
        if (gpu != null) {
            // A replacement GPU may already be negotiating on a detached canvas.
            if (!gpu.isPending()) gpu.close();
            if (!WasmSoftwareOutput.supportsSoftware(element)) replaceCanvas(cloneCanvas(element));
        }
        return element;
    }

    /// Unsubscribes from browser events and closes the window and host once.
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        software.release();
        Closeables.closeAll(events, pwa, appearance, platformBehavior, displays, fileTransfer,
                inputPane, activation, host);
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
        events.replaceCanvas(next);
        nativeViews.replaceCanvas(next);
        accessibility.replaceCanvas(next);
        element = next;
        events.attach(element);
        window.resetControls();
        if (host.keepAwake()) wake(element, true);
        events.reattachFileDrop(element);
    }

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
