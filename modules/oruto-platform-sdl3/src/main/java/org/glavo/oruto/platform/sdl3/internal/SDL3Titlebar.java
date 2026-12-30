package org.glavo.oruto.platform.sdl3.internal;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.invoke.MethodHandles;
import java.util.function.BiFunction;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.sdl3.internal.SDL3Constants.*;

/// Native hit testing for client-drawn titlebars.
@NotNullByDefault
public final class SDL3Titlebar implements TitlebarCapability {
    /// Parent window.
    private final SDL3WindowSurface surface;
    /// Client hit testing function.
    private @Nullable BiFunction<Float, Float, NonClientHitRegion> handler;
    /// Current native decoration policy.
    private TitlebarMode mode = TitlebarMode.SYSTEM;
    /// Callback valid until the host finishes destroying windows.
    private MemorySegment callback = NULL;

    /// Defers stub creation until a custom caption is requested.
    SDL3Titlebar(SDL3WindowSurface surface) { this.surface = surface; }

    /// SDL_HitTestResult values in clockwise order starting at the top left.
    public static int result(NonClientHitRegion region) {
        return switch (region) {
            case DRAG_AREA -> 1;
            case RESIZE_TOP_LEFT -> 2;
            case RESIZE_TOP -> 3;
            case RESIZE_TOP_RIGHT -> 4;
            case RESIZE_RIGHT -> 5;
            case RESIZE_BOTTOM_RIGHT -> 6;
            case RESIZE_BOTTOM -> 7;
            case RESIZE_BOTTOM_LEFT -> 8;
            case RESIZE_LEFT -> 9;
            default -> 0;
        };
    }

    /// Returns ordinary client handling on any callback failure.
    private int hit(MemorySegment window, MemorySegment location, MemorySegment data) {
        try {
            var point = location.reinterpret(8);
            int x = point.get(JAVA_INT, 0), y = point.get(JAVA_INT, 4);
            var region = handler == null ? NonClientHitRegion.CLIENT : handler.apply((float) x, (float) y);
            if (region != NonClientHitRegion.CLIENT) return result(region);
            long flags = surface.sdl.getWindowFlags(window);
            if ((flags & (WINDOW_RESIZABLE | WINDOW_MAXIMIZED | WINDOW_FULLSCREEN)) != WINDOW_RESIZABLE) return 0;
            var size = surface.metrics().logicalSize();
            boolean left = x < 4, right = x >= size.width() - 4;
            if (y < 4) return left ? 2 : right ? 4 : 3;
            if (y >= size.height() - 4) return left ? 8 : right ? 6 : 7;
            return left ? 9 : right ? 5 : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /// Creates a single reusable callback for this window.
    private MemorySegment stub() {
        if (callback.address() == 0) {
            var type = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS);
            try {
                var method = MethodHandles.lookup().findVirtual(SDL3Titlebar.class, "hit", type.toMethodType());
                callback = Linker.nativeLinker().upcallStub(method.bindTo(this), type, surface.callbacks);
            } catch (ReflectiveOperationException ex) {
                throw new AssertionError(ex);
            }
        }
        return callback;
    }

    /// Leaves native decorations intact if hit testing is unavailable.
    @Override public void setTitlebarMode(TitlebarMode next) {
        surface.checkOpen();
        var sdl = surface.sdl;
        if (next == TitlebarMode.SYSTEM) {
            detach();
            sdl.setWindowBordered(surface.window, true);
        } else {
            if (!sdl.setWindowHitTest(surface.window, stub(), NULL)) return;
            if (!sdl.setWindowBordered(surface.window, false)) {
                detach();
                return;
            }
        }
        mode = next;
    }

    /// Unregisters before destroying the native window.
    void detach() {
        if (callback.address() != 0) surface.sdl.setWindowHitTest(surface.window, NULL, NULL);
    }

    /// Returns the active mode.
    @Override public TitlebarMode titlebarMode() { return mode; }

    /// Registers logical hit testing.
    @Override public void setHitTestHandler(@Nullable BiFunction<Float, Float, NonClientHitRegion> handler) {
        this.handler = handler;
    }

    /// Delegates caption controls to SDL or requests a cancellable close.
    @Override public void activateCaptionButton(NonClientHitRegion button) {
        surface.checkOpen();
        var sdl = surface.sdl;
        var window = surface.window;
        switch (button) {
            case MINIMIZE_BUTTON -> sdl.minimizeWindow(window);
            case MAXIMIZE_BUTTON -> {
                if ((sdl.getWindowFlags(window) & WINDOW_MAXIMIZED) != 0) sdl.restoreWindow(window);
                else sdl.maximizeWindow(window);
            }
            case CLOSE_BUTTON -> surface.host.loop.post(() ->
                    surface.dispatch(EVENT_WINDOW_CLOSE_REQUESTED, NULL, surface.host.nanoTime()));
            default -> {}
        }
    }

    /// No native controls occupy client space.
    @Override public Rect captionControlsInset() { return Rect.EMPTY; }
}
