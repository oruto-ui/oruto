package org.glavo.oruto.platform.wasm;

import org.glavo.oruto.base.geometry.IntSize;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.spi.a11y.AccessibilityCapability;
import org.glavo.oruto.spi.ime.ImeInputCapability;
import org.glavo.oruto.spi.nativeview.NativeViewHostCapability;
import org.glavo.oruto.spi.output.RawFrameSink;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/// Browser canvas with CSS-pixel input, device-pixel RGBA output and no native popups.
/// The embedding page owns the title, pointer capture and event subscriptions.
@NotNullByDefault
public final class WasmWindowSurface implements WindowSurface, SoftwarePresentCapability, SoftwareRegionPresentCapability {
    /// Owning browser and frame scheduler.
    private final WasmPlatformHost host;
    /// Unique identity for this window on the canvas.
    private final long id;
    /// Device-pixel backing store.
    private final CanvasFrames frames;
    /// Small transfer storage for region-aware browser sinks.
    private final @Nullable RegionCanvasFrames regionFrames;
    /// Logical and physical canvas dimensions.
    private SurfaceMetrics metrics;
    /// Client callbacks on the browser thread.
    private @Nullable SurfaceEventListener listener;
    /// Browser editing is available only on a DOM-backed surface.
    private @Nullable WasmIme ime;
    /// Browser semantics are absent on raw frame surfaces.
    private @Nullable WasmAccessibility accessibility;
    /// DOM slots exist only for windows opened through WasmCanvas.
    private @Nullable WasmNativeViewHost nativeViews;
    /// Pending or active browser graphics device.
    private @Nullable WasmBrowserGpu gpu;
    /// Whether the page allows presentation.
    private boolean visible = true;
    /// Presentation availability, including zero-sized canvases.
    private SurfaceLifecycleState state;
    /// At least one paint request is outstanding.
    private boolean dirty;
    /// Browser refresh pacing or an optional lower cap.
    private FramePacingConfig pacing = FramePacingConfig.DEFAULT;
    /// Whether a previous paint contributes to the current rate limit.
    private boolean painted;
    /// Start time of the last paint.
    private long lastPaint;

    /// Starts at one physical pixel per CSS pixel.
    WasmWindowSurface(WasmPlatformHost host, long id, Size size, RawFrameSink sink,
                      @Nullable WasmPlatformHost.RegionSink regionSink) {
        this.host = host;
        this.id = id;
        frames = new CanvasFrames(host, sink);
        regionFrames = regionSink == null ? null : new RegionCanvasFrames(host, regionSink);
        metrics = dimensions(size, 1);
        state = availability();
    }

    /// Rounds each physical axis consistently with the CPU presenter.
    private static SurfaceMetrics dimensions(Size size, float scale) {
        return new SurfaceMetrics(size, new IntSize(Math.round(size.width() * scale),
                Math.round(size.height() * scale)), scale, Rect.EMPTY);
    }

    /// Host-local identity.
    @Override public long surfaceId() { return id; }

    /// The canvas binding is stable for the life of this surface.
    @Override public long surfaceGeneration() { return 1; }

    /// Current canvas dimensions and device pixel ratio.
    @Override public SurfaceMetrics metrics() { return metrics; }

    /// Whether the canvas accepts input and paint.
    @Override public SurfaceLifecycleState lifecycleState() { return state; }

    /// Attaches the browser editor and child containers before mounting a session.
    void bindDom(WasmIme ime, WasmNativeViewHost nativeViews, WasmAccessibility accessibility) {
        this.accessibility = accessibility;
        this.ime = ime;
        this.nativeViews = nativeViews;
    }

    /// Keeps the GPU generation scoped to this surface, including pending requests.
    void bindGpu(WasmBrowserGpu gpu) { this.gpu = gpu; }

    /// Retained CPU damage and outstanding leases cannot cross a context change.
    void releaseSoftwareFrames() {
        frames.release();
        if (regionFrames != null) regionFrames.release();
    }

