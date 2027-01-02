package org.glavo.oruto.platform.macos;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.*;
import java.net.URI;
import java.nio.file.Path;
import java.util.*;
import java.util.function.*;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.oruto.platform.macos.internal.MacOSObjc.*;

/// AppKit owns the process main thread. Launch with -XstartOnFirstThread.
@NotNullByDefault
@SuppressWarnings("try")
public final class MacOSPlatformHost implements PlatformHost {
    /// On-demand game controller service.
    private final MacOSControllers controllers = new MacOSControllers(this);

    /// Native dispatch loop.
    final MacOSEventLoop loop;
    /// Shared desktop services.
    final MacOSDesktop desktop;
    /// Optional status bar.
    private @Nullable MacOSTray tray;
    /// Global menu owner, allocated only for hosts that request the capability.
    private @Nullable MacOSAppMenu appMenu;
    /// Optional Carbon registration.
    private @Nullable MacOSGlobalShortcuts shortcuts;
    /// AppKit screen coordinates.
    final MacOSDisplays displays = new MacOSDisplays();
    /// Independent of window lifetimes.
    final MemorySegment screenObserver;
    /// Application delegate receiving activation, deep-link, and Open-With events.
    final MemorySegment appDelegate;
    /// Cold-start buffered activation event queue.
    final AppActivationQueue activation = new AppActivationQueue();
    /// Live windows and panels.
    final Set<MacOSSurface> surfaces = new LinkedHashSet<>();
    /// Prevents duplicate disposal.
    private boolean closed;
    /// Callback failure sink.
    private @Nullable Consumer<Throwable> handler;

