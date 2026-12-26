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
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.util.function.Consumer;

/// Binds a browser canvas to one window in a GraalVM Web Image.
/// Give the canvas explicit CSS dimensions independent of its backing store.
/// Close this binding before replacing the canvas or unmounting the application.
@NotNullByDefault
public final class WasmCanvas implements AutoCloseable {
    /// Packed words have red in the low byte and alpha in the high byte.
    private static final ValueLayout.OfInt RGBA = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
    /// One bounded transfer band, reused synchronously across frames.
    private final int[] packed = new int[32 * 1024];
    /// DOM canvas retained while the application is mounted.
    private final JSObject element;
    /// Canvas-local drawing context and reusable ImageData.
    private final JSObject output;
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
        output = createOutput(element);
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
            case "key" -> {
                String text = event.get("text", String.class);
                window.key(new HostKeyEvent(HostKeyAction.valueOf(event.get("action", String.class)),
                        event.get("code", Integer.class), 0, text.isEmpty() ? null : text,
                        event.get("modifiers", Integer.class), host.nanoTime()));
            }
        }
    }

    /// Sends only damaged pixels. Bands span the canvas width whenever a row fits.
    private void present(long id, int width, int height, int stride, boolean bgra,
                         MemorySegment pixels, @Nullable IntRect damage) {
        int bandWidth = Math.min(width, packed.length);
        int bandHeight = Math.min(height, packed.length / bandWidth);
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
                    MemorySegment.copy(pixels, RGBA, offset, packed, row * w, w);
                }
                put(output, width, height, bandWidth, bandHeight, x, y, w, h, packed);
            }
        }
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

    /// Keeps the reusable transfer image private to the binding.
    @JS(args = {"canvas"}, value = "return {context: canvas.getContext('2d'), image: null};")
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

    /// Observes canvas state and input, including printable keys outside IME composition.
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
                if (e.isComposing || e.keyCode === 229 || e.key === "Dead" || e.key === "Process") return;
                if (e.code === "Space") e.preventDefault();
                const down = type === "keydown";
                const printable = !e.metaKey && ((!e.ctrlKey && !e.altKey) || e.getModifierState("AltGraph"))
                    && /^[^\\p{C}\\p{Zl}\\p{Zp}]$/u.test(e.key);
                // Browsers may report AltGr as Ctrl+Alt, which would trigger shortcuts in text fields.
                dispatch({type: "key", action: down ? (e.repeat ? "REPEAT" : "DOWN") : "UP",
                    code: /^Key[A-Z]$/.test(e.code) ? e.code.charCodeAt(3) : e.code === "Space" ? 32 : e.keyCode,
                    text: down && printable ? e.key : "", modifiers: printable ? +e.shiftKey : modifiers(e)});
            }, options);
            return () => { observer.disconnect(); controller.abort(); };
            """)
    private static native JSObject listen(JSObject canvas, Consumer<JSObject> dispatch);
}
