package org.glavo.oruto.platform.wasm;

import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.HostKeyAction;
import org.glavo.oruto.spi.surface.HostKeyEvent;
import org.glavo.oruto.spi.surface.HostPointerAction;
import org.glavo.oruto.spi.surface.HostPointerEvent;
import org.glavo.oruto.spi.surface.HostPointerKind;
import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSObject;
import org.graalvm.webimage.api.JSString;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/// Binds a browser canvas to one window in a GraalVM Web Image.
/// Give the canvas explicit CSS dimensions independent of its backing store.
/// Close this binding before replacing the canvas or unmounting the application.
@NotNullByDefault
public final class WasmCanvas implements AutoCloseable {
    /// DOM canvas retained while the application is mounted.
    private final JSObject element;
    /// Single-threaded platform owning this canvas.
    private final WasmPlatformHost host;
    /// Window receiving DOM input.
    private final WasmWindowSurface window;
    /// Removes the DOM listeners and observers.
    private final JSObject detach;
    /// Prevents callbacks during teardown.
    private boolean closed;

    /// Opens an existing canvas by element ID on the browser main thread.
    public static WasmCanvas open(String id) {
        return new WasmCanvas(find(JSString.of(id)));
    }

    /// Installs listeners after applying the initial device scale.
    private WasmCanvas(JSObject element) {
        this.element = element;
        host = new WasmPlatformHost(() -> (long) (now() * 1_000_000), WasmCanvas::schedule, this::present);
        window = host.createWindow(new WindowDescriptor("", size(), true, false));
        resize();
        detach = listen(element, this::dispatch);
    }

    /// Returns the browser-driven host. Return from main after mounting the UI.
    public WasmPlatformHost host() { return host; }

    /// Returns the window associated with this canvas.
    public WasmWindowSurface window() { return window; }

    /// Layout uses CSS pixels, independently of the physical backing store.
    private Size size() {
        return new Size(element.get("clientWidth", Integer.class), element.get("clientHeight", Integer.class));
    }

    /// Updates the logical viewport and the device pixel ratio together.
    private void resize() {
        window.resize(size(), scale());
        window.setVisible(visible());
    }

    /// Routes normalized browser events synchronously on the UI writer.
    private void dispatch(JSObject event) {
        if (closed) return;
        switch (event.get("type", String.class)) {
            case "resize" -> resize();
            case "focus" -> window.setFocused(event.get("focused", Boolean.class));
            case "close" -> close();
            case "pointer" -> window.pointer(new HostPointerEvent(event.get("id", Integer.class),
                    HostPointerKind.valueOf(event.get("kind", String.class)),
                    HostPointerAction.valueOf(event.get("action", String.class)),
                    event.get("x", Float.class), event.get("y", Float.class),
                    event.get("dx", Float.class), event.get("dy", Float.class),
                    event.get("button", Integer.class), event.get("buttons", Integer.class),
                    event.get("modifiers", Integer.class), host.nanoTime()));
            case "key" -> window.key(new HostKeyEvent(HostKeyAction.valueOf(event.get("action", String.class)),
                    event.get("code", Integer.class), 0, null, event.get("modifiers", Integer.class), host.nanoTime()));
        }
    }

    /// Transfers the damaged rows in a single interop call, preserving every byte as a code unit.
    private void present(long id, int width, int height, int stride, boolean bgra,
                         MemorySegment pixels, @Nullable IntRect damage) {
        var area = damage == null ? new IntRect(0, 0, width, height) : damage;
        int rowBytes = area.width() * 4;
        var packed = new byte[rowBytes * area.height()];
        var dest = MemorySegment.ofArray(packed);
        for (int y = 0; y < area.height(); y++) {
            MemorySegment.copy(pixels, (long) (area.y() + y) * stride + area.x() * 4L, dest, (long) y * rowBytes, rowBytes);
        }
        put(element, width, height, area.x(), area.y(), area.width(), area.height(),
                new String(packed, StandardCharsets.ISO_8859_1));
    }

