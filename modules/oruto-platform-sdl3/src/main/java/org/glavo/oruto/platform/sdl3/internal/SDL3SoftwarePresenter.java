package org.glavo.oruto.platform.sdl3.internal;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.sdl3.internal.SDL3Constants.*;

/// Persistent BGRA staging with streaming texture or window-surface presentation.
@NotNullByDefault
final class SDL3SoftwarePresenter implements SoftwarePresentCapability, AutoCloseable {
    /// Owning surface.
    private final SDL3Surface owner;
    /// Native functions.
    private final SDL3Bindings sdl;
    /// Renderer if available.
    private MemorySegment renderer = NULL;
    /// Streaming texture matching the current backing size.
    private MemorySegment texture = NULL;
    /// Window-surface mode.
    private boolean direct;
    /// Requested synchronization.
    private boolean vsync = true;
    /// Storage retained between leases.
    private @Nullable Arena storage;
    /// Top-down staging buffer.
    private MemorySegment pixels = NULL;
    /// Backing width.
    private int width;
    /// Backing height.
    private int height;
    /// Monotonic lease sequence.
    private long sequence;
    /// Outstanding lease, if any.
    private @Nullable Frame active;
    /// Requires a complete refresh on the next submission.
    private boolean dirty = true;

    /// Defers renderer creation until the first frame.
    SDL3SoftwarePresenter(SDL3Surface owner) {
        this.owner = owner;
        sdl = owner.sdl;
        direct = "surface".equals(owner.host.options.get("sdl3.presentMode"));
    }

    /// Applies synchronization to existing and future renderers.
    void pacing(FramePacingConfig config) {
        vsync = config.mode() == FramePacingMode.ON_DEMAND_VSYNC || config.mode() == FramePacingMode.CONTINUOUS_VSYNC;
        if (renderer.address() != 0) sdl.setRenderVSync(renderer, vsync ? 1 : 0);
    }

    /// Releases device storage while retaining CPU pixels for the next upload.
    void invalidate() {
        dirty = true;
        if (texture.address() != 0) sdl.destroyTexture(texture);
        texture = NULL;
    }

    /// Initializes one presentation path per window.
    private void prepare() {
        if (direct) return;
        if (renderer.address() == 0) {
            try (var arena = Arena.ofConfined()) {
                @Nullable String name = owner.host.options.get("sdl3.rendererDriver");
                renderer = sdl.createRenderer(owner.window, name == null ? NULL : arena.allocateFrom(name));
            }
            if (renderer.address() == 0) {
                direct = true;
                return;
            }
            sdl.setRenderVSync(renderer, vsync ? 1 : 0);
        }
        if (texture.address() == 0) {
            texture = sdl.require(sdl.createTexture(renderer, PIXELFORMAT_BGRA32, TEXTUREACCESS_STREAMING, width, height));
        }
    }

    /// Grants exclusive access to a reusable buffer of the requested size.
    @Override public @Nullable SoftwareFrame acquireFrame(int w, int h) {
        owner.checkOpen();
        if (owner.lifecycleState() == SurfaceLifecycleState.HIBERNATED || active != null || w <= 0 || h <= 0) return null;
        if (w != width || h != height) {
            long bytes = Math.multiplyExact(Math.multiplyExact(w, 4), (long) h);
            invalidate();
            if (storage != null) storage.close();
            storage = Arena.ofConfined();
            pixels = storage.allocate(bytes, 16);
            width = w;
            height = h;
        }
        prepare();
        return active = new Frame(++sequence);
    }

    /// Byte offset of the first pixel of a rectangle.
    private long offset(IntRect rect) { return ((long) rect.y() * width + rect.x()) * 4; }

    /// Uploads exact rectangles to a retained texture.
    private long upload(Arena arena, IntDamageRegion region, boolean full) {
        for (var rect : region.rects()) {
            var r = full ? NULL : SDL3Layouts.rect(arena, rect.x(), rect.y(), rect.width(), rect.height());
            sdl.check(sdl.updateTexture(texture, r, pixels.asSlice(offset(rect)), width * 4));
        }
        sdl.check(sdl.renderClear(renderer));
        sdl.check(sdl.renderTexture(renderer, texture, NULL, NULL));
        sdl.check(sdl.renderPresent(renderer));
        return region.totalPixels() * 4;
    }

