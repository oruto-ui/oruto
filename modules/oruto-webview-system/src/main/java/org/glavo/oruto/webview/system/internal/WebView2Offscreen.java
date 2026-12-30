package org.glavo.oruto.webview.system.internal;

import org.glavo.oruto.core.input.*;
import org.glavo.oruto.spi.external.ExternalSurfaceChannel;
import org.glavo.oruto.spi.ime.IMEEvent;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.webview.WebViewConfig;
import org.glavo.oruto.webview.spi.*;
import org.jetbrains.annotations.*;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.oruto.webview.system.internal.WebViewBridgeScripts.escapeJsString;

/// WebView2 composition controller with scene-local input and no visible child window.
@NotNullByDefault
public final class WebView2Offscreen extends WebView2Engine implements OSRWebViewEngine {
    /// Borrowed until detachment.
    private @Nullable ExternalSurfaceChannel channel;
    /// Owned visual and capture session.
    private @Nullable WebView2Capture capture;
    /// ICoreWebView2CompositionController retained until close.
    private MemorySegment composition = NULL;
    /// Physical pixels per pointer unit.
    private float scale = 1;

    /// Creates a detached browser.
    public WebView2Offscreen(WebViewConfig config, WebViewHostCallbacks host) { super(config, host); }

    /// WebView2 needs a window for ownership even when rendering offscreen.
    @Override public void attach(ExternalSurfaceChannel channel) {
        throw new IllegalArgumentException("WebView2 composition requires an owner HWND");
    }

    /// Borrows the top-level HWND without creating an Oruto native slot.
    @Override public void attach(ExternalSurfaceChannel value, long owner) {
        if (channel != null) throw new IllegalStateException("Already attached");
        channel = Objects.requireNonNull(value);
        open(owner);
    }

    /// Connects the invisible visual before navigation begins.
    void bind(MemorySegment value) {
        com("ip", value, 1);
        composition = value;
        capture = new WebView2Capture(Objects.requireNonNull(channel));
        check(com("ipp", value, 4, capture.visual()));
        listen(value, 9, "9da43ccc-26e1-4dad-b56c-d8961c94c571", ignored ->
                host.onCursorChanged(switch (number(value, 8)) {
                    case 32649 -> CursorShape.POINTER;
                    case 32513 -> CursorShape.TEXT;
                    case 32515 -> CursorShape.CROSSHAIR;
                    case 32644 -> CursorShape.RESIZE_EW;
                    case 32645 -> CursorShape.RESIZE_NS;
                    case 32646 -> CursorShape.MOVE;
                    case 32648 -> CursorShape.NOT_ALLOWED;
                    default -> CursorShape.DEFAULT;
                }));
    }

    /// Disconnects the visual before releasing the browser.
    void unbind() {
        if (composition.address() != 0) {
            com("ipp", composition, 4, NULL);
            release(composition);
            composition = NULL;
        }
        if (capture != null) capture.close();
        capture = null;
        channel = null;
    }

    /// Keeps capture in physical pixels.
    void resizeVisual(int width, int height) {
        if (capture != null) capture.resize(width, height);
    }

    /// Tracks the host's scale for pointer coordinates.
    @Override public void resize(float width, float height, float scale) {
        this.scale = scale;
        super.resize(width, height, scale);
    }

    /// Maps Oruto buttons and logical wheel distances to Win32 mouse data.
    @Override public void sendPointerEvent(PointerEvent event) {
        if (composition.address() == 0) return;
        long point = WebView2Capture.pair(Math.round(event.x() * scale), Math.round(event.y() * scale));
        int buttons = event.buttonsMask();
        int flags = (buttons & 3) | ((buttons & 4) << 2) | ((event.modifiersMask() & 3) << 2);
        switch (event.action()) {
            case ENTER, MOVE -> mouse(0x200, flags, 0, point);
            case LEAVE, CANCEL -> mouse(0x2a3, 0, 0, 0);
            case DOWN, UP -> {
                int kind = switch (event.button()) {
                    case 1 -> 0x201;
                    case 2 -> 0x204;
                    case 3 -> 0x207;
                    default -> 0;
                };
                if (kind != 0) mouse(kind + (event.action() == PointerAction.UP ? 1 : 0), flags, 0, point);
            }
            case SCROLL -> {
                if (event.scrollDeltaY() != 0) mouse(0x20a, flags, Math.round(-event.scrollDeltaY() * 2.5f), point);
                if (event.scrollDeltaX() != 0) mouse(0x20e, flags, Math.round(event.scrollDeltaX() * 2.5f), point);
            }
        }
    }

