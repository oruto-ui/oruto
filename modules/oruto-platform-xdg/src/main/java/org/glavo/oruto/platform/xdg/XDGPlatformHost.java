package org.glavo.oruto.platform.xdg;

import org.glavo.oruto.platform.xdg.internal.dbus.DBusValue;
import org.glavo.oruto.platform.xdg.internal.XDGControllers;
import org.glavo.oruto.platform.xdg.internal.XDGPower;
import org.glavo.oruto.platform.xdg.internal.portal.PortalDesktopLaunch;
import org.glavo.oruto.platform.xdg.internal.*;
import org.glavo.oruto.platform.xdg.internal.wayland.WaylandHost;
import org.glavo.oruto.platform.xdg.internal.xcb.XCBHost;
import org.glavo.oruto.platform.xdg.internal.dbus.DBusConnection;
import org.glavo.oruto.platform.xdg.internal.portal.PortalAppearance;
import org.glavo.oruto.platform.xdg.internal.portal.PortalFileDialog;
import org.glavo.oruto.platform.xdg.internal.portal.PortalInteractionHints;
import org.glavo.oruto.platform.xdg.internal.portal.XDGPlatformBehavior;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import java.io.IOException;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.WindowSurface;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Platform-thread owner of one native XDG display connection.
@NotNullByDefault
public final class XDGPlatformHost implements PlatformHost {
    /// Descriptor-driven controller service.
    private final XDGControllers controllers;

    /// Optional status notifier exports.
    private @Nullable StatusNotifierTray tray;
    /// Optional portal sessions.
    private @Nullable org.glavo.oruto.platform.xdg.internal.portal.PortalGlobalShortcuts shortcuts;
    /// Shared queue and file descriptor monitor.
    private final XDGEventLoop loop;
    /// Selected native transport.
    private final XDGDisplay display;
    /// Screen snapshots for the selected transport.
    private final org.glavo.oruto.spi.capture.ScreenCaptureCapability capture;
    /// Optional desktop session shared by the portal clients.
    private final @Nullable DBusConnection bus;
    /// User preference subscription.
    private final PortalAppearance appearance;
    /// User interaction-hints subscription.
    private final PortalInteractionHints interactionHints;
    /// Desktop interaction behavior conventions (GNOME vs. KDE).
    private final XDGPlatformBehavior platformBehavior;
    /// Desktop shell actions.
    private final PortalDesktopLaunch desktop;
    /// Event-driven power snapshots.
    private final XDGPower power;
    /// Asynchronous file chooser.
    private final PortalFileDialog dialogs;
    /// Handle-based storage capability backed by XDG portals and user-dirs.
    private final XDGStorage storage;
    /// Cold-start buffered activation queue for foreground/background and single-instance URI handoff.
    private final AppActivationQueue activation = new AppActivationQueue();
    /// Last published foreground/background state for deduplication.
    private @Nullable Boolean lastForeground;
    /// Guards repeated closure.
    private boolean closed;

    /// Prefers Wayland, then X11.
    public XDGPlatformHost() { this(XDGDisplayBackend.AUTO); }

