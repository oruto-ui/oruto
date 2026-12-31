package org.glavo.oruto.platform.sdl3.internal;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.controller.ControllerCapability;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.tray.TrayCapability;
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
import static org.glavo.oruto.platform.sdl3.internal.SDL3Constants.*;

/// Owns SDL video state and all resources associated with the event thread.
@NotNullByDefault
public final class SDL3PlatformHost implements PlatformHost {
    /// SDL video is process-global.
    private static final AtomicBoolean ACTIVE_HOST = new AtomicBoolean();
    /// Open native library.
    final SDL3Bindings sdl;
    /// Main thread event pump.
    final SDL3EventLoop loop;
    /// Host options.
    final @Unmodifiable Map<String, String> options;
    /// Live surfaces by SDL window ID.
    final Map<Integer, SDL3Surface> windows = new LinkedHashMap<>();
    /// Lazily created native cursors.
    private final Map<CursorShape, MemorySegment> cursors = new EnumMap<>(CursorShape.class);
    /// SDL-owned callbacks live through SDL_Quit.
    final Arena callbacks;
    /// Clipboard ownership and external changes.
    private final SDL3Clipboard clipboard;
    /// Native file selections.
    private final SDL3FileDialogs dialogs;
    /// System tray resources.
    private final SDL3Tray tray;
    /// Display queries.
    private final SDL3Displays displays;
    /// Native appearance.
    private final SDL3Appearance appearance;
    /// Power snapshots.
    private final SDL3Power power;
    /// External URL handlers.
    private final SDL3DesktopLaunch launch;
    /// Lazily initialized gamepads.
    private final SDL3Controllers controllers;
    /// Requests posted but not yet serviced.
    private final Set<CompletableFuture<?>> posted = ConcurrentHashMap.newKeySet();
    /// Guards idempotent shutdown.
    private volatile boolean closed;

    /// Delays probing until the provider passes environment checks.
    @NotNullByDefault
    private static final class Probe {
        /// Cached library compatibility.
        static final boolean AVAILABLE = probe();

        /// Resolves symbols without starting video.
        private static boolean probe() {
            try (var library = SDL3Bindings.open(null)) {
                return library.getVersion() >= 3_000_000;
            } catch (RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    }

    /// Whether the default library exports the required API.
    public static boolean available() { return Probe.AVAILABLE; }

    /// Acquires process-wide ownership before initializing video.
    public SDL3PlatformHost(@Unmodifiable Map<String, String> options) {
        this.options = Map.copyOf(options);
        if (Thread.currentThread().isVirtual()) throw new IllegalStateException("SDL requires a platform thread");
        if (!ACTIVE_HOST.compareAndSet(false, true)) throw new IllegalStateException("SDL host already active");
        try {
            sdl = SDL3Bindings.open(options.get("sdl3.libraryPath"));
            callbacks = Arena.ofShared();
            try {
                @Nullable String driver = options.get("sdl3.videoDriver");
                if (driver != null) {
                    try (var arena = Arena.ofConfined()) {
                        var key = arena.allocateFrom("SDL_VIDEO_DRIVER");
                        var value = arena.allocateFrom(driver);
                        if (!sdl.setHint(key, value)) sdl.check(sdl.setHintWithPriority(key, value, 2));
                    }
                }
                sdl.check(sdl.init(INIT_VIDEO | INIT_EVENTS));
                boolean enabled = sdl.screenSaverEnabled();
                loop = new SDL3EventLoop(this);
                wakeLocks = new WakeLockTracker(loop, (display, system) -> {
                    if (enabled) {
                        if (system) sdl.disableScreenSaver();
                        else sdl.enableScreenSaver();
                    }
                });
                try {
                    clipboard = new SDL3Clipboard(this);
                    dialogs = new SDL3FileDialogs(this);
                    tray = new SDL3Tray(this);
                    displays = new SDL3Displays(this);
                    appearance = new SDL3Appearance(this);
                    power = new SDL3Power(this);
                    launch = new SDL3DesktopLaunch(this);
                    controllers = new SDL3Controllers(this);
                } catch (Throwable failure) {
                    loop.close();
                    throw failure;
                }
            } catch (Throwable error) {
                sdl.quit();
                callbacks.close();
                sdl.close();
                throw error;
            }
        } catch (Throwable error) {
            ACTIVE_HOST.set(false);
            throw error;
        }
    }

    /// Rejects video calls after teardown or from worker threads.
    void checkOpen() {
        loop.checkThread();
        if (closed) throw new IllegalStateException("SDL host closed");
    }

    /// Completes asynchronous host queries on the video thread.
    <T> CompletableFuture<T> submit(Supplier<T> operation) {
        var future = new CompletableFuture<T>();
        posted.add(future);
        Runnable run = () -> {
            if (!posted.remove(future)) return;
            try {
                checkOpen();
                future.complete(operation.get());
            } catch (Throwable failure) {
                future.completeExceptionally(failure);
            }
        };
        if (closed || loop.isPlatformThread()) run.run();
        else loop.post(run);
        return future;
    }

    /// Immutable host-OS platform behavior capability.
    private static final PlatformBehaviorCapability BEHAVIOR = new PlatformBehaviorCapability() {
        @Override public PlatformBehavior currentBehavior() { return PlatformBehavior.current(); }
        @Override public void setListener(@Nullable java.util.function.Consumer<PlatformBehavior> listener) {}
    };

    /// Returns host-scoped desktop capabilities.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == PlatformBehaviorCapability.class) return type.cast(BEHAVIOR);
        if (type == WakeLockCapability.class) return type.cast(wakeLocks);
        if (type == ClipboardCapability.class) return type.cast(clipboard);
        if (type == FileDialogCapability.class) return type.cast(dialogs);
        if (type == TrayCapability.class) return type.cast(tray);
        if (type == DisplayTopologyCapability.class) return type.cast(displays);
        if (type == SystemAppearanceCapability.class) return type.cast(appearance);
        if (type == SystemPowerCapability.class) return type.cast(power);
        if (type == DesktopLaunchCapability.class) return type.cast(launch);
        if (type == ControllerCapability.class) return type.cast(controllers);
        return null;
    }

