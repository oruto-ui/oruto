package org.glavo.oruto.platform.wasm;

import org.glavo.oruto.platform.wasm.internal.WasmFileTransferBrowserDriver;
import org.glavo.oruto.spi.ime.IMEEventKind;
import org.glavo.oruto.spi.surface.HostKeyAction;
import org.glavo.oruto.spi.surface.HostKeyEvent;
import org.glavo.oruto.spi.surface.HostPointerAction;
import org.glavo.oruto.spi.surface.HostPointerEvent;
import org.glavo.oruto.spi.surface.HostPointerKind;
import org.glavo.oruto.spi.surface.HostScrollPhase;
import org.glavo.oruto.spi.surface.HostScrollSource;
import org.glavo.oruto.spi.surface.HostStylusTool;
import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSObject;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.Consumer;

/// Normalizes canvas input and moves DOM subscriptions between renderer generations.
@NotNullByDefault
final class WasmCanvasEvents implements AutoCloseable {
    /// Source of monotonic input timestamps.
    private final WasmPlatformHost host;
    /// Target of browser input.
    private final WasmWindowSurface window;
    /// Clipboard snapshot updated by browser edit events.
    private final WasmClipboard clipboard;
    /// Updates viewport metrics and output buffers.
    private final Runnable resize;
    /// Closes the entire binding on browser teardown.
    private final Runnable closeCanvas;
    /// Editor shared by the canvas and its window.
    final WasmIME ime;
    /// Optional listener receiving canvas file drops and image pastes.
    private @Nullable WasmFileDropListener fileDropListener;
    /// Maximum accepted file size for canvas drops and image pastes.
    private int fileDropMaxBytes;
    /// Detaches the active canvas's file-drop and paste listeners.
    private @Nullable JSObject detachFileDrop;
    /// Removes the DOM listeners and observers.
    private @Nullable JSObject detach;
    /// Suppresses late input and file callbacks.
    private boolean closed;

    /// Connects the editor before subscribing to the outer canvas.
    WasmCanvasEvents(JSObject element, WasmPlatformHost host, WasmWindowSurface window,
                     WasmClipboard clipboard, Runnable resize, Runnable closeCanvas) {
        this.host = host;
        this.window = window;
        this.clipboard = clipboard;
        this.resize = resize;
        this.closeCanvas = closeCanvas;
        ime = new WasmIME(element, this::dispatch);
    }

    /// Starts input and viewport observers on the active canvas.
    void attach(JSObject element) {
        detach = listen(element, ime.binding, this::dispatch);
    }

    /// Retires old observers before transferring keyboard focus.
    void replaceCanvas(JSObject next) {
        Objects.requireNonNull(detach).invoke();
        detachFileDropListener();
        WasmIME.replaceCanvas(ime.binding, next);
    }

    /// Restores the existing file subscription after canvas controls are reset.
    void reattachFileDrop(JSObject element) {
        if (!closed && fileDropListener != null) {
            attachFileDropListener(element, fileDropMaxBytes, fileDropListener);
        }
    }

    /// Stops input before the associated window and host close.
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        detachFileDropListener();
        fileDropListener = null;
        if (detach != null) detach.invoke();
    }

    /// Registers or clears the listener for files dropped onto or images pasted into the active canvas.
    /// Automatically re-binds across canvas replacements during GPU backend transitions.
    void setFileDropListener(JSObject element, int maxBytes, @Nullable WasmFileDropListener listener) {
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
        @Nullable var current = detachFileDrop;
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

    /// Routes normalized browser events synchronously on the UI writer.
    private void dispatch(JSObject event) {
        if (closed) return;
        switch (event.get("type", String.class)) {
            case "resize" -> resize.run();
            case "pointer_lock_change" -> window.pointerLockChanged(event.get("locked", Boolean.class));
            case "fullscreen_change" -> window.fullscreenChanged(event.get("fullscreen", Boolean.class));
            case "focus" -> window.setFocused(event.get("focused", Boolean.class));
            case "close" -> closeCanvas.run();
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
}
