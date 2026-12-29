package org.glavo.oruto.platform.macos;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.*;
import java.util.*;
import java.util.function.*;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.oruto.platform.macos.internal.MacosObjc.*;

/// AppKit owns the process main thread. Launch with -XstartOnFirstThread.
@NotNullByDefault
@SuppressWarnings("try")
public final class MacosPlatformHost implements PlatformHost {
    /// On-demand game controller service.
    private final MacosControllers controllers = new MacosControllers(this);

    /// Native dispatch loop.
    final MacosEventLoop loop;
    /// Shared desktop services.
    final MacosDesktop desktop;
    /// Optional status bar.
    private @Nullable MacosTray tray;
    /// Global menu owner, allocated only for hosts that request the capability.
    private @Nullable MacosAppMenu appMenu;
    /// Optional Carbon registration.
    private @Nullable MacosGlobalShortcuts shortcuts;
    /// AppKit screen coordinates.
    final MacosDisplays displays = new MacosDisplays();
    /// Independent of window lifetimes.
    final MemorySegment screenObserver;
    /// Live windows and panels.
    final Set<MacosSurface> surfaces = new LinkedHashSet<>();
    /// Prevents duplicate disposal.
    private boolean closed;
    /// Callback failure sink.
    private @Nullable Consumer<Throwable> handler;

    /// Validates Thread 0 before initializing AppKit.
    public MacosPlatformHost() {
        if (!new MacosPlatformHostProvider().isAvailable()) throw new UnsupportedOperationException("Requires 64-bit macOS");
        if (!mainThread()) throw new IllegalStateException("Launch AppKit with -XstartOnFirstThread");
        try (var scope = pool()) {
            var app = ptr(cls("NSApplication"),"sharedApplication");
            loop = new MacosEventLoop(app, this::report);
            wakeLocks = new WakeLockTracker(loop, this::inhibit);
            msg("bl",app,"setActivationPolicy:",0L);
            MacosClasses.install();
            var bar = ptr(cls("NSMenu"),"new");
            menu(bar,"Oruto","About Oruto","orderFrontStandardAboutPanel:","","Hide Oruto","hide:","h","Quit Oruto","terminate:","q");
            menu(bar,"Edit","Cut","cut:","x","Copy","copy:","c","Paste","paste:","v","Select All","selectAll:","a");
            send(app,"setMainMenu:",bar);
            send(bar,"release");
            send(app,"finishLaunching");
            desktop = new MacosDesktop(this);
            screenObserver = ptr(cls("OrutoScreenObserver"),"new");
            MacosClasses.SCREEN_OBSERVERS.put(screenObserver.address(),this);
            send(ptr(cls("NSNotificationCenter"),"defaultCenter"),"addObserver:selector:name:object:",screenObserver,
                    sel("screensChanged:"),str("NSApplicationDidChangeScreenParametersNotification"),NULL);
            send(ptr(cls("NSNotificationCenter"),"defaultCenter"),"addObserver:selector:name:object:",screenObserver,
                    sel("colorsChanged:"),notificationName("NSSystemColorsDidChangeNotification"),NULL);
        }
    }
    /// Adds responder-chain commands.
    private static void menu(MemorySegment bar, String title, String... items) {
        var item = ptr(bar,"addItemWithTitle:action:keyEquivalent:",str(title),NULL,str(""));
        var menu = ptr(ptr(cls("NSMenu"),"alloc"),"initWithTitle:",str(title));
        for (int i=0;i<items.length;i+=3)
            ptr(menu,"addItemWithTitle:action:keyEquivalent:",str(items[i]),sel(items[i+1]),str(items[i+2]));
        send(item,"setSubmenu:",menu);
        send(menu,"release");
    }
    /// Installs diagnostics for exceptions crossing into native dispatch.
    public void setUncaughtUpcallHandler(@Nullable Consumer<Throwable> handler) { this.handler = handler; }
    /// Prevents user exceptions from unwinding through AppKit.
    void report(Throwable ex) {
        report(handler, ex);
    }