    /// Exposes software presentation and optional DOM capabilities.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == PointerLockCapability.class) return type.cast(lock);
        if (type == WindowStateCapability.class) return type.cast(policy);
        if (type == AccessibilityCapability.class && accessibility != null) return type.cast(accessibility);
        if (type == ImeInputCapability.class && ime != null) return type.cast(ime);
        if (type == NativeViewHostCapability.class && nativeViews != null) return type.cast(nativeViews);
        if (type == SoftwareRegionPresentCapability.class && regionFrames != null) return type.cast(this);
        return type == SoftwarePresentCapability.class ? type.cast(this) : null;
    }

    /// Replaces the event receiver. Closed windows ignore late attachments.
    @Override public void setEventListener(@Nullable SurfaceEventListener listener) {
        host.checkThread();
        if (state == SurfaceLifecycleState.CLOSED) return;
        this.listener = listener;
        if (listener == null) dirty = false;
        else host.wakeUp();
    }

    /// Browser refresh is the upper bound even when uncapped.
    @Override public void setFramePacing(FramePacingConfig config) {
        host.checkThread();
        pacing = Objects.requireNonNull(config);
        painted = false;
        host.wakeUp();
    }

    /// The embedding page controls its own title.
    @Override public void setTitle(String title) { host.checkThread(); }

    /// Separate popup canvases are unsupported.
    @Override public PopupSurface createPopup(PopupAnchor anchor, Size logicalSize) {
        throw new UnsupportedOperationException("Canvas popups are unavailable");
    }

    /// Updates layout and pixel density atomically, ignoring redundant or late callbacks.
    public void resize(Size size, float scaleFactor) {
        host.checkThread();
        if (state == SurfaceLifecycleState.CLOSED) return;
        var next = dimensions(size, scaleFactor);
        if (next.equals(metrics)) return;
        metrics = next;
        releaseSoftwareFrames();
        updateAvailability();
        if (listener != null) listener.onMetricsChanged(metrics);
        requestWakeup();
    }

    /// Pauses paint and input while the canvas is hidden.
    @Override public void setVisible(boolean visible) {
        host.checkThread();
        if (state == SurfaceLifecycleState.CLOSED) return;
        if (!visible && lock != null) lock.setPointerLocked(false);
        this.visible = visible;
        updateAvailability();
    }

    /// Hidden or empty canvases cannot present.
    private SurfaceLifecycleState availability() {
        return visible && !metrics.physicalSize().isEmpty() ? SurfaceLifecycleState.ACTIVE : SurfaceLifecycleState.OCCLUDED;
    }

    /// Drops stale frames on suspension and redraws after resuming.
    private void updateAvailability() {
        var next = availability();
        if (state == next) return;
        state = next;
        painted = dirty = false;
        if (next == SurfaceLifecycleState.OCCLUDED) {
            releaseSoftwareFrames();
            if (ime != null) ime.cancelComposition();
        }
        if (listener != null) listener.onLifecycleChanged(next);
        if (next == SurfaceLifecycleState.ACTIVE) requestWakeup();
    }

    /// Forwards a logical pointer event timestamped on the host clock.
    public void pointer(HostPointerEvent event) {
        host.checkThread();
        if (state == SurfaceLifecycleState.ACTIVE && listener != null) listener.onPointerEvent(event);
    }

    /// Forwards a key or committed text sample on the host clock.
    public void key(HostKeyEvent event) {
        host.checkThread();
        if (state == SurfaceLifecycleState.ACTIVE && listener != null) listener.onKeyEvent(event);
    }

    /// Forwards a browser focus transition.
    public void setFocused(boolean focused) {
        if (!focused && lock != null) lock.setPointerLocked(false);
        host.checkThread();
        if (state == SurfaceLifecycleState.ACTIVE && listener != null) listener.onFocusChanged(focused);
    }

    /// Coalesces all outstanding paint requests until the next eligible frame.
    @Override public void requestWakeup() {
        host.checkThread();
        if (state != SurfaceLifecycleState.ACTIVE) return;
        dirty = true;
        host.wakeUp();
    }

    /// Whether to keep the browser frame scheduler awake.
    boolean needsPaint() {
        return state == SurfaceLifecycleState.ACTIVE && listener != null
                && (dirty || pacing.mode() == FramePacingMode.CONTINUOUS_VSYNC);
    }

    /// Delivers one paint, deferring a reentrant request until the next frame.
    void paint() {
        long now = host.nanoTime();
        if (painted && pacing.mode() == FramePacingMode.CAPPED && now - lastPaint < 1_000_000_000L / pacing.maxFps()) return;
        lastPaint = now;
        painted = true;
        dirty = false;
        if (listener != null) listener.onPaintRequested();
    }

    /// Begins one exclusive region stream for the current canvas extent.
    @Override public @Nullable SoftwareRegionSession beginFrame(int width, int height) {
        host.checkThread();
        var size = metrics.physicalSize();
        if (regionFrames == null || state != SurfaceLifecycleState.ACTIVE
                || width != size.width() || height != size.height()) return null;
        if (frames.leased()) throw new IllegalStateException("Canvas frame already leased");
        frames.release();
        return regionFrames.begin(size);
    }

    /// Leases the current canvas extent only. Resize, suspension and close invalidate outstanding writes.
    @Override public @Nullable SoftwareFrame acquireFrame(int width, int height) {
        host.checkThread();
        var size = metrics.physicalSize();
        if (state != SurfaceLifecycleState.ACTIVE || width != size.width() || height != size.height()) return null;
        if (regionFrames != null) {
            if (regionFrames.leased()) throw new IllegalStateException("Canvas frame already leased");
            regionFrames.release();
        }
        return frames.acquire(size);
    }

    /// Retires the canvas, stops input and delivers one final lifecycle event.
    @Override public void close() {
        host.checkThread();
        if (state == SurfaceLifecycleState.CLOSED) return;
        if (lock != null) lock.setPointerLocked(false);
        if (policy != null) policy.setWindowState(WindowState.NORMAL);
        state = SurfaceLifecycleState.CLOSED;
        resetControls();
        if (accessibility != null) {
            accessibility.setHandler(null);
            accessibility = null;
        }
        if (nativeViews != null) {
            nativeViews.close();
            nativeViews = null;
        }
        if (gpu != null) {
            gpu.close();
            gpu = null;
        }
        if (ime != null) {
            ime.close();
            ime = null;
        }
        releaseSoftwareFrames();
        host.releaseWindow();
        @Nullable var receiver = listener;
        listener = null;
        if (receiver != null) receiver.onLifecycleChanged(state);
    }

    /// DOM-confirmed fullscreen state.
    private @Nullable WindowStateTracker policy;
    /// DOM-confirmed pointer constraint.
    private @Nullable PointerLockTracker lock;

    /// Attaches browser operations without requiring DOM access from a standalone frame sink.
    void bindControls(java.util.function.Consumer<Boolean> fullscreen, java.util.function.Predicate<Boolean> pointer) {
        policy = new WindowStateTracker(value -> {
            if (state != SurfaceLifecycleState.CLOSED && (value == WindowState.NORMAL || value == WindowState.FULLSCREEN))
                fullscreen.accept(value == WindowState.FULLSCREEN);
        }, _ -> {}, _ -> {});
        lock = new PointerLockTracker(enabled -> state != SurfaceLifecycleState.CLOSED && pointer.test(enabled));
    }

    /// Relays browser fullscreen changes, including Escape.
    void fullscreenChanged(boolean enabled) {
        if (policy != null) policy.update(enabled ? WindowState.FULLSCREEN : WindowState.NORMAL);
    }

    /// Relays browser pointer lock and cancellation.
    void pointerLockChanged(boolean enabled) {
        if (lock != null) lock.update(enabled);
    }

    /// Replacing or removing a canvas revokes both DOM permissions.
    void resetControls() {
        pointerLockChanged(false);
        fullscreenChanged(false);
    }
}