    /// Explicit protocols never fall back to a different window system.
    public XDGPlatformHost(XDGDisplayBackend backend) {
        Objects.requireNonNull(backend);
        if (!new XDGPlatformHostProvider().isAvailable()) {
            throw new UnsupportedOperationException("Requires 64-bit XDG and WAYLAND_DISPLAY or DISPLAY");
        }
        loop = new XDGEventLoop();
        @Nullable XDGDisplay connected = null;
        @Nullable DBusConnection sessionBus = null;
        @Nullable XDGControllers createdControllers = null;
        @Nullable XDGPower createdPower = null;
        try {
            connected = connect(backend);
            loop.attach(connected);
            sessionBus = session();
            display = connected;
            bus = sessionBus;
            wake = new WakeLockTracker(loop, (_, system) -> inhibit(system));
            desktop = new PortalDesktopLaunch(sessionBus);
            controllers = createdControllers = new XDGControllers(loop);
            power = createdPower = new XDGPower(loop::post);
            appearance = new PortalAppearance(sessionBus, loop::post);
            interactionHints = new PortalInteractionHints(sessionBus, loop::post);
            platformBehavior = new XDGPlatformBehavior(sessionBus, loop::post, System.getenv("XDG_CURRENT_DESKTOP"));
            if (connected instanceof WaylandHost wl) {
                wl.setKeyboardRepeatListener(interactionHints::updateKeyboardRepeat);
            }
            dialogs = new PortalFileDialog(sessionBus);
            storage = new XDGStorage(dialogs);
            capture = connected instanceof WaylandHost ?
                    new org.glavo.oruto.platform.xdg.internal.portal.PortalScreenshot(sessionBus, connected.topology()) :
                    new org.glavo.oruto.platform.xdg.internal.xcb.XCBScreenCapture(connected.topology());
        } catch (RuntimeException | Error failure) {
            if (createdPower != null) {
                try { createdPower.setListener(null); } catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
            }
            if (createdControllers != null) {
                try { createdControllers.close(); } catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
            }
            if (connected != null) {
                try { connected.close(); } catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
            }
            if (sessionBus != null) {
                try { sessionBus.close(); } catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
            }
            loop.close();
            throw failure;
        }
    }