    /// Falls back to thread diagnostics even before a surface has a host.
    static void report(@Nullable Consumer<Throwable> handler, Throwable ex) {
        try {
            var thread = Thread.currentThread();
            if (handler != null) handler.accept(ex);
            else thread.getUncaughtExceptionHandler().uncaughtException(thread, ex);
        }
        catch (Throwable ignored) { /* The native stack must always regain control. */ }
    }
    /// Stable host name.
    @Override public String name() { return "macos"; }
    /// Main thread dispatcher.
    @Override public HostEventLoop eventLoop() { return loop; }
    /// Monotonic time.
    @Override public long nanoTime() { return System.nanoTime(); }
    /// Creates a hidden native window.
    @Override public WindowSurface createWindow(WindowDescriptor descriptor) {
        if (!loop.isPlatformThread()) throw new IllegalStateException("Expected AppKit thread");
        return new MacosWindowSurface(this,descriptor);
    }
    /// Host services.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == WakeLockCapability.class) return type.cast(wakeLocks);
        if (closed) return null;
        if (type == org.glavo.oruto.spi.tray.TrayCapability.class) {
            if (tray == null) {
                if (!MacosTray.isSupported()) return null;
                tray = new MacosTray(this);
            }
            return type.cast(tray);
        }
        if (type == org.glavo.oruto.spi.shortcut.GlobalShortcutCapability.class) {
            if (shortcuts == null) shortcuts = new MacosGlobalShortcuts(this);
            return type.cast(shortcuts);
        }
        if (type == AppMenuCapability.class) {
            if (appMenu == null) appMenu = new MacosAppMenu(this);
            return type.cast(appMenu);
        }
        if (type == DisplayTopologyCapability.class) return type.cast(displays);
        if (type == org.glavo.oruto.spi.capture.ScreenCaptureCapability.class) return type.cast(new MacosScreenCapture(displays));
        if (type == org.glavo.oruto.spi.controller.ControllerCapability.class)
            return MacosControllers.isSupported() ? type.cast(controllers) : null;
        if (type == SystemPowerCapability.class) return type.cast(desktop.power);
        return type.isInstance(desktop) ? type.cast(desktop) : null;
    }
    /// Closes panels before owner resources.
    @Override public void close() {
        if (closed) return;
        if (!loop.isPlatformThread()) throw new IllegalStateException("Expected AppKit thread");
        closed = true;
        try (var scope = pool()) {
            wakeLocks.releaseAll();
            for (var surface : List.copyOf(surfaces).reversed()) surface.close();
            if (appMenu != null) appMenu.clearApplicationMenu();
            controllers.close();
            desktop.close();
            send(ptr(cls("NSNotificationCenter"),"defaultCenter"),"removeObserver:",screenObserver);
            MacosClasses.SCREEN_OBSERVERS.remove(screenObserver.address());
            send(screenObserver,"release");
            displays.setListener(null);
            if (tray != null) tray.close();
            if (shortcuts != null) shortcuts.close();
            loop.requestExit();
            // There may be no further AppKit turn to commit pending layer changes before JVM shutdown.
            send(cls("CATransaction"),"flush");
        }
    }

    /// Idle assertions shared across all windows.
    private final WakeLockTracker wakeLocks;
    /// Active IOKit assertion, zero when none.
    private int assertion;

    /// Replaces an idle assertion on effective policy transitions.
    private void inhibit(boolean display, boolean system) {
        if (!available("IOPMAssertionCreateWithName") || !available("IOPMAssertionRelease")) return;
        try (var scope = pool(); var a = Arena.ofConfined()) {
            if (assertion != 0) {
                call("IOPMAssertionRelease", assertion);
                assertion = 0;
            }
            if (!system) return;
            var id = a.allocate(ValueLayout.JAVA_INT);
            String key = display ? "PreventUserIdleDisplaySleep" : "PreventUserIdleSystemSleep";
            if ((int) call("IOPMAssertionCreateWithName", str(key), 255, str("Oruto activity"), id) == 0) {
                assertion = id.get(ValueLayout.JAVA_INT, 0);
            }
        }
    }
}