    /// Forwards one sample to SendMouseInput.
    private void mouse(int kind, int flags, int data, long point) {
        check(com("ipiiil", composition, 5, kind, flags, data, point));
    }

    /// Keeps native keyboard focus in Oruto so accelerators and traversal remain routed.
    @Override public void setFocused(boolean focused) {
        submit(() -> input("Emulation.setFocusEmulationEnabled", "{\"enabled\":" + focused + "}"));
    }

    /// Routes physical transitions separately from committed IME text.
    @Override public void sendKeyEvent(KeyEvent event) {
        var key = event.physicalKey();
        @Nullable var text = event.text();
        if (key == PhysicalKey.UNKNOWN && text != null && !text.isEmpty()) {
            if (event.action() != KeyAction.UP) insert(text);
            return;
        }
        int vk = switch (key) {
            case ENTER -> 13;
            case ESCAPE -> 27;
            case SPACE -> 32;
            case TAB -> 9;
            case BACKSPACE -> 8;
            case DELETE -> 46;
            case INSERT -> 45;
            case HOME -> 36;
            case END -> 35;
            case LEFT -> 37;
            case UP -> 38;
            case RIGHT -> 39;
            case DOWN -> 40;
            case PAGE_UP -> 33;
            case PAGE_DOWN -> 34;
            case SHIFT_LEFT, SHIFT_RIGHT -> 16;
            case CONTROL_LEFT, CONTROL_RIGHT -> 17;
            case ALT_LEFT, ALT_RIGHT -> 18;
            case META_LEFT -> 91;
            case META_RIGHT -> 92;
            case COMMA -> 188;
            case PERIOD -> 190;
            case MINUS -> 189;
            case EQUAL -> 187;
            case SLASH -> 191;
            case SEMICOLON -> 186;
            case QUOTE -> 222;
            case BACKQUOTE -> 192;
            case BRACKET_LEFT -> 219;
            case BRACKET_RIGHT -> 221;
            case BACKSLASH -> 220;
            case UNKNOWN -> 0;
            default -> key.name().length() == 1 ? key.name().charAt(0)
                    : key.name().startsWith("DIGIT_") ? key.name().charAt(6)
                    : key.isFunctionKey() ? 112 + key.ordinal() - PhysicalKey.F1.ordinal()
                    : 0;
        };
        int m = event.modifiersMask();
        int modifiers = (m & 1) << 3 | (m & 2) | (m & 4) >> 2 | (m & 8) >> 1;
        boolean released = event.action() == KeyAction.UP;
        // Win32 sends printable characters separately. The host consumes the duplicate space.
        if (text == null && (m & (KeyEvent.CTRL | KeyEvent.ALT | KeyEvent.META)) == 0) {
            if (key == PhysicalKey.SPACE) text = " ";
            if (key == PhysicalKey.ENTER) text = "\r";
        }
        boolean printable = !released && text != null && !text.isEmpty();
        String type = released ? "keyUp" : printable ? "keyDown" : "rawKeyDown";
        input("Input.dispatchKeyEvent", "{\"type\":\"" + type + "\",\"windowsVirtualKeyCode\":" + vk
                + ",\"modifiers\":" + modifiers + ",\"autoRepeat\":" + (event.action() == KeyAction.REPEAT)
                + (printable ? ",\"text\":" + escapeJsString(text) : "") + "}");
    }

    /// Commits one printable text or IME transaction.
    private void insert(String text) {
        input("Input.insertText", "{\"text\":" + escapeJsString(text) + "}");
    }

    /// Sends composition text directly to the browser's active editor.
    @Override public void sendIMEEvent(IMEEvent event) {
        switch (event.kind()) {
            case COMMIT -> insert(event.text());
            case CANCEL, UPDATE_PREEDIT -> input("Input.imeSetComposition", "{\"text\":" + escapeJsString(event.text())
                    + ",\"selectionStart\":" + event.selectionStartUTF16() + ",\"selectionEnd\":" + event.selectionEndUTF16() + "}");
            case START_COMPOSITION -> { }
        }
    }
}
