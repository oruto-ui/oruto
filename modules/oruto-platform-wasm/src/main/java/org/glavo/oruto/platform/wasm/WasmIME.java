package org.glavo.oruto.platform.wasm;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.spi.ime.*;
import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSObject;
import org.graalvm.webimage.api.JSString;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;

/// Browser keyboard and composition session for a canvas and its focused editor.
@NotNullByDefault
final class WasmIME implements IMEInputCapability, AutoCloseable {
    /// Canvas-local keyboard handlers and transient native editor.
    final JSObject binding;
    /// Receiver for the current editor session.
    private @Nullable Consumer<IMEEvent> listener;
    /// Active input purpose, or null when no editor is focused.
    private @Nullable IMEInputMode mode;
    /// Last candidate position in canvas coordinates.
    private @Nullable Rect caret;
    /// Selection mirrored for synchronous clipboard events, never for passwords.
    private String selection = "";
    /// Prevents late callbacks after the surface closes.
    private boolean closed;

    /// Attaches the keyboard without creating a DOM editor until needed.
    WasmIME(JSObject canvas, Consumer<JSObject> dispatch) {
        binding = bind(canvas, dispatch);
    }

    /// Moves keyboard focus and listeners to a fresh canvas without disturbing an active editor.
    @JS(args = {"input", "next"}, value = "input.replaceCanvas(next);")
    static native void replaceCanvas(JSObject input, JSObject next);

    /// Replaces the active editor callback.
    @Override public void setListener(@Nullable Consumer<IMEEvent> listener) {
        if (!closed) this.listener = listener;
    }

    /// Uses the default editing hints for this purpose.
    @Override public void setActive(boolean active, IMEInputMode mode) {
        setActive(active, IMEInputOptions.of(mode));
    }

    /// Starts a fresh DOM editing session or returns focus to the canvas.
    @Override public void setActive(boolean active, IMEInputOptions options) {
        if (closed) return;
        mode = active ? options.mode() : null;
        caret = null;
        selection = "";
        configure(binding, active, JSString.of(options.mode().name()), options.multiline(),
                options.autocorrect(), options.autocapitalize());
    }

    /// Clipboard events need only the current non-sensitive selection.
    @Override public boolean needsSurroundingText() {
        return mode != null && mode != IMEInputMode.PASSWORD;
    }

    /// Mirrors only selected text, leaving the document in the toolkit.
    @Override public void updateSurroundingText(String text, int offset, int start, int end) {
        if (!needsSurroundingText()) return;
        String next = text.substring(start, end);
        if (selection.equals(next)) return;
        selection = next;
        select(binding, JSString.of(next));
    }

    /// Tracks the logical insertion point independently of the canvas backing store.
    @Override public void updateAnchor(IMEAnchor anchor) {
        if (mode == null || anchor.caretLogical().equals(caret)) return;
        caret = anchor.caretLogical();
        position(binding, caret.x(), caret.maxY());
    }

    /// Drops provisional browser text without committing it.
    @Override public void cancelComposition() {
        if (mode != null) cancel(binding);
    }

    /// Applies the browser's UTF-16 text to the current selection.
    void accept(IMEEventKind kind, String text) {
        if (needsSurroundingText() && listener != null) {
            listener.accept(new IMEEvent(kind, text, -1, -1, List.of(), text.length(), text.length()));
        }
    }

    /// Removes all keyboard listeners and any live DOM editor.
    @Override public void close() {
        if (closed) return;
        closed = true;
        listener = null;
        mode = null;
        selection = "";
        detach(binding);
    }

    /// Configures a single editor with the requested browser hints.
    @JS.Coerce
    @JS(args = {"input", "active", "mode", "multiline", "correct", "capitalize"},
            value = "input.configure(active, mode, multiline, correct, capitalize);")
    private static native void configure(JSObject input, boolean active, JSString mode, boolean multiline,
                                         boolean correct, boolean capitalize);