    /// Returns the driver actually selected by SDL.
    public String videoDriver() {
        checkOpen();
        return SDL3Bindings.string(sdl.getCurrentVideoDriver());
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
        return new SDL3WindowSurface(this, descriptor);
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
        if (type == EVENT_SYSTEM_THEME_CHANGED) {
            appearance.changed();
            return;
        }
        if (type == EVENT_CLIPBOARD_UPDATE) {
            clipboard.changed();
            return;
        }
        if ((type >= EVENT_DISPLAY_FIRST && type <= EVENT_DISPLAY_LAST) || type == EVENT_WINDOW_HDR_STATE_CHANGED) {
            displays.changed();
            return;
        }
        if (type == EVENT_WINDOW_FOCUS_GAINED) power.refresh();
        if (closed) return;
        long stamp = event.get(JAVA_LONG, 8);
        long time = nanoTime() - (stamp == 0 ? 0 : sdl.getTicksNS() - stamp);
        if (type >= EVENT_GAMEPAD_AXIS_MOTION && type <= EVENT_GAMEPAD_REMOVED) {
            controllers.dispatch(type, event, time);
            return;
        }
        int id = event.get(JAVA_INT, type >= EVENT_FINGER_DOWN && type <= EVENT_FINGER_CANCELED ? 52 : 16);
        @Nullable SDL3Surface surface = windows.get(id);
        if (surface == null) return;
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
                wakeLocks.releaseAll();
                dialogs.close();
                for (var future : posted) future.cancel(false);
                posted.clear();
                controllers.close();
                tray.close();
                clipboard.close();
                loop.close();
                List.copyOf(windows.values()).reversed().forEach(SDL3Surface::close);
                for (var cursor : cursors.values()) if (cursor.address() != 0) sdl.destroyCursor(cursor);
            } finally {
                sdl.quit();
                clipboard.dispose();
                callbacks.close();
            }
        } finally {
            ACTIVE_HOST.set(false);
        }
    }

    /// SDL exposes one screen saver switch for both inhibition levels.
    private final WakeLockTracker wakeLocks;
}