    /// Converts damaged pixels directly into the driver-owned surface.
    private long copy(Arena arena, IntDamageRegion region, boolean full) {
        var layout = SDL3Layouts.NATIVE.surface;
        var surface = sdl.require(sdl.getWindowSurface(owner.window)).reinterpret(layout.byteSize());
        int w = surface.get(JAVA_INT, 8), h = surface.get(JAVA_INT, 12);
        region = region.intersect(new IntRect(0, 0, w, h));
        if (region.isEmpty()) return 0;
        var rects = arena.allocate(SDL3Layouts.NATIVE.rect, region.size());
        sdl.check(sdl.lockSurface(surface));
        try {
            int format = surface.get(JAVA_INT, 4), pitch = surface.get(JAVA_INT, 16);
            var dest = surface.get(ADDRESS, SDL3Layouts.offset(layout, "pixels")).reinterpret((long) pitch * h);
            int pixelSize = format & 255;
            int i = 0;
            for (var r : region.rects()) {
                rects.asSlice(i++ * 16L, 16).copyFrom(SDL3Layouts.rect(arena, r.x(), r.y(), r.width(), r.height()));
                long start = (long) r.y() * pitch + (long) r.x() * pixelSize;
                sdl.check(sdl.convertPixels(r.width(), r.height(), PIXELFORMAT_BGRA32, pixels.asSlice(offset(r)),
                        width * 4, format, dest.asSlice(start), pitch));
            }
        } finally {
            sdl.unlockSurface(surface);
        }
        sdl.check(full ? sdl.updateWindowSurface(owner.window)
                : sdl.updateWindowSurfaceRects(owner.window, rects, region.size()));
        return region.totalPixels() * 4;
    }

    /// Retires device storage and unleased CPU storage.
    void hibernate() {
        invalidate();
        if (active == null && storage != null) {
            storage.close();
            storage = null;
            pixels = NULL;
            width = height = 0;
        }
    }

    /// Releases all device and CPU resources before window destruction.
    @Override public void close() {
        active = null;
        invalidate();
        if (renderer.address() != 0) sdl.destroyRenderer(renderer);
        else if (direct) sdl.destroyWindowSurface(owner.window);
        if (storage != null) storage.close();
    }

    /// Single-submission lease.
    @NotNullByDefault
    private final class Frame implements SoftwareFrame {
        /// Lease identity.
        private final long id;
        /// Transferred bytes.
        private long synced;
        /// Prevents repeated submission.
        private boolean submitted;

        /// Captures the next lease number.
        Frame(long id) { this.id = id; }

        /// Returns writable pixels while leased.
        @Override public MemorySegment pixels() {
            if (active != this) throw new IllegalStateException("Expired SDL frame");
            return pixels;
        }

        /// Physical width.
        @Override public int width() { return width; }
        /// Physical height.
        @Override public int height() { return height; }
        /// Bytes per row.
        @Override public int strideBytes() { return width * 4; }
        /// Staging channel order.
        @Override public boolean bgraOrder() { return true; }
        /// Stable frame identity.
        @Override public long frameId() { return id; }
        /// Bytes copied at submission.
        @Override public long lastSyncedBytes() { return synced; }
        /// Presents all pixels.
        @Override public void present() { presentExact(null); }
        /// Presents rectangular damage.
        @Override public void present(@Nullable IntRect rect) { presentExact(rect == null ? null : IntDamageRegion.of(rect)); }
        /// Preserves disjoint damage.
        @Override public void present(@Nullable IntDamageRegion region) { presentExact(region); }

        /// Clips writes to the current buffer.
        @Override public void presentExact(@Nullable IntDamageRegion damage) {
            owner.checkOpen();
            if (active != this || submitted) throw new IllegalStateException("Invalid SDL frame submission");
            submitted = true;
            prepare();
            var bounds = new IntRect(0, 0, width, height);
            boolean full = damage == null || dirty;
            var region = full ? IntDamageRegion.of(bounds) : damage.intersect(bounds);
            dirty = true;
            try (var arena = Arena.ofConfined()) {
                synced = direct ? copy(arena, region, full) : upload(arena, region, full);
                dirty = false;
            }
        }

        /// Releases this lease without affecting any later lease.
        @Override public void close() {
            if (active != this) return;
            active = null;
            if (owner.lifecycleState() == SurfaceLifecycleState.HIBERNATED) hibernate();
        }
    }
}