    /// Updates the selection for native copy and cut commands.
    @JS(args = {"input", "text"}, value = "input.selection = text;")
    private static native void select(JSObject input, JSString text);

    /// Repositions the candidate window.
    @JS.Coerce
    @JS(args = {"input", "x", "y"}, value = "input.position(x, y);")
    private static native void position(JSObject input, float x, float y);

    /// Clears an incomplete browser composition.
    @JS(args = {"input"}, value = "input.cancel();")
    private static native void cancel(JSObject input);

    /// Releases the DOM binding.
    @JS(args = {"input"}, value = "input.close();")
    private static native void detach(JSObject input);

    /// Treats the canvas and its temporary native editor as a single focus owner.
    @JS(args = {"canvas", "dispatch"}, value = """
            const controller = new AbortController();
            const options = {signal: controller.signal};
            let field = null, composing = false, x = 0, y = 0;
            const ime = (kind, text = "") => dispatch({type: "ime", kind, text});
            const focus = () => (field || canvas).focus({preventScroll: true});
            const cancel = () => {
                if (field) field.value = "";
                if (composing) {
                    composing = false;
                    ime("CANCEL");
                }
            };
            const place = () => {
                if (!field || !canvas.clientWidth || !canvas.clientHeight) return;
                const box = canvas.getBoundingClientRect();
                field.style.left = box.left + x * box.width / canvas.clientWidth + "px";
                field.style.top = box.top + y * box.height / canvas.clientHeight + "px";
            };
            window.addEventListener("scroll", place, {...options, capture: true});
            const HID = {
                KeyA: 0x04, KeyB: 0x05, KeyC: 0x06, KeyD: 0x07, KeyE: 0x08, KeyF: 0x09, KeyG: 0x0A,
                KeyH: 0x0B, KeyI: 0x0C, KeyJ: 0x0D, KeyK: 0x0E, KeyL: 0x0F, KeyM: 0x10, KeyN: 0x11,
                KeyO: 0x12, KeyP: 0x13, KeyQ: 0x14, KeyR: 0x15, KeyS: 0x16, KeyT: 0x17, KeyU: 0x18,
                KeyV: 0x19, KeyW: 0x1A, KeyX: 0x1B, KeyY: 0x1C, KeyZ: 0x1D,
                Digit1: 0x1E, Digit2: 0x1F, Digit3: 0x20, Digit4: 0x21, Digit5: 0x22,
                Digit6: 0x23, Digit7: 0x24, Digit8: 0x25, Digit9: 0x26, Digit0: 0x27,
                Enter: 0x28, Escape: 0x29, Backspace: 0x2A, Tab: 0x2B, Space: 0x2C,
                Minus: 0x2D, Equal: 0x2E, BracketLeft: 0x2F, BracketRight: 0x30, Backslash: 0x31,
                Semicolon: 0x33, Quote: 0x34, Backquote: 0x35, Comma: 0x36, Period: 0x37, Slash: 0x38,
                CapsLock: 0x39, PrintScreen: 0x46, ScrollLock: 0x47, Pause: 0x48,
                Insert: 0x49, Home: 0x4A, PageUp: 0x4B, Delete: 0x4C, End: 0x4D, PageDown: 0x4E,
                ArrowRight: 0x4F, ArrowLeft: 0x50, ArrowDown: 0x51, ArrowUp: 0x52, NumLock: 0x53,
                NumpadDivide: 0x54, NumpadMultiply: 0x55, NumpadSubtract: 0x56, NumpadAdd: 0x57,
                NumpadEnter: 0x58, Numpad1: 0x59, Numpad2: 0x5A, Numpad3: 0x5B, Numpad4: 0x5C,
                Numpad5: 0x5D, Numpad6: 0x5E, Numpad7: 0x5F, Numpad8: 0x60, Numpad9: 0x61,
                Numpad0: 0x62, NumpadDecimal: 0x63, IntlBackslash: 0x64, ContextMenu: 0x65,
                NumpadEqual: 0x67, NumpadComma: 0x85, IntlRo: 0x87, KanaMode: 0x88, IntlYen: 0x89,
                Convert: 0x8A, NonConvert: 0x8B,
                ControlLeft: 0xE0, ShiftLeft: 0xE1, AltLeft: 0xE2, MetaLeft: 0xE3,
                ControlRight: 0xE4, ShiftRight: 0xE5, AltRight: 0xE6, MetaRight: 0xE7,
                AudioVolumeMute: 0x0C00E2, AudioVolumeDown: 0x0C00EA, AudioVolumeUp: 0x0C00E9,
                MediaTrackNext: 0x0C00B5, MediaTrackPrevious: 0x0C00B6, MediaStop: 0x0C00B7,
                MediaPlayPause: 0x0C00CD, BrowserSearch: 0x0C0221, BrowserHome: 0x0C0223,
                BrowserBack: 0x0C0224, BrowserForward: 0x0C0225, BrowserStop: 0x0C0226,
                BrowserRefresh: 0x0C0227, BrowserFavorites: 0x0C022A
            };
            const hidOf = code => {
                if (HID[code] !== undefined) return HID[code];
                const fn = /^F([1-9]|1[0-9]|2[0-4])$/.exec(code);
                if (!fn) return 0;
                const n = Number(fn[1]);
                return n <= 12 ? 0x39 + n : 0x67 + (n - 12);
            };
            const key = e => {
                if (composing || e.isComposing || e.keyCode === 229 || e.key === "Dead" || e.key === "Process") return;
                // The hidden editor receives native copy, cut and paste events after keydown.
                if (e.target === field && (e.ctrlKey || e.metaKey) && !e.altKey && !e.shiftKey && /^Key[CXV]$/.test(e.code)) return;
                const down = e.type === "keydown";
                const altGraph = typeof e.getModifierState === "function" && e.getModifierState("AltGraph");
                const singleChar = /^[^\\p{C}\\p{Zl}\\p{Zp}]$/u.test(e.key);
                const printable = !e.metaKey && ((!e.ctrlKey && !e.altKey) || altGraph) && singleChar;
                // Direct characters already travel on keydown. Leave native clipboard shortcuts intact.
                if (e.code === "Space" || (field && down && printable)) e.preventDefault();
                // AltGr may be reported as Ctrl+Alt, which would trigger shortcuts in text fields.
                const modifiers = printable ? +e.shiftKey : +e.shiftKey | e.ctrlKey << 1 | e.altKey << 2 | e.metaKey << 3;
                const code = /^F([1-9]|1[0-9]|2[0-4])$/.test(e.code) ? 111 + Number(e.code.slice(1))
                    : /^Key[A-Z]$/.test(e.code) ? e.code.charCodeAt(3) : e.code === "Space" ? 32 : e.keyCode;
                dispatch({type: "key", action: down ? (e.repeat ? "REPEAT" : "DOWN") : "UP",
                    code, text: down && printable ? e.key : "", modifiers,
                    hidUsageCode: hidOf(e.code),
                    logicalCharacter: singleChar ? e.key : "",
                    shiftedLogicalCharacter: singleChar && e.shiftKey ? e.key : "",
                    altGraph});
            };
            const listen = (target, options) => {
                target.addEventListener("keydown", key, options);
                target.addEventListener("keyup", key, options);
                const internal = e => e.relatedTarget && (e.relatedTarget === canvas || e.relatedTarget === field);
                target.addEventListener("focus", e => {
                    if (internal(e)) return;
                    dispatch({type: "focus", focused: true});
                    if (target === canvas && field) focus();
                }, options);
                target.addEventListener("blur", e => {
                    if (internal(e)) return;
                    cancel();
                    dispatch({type: "focus", focused: false});
                }, options);
            };
            let canvasEvents = new AbortController();
            listen(canvas, {signal: canvasEvents.signal});
            let editor;
            const remove = () => {
                if (!field) return;
                cancel();
                if (document.activeElement === field) canvas.focus({preventScroll: true});
                editor.abort();
                field.remove();
                field = null;
            };
            const input = {
                focus, cancel, place,
                position(left, top) { x = left; y = top; place(); },
                replaceCanvas(next) {
                    const focused = document.activeElement === canvas;
                    // Attributes may have changed while the detached WebGPU context was being configured.
                    for (const name of next.getAttributeNames()) {
                        if (!canvas.hasAttribute(name) && name !== "data-renderer") next.removeAttribute(name);
                    }
                    for (const {name, value} of canvas.attributes) {
                        if (name !== "data-renderer") next.setAttribute(name, value);
                    }
                    canvasEvents.abort();
                    canvas.replaceWith(next);
                    canvas = next;
                    canvasEvents = new AbortController();
                    listen(canvas, {signal: canvasEvents.signal});
                    if (focused) focus();
                    place();
                },
                close() { canvasEvents.abort(); controller.abort(); remove(); input.selection = ""; },
                configure(active, mode, multiline, correct, capitalize) {
                    remove();
                    input.selection = "";
                    if (!active) return;
                    const secure = mode === "PASSWORD";
                    field = document.createElement(multiline && !secure ? "textarea" : "input");
                    field.tabIndex = -1;
                    field.style.cssText = "position:fixed;pointer-events:none;opacity:0;width:1px;height:1px;"
                        + "padding:0;margin:0;border:0;font-size:16px;overflow:hidden;";
                    field.setAttribute("aria-label", canvas.getAttribute("aria-label") || "Text input");
                    for (const name of ["aria-labelledby", "aria-describedby"]) {
                        if (canvas.hasAttribute(name)) field.setAttribute(name, canvas.getAttribute(name));
                    }
                    if (secure) field.type = "password";
                    field.inputMode = secure ? "text" : mode === "NUMERIC" ? "decimal" : mode.toLowerCase();
                    field.autocomplete = "off";
                    field.spellcheck = correct;
                    field.setAttribute("autocorrect", correct ? "on" : "off");
                    field.autocapitalize = capitalize ? "sentences" : "off";
                    editor = new AbortController();
                    const options = {signal: editor.signal};
                    listen(field, options);
                    field.addEventListener("compositionstart", () => {
                        if (secure || composing) return;
                        composing = true;
                        ime("START_COMPOSITION");
                    }, options);
                    field.addEventListener("compositionupdate", e => {
                        if (composing) ime("UPDATE_PREEDIT", e.data);
                    }, options);
                    field.addEventListener("compositionend", e => {
                        field.value = "";
                        if (!composing) return;
                        composing = false;
                        ime(e.data ? "COMMIT" : "CANCEL", e.data || "");
                    }, options);
                    field.addEventListener("input", e => {
                        if (composing || e.isComposing) return;
                        const text = field.value;
                        field.value = "";
                        // Some browsers send one final input after compositionend.
                        if (!text || e.inputType === "insertCompositionText" || e.inputType === "insertFromComposition") return;
                        if (secure) dispatch({type: "key", action: "DOWN", code: 0, text, modifiers: 0});
                        else ime("COMMIT", text);
                    }, options);
                    for (const type of ["copy", "cut"]) field.addEventListener(type, e => {
                        e.preventDefault();
                        if (composing || !input.selection || !e.clipboardData) return;
                        e.clipboardData.setData("text/plain", input.selection);
                        dispatch({type: "clipboard", text: input.selection});
                        if (type === "cut") ime("COMMIT", "");
                    }, options);
                    document.body.append(field);
                    place();
                    if (document.activeElement === canvas) focus();
                }
            };
            return input;
            """)
    private static native JSObject bind(JSObject canvas, Consumer<JSObject> dispatch);
}
