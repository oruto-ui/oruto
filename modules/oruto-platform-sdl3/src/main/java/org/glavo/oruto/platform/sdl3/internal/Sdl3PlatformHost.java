package org.glavo.oruto.platform.sdl3.internal;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.tray.TrayIconImage;
import org.jetbrains.annotations.Unmodifiable;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.sdl3.internal.Sdl3Constants.*;

/// Owns SDL video state and all resources associated with the event thread.
@NotNullByDefault
public final class Sdl3PlatformHost implements PlatformHost {
    /// SDL video is process-global.
    private static final AtomicBoolean ACTIVE_HOST = new AtomicBoolean();
    /// Open native library.
    final Sdl3Bindings sdl;
    /// Main thread event pump.
    final Sdl3EventLoop loop;
    /// Host options.
    final @Unmodifiable Map<String, String> options;
    /// Live surfaces by SDL window ID.
    final Map<Integer, Sdl3Surface> windows = new LinkedHashMap<>();
    /// Lazily created native cursors.
    private final Map<CursorShape, MemorySegment> cursors = new EnumMap<>(CursorShape.class);
    /// Guards idempotent shutdown.
    private boolean closed;

    /// Delays probing until the provider passes environment checks.
    @NotNullByDefault
    private static final class Probe {
        /// Cached library compatibility.
        static final boolean AVAILABLE = probe();

        /// Resolves symbols without starting video.
        private static boolean probe() {
            try (var library = Sdl3Bindings.open(null)) {
                return library.getVersion() >= 3_000_000;
            } catch (RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    }

    /// Whether the default library exports the required API.
    public static boolean available() { return Probe.AVAILABLE; }

    /// Acquires process-wide ownership before initializing video.
    public Sdl3PlatformHost(@Unmodifiable Map<String, String> options) {
        this.options = Map.copyOf(options);
        if (Thread.currentThread().isVirtual()) throw new IllegalStateException("SDL requires a platform thread");
        if (!ACTIVE_HOST.compareAndSet(false, true)) throw new IllegalStateException("SDL host already active");
        try {
            sdl = Sdl3Bindings.open(options.get("sdl3.libraryPath"));
            try {
                @Nullable String driver = options.get("sdl3.videoDriver");
                if (driver != null) {
                    try (var arena = Arena.ofConfined()) {
                        sdl.check(sdl.setHint(arena.allocateFrom("SDL_VIDEO_DRIVER"), arena.allocateFrom(driver)));
                    }
                }
                sdl.check(sdl.init(INIT_VIDEO | INIT_EVENTS));
                loop = new Sdl3EventLoop(this);
            } catch (Throwable error) {
                sdl.quit();
                sdl.close();
                throw error;
            }
        } catch (Throwable error) {
            ACTIVE_HOST.set(false);
            throw error;
        }
    }

    /// Backend identifier.
    @Override public String name() { return "sdl3"; }

    /// Shared event loop.
    @Override public HostEventLoop eventLoop() { return loop; }

    /// Clock shared with alarms.
    @Override public long nanoTime() { return System.nanoTime(); }

    /// Creates a hidden top-level window.
    @Override public WindowSurface createWindow(WindowDescriptor descriptor) {
        loop.checkThread();
        if (closed) throw new IllegalStateException("SDL host closed");
        return new Sdl3WindowSurface(this, descriptor);
    }

    /// Routes events while SDL-owned strings are still valid.
    void dispatchEvent(MemorySegment event) {
        int type = event.get(JAVA_INT, 0);
        if (type == EVENT_QUIT) {
            for (var surface : List.copyOf(windows.values())) {
                if (surface instanceof WindowSurface) surface.dispatch(EVENT_WINDOW_CLOSE_REQUESTED, event, nanoTime());
            }
            return;
        }
        int id = event.get(JAVA_INT, type >= EVENT_FINGER_DOWN && type <= EVENT_FINGER_CANCELED ? 52 : 16);
        @Nullable Sdl3Surface surface = windows.get(id);
        if (surface == null) return;
        long stamp = event.get(JAVA_LONG, 8);
        long time = nanoTime() - (stamp == 0 ? 0 : sdl.getTicksNS() - stamp);
        surface.dispatch(type, event, time);
    }

    /// Borrows an RGBA icon for the duration of the consumer.
    void withIcon(TrayIconImage image, Consumer<MemorySegment> consumer) {
        try (var arena = Arena.ofConfined()) {
            var icon = sdl.require(sdl.createSurfaceFrom(image.width(), image.height(), PIXELFORMAT_RGBA32,
                    arena.allocateFrom(JAVA_BYTE, image.rgba8Pixels()), image.width() * 4));
            try { consumer.accept(icon); }
            finally { sdl.destroySurface(icon); }
        }
    }

    /// Applies the cursor of the window under the pointer.
    void cursor(CursorShape shape) {
        if (shape == CursorShape.NONE) {
            sdl.hideCursor();
            return;
        }
        sdl.showCursor();
        var cursor = cursors.computeIfAbsent(shape, key -> sdl.createSystemCursor(switch (key) {
            case POINTER, GRAB -> SYSTEM_CURSOR_POINTER;
            case TEXT -> SYSTEM_CURSOR_TEXT;
            case MOVE, GRABBING -> SYSTEM_CURSOR_MOVE;
            case CROSSHAIR -> SYSTEM_CURSOR_CROSSHAIR;
            case NOT_ALLOWED -> SYSTEM_CURSOR_NOT_ALLOWED;
            case PROGRESS -> SYSTEM_CURSOR_PROGRESS;
            case WAIT -> SYSTEM_CURSOR_WAIT;
            case RESIZE_EW -> SYSTEM_CURSOR_EW_RESIZE;
            case RESIZE_NS -> SYSTEM_CURSOR_NS_RESIZE;
            case RESIZE_NESW -> SYSTEM_CURSOR_NESW_RESIZE;
            case RESIZE_NWSE -> SYSTEM_CURSOR_NWSE_RESIZE;
            default -> SYSTEM_CURSOR_DEFAULT;
        }));
        sdl.setCursor(cursor.address() == 0 ? sdl.getDefaultCursor() : cursor);
    }

    /// Releases windows and callbacks before unloading SDL.
    @Override public void close() {
        loop.checkThread();
        if (closed) return;
        closed = true;
        try (sdl) {
            try {
                loop.close();
                List.copyOf(windows.values()).reversed().forEach(Sdl3Surface::close);
                for (var cursor : cursors.values()) if (cursor.address() != 0) sdl.destroyCursor(cursor);
            } finally {
                sdl.quit();
            }
        } finally {
            ACTIVE_HOST.set(false);
        }
    }
}