    /// Unsubscribes from browser events and closes the window and host once.
    @Override public void close() {
        if (closed) return;
        closed = true;
        try {
            detach.invoke();
        } finally {
            host.close();
        }
    }

    /// Looks up a canvas capable of accepting software frames.
    @JS(args = {"id"}, value = """
            const canvas = document.getElementById(id);
            if (!(canvas instanceof HTMLCanvasElement) || !canvas.getContext("2d"))
                throw new Error("No 2D canvas with ID " + id);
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

    /// Converts premultiplied sRGB to the straight RGBA required by ImageData.
    @JS.Coerce
    @JS(args = {"canvas", "width", "height", "x", "y", "w", "h", "data"}, value = """
            if (canvas.width !== width) canvas.width = width;
            if (canvas.height !== height) canvas.height = height;
            const image = new ImageData(w, h);
            const bytes = image.data;
            for (let i = 0; i < bytes.length; i += 4) {
                const a = data.charCodeAt(i + 3);
                const multiplier = a && a !== 255 ? 255 / a : 1;
                bytes[i] = data.charCodeAt(i) * multiplier;
                bytes[i + 1] = data.charCodeAt(i + 1) * multiplier;
                bytes[i + 2] = data.charCodeAt(i + 2) * multiplier;
                bytes[i + 3] = a;
            }
            canvas.getContext("2d").putImageData(image, x, y);
            """)
    private static native void put(JSObject canvas, int width, int height, int x, int y, int w, int h, String data);

    /// Observes device scale, visibility, focus, pointer capture, wheels and physical keys.
    @JS(args = {"canvas", "dispatch"}, value = """
            const controller = new AbortController();
            const options = {signal: controller.signal};
            const resize = () => dispatch({type: "resize"});
            const observer = new ResizeObserver(resize);
            observer.observe(canvas);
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
            const pointer = e => {
                if (e.type === "pointerdown") {
                    canvas.focus({preventScroll: true});
                    if (e.isTrusted) canvas.setPointerCapture(e.pointerId);
                }
                if (e.type === "wheel") e.preventDefault();
                const rect = canvas.getBoundingClientRect();
                if (!rect.width || !rect.height) return;
                const factor = e.deltaMode === 1 ? 16 : e.deltaMode === 2 ? canvas.clientHeight : 1;
                dispatch({type: "pointer", action: actions[e.type], id: e.pointerId ?? 1,
                    kind: e.pointerType === "touch" ? "TOUCH" : e.pointerType === "pen" ? "PEN" : "MOUSE",
                    x: (e.clientX - rect.left) * canvas.clientWidth / rect.width,
                    y: (e.clientY - rect.top) * canvas.clientHeight / rect.height,
                    dx: (e.deltaX || 0) * factor, dy: (e.deltaY || 0) * factor,
                    button: e.type === "pointerdown" || e.type === "pointerup" ? ([1, 4, 2, 8, 16][e.button] ?? 0) : 0,
                    buttons: e.buttons, modifiers: modifiers(e)});
            };
            for (const type of Object.keys(actions)) canvas.addEventListener(type, pointer, options);
            for (const type of ["focus", "blur"]) canvas.addEventListener(type,
                () => dispatch({type: "focus", focused: type === "focus"}), options);
            for (const type of ["keydown", "keyup"]) canvas.addEventListener(type, e => {
                if (e.isComposing || e.keyCode === 229) return;
                if (e.code === "Space") e.preventDefault();
                dispatch({type: "key", action: type === "keyup" ? "UP" : e.repeat ? "REPEAT" : "DOWN",
                    code: /^Key[A-Z]$/.test(e.code) ? e.code.charCodeAt(3) : e.keyCode, modifiers: modifiers(e)});
            }, options);
            return () => { observer.disconnect(); controller.abort(); };
            """)
    private static native JSObject listen(JSObject canvas, Consumer<JSObject> dispatch);
}
