package org.glavo.oruto.platform.kms.internal;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// One full-screen output with CPU and optional GBM presentation.
@NotNullByDefault
final class KMSWindowSurface implements WindowSurface, DisplayTopologyCapability, SoftwarePresentCapability,
        NativeHandleCapability, PostSwapBuffersCapability, CursorCapability, HibernationCapability {
    /// Frame submission is independent of the UI event loop.
    @Override public boolean supportsIndependentPresentation() { return true; }

    /// Sampling period for independent animation ticks.
    @Override public long compositionIntervalNanos() {
        return pacing.compositionIntervalNanos(1_000_000_000L / Math.max(1, scanout.display.selection.mode().refresh()));
    }

    /// No callbacks before the client attaches.
    private static final SurfaceEventListener EMPTY = new Detached();

    /// Listener used when a surface has no client.
    @NotNullByDefault
    private static final class Detached implements SurfaceEventListener {}
    /// Platform wakeup source.
    private final KMSEventLoop loop;
    /// Shared controller state.
    final KMSScanout scanout;
    /// Fixed scanout dimensions.
    private final SurfaceMetrics metrics;
    /// Active clockwise rotation between rendered scene pixels and physical scanout pixels.
    final SurfaceRotation rotation;
    /// Rendered pixel width matching {@link #acquireFrame(int, int)}.
    final int renderedWidth;
    /// Rendered pixel height matching {@link #acquireFrame(int, int)}.
    final int renderedHeight;
    /// Most recent refresh waveform hint reported by a software presenter.
    private volatile SoftwareRefreshHint lastRefreshHint = SoftwareRefreshHint.AUTO;
    /// Initial topology.
    private final @Unmodifiable List<DisplayInfo> outputs;
    /// Coalesces cross-thread paint requests.
    private final AtomicBoolean requested = new AtomicBoolean();
    /// Listener owned by the platform thread.
    SurfaceEventListener listener = EMPTY;
    /// Current visibility.
    private volatile SurfaceLifecycleState state = SurfaceLifecycleState.ACTIVE;
    /// Desired visibility across VT switches.
    private boolean shown = true;
    /// Whether this VT is active.
    private boolean enabled = true;
    /// Paint cadence.
    private FramePacingConfig pacing = FramePacingConfig.DEFAULT;
    /// Earliest next capped paint.
    private long deadline;
    /// Current software writer.
    private @Nullable Frame writer;
    /// Software frame counter.
    /// Shared single-writer lease and monotonic sequence tracker.
    private final RetainedSoftwareFrameBase.LeaseState lease = new RetainedSoftwareFrameBase.LeaseState();

    /// Derives geometry from the selected timing rather than the requested window size.
    KMSWindowSurface(KMSEventLoop loop, KMSScanout scanout) {
        this.loop = loop;
        this.scanout = scanout;
        rotation = scanout.display.rotation;
        renderedWidth = rotation.swapsAxes() ? scanout.height : scanout.width;
        renderedHeight = rotation.swapsAxes() ? scanout.width : scanout.height;
        var selection = scanout.display.selection;
        float scale = selection.scale();
        var logical = new Size(renderedWidth / scale, renderedHeight / scale);
        metrics = new SurfaceMetrics(logical, new IntSize(renderedWidth, renderedHeight), scale, Rect.EMPTY);
        var bounds = new Rect(0, 0, logical.width(), logical.height());
        float hz = Math.max(0f, (float) selection.mode().refresh());
        var capabilities = new DisplayCapabilities(hz,
                parseSubpixelOrder(System.getProperty("oruto.display.subpixel")),
                DisplayColorSpace.SRGB, 1f,
                parseDisplayMedium(System.getProperty("oruto.display.medium")),
                org.glavo.oruto.base.color.Color.REFERENCE_SDR_WHITE_NITS);
        outputs = List.of(new DisplayInfo(selection.connector().id(), selection.connector().name(), true,
                bounds, bounds, IntRect.ofSize(metrics.physicalSize()), scale, capabilities));
    }

    /// Most recent refresh waveform hint submitted via software presentation.
    SoftwareRefreshHint lastRefreshHint() { return lastRefreshHint; }

    /// Parses an optional `-Doruto.display.medium` override for embedded OLED or e-paper panels.
    private static DisplayMedium parseDisplayMedium(@Nullable String value) {
        if (value == null || value.isBlank()) return DisplayMedium.STANDARD;
        return switch (value.strip().toLowerCase(Locale.ROOT).replace('-', '_')) {
            case "oled" -> DisplayMedium.OLED;
            case "e_paper", "epaper" -> DisplayMedium.E_PAPER;
            case "projector" -> DisplayMedium.PROJECTOR;
            default -> DisplayMedium.STANDARD;
        };
    }

    /// Parses an optional `-Doruto.display.subpixel` override for embedded panels.
    private static DisplaySubpixelOrder parseSubpixelOrder(@Nullable String value) {
        if (value == null || value.isBlank()) return DisplaySubpixelOrder.UNKNOWN;
        return switch (value.strip().toLowerCase(Locale.ROOT).replace('-', '_')) {
            case "none" -> DisplaySubpixelOrder.NONE;
            case "rgb", "rgb_horizontal" -> DisplaySubpixelOrder.RGB_HORIZONTAL;
            case "bgr", "bgr_horizontal" -> DisplaySubpixelOrder.BGR_HORIZONTAL;
            case "rgb_vertical" -> DisplaySubpixelOrder.RGB_VERTICAL;
            case "bgr_vertical" -> DisplaySubpixelOrder.BGR_VERTICAL;
            case "non_standard" -> DisplaySubpixelOrder.NON_STANDARD;
            default -> DisplaySubpixelOrder.UNKNOWN;
        };
    }

    /// Exposes native handles only when a GBM window exists.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == SoftwarePresentCapability.class || type == DisplayTopologyCapability.class
                || type == CursorCapability.class || type == HibernationCapability.class) return type.cast(this);
        if (scanout.gbm != null && (type == NativeHandleCapability.class || type == PostSwapBuffersCapability.class))
            return type.cast(this);
        return null;
    }

    /// Stable connector identity.
    @Override public long surfaceId() { return outputs.getFirst().displayId(); }
    /// A session owns one generation.
    @Override public long surfaceGeneration() { return 1; }
    /// Current presentation availability.
    @Override public SurfaceLifecycleState lifecycleState() { return state; }
    /// Selected mode and panel scale.
    @Override public SurfaceMetrics metrics() { return metrics; }
    /// Single active output.
    @Override public @Unmodifiable List<DisplayInfo> displays() { return outputs; }
    /// Topology is fixed until the session is reopened.
    @Override public void setListener(@Nullable Runnable listener) {}
    /// A console has no title bar.
    @Override public void setTitle(String title) {}
    /// No separate popup planes are available.
    @Override public PopupSurface createPopup(PopupAnchor anchor, Size size) {
        throw new UnsupportedOperationException("KMS supports one full-screen surface");
    }
    /// Replaces or detaches event routing.
    @Override public void setEventListener(@Nullable SurfaceEventListener target) {
        listener = target == null ? EMPTY : target;
        if (target != null) requestWakeup();
    }
    /// A hidden window yields the controller.
    @Override public void setVisible(boolean value) {
        shown = value;
        activate(enabled);
    }

    /// Restores the console while the seat is disabled.
    void activate(boolean value) {
        enabled = value;
        if (state == SurfaceLifecycleState.CLOSED || state == SurfaceLifecycleState.HIBERNATED) return;
        boolean active = shown && enabled;
        if (active == (state == SurfaceLifecycleState.ACTIVE)) return;
        if (active) scanout.resume();
        else scanout.pause();
        state = active ? SurfaceLifecycleState.ACTIVE : SurfaceLifecycleState.OCCLUDED;
        listener.onLifecycleChanged(state);
        listener.onFocusChanged(active);
        if (active) requestWakeup();
    }

    /// Drains the presenter before releasing idle storage.
    @Override public void hibernate() {
        if (state == SurfaceLifecycleState.CLOSED || state == SurfaceLifecycleState.HIBERNATED) return;
        state = SurfaceLifecycleState.HIBERNATED;
        try { listener.onLifecycleChanged(state); } finally { scanout.hibernate(); }
    }

    /// Requests new pixels without reusing a retired framebuffer.
    @Override public void resume() {
        if (state != SurfaceLifecycleState.HIBERNATED) return;
        state = SurfaceLifecycleState.OCCLUDED;
        if (shown && enabled) activate(true);
        else listener.onLifecycleChanged(state);
    }

    /// Changes the paint cadence without scheduling an idle timer.
    @Override public void setFramePacing(FramePacingConfig config) {
        pacing = config;
        deadline = 0;
        requestWakeup();
    }

    /// Coalesces pending work until a buffer is free.
    @Override public void requestWakeup() {
        if (state == SurfaceLifecycleState.ACTIVE && requested.compareAndSet(false, true)) loop.wakeUp();
    }

    /// Delivers due paints and returns the next requested timeout, or -1 for an indefinite wait.
    int paint() {
        if (!requested.get() || state != SurfaceLifecycleState.ACTIVE || scanout.pending()) return -1;
        long remaining = deadline - System.nanoTime();
        if (deadline != 0 && remaining > 0) return (int) Math.ceilDiv(remaining, 1_000_000L);
        requested.set(false);
        int rate = switch (pacing.mode()) {
            case CAPPED -> pacing.maxFps();
            case CONTINUOUS_VSYNC -> Math.max(1, scanout.display.selection.mode().refresh());
            default -> 0;
        };
        deadline = rate == 0 ? 0 : System.nanoTime() + 1_000_000_000L / rate;
        listener.onPaintRequested();
        if (pacing.mode() == FramePacingMode.CONTINUOUS_VSYNC && listener != EMPTY) requestWakeup();
        return -1;
    }

    /// Provides the mapped back buffer with its actual kernel row pitch.
    @Override public synchronized @Nullable SoftwareFrame acquireFrame(int width, int height) {
        if (writer != null || state != SurfaceLifecycleState.ACTIVE
                || width != renderedWidth || height != renderedHeight) return null;
        lease.begin(width, height);
        writer = new Frame(scanout.acquire(), lease.pending());
        return writer;
    }

    /// A single exclusive mapped buffer lease.
    @NotNullByDefault
    private final class Frame implements SoftwareFrame {
        /// Writable buffer.
        private final KMSDumbBuffer storage;
        /// Submission number.
        private final long id;
        /// Prevents duplicate presents.
        private boolean submitted;

        /// Assigns a buffer to the caller.
        Frame(KMSDumbBuffer storage, long id) { this.storage = storage; this.id = id; }
        /// Top-down XRGB data.
        @Override public MemorySegment pixels() { return storage.pixels; }
        /// Rendered scene width.
        @Override public int width() { return renderedWidth; }
        /// Rendered scene height.
        @Override public int height() { return renderedHeight; }
        /// Bytes including row padding.
        @Override public int strideBytes() { return storage.pitch; }
        /// Little-endian BGRX.
        @Override public boolean bgraOrder() { return true; }
        /// Clockwise rotation applied when flushing rendered tiles to scanout storage.
        @Override public SurfaceRotation rotation() { return rotation; }
        /// Lease sequence.
        @Override public long frameId() { return id; }
        /// Submits full damage.
        @Override public void present() { present((IntRect) null); }
        /// Submits a single frame with optional damage.
        @Override public void present(@Nullable IntRect dirty) {
            present(dirty == null ? null : IntDamageRegion.of(dirty));
        }
        /// Copy traffic for this lease only.
        private long synced;
        /// Captures the completed submission before another lease can start.
        @Override public long lastSyncedBytes() { return synced; }
        /// Records the latest refresh hint before delegating to exact damage submission.
        @Override public void presentExact(@Nullable IntDamageRegion dirty, SoftwareRefreshHint hint) {
            lastRefreshHint = hint;
            presentExact(dirty);
        }
        /// Submits the exact set of completed writes.
        @Override public void present(@Nullable IntDamageRegion dirty) {
            synchronized (KMSWindowSurface.this) {
                if (submitted || writer != this) throw new IllegalStateException("Inactive software frame");
                if (state == SurfaceLifecycleState.ACTIVE) {
                    @Nullable var scanoutDirty = rotation.toScanoutDamage(dirty, renderedWidth, renderedHeight);
                    scanout.present(storage, scanoutDirty);
                    synced = scanout.lastSyncedBytes();
                    if (!loop.isPlatformThread()) loop.wakeUp();
                } else {
                    storage.pending = IntDamageRegion.of(new IntRect(0, 0, scanout.width, scanout.height));
                }
                submitted = true;
            }
        }
        /// Returns the writer slot.
        @Override public void close() {
            synchronized (KMSWindowSurface.this) {
                if (writer != this) return;
                if (submitted) lease.commit();
                else {
                    lease.abort();
                    // An aborted render can have overwritten arbitrary pixels.
                    storage.pending = IntDamageRegion.of(new IntRect(0, 0, scanout.width, scanout.height));
                }
                writer = null;
            }
        }
    }

    /// GBM native window contract.
    @Override public NativeSurfaceKind nativeSurfaceKind() { return NativeSurfaceKind.GBM_SURFACE; }
    /// Borrowed GBM surface.
    @Override public long nativeHandle() { return scanout.gbm == null ? 0 : scanout.gbm.surface.address(); }
    /// Borrowed GBM device.
    @Override public long nativeDisplayHandle() { return scanout.gbm == null ? 0 : scanout.gbm.device.address(); }
    /// Submits a completed EGL swap.
    @Override public void postSwapBuffers() {
        if (state == SurfaceLifecycleState.ACTIVE) {
            scanout.swap();
            if (!loop.isPlatformThread()) loop.wakeUp();
        }
    }
    /// Retires locks before EGL releases its BOs.
    @Override public void beforeSwapchainClose() { scanout.retireGPU(); }
    /// A single arrow shape is available on supported hardware.
    @Override public void setCursor(CursorShape shape) { scanout.cursor(shape != CursorShape.NONE); }
    /// Ends presentation and restores console scanout before host teardown.
    @Override public void close() {
        if (state == SurfaceLifecycleState.CLOSED) return;
        state = SurfaceLifecycleState.CLOSED;
        try {
            scanout.pause();
            listener.onLifecycleChanged(state);
        } finally {
            listener = EMPTY;
            loop.requestExit();
        }
    }
}