    /// Minimal desktops need neither a session bus nor a portal service.
    private static @Nullable DBusConnection session() {
        @Nullable String address = System.getenv("DBUS_SESSION_BUS_ADDRESS");
        if (address == null || address.isBlank()) return null;
        try {
            return DBusConnection.connect(address);
        } catch (IOException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    /// Preserves both startup failures when a dual session is unavailable.
    private XDGDisplay connect(XDGDisplayBackend backend) {
        if (backend == XDGDisplayBackend.X11) return new XCBHost(loop);
        if (backend == XDGDisplayBackend.WAYLAND) return new WaylandHost(loop);
        if (System.getenv().getOrDefault("WAYLAND_DISPLAY", "").isBlank()) return new XCBHost(loop);
        try {
            return new WaylandHost(loop);
        } catch (RuntimeException | LinkageError wayland) {
            if (System.getenv().getOrDefault("DISPLAY", "").isBlank()) throw wayland;
            try {
                return new XCBHost(loop);
            } catch (RuntimeException | LinkageError x11) {
                x11.addSuppressed(wayland);
                throw x11;
            }
        }
    }

    /// The connected protocol, never AUTO.
    public XDGDisplayBackend activeBackend() {
        return display instanceof WaylandHost ? XDGDisplayBackend.WAYLAND : XDGDisplayBackend.X11;
    }

    /// Includes the selected window system.
    @Override public String name() { return display instanceof WaylandHost ? "xdg-wayland" : "xdg-x11"; }
    /// Monotonic clock.
    @Override public long nanoTime() { return System.nanoTime(); }
    /// Platform loop.
    @Override public HostEventLoop eventLoop() { return loop; }
    /// Creates a hidden window on the platform thread.
    @Override public WindowSurface createWindow(WindowDescriptor descriptor) {
        loop.check();
        if (closed) throw new IllegalStateException("Display closed");
        return display.createWindow(descriptor);
    }

    /// Replaces the observer for failures caught at the callback boundary.
    public void setUncaughtUpcallHandler(@Nullable Consumer<Throwable> handler) {
        loop.check();
        loop.handler(handler);
    }

    /// Exposes protocol clipboard services and shared desktop portals.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == WakeLockCapability.class) return type.cast(wake);
        if (type == AppActivationCapability.class) return type.cast(activation);
        if (closed) return null;
        if (type == org.glavo.oruto.spi.tray.TrayCapability.class && bus!=null) {
            if (tray==null) tray=new StatusNotifierTray(bus,loop::post);
            return type.cast(tray);
        }
        if (type == org.glavo.oruto.spi.shortcut.GlobalShortcutCapability.class) {
            @Nullable var x11 = display instanceof XCBHost xcb ? xcb : null;
            if (bus==null || bus.disconnected().isDone()) return type.cast(x11);
            if (shortcuts==null) shortcuts=new org.glavo.oruto.platform.xdg.internal.portal.PortalGlobalShortcuts(bus,loop::post,x11);
            return type.cast(shortcuts);
        }
        if (type == org.glavo.oruto.spi.host.DisplayTopologyCapability.class) return type.cast(display.topology());
        if (type == org.glavo.oruto.spi.capture.ScreenCaptureCapability.class) return type.cast(capture);
        if (type == org.glavo.oruto.spi.host.DesktopLaunchCapability.class) return type.cast(desktop);
        if (type == org.glavo.oruto.spi.controller.ControllerCapability.class) return type.cast(controllers);
        if (type == org.glavo.oruto.spi.host.SystemPowerCapability.class) return type.cast(power);
        if (type == FileDialogCapability.class) return type.cast(dialogs);
        if (type == org.glavo.oruto.spi.storage.StorageCapability.class) return type.cast(storage);
        if (type == SystemAppearanceCapability.class) return type.cast(appearance);
        if (type == InteractionHintsCapability.class) return type.cast(interactionHints);
        if (type == PlatformBehaviorCapability.class) return type.cast(platformBehavior);
        if (type == org.glavo.oruto.spi.clipboard.PrimarySelectionCapability.class) {
            if (display instanceof org.glavo.oruto.platform.xdg.internal.xcb.XCBHost xcb) {
                return type.cast(xcb.primarySelection());
            }
            if (display instanceof org.glavo.oruto.platform.xdg.internal.wayland.WaylandHost wl) {
                return type.cast(wl.primarySelection());
            }
            return null;
        }
        return type == ClipboardCapability.class ? type.cast(display) : null;
    }

    /// Emits an XDG activation, deep-link, Open-With, or single-instance IPC relaunch event.
    /// Events emitted before a listener is attached are buffered for cold-start drain.
    public void emitActivation(AppActivationEvent event) {
        activation.emit(Objects.requireNonNull(event, "event"));
    }

    /// Reports a deduplicated application foreground/background transition.
    public void notifyApplicationActive(boolean active) {
        if (Boolean.valueOf(active).equals(lastForeground)) return;
        lastForeground = active;
        activation.emit(active ? new AppActivationEvent.Foreground() : new AppActivationEvent.Background());
    }

    /// Disconnects the display and releases the poll descriptor.
    @Override public void close() {
        loop.check();
        if (closed) return;
        closed = true;
        wake.releaseAll();
        activation.close();
        controllers.close();
        power.setListener(null);
        appearance.setListener(null);
        interactionHints.setListener(null);
        platformBehavior.setListener(null);
        if (display instanceof WaylandHost wl) wl.setKeyboardRepeatListener(null);
        if (tray!=null) tray.close();
        if (shortcuts!=null) shortcuts.close();
        display.topology().setListener(null);
        try { display.close(); } finally {
            if (bus != null) bus.close();
            loop.close();
        }
    }

    /// Session screen saver service.
    private static final String SAVER = "org.freedesktop.ScreenSaver";
    /// Independent application leases.
    private final WakeLockTracker wake;
    /// Effective inhibition request.
    private boolean inhibiting;
    /// D-Bus cookie retained until the last lease ends.
    private @Nullable DBusValue cookie;

    /// Falls back to the session service when native inhibition is unavailable.
    private synchronized void inhibit(boolean enabled) {
        if (enabled == inhibiting) return;
        inhibiting = enabled;
        if (display instanceof WaylandHost wl && wl.inhibit(enabled)) return;
        var connection = bus;
        if (connection == null || connection.disconnected().isDone()) return;
        if (enabled) {
            connection.call(SAVER, "/org/freedesktop/ScreenSaver", SAVER, "Inhibit",
                    DBusValue.s("Oruto"), DBusValue.s("Application activity")).thenAccept(reply -> {
                if (reply.type() != 2 || reply.body().isEmpty()) return;
                var token = reply.body().getFirst();
                if (!token.signature().equals("u")) return;
                synchronized (this) {
                    if (inhibiting && cookie == null) cookie = token;
                    else release(connection, token);
                }
            });
        } else if (cookie != null) {
            release(connection, cookie);
            cookie = null;
        }
    }

    /// Returns an acquired or stale cookie to its issuing connection.
    private static void release(DBusConnection connection, DBusValue token) {
        connection.call(SAVER, "/org/freedesktop/ScreenSaver", SAVER, "UnInhibit", token);
    }
}
