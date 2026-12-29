package org.glavo.oruto.platform.sdl3.internal;

import java.util.List;
import java.util.function.Consumer;
import org.glavo.oruto.spi.ime.*;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.sdl3.internal.Sdl3Constants.*;

/// Per-window composition and UTF-16 selection conversion.
@NotNullByDefault
public final class Sdl3Ime implements ImeInputCapability {
    /// Native text input target.
    private final Sdl3Surface surface;
    /// Active text options.
    private @Nullable ImeInputOptions options;
    /// Composition receiver.
    private @Nullable Consumer<ImeEvent> listener;
    /// Explicit client activation supersedes the standalone text fallback.
    private boolean managed;
    /// Whether preedit has begun.
    private boolean composing;

    /// Creates a text context for one SDL window.
    Sdl3Ime(Sdl3Surface surface) { this.surface = surface; }

    /// Maps SPI modes to SDL_TextInputType.
    public static int inputType(ImeInputMode mode) {
        return switch (mode) {
            case PASSWORD -> 4;
            case NUMERIC -> 6;
            case EMAIL -> 2;
            default -> 0;
        };
    }

    /// Converts clamped character offsets without splitting a surrogate pair.
    public static ImeEvent preedit(String text, int start, int length) {
        int count = text.codePointCount(0, text.length());
        int from = start < 0 ? count : Math.min(start, count);
        int to = from + Math.clamp(length, 0, count - from);
        return new ImeEvent(ImeEventKind.UPDATE_PREEDIT, text, -1, -1, List.of(),
                text.offsetByCodePoints(0, from), text.offsetByCodePoints(0, to));
    }

    /// Creates a non-preedit event at the current document selection.
    private static ImeEvent event(ImeEventKind kind, String text) {
        return new ImeEvent(kind, text, -1, -1, List.of(), text.length(), text.length());
    }

    /// Consumes text only while an IME client is active.
    boolean dispatch(int type, MemorySegment nativeEvent) {
        @Nullable Consumer<ImeEvent> target = listener;
        if (target == null || options == null) return false;
        String text = Sdl3Layouts.text(nativeEvent);
        if (type == EVENT_TEXT_INPUT) {
            composing = false;
            target.accept(event(ImeEventKind.COMMIT, text));
        } else if (text.isEmpty()) {
            if (composing) {
                composing = false;
                target.accept(event(ImeEventKind.CANCEL, ""));
            }
        } else {
            if (!composing) {
                composing = true;
                target.accept(event(ImeEventKind.START_COMPOSITION, ""));
            }
            long start = Sdl3Layouts.offset(Sdl3Layouts.NATIVE.editing, "start");
            target.accept(preedit(text, nativeEvent.get(JAVA_INT, start), nativeEvent.get(JAVA_INT, start + 4)));
        }
        return true;
    }

    /// Restores an active input context or enables ordinary typing.
    void show() {
        if (options != null) setActive(true, options);
        else if (!managed) surface.sdl.startTextInput(surface.window);
    }

    /// Uses default options for a mode.
    @Override public void setActive(boolean active, ImeInputMode mode) { setActive(active, ImeInputOptions.of(mode)); }

    /// Applies keyboard and correction hints before starting text input.
    @Override public void setActive(boolean active, ImeInputOptions next) {
        surface.checkOpen();
        managed = true;
        var sdl = surface.sdl;
        if (!active) {
            sdl.stopTextInput(surface.window);
            options = null;
            composing = false;
            return;
        }
        int props = sdl.createProperties();
        sdl.check(props != 0);
        try (var a = Arena.ofConfined()) {
            sdl.check(sdl.setNumberProperty(props, a.allocateFrom("SDL.textinput.type"), inputType(next.mode())));
            sdl.check(sdl.setBooleanProperty(props, a.allocateFrom("SDL.textinput.multiline"), next.multiline()));
            sdl.check(sdl.setBooleanProperty(props, a.allocateFrom("SDL.textinput.autocorrect"), next.autocorrect()));
            sdl.check(sdl.setNumberProperty(props, a.allocateFrom("SDL.textinput.capitalization"), next.autocapitalize() ? 1 : 0));
            sdl.check(sdl.startTextInputWithProperties(surface.window, props));
            options = next;
        } finally {
            sdl.destroyProperties(props);
        }
    }

    /// Positions candidate UI relative to the target clause.
    @Override public void updateAnchor(ImeAnchor anchor) {
        surface.checkOpen();
        var caret = anchor.caretLogical();
        var r = anchor.targetClauseLogical().isEmpty() ? caret : anchor.targetClauseLogical();
        try (var a = Arena.ofConfined()) {
            var area = Sdl3Layouts.rect(a, Math.round(r.x()), Math.round(r.y()),
                    Math.max(1, Math.round(r.width())), Math.max(1, Math.round(r.height())));
            surface.sdl.setTextInputArea(surface.window, area, Math.round(caret.x() - r.x()));
        }
    }

    /// Restarts active native input to discard any pending composition.
    @Override public void cancelComposition() {
        surface.checkOpen();
        composing = false;
        if (options != null) {
            surface.sdl.stopTextInput(surface.window);
            setActive(true, options);
        }
        if (listener != null) listener.accept(event(ImeEventKind.CANCEL, ""));
    }

    /// Changes the active client.
    @Override public void setListener(@Nullable Consumer<ImeEvent> listener) { this.listener = listener; }
}