    /// Validates Thread 0 before initializing AppKit.
    public MacOSPlatformHost() {
        if (!new MacOSPlatformHostProvider().isAvailable()) throw new UnsupportedOperationException("Requires 64-bit macOS");
        if (!mainThread()) throw new IllegalStateException("Launch AppKit with -XstartOnFirstThread");
        try (var scope = pool()) {
            var app = ptr(cls("NSApplication"),"sharedApplication");
            loop = new MacOSEventLoop(app, this::report);
            wakeLocks = new WakeLockTracker(loop, this::inhibit);
            msg("bl",app,"setActivationPolicy:",0L);
            MacOSClasses.install();
            var bar = ptr(cls("NSMenu"),"new");
            menu(bar,"Oruto","About Oruto","orderFrontStandardAboutPanel:","","Hide Oruto","hide:","h","Quit Oruto","terminate:","q");
            menu(bar,"Edit","Cut","cut:","x","Copy","copy:","c","Paste","paste:","v","Select All","selectAll:","a");
            send(app,"setMainMenu:",bar);
            send(bar,"release");
            appDelegate = ptr(cls("OrutoApplicationDelegate"),"new");
            MacOSClasses.APP_DELEGATES.put(appDelegate.address(),this);
            send(app,"setDelegate:",appDelegate);
            send(app,"finishLaunching");
            desktop = new MacOSDesktop(this);
            screenObserver = ptr(cls("OrutoScreenObserver"),"new");
            MacOSClasses.SCREEN_OBSERVERS.put(screenObserver.address(),this);
            send(ptr(cls("NSNotificationCenter"),"defaultCenter"),"addObserver:selector:name:object:",screenObserver,
                    sel("screensChanged:"),str("NSApplicationDidChangeScreenParametersNotification"),NULL);
            send(ptr(cls("NSNotificationCenter"),"defaultCenter"),"addObserver:selector:name:object:",screenObserver,
                    sel("colorsChanged:"),notificationName("NSSystemColorsDidChangeNotification"),NULL);
            send(ptr(cls("NSNotificationCenter"),"defaultCenter"),"addObserver:selector:name:object:",screenObserver,
                    sel("interactionHintsChanged:"),notificationName("NSApplicationDidBecomeActiveNotification"),NULL);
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
        return new MacOSWindowSurface(this,descriptor);
    }
    /// Immutable macOS platform behavior capability.
    private static final PlatformBehaviorCapability BEHAVIOR = new PlatformBehaviorCapability() {
        @Override public PlatformBehavior currentBehavior() { return PlatformBehavior.MACOS; }
        @Override public void setListener(@Nullable Consumer<PlatformBehavior> listener) {}
    };

    /// Routes `NSApplicationDelegate` activation, deep-link, and Open-With callbacks into {@link #activation}.
    void dispatchAppDelegate(String selector, Object[] args) {
        switch (selector) {
            case "applicationDidBecomeActive:" -> activation.emit(new AppActivationEvent.Foreground());
            case "applicationDidResignActive:" -> activation.emit(new AppActivationEvent.Background());
            case "application:openURLs:" -> {
                var urls = (MemorySegment) args[3];
                if (urls.address() == 0) return;
                long count = (long) msg("l", urls, "count");
                for (long i = 0; i < count; i++) {
                    var url = (MemorySegment) msg("pl", urls, "objectAtIndex:", i);
                    String absolute = text(ptr(url, "absoluteString"));
                    if (!absolute.isEmpty()) {
                        try {
                            activation.emit(new AppActivationEvent.OpenURI(URI.create(absolute)));
                        } catch (IllegalArgumentException ignored) {}
                    }
                }
            }
            case "application:openFiles:" -> {
                var filenames = (MemorySegment) args[3];
                if (filenames.address() == 0) return;
                long count = (long) msg("l", filenames, "count");
                var uris = new ArrayList<URI>((int) Math.min(count, 1024));
                for (long i = 0; i < count; i++) {
                    String path = text((MemorySegment) msg("pl", filenames, "objectAtIndex:", i));
                    if (!path.isEmpty()) uris.add(Path.of(path).toUri());
                }
                if (!uris.isEmpty()) activation.emit(new AppActivationEvent.OpenFiles(uris));
            }
            default -> {}
        }
    }

    /// Host services.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == PlatformBehaviorCapability.class) return type.cast(BEHAVIOR);
        if (type == WakeLockCapability.class) return type.cast(wakeLocks);
        if (type == AppActivationCapability.class) return type.cast(activation);
        if (closed) return null;
        if (type == org.glavo.oruto.spi.tray.TrayCapability.class) {
            if (tray == null) {
                if (!MacOSTray.isSupported()) return null;
                tray = new MacOSTray(this);
            }
            return type.cast(tray);
        }
        if (type == org.glavo.oruto.spi.shortcut.GlobalShortcutCapability.class) {
            if (shortcuts == null) shortcuts = new MacOSGlobalShortcuts(this);
            return type.cast(shortcuts);
        }
        if (type == AppMenuCapability.class) {
            if (appMenu == null) appMenu = new MacOSAppMenu(this);
            return type.cast(appMenu);
        }
        if (type == DisplayTopologyCapability.class) return type.cast(displays);
        if (type == org.glavo.oruto.spi.capture.ScreenCaptureCapability.class) return type.cast(new MacOSScreenCapture(displays));
        if (type == org.glavo.oruto.spi.controller.ControllerCapability.class)
            return MacOSControllers.isSupported() ? type.cast(controllers) : null;
        if (type == SystemPowerCapability.class) return type.cast(desktop.power);
        if (type == InteractionHintsCapability.class) return type.cast(desktop.interactionHintsCapability);
        if (type == org.glavo.oruto.spi.storage.StorageCapability.class) return type.cast(desktop.storage());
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
            MacOSClasses.SCREEN_OBSERVERS.remove(screenObserver.address());
            send(screenObserver,"release");
            var app = ptr(cls("NSApplication"),"sharedApplication");
            send(app,"setDelegate:",NULL);
            MacOSClasses.APP_DELEGATES.remove(appDelegate.address());
            send(appDelegate,"release");
            activation.close();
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
