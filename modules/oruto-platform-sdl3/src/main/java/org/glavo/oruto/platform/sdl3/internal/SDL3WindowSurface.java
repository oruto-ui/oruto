package org.glavo.oruto.platform.sdl3.internal;

import java.util.List;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.tray.TrayIconImage;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.sdl3.internal.SDL3Constants.*;

/// An SDL top-level window with logical desktop placement.
@NotNullByDefault
final class SDL3WindowSurface extends SDL3Surface implements WindowSurface, WindowPlacementCapability,
        WindowModalityCapability {
    /// Authoritative input gating lives in WindowManager.
    @Override public void setNativeInputBlocked(boolean blocked) {}

    /// Flashes this blocking modal window for user attention.
    @Override public void requestAttention() {
        checkOpen();
        flash(AttentionUrgency.INFORMATIONAL);
    }
    /// Hit-test stubs outlive native window teardown.
    final Arena callbacks = Arena.ofShared();
    /// Client caption actions.
    private final SDL3Titlebar titlebar = new SDL3Titlebar(this);
    /// Pending external transfer.
    private final SDL3DropTarget drop = new SDL3DropTarget();

    /// Routes external drops to the top-level target.
    @Override void dispatch(int type, MemorySegment event, long time) {
        switch (type) {
            case EVENT_WINDOW_FOCUS_LOST -> lock(false);
            case EVENT_WINDOW_MINIMIZED, EVENT_WINDOW_MAXIMIZED, EVENT_WINDOW_RESTORED,
                    EVENT_WINDOW_ENTER_FULLSCREEN, EVENT_WINDOW_LEAVE_FULLSCREEN ->
                    states.update(SDL3WindowPolicy.state(sdl.getWindowFlags(window)));
            case EVENT_KEY_DOWN -> {
                if (event.get(JAVA_INT, 24) == 41) lock(false);
            }
        }
        if (type >= EVENT_DROP_FILE && type <= EVENT_DROP_POSITION) {
            drop.dispatch(type, event, SDL3InputMapper.modifiers(sdl.getModState()));
        } else {
            super.dispatch(type, event, time);
        }
    }

    /// Creates the native window hidden.
    SDL3WindowSurface(SDL3PlatformHost host, WindowDescriptor descriptor) {
        super(host, create(host.sdl, descriptor, descriptor.role() == WindowRole.UTILITY));
        if (descriptor.ownerSurface() instanceof SDL3WindowSurface owner) {
            sdl.setWindowParent(window, owner.window);
        }
        if (descriptor.modality() != WindowModality.NONE) {
            sdl.setWindowModal(window, true);
        }
    }

    /// Creates a top-level or fallback utility window from properties.
    static MemorySegment create(SDL3Bindings sdl, WindowDescriptor descriptor, boolean utility) {
        int props = sdl.createProperties();
        sdl.check(props != 0);
        try (var a = Arena.ofConfined()) {
            String key = "SDL.window.create.";
            var size = descriptor.initialLogicalSize();
            int x, y;
            if (descriptor.initialPlacement() instanceof WindowInitialPlacement.Explicit at) {
                x = Math.round(at.logicalOrigin().x());
                y = Math.round(at.logicalOrigin().y());
            } else {
                var standard = (WindowInitialPlacement.Standard) descriptor.initialPlacement();
                x = y = switch (standard.kind()) {
                    case SYSTEM_DEFAULT -> undefined(0);
                    case CENTER_PRIMARY -> centered(sdl.getPrimaryDisplay());
                    case CENTER_CURSOR_DISPLAY -> {
                        var mouse = a.allocate(SDL3Layouts.NATIVE.point);
                        sdl.getGlobalMouseState(mouse, mouse.asSlice(4));
                        mouse.set(JAVA_INT, 0, Math.round(mouse.get(JAVA_FLOAT, 0)));
                        mouse.set(JAVA_INT, 4, Math.round(mouse.get(JAVA_FLOAT, 4)));
                        int display = sdl.getDisplayForPoint(mouse);
                        yield centered(display == 0 ? sdl.getPrimaryDisplay() : display);
                    }
                };
            }
            sdl.check(sdl.setStringProperty(props, a.allocateFrom(key + "title"), a.allocateFrom(descriptor.title())));
            sdl.check(sdl.setNumberProperty(props, a.allocateFrom(key + "width"), Math.max(1, Math.round(size.width()))));
            sdl.check(sdl.setNumberProperty(props, a.allocateFrom(key + "height"), Math.max(1, Math.round(size.height()))));
            sdl.check(sdl.setNumberProperty(props, a.allocateFrom(key + "x"), x));
            sdl.check(sdl.setNumberProperty(props, a.allocateFrom(key + "y"), y));
            sdl.check(sdl.setBooleanProperty(props, a.allocateFrom(key + "resizable"), descriptor.resizable()));
            sdl.check(sdl.setBooleanProperty(props, a.allocateFrom(key + "borderless"), !descriptor.decorated()));
            sdl.check(sdl.setBooleanProperty(props, a.allocateFrom(key + "hidden"), true));
            sdl.check(sdl.setBooleanProperty(props, a.allocateFrom(key + "high_pixel_density"), true));
            if (utility) sdl.check(sdl.setBooleanProperty(props, a.allocateFrom(key + "utility"), true));
            return sdl.createWindowWithProperties(props);
        } finally {
            sdl.destroyProperties(props);
        }
    }

    /// Changes the native window title.
    @Override public void setTitle(String title) {
        checkOpen();
        try (var a = Arena.ofConfined()) { sdl.check(sdl.setWindowTitle(window, a.allocateFrom(title))); }
    }

    /// Copies a window icon into SDL.
    @Override public void setWindowIcon(TrayIconImage image) {
        checkOpen();
        host.withIcon(image, icon -> sdl.setWindowIcon(window, icon));
    }

    /// Shows or hides the window.
    @Override public void setVisible(boolean show) { visible(show); }

    /// Opens a popup with parent-relative coordinates.
    @Override public PopupSurface createPopup(PopupAnchor anchor, Size size) {
        checkOpen();
        return SDL3PopupSurface.open(this, anchor, size);
    }

    /// Queries the client rectangle in screen coordinates.
    @Override public Rect screenBounds() {
        checkOpen();
        try (var a = Arena.ofConfined()) {
            var r = a.allocate(SDL3Layouts.NATIVE.rect);
            sdl.check(sdl.getWindowPosition(window, r, r.asSlice(4)));
            sdl.check(sdl.getWindowSize(window, r.asSlice(8), r.asSlice(12)));
            return new Rect(r.get(JAVA_INT, 0), r.get(JAVA_INT, 4), r.get(JAVA_INT, 8), r.get(JAVA_INT, 12));
        }
    }

    /// Requests new screen bounds.
    @Override public void setScreenBounds(Rect bounds) {
        checkOpen();
        sdl.check(sdl.setWindowPosition(window, Math.round(bounds.x()), Math.round(bounds.y())));
        sdl.check(sdl.setWindowSize(window, Math.max(1, Math.round(bounds.width())), Math.max(1, Math.round(bounds.height()))));
    }

    /// Adds desktop placement to the common surface services.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == PointerLockCapability.class) return type.cast(pointer);
        if (type == WindowStateCapability.class) return type.cast(states);
        if (type == TitlebarCapability.class) return type.cast(titlebar);
        if (type == DropTargetCapability.class) return type.cast(drop);
        if (type == WindowPlacementCapability.class) return type.cast(this);
        if (type == WindowModalityCapability.class) return type.cast(this);
        return super.queryCapability(type);
    }

    /// Closes owned popups before SDL can destroy their windows.
    @Override public void close() {
        host.loop.checkThread();
        if (lifecycleState() == SurfaceLifecycleState.CLOSED) return;
        for (var surface : List.copyOf(host.windows.values())) {
            if (surface instanceof SDL3PopupSurface popup && popup.parent == this) popup.close();
        }
        lock(false);
        titlebar.detach();
        try { super.close(); }
        finally { callbacks.close(); }
    }

    /// State confirmed by SDL flags and window events.
    private final WindowStateTracker states = new WindowStateTracker(this::request, this::limits, this::flash);
    /// Window-local relative motion.
    private final PointerLockTracker pointer = new PointerLockTracker(this::lock);

    /// Switches fullscreen independently from restored, minimized and maximized flags.
    private void request(WindowState target) {
        checkOpen();
        boolean full = (sdl.getWindowFlags(window) & WINDOW_FULLSCREEN) != 0;
        if (full != (target == WindowState.FULLSCREEN)) sdl.setWindowFullscreen(window, !full);
        switch (target) {
            case NORMAL -> sdl.restoreWindow(window);
            case MINIMIZED -> sdl.minimizeWindow(window);
            case MAXIMIZED -> sdl.maximizeWindow(window);
            case FULLSCREEN -> {}
        }
        states.update(SDL3WindowPolicy.state(sdl.getWindowFlags(window)));
    }

    /// Clears stale upper bounds before applying a new minimum.
    private void limits(WindowSizeConstraints bounds) {
        checkOpen();
        var low = bounds.minimum();
        var high = bounds.maximum();
        sdl.setWindowMaximumSize(window, 0, 0);
        sdl.setWindowMinimumSize(window, Math.round(low.width()), Math.round(low.height()));
        sdl.setWindowMaximumSize(window, Math.round(high.width()), Math.round(high.height()));
    }

    /// Requests or cancels platform attention.
    private void flash(@Nullable AttentionUrgency urgency) {
        checkOpen();
        sdl.flashWindow(window, SDL3WindowPolicy.flash(urgency));
    }

    /// Only the focused window may enter relative mode.
    private boolean lock(boolean locked) {
        checkOpen();
        if (locked && (sdl.getWindowFlags(window) & 0x200L) == 0) return false;
        if (locked == pointer.isPointerLocked()) return true;
        sdl.setWindowRelativeMouseMode(window, locked);
        boolean actual = sdl.getWindowRelativeMouseMode(window);
        pointer.update(actual);
        return locked == actual;
    }
}
