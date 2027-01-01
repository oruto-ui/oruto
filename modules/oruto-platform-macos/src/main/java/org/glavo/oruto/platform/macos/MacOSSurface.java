package org.glavo.oruto.platform.macos;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.spi.ime.*;
import org.glavo.oruto.spi.a11y.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.platform.macos.internal.*;
import java.lang.foreign.*;
import java.util.*;
import java.util.function.*;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.oruto.platform.macos.internal.MacOSObjc.*;
import static org.glavo.oruto.platform.macos.internal.MacOSStructs.*;

/// Owns a window, its delegate and a flipped layer-backed content view.
@NotNullByDefault
@SuppressWarnings("try")
abstract class MacOSSurface implements Surface, CursorCapability, OverlayCapability, NativeHandleCapability,
        DropTargetCapability, HibernationCapability, TitlebarCapability {
    /// Detached listener.
    private static final SurfaceEventListener NONE = new SurfaceEventListener() {};
    /// Monotonic identities independent of native pointer reuse.
    private static long nextId;
    /// Stable logical identity.
    private final long id = ++nextId;
    /// Host lifetime enclosing this window.
    final MacOSPlatformHost host;
    /// Owned Objective-C objects and borrowed backing layer.
    final MemorySegment window, view, delegate, layer;
    /// Only CAMetalLayer instances may be borrowed by a GPU swapchain.
    private final boolean metalBacked;
    /// Stable native storage for aggregate callback results.
    final Arena lifetime = Arena.ofConfined();
    /// Text and pointer routing.
    final MacOSInput input;
    /// Native semantic objects.
    private final @Nullable MacOSAccessibility accessibility;
    /// Retained CPU target.
    private final MacOSPixels pixels;
    /// Optional Core Animation sublayer plane compositor (macOS 10.12+).
    private final MacOSPlaneComposition planeComposition;
    /// Current metrics.
    private volatile SurfaceMetrics metrics;
    /// Current generation.
    private volatile long generation = 1;
    /// Lifecycle visible to render clients.
    private volatile SurfaceLifecycleState state = SurfaceLifecycleState.ACTIVE;
    /// Current UI event destination.
    SurfaceEventListener listener = NONE;
    /// Optional drop callback.
    @Nullable DropTargetHandler drop;
    /// Optional non-client routing.
    @Nullable BiFunction<Float,Float,NonClientHitRegion> hit;
    /// Optional reactive listener notified when `captionControlsInset()` changes.
    private @Nullable Consumer<Rect> insetListener;
    /// Last published caption-controls inset for change deduplication.
    private Rect lastCaptionInset = Rect.EMPTY;
    /// Live-resize presentation sync, fullscreen state, and custom titlebar height alignment.
    final MacOSLiveResizeState frameState = new MacOSLiveResizeState();
    /// Custom title decoration.
    private TitlebarMode mode = TitlebarMode.SYSTEM;
    /// Window style before title integration.
    private final long style;
    /// Optional logical input mask.
    private @Nullable @Unmodifiable List<Rect> regions;
    /// Window-wide transparency policy.
    private boolean transparent;
    /// Current cursor selector.
    private String cursor = "arrowCursor";
    /// Whether the pointer is currently inside this surface.
    private boolean pointerInside;
    /// Balanced cursor hiding.
    private boolean hidden;
    /// Next frame deadline.
    private volatile long next;
    /// Shared frame-pacing wakeup coordinator.
    private final PacedWakeupController pacingController = new PacedWakeupController();
    /// Live frame interval of the screen currently hosting this window.
    private volatile long displayIntervalNanos = 16_666_667L;

    /// Creates native resources on the AppKit thread.
    MacOSSurface(MacOSPlatformHost host, Size size, long style, boolean popup) {
        this.host = host;
        this.style = style;
        MemorySegment createdWindow = NULL;
        MemorySegment createdView = NULL;
        MemorySegment createdDelegate = NULL;
        boolean observerAdded = false;
        try (var scope = pool(); var a = Arena.ofConfined()) {
            var rect = box(a,0,0,size.width(),size.height());
            createdWindow = (MemorySegment)msg("pRllb",ptr(cls(popup?"NSPanel":"NSWindow"),"alloc"),
                    "initWithContentRect:styleMask:backing:defer:",rect,style,2L,(byte)0);
            if (createdWindow.address()==0) throw new IllegalStateException("NSWindow allocation failed");
            set(createdWindow,"setReleasedWhenClosed:",false);
            set(createdWindow,"setAcceptsMouseMovedEvents:",true);
            createdView = (MemorySegment)msg("pR",ptr(cls("OrutoContentView"),"alloc"),"initWithFrame:",rect);
            if (createdView.address()==0) throw new IllegalStateException("OrutoContentView allocation failed");
            set(createdView,"setWantsLayer:",true);
            send(createdWindow,"setContentView:",createdView);
            layer = ptr(createdView,"layer");
            if (layer.address() == 0) throw new IllegalStateException("Backing layer unavailable");
            var metalLayer = cls("CAMetalLayer");
            metalBacked = metalLayer.address() != 0 && (byte) msg("bp", layer, "isKindOfClass:", metalLayer) != 0;
            createdDelegate = ptr(cls("OrutoWindowDelegate"),"new");
            if (createdDelegate.address()==0) throw new IllegalStateException("OrutoWindowDelegate allocation failed");
            window = createdWindow;
            view = createdView;
            delegate = createdDelegate;
            input = new MacOSInput(this);
            accessibility = MacOSAccessibility.isSupported() ? new MacOSAccessibility(this) : null;
            pixels = new MacOSPixels(this);
            metrics = measure();
            planeComposition = new MacOSPlaneComposition(layer, metrics.scaleFactor());
            MacOSClasses.ROUTES.put(view.address(),this);
            MacOSClasses.ROUTES.put(delegate.address(),this);
            host.surfaces.add(this);
            send(window,"setDelegate:",delegate);
            msg("bp",window,"makeFirstResponder:",view);
            var tracking = (MemorySegment)msg("pRlpp",ptr(cls("NSTrackingArea"),"alloc"),
                    "initWithRect:options:owner:userInfo:",rect,0x283L,view,NULL);
            send(view,"addTrackingArea:",tracking);
            send(tracking,"release");
            send(center(),"addObserver:selector:name:object:",view,sel("appearanceChanged:"),
                    str("NSWorkspaceAccessibilityDisplayOptionsDidChangeNotification"),NULL);
            observerAdded = true;
            if ((style & 1)==0) {
                set(window,"setOpaque:",false);
                set(layer,"setOpaque:",false);
                send(window,"setBackgroundColor:",ptr(cls("NSColor"),"clearColor"));
                setAlwaysOnTop(true);
            }
        } catch (RuntimeException | Error failure) {
            try (var scope = pool()) {
                if (observerAdded) send(center(),"removeObserver:",createdView);
                if (createdWindow.address()!=0) send(createdWindow,"setDelegate:",NULL);
                if (createdDelegate.address()!=0) {
                    MacOSClasses.ROUTES.remove(createdDelegate.address());
                    send(createdDelegate,"release");
                }
                if (createdView.address()!=0) {
                    MacOSClasses.ROUTES.remove(createdView.address());
                    send(createdView,"release");
                }
                if (createdWindow.address()!=0) {
                    closeWindow(createdWindow);
                    send(createdWindow,"release");
                }
                host.surfaces.remove(this);
            } finally {
                lifetime.close();
            }
            throw failure;
        }
    }
    /// Workspace notifications use a distinct notification center.
    private MemorySegment center() { return ptr(ptr(cls("NSWorkspace"),"sharedWorkspace"),"notificationCenter"); }
    /// Converts a native rectangle to desktop points.
    static Rect rect(MemorySegment r) { return new Rect((float)at(r,0),(float)at(r,1),(float)at(r,2),(float)at(r,3)); }
    /// Converts local flipped coordinates to screen points.
    MemorySegment screen(Arena a, Rect r) {
        var local = msg("RRp",view,"convertRect:toView:",a,box(a,r.x(),r.y(),r.width(),r.height()),NULL);
        return (MemorySegment)msg("RR",window,"convertRectToScreen:",a,local);
    }
    /// Updates [displayIntervalNanos] from the window's active `NSScreen`.
    private void refreshDisplayInterval() {
        var screen = ptr(window, "screen");
        if (screen.address() != 0 && responds(screen, "maximumFramesPerSecond")) {
            long fps = number(screen, "maximumFramesPerSecond");
            displayIntervalNanos = fps > 0 ? Math.max(1_000_000L, Math.round(1_000_000_000.0 / fps)) : 16_666_667L;
        } else {
            displayIntervalNanos = 16_666_667L;
        }
    }

    /// Executes {@code action} with implicit Core Animation layer actions disabled while live-resizing.
    void withDisabledLayerActions(Runnable action) {
        if (!frameState.shouldDisableLayerActions()) {
            action.run();
            return;
        }
        var tx = cls("CATransaction");
        if (tx.address() == 0) {
            action.run();
            return;
        }
        send(tx, "begin");
        try {
            set(tx, "setDisableActions:", true);
            action.run();
        } finally {
            send(tx, "commit");
        }
    }

    /// Reads logical dimensions independently of Retina scaling.
    SurfaceMetrics measure() {
        try (var a = Arena.ofConfined()) {
            refreshDisplayInterval();
            var bounds = rect((MemorySegment)msg("R",view,"bounds",a));
            float scale = responds(window, "backingScaleFactor") ? (float)(double)msg("d",window,"backingScaleFactor") : 1f;
            if (responds(layer, "setContentsScale:")) {
                double scaleDouble = scale;
                withDisabledLayerActions(() -> msg("vd", layer, "setContentsScale:", scaleDouble));
            }
            return new SurfaceMetrics(new Size(bounds.width(),bounds.height()),
                    new IntSize(Math.round(bounds.width()*scale),Math.round(bounds.height()*scale)),scale,Rect.EMPTY);
        }
    }

    /// Toggles `CAMetalLayer.setPresentsWithTransaction:` strictly during live resize (guarded via selector check).
    private void syncMetalTransactionMode() {
        if (!metalBacked || !responds(layer, "setPresentsWithTransaction:")) return;
        set(layer, "setPresentsWithTransaction:", frameState.shouldPresentWithTransaction(true, true));
    }

    /// Computes and publishes updated traffic-light inset across fullscreen and titlebar-height transitions.
    private void refreshCaptionControlsInset() {
        if (!frameState.isFullScreen() && !frameState.areButtonsHidden()) {
            float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY;
            float maxX = 0f, maxY = 0f;
            try (var a = Arena.ofConfined()) {
                for (long kind = 0; kind < 3; kind++) {
                    var button = (MemorySegment) msg("pl", window, "standardWindowButton:", kind);
                    if (button.address() == 0 || flag(button, "isHidden")) continue;
                    var frame = rect((MemorySegment) msg("R", button, "frame", a));
                    var parent = ptr(button, "superview");
                    if (parent.address() != 0) {
                        var converted = rect((MemorySegment) msg("RRp", view, "convertRect:fromView:", a,
                                box(a, frame.x(), frame.y(), frame.width(), frame.height()), parent));
                        frame = converted;
                    }
                    minX = Math.min(minX, frame.x());
                    minY = Math.min(minY, frame.y());
                    maxX = Math.max(maxX, frame.x() + frame.width());
                    maxY = Math.max(maxY, frame.y() + frame.height());
                }
            }
            if (maxX > 0f) {
                float height = Math.max(frameState.customTitlebarHeight(), maxY);
                frameState.setWindowedCaptionInset(new Rect(0f, 0f, maxX + Math.max(0f, minX), height));
            } else {
                frameState.setWindowedCaptionInset(Rect.EMPTY);
            }
        }
        var next = frameState.captionControlsInset();
        if (!next.equals(lastCaptionInset)) {
            lastCaptionInset = next;
            var sink = insetListener;
            if (sink != null) sink.accept(next);
        }
    }

    /// Vertically centers visible standard traffic-light buttons inside a custom titlebar height.
    private void alignTrafficLights() {
        float customHeight = frameState.customTitlebarHeight();
        if (customHeight <= 0f || frameState.isFullScreen() || frameState.areButtonsHidden()) return;
        try (var a = Arena.ofConfined()) {
            for (long kind = 0; kind < 3; kind++) {
                var button = (MemorySegment) msg("pl", window, "standardWindowButton:", kind);
                if (button.address() == 0 || flag(button, "isHidden")) continue;
                var frame = rect((MemorySegment) msg("R", button, "frame", a));
                float y = MacOSLiveResizeState.trafficLightOriginY(customHeight, frame.height());
                msg("vR", button, "setFrame:", box(a, frame.x(), y, frame.width(), frame.height()));
            }
        }
    }

    /// Routes guarded native callbacks.
    Object dispatch(long receiver, String name, Object[] args) {
        if (accessibility != null && (receiver!=view.address() && receiver!=delegate.address()
                || name.startsWith("accessibility") || name.equals("isAccessibilityElement")))
            return accessibility.dispatch(receiver,name,args);
        if (this instanceof MacOSWindowSurface top && (name.startsWith("windowDid") || name.startsWith("windowWill"))) {
            top.transitionEvent(name);
        }
        switch (name) {
            case MacOSLiveResizeState.WILL_START_LIVE_RESIZE, MacOSLiveResizeState.DID_END_LIVE_RESIZE -> {
                if (frameState.handleDelegateEvent(name)) syncMetalTransactionMode();
            }
            case MacOSLiveResizeState.WILL_ENTER_FULL_SCREEN,
                 MacOSLiveResizeState.DID_ENTER_FULL_SCREEN,
                 MacOSLiveResizeState.WILL_EXIT_FULL_SCREEN,
                 MacOSLiveResizeState.DID_EXIT_FULL_SCREEN -> {
                frameState.handleDelegateEvent(name);
                if (name.equals(MacOSLiveResizeState.DID_EXIT_FULL_SCREEN)) alignTrafficLights();
                refreshCaptionControlsInset();
            }
            case "windowShouldClose:" -> { host.loop.post(listener::onCloseRequested); return (byte)0; }
            case "windowDidChangeScreen:" -> refreshDisplayInterval();
            case "windowDidResize:", "windowDidChangeBackingProperties:" -> {
                if (responds(window, "inLiveResize") && frameState.setLiveResizing(flag(window, "inLiveResize"))) {
                    syncMetalTransactionMode();
                }
                var updated = measure();
                if (!metrics.equals(updated)) {
                    metrics = updated;
                    generation++;
                    listener.onMetricsChanged(updated);
                    requestWakeup();
                }
            }
            case "windowDidBecomeKey:" -> listener.onFocusChanged(true);
            case "windowDidResignKey:" -> listener.onFocusChanged(false);
            case "windowDidMiniaturize:" -> {
                if (state != SurfaceLifecycleState.HIBERNATED) transition(SurfaceLifecycleState.OCCLUDED);
            }
            case "windowDidDeminiaturize:" -> {
                if (state != SurfaceLifecycleState.HIBERNATED) {
                    transition(SurfaceLifecycleState.ACTIVE);
                    requestWakeup();
                }
            }
            case "viewDidChangeEffectiveAppearance","appearanceChanged:" -> host.desktop.refresh();
            default -> { return input.dispatch(name,args); }
        }
        return NULL;
    }
    /// Surface-local capabilities.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == IMEInputCapability.class) return type.cast(input.ime);
        if (type == AccessibilityCapability.class) return accessibility == null ? null : type.cast(accessibility.bridge);
        if (type == NativeHandleCapability.class && !metalBacked) return null;
        if (type == SoftwarePresentCapability.class) return type.cast(pixels);
        if (type == PlaneCompositionCapability.class) return type.cast(planeComposition);
        return type.isInstance(this) ? type.cast(this) : null;
    }
    /// Stable identity.
    @Override public long surfaceId() { return id; }
    /// Current incarnation.
    @Override public long surfaceGeneration() { return generation; }
    /// Current dimensions.
    @Override public SurfaceMetrics metrics() { return metrics; }
    /// Current availability.
    @Override public SurfaceLifecycleState lifecycleState() { return state; }
    /// Installs the event sink.
    @Override public void setEventListener(@Nullable SurfaceEventListener value) { listener = value==null ? NONE : value; }
    /// Metal borrows this layer.
    @Override public long nativeHandle() {
        if (state == SurfaceLifecycleState.CLOSED) throw new IllegalStateException("Surface closed");
        return layer.address();
    }
    /// Identifies a layer rather than an NSWindow.
    @Override public NativeSurfaceKind nativeSurfaceKind() { return NativeSurfaceKind.MACOS_METAL_LAYER; }
    /// Returns the preferred composition interval derived from pacing or the active screen refresh rate.
    @Override public long compositionIntervalNanos() {
        return pacingController.compositionIntervalNanos(displayIntervalNanos);
    }

    /// Applies the next frame policy.
    @Override public void setFramePacing(FramePacingConfig value) {
        pacingController.setFramePacing(value);
        requestWakeup();
    }
    /// Coalesces repeated requests until the next frame.
    @Override public void requestWakeup() {
        if (state != SurfaceLifecycleState.ACTIVE || !pacingController.requestWakeup()) return;
        host.loop.schedule(Math.max(System.nanoTime(), next), () -> {
            pacingController.clearPending();
            if (state != SurfaceLifecycleState.ACTIVE) return;
            long now = System.nanoTime();
            pacingController.markPresented(now);
            next = now + switch (pacingController.framePacing().mode()) {
                case UNCAPPED -> 0;
                case CAPPED -> 1_000_000_000L / pacingController.framePacing().maxFps();
                default -> displayIntervalNanos;
            };
            listener.onPaintRequested();
            if (pacingController.framePacing().mode() == FramePacingMode.CONTINUOUS_VSYNC) requestWakeup();
        });
    }
    /// Updates the window's native decoration.
    @Override public void setTitlebarMode(TitlebarMode value) {
        if (state == SurfaceLifecycleState.CLOSED) throw new IllegalStateException("Surface closed");
        if (!responds(window, "setTitlebarAppearsTransparent:") || !responds(window, "setTitleVisibility:")) {
            mode = TitlebarMode.SYSTEM;
            frameState.setButtonsHidden(false);
            refreshCaptionControlsInset();
            return;
        }
        mode = value;
        boolean merged = mode==TitlebarMode.MERGED;
        msg("vl",window,"setStyleMask:",merged ? style|32768L : style);
        set(window,"setTitlebarAppearsTransparent:",merged);
        msg("vl",window,"setTitleVisibility:",merged ? 1L : 0L);
        // Resolve close, miniaturize and zoom after changing the style, which can rebuild the title bar.
        for (long kind = 0; kind < 3; kind++) {
            var button = (MemorySegment) msg("pl", window, "standardWindowButton:", kind);
            if (button.address() != 0) set(button, "setHidden:", merged);
        }
        frameState.setButtonsHidden(merged);
        if (!merged) alignTrafficLights();
        refreshCaptionControlsInset();
    }
    /// Current decoration policy.
    @Override public TitlebarMode titlebarMode() { return mode; }
    /// Returns the dynamic traffic-light inset (collapsing to {@link Rect#EMPTY} in fullscreen or when hidden).
    @Override public Rect captionControlsInset() { return frameState.captionControlsInset(); }
    /// Subscribes a platform-thread listener for caption-controls inset updates.
    @Override public void setCaptionControlsInsetListener(@Nullable Consumer<Rect> listener) {
        insetListener = listener;
    }
    /// Vertically centers visible standard traffic lights within custom merged titlebar heights.
    @Override public void setTitlebarHeight(float logicalHeight) {
        if (state == SurfaceLifecycleState.CLOSED) throw new IllegalStateException("Surface closed");
        frameState.setCustomTitlebarHeight(logicalHeight);
        alignTrafficLights();
        refreshCaptionControlsInset();
    }
    /// Returns the logical vertical center offset for controls inside {@code titlebarHeight}.
    @Override public float captionControlsVerticalCenter(float titlebarHeight) {
        return MacOSLiveResizeState.captionControlsVerticalCenter(titlebarHeight);
    }
    /// Sets caption hit testing.
    @Override public void setHitTestHandler(@Nullable BiFunction<Float,Float,NonClientHitRegion> handler) { hit = handler; }
    /// Selects floating or normal window level.
    @Override public void setAlwaysOnTop(boolean value) { msg("vl",window,"setLevel:",value ? 3L : 0L); }
    /// Configures window-wide input transparency.
    @Override public void setClickThrough(boolean value) {
        transparent = value;
        set(window,"setIgnoresMouseEvents:",regions == null ? value : regions.isEmpty());
    }
    /// Tests optional interactive regions in flipped view coordinates.
    boolean accepts(float x, float y) {
        if (regions == null) return !transparent;
        for (var r : regions)
            if (x >= r.x() && y >= r.y() && x < r.maxX() && y < r.maxY()) return true;
        return false;
    }
    /// An empty region makes the entire overlay transparent to input.
    @Override public void setInputRegions(@Nullable @Unmodifiable List<Rect> regions) {
        this.regions = regions == null ? null : List.copyOf(regions);
        setClickThrough(transparent);
    }
    /// Applies a cursor immediately while the pointer is inside this surface.
    @Override public void setCursor(CursorShape shape) {
        cursor = MacOSCursorMapper.selector(shape);
        applyCursor(pointerInside);
    }
    /// Balances hide and unhide on exits and teardown.
    void applyCursor(boolean inside) {
        pointerInside = inside;
        boolean hide = (this instanceof MacOSWindowSurface top && top.locked())
                || (inside && cursor.equals("HIDE"));
        if (hide!=hidden) send(cls("NSCursor"),hide?"hide":"unhide");
        hidden = hide;
        if (inside && !hide) send(ptr(cls("NSCursor"),cursor),"set");
    }
    /// Registers only the supported pasteboard representations.
    @Override public void setDropHandler(@Nullable DropTargetHandler value) {
        drop = value;
        if (value==null) send(view,"unregisterDraggedTypes");
        else {
            var types = ptr(cls("NSMutableArray"),"array");
            send(types,"addObject:",str("public.file-url"));
            send(types,"addObject:",str("public.utf8-plain-text"));
            send(view,"registerForDraggedTypes:",types);
        }
    }
    /// Emits each lifecycle change once.
    void transition(SurfaceLifecycleState value) {
        if (state==value || state==SurfaceLifecycleState.CLOSED) return;
        state = value;
        listener.onLifecycleChanged(value);
    }
    /// Drains rendering before detaching pixels.
    @Override public void hibernate() {
        if (state==SurfaceLifecycleState.CLOSED) return;
        try {
            transition(SurfaceLifecycleState.HIBERNATED);
        } finally {
            pixels.clear();
        }
    }
    /// Repaints after rebuilding the target.
    @Override public void resume() {
        if (state != SurfaceLifecycleState.HIBERNATED) return;
        transition(SurfaceLifecycleState.ACTIVE);
        requestWakeup();
    }
    /// Detaches the Java-backed view even if AppKit retains the closed window.
    private static void closeWindow(MemorySegment window) {
        send(window,"orderOut:",NULL);
        msg("bp",window,"makeFirstResponder:",NULL);
        send(window,"setContentView:",NULL);
        send(window,"close");
    }
    /// Unroutes callbacks before releasing native objects.
    @Override public void close() {
        if (state==SurfaceLifecycleState.CLOSED) return;
        try (var scope = pool()) {
            planeComposition.close();
            try {
                transition(SurfaceLifecycleState.CLOSED);
            } finally {
                listener = NONE;
                if (accessibility != null) accessibility.close();
                applyCursor(false);
                send(center(),"removeObserver:",view);
                send(window,"setDelegate:",NULL);
                MacOSClasses.ROUTES.remove(delegate.address());
                MacOSClasses.ROUTES.remove(view.address());
                pixels.clear();
                closeWindow(window);
                send(delegate,"release");
                send(view,"release");
                send(window,"release");
                host.surfaces.remove(this);
                lifetime.close();
            }
        }
    }
}
