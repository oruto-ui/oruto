package org.glavo.oruto.platform.xdg.internal.wayland;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.platform.xdg.internal.*;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.platform.xdg.internal.wayland.WaylandHost.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Shared wl_surface and xdg_surface lifecycle.
@NotNullByDefault
abstract class WaylandSurface extends XDGSurface {
    /// Display owner.
    final WaylandHost host;
    /// Optional seat text input bound to this surface.
    private final @Nullable WaylandTextInput ime;
    /// Compositor target.
    final MemorySegment surface;
    /// Shell parent.
    final MemorySegment shell;
    /// Surface role.
    MemorySegment role = NULL;
    /// Fractional scaling subscription.
    private MemorySegment fractional = NULL;
    /// Logical destination.
    private MemorySegment viewport = NULL;
    /// Outputs currently intersecting the window.
    private final Set<Long> outputs = new HashSet<>();
    /// Preferred logical scale.
    private float preferred;
    /// Last buffer scale committed to wl_surface without wp_viewport.
    private int bufferScale = 1;
    /// Buffer currently in use and its alternate.
    private final List<WaylandShmBuffer> buffers = new ArrayList<>();
    /// Surface changes not yet committed because both slots were busy.
    private IntDamageRegion waiting = IntDamageRegion.EMPTY;
    /// Size committed on xdg_surface.configure.
    @Nullable Size pending;
    /// Whether the shell has acknowledged its first size.
    boolean configured;

    /// Allocates the surface before its specific shell role.
    WaylandSurface(WaylandHost host, Size size, float scale) {
        super(host.loop, size, scale);
        this.host = host;
        surface = host.create(host.global("wl_compositor"), 0, "wl_surface");
        ime = WaylandTextInput.create(host, surface);
        host.surfaces.put(surface.address(), this);
        host.listen(surface, (op, args) -> {
            if (op == 0) outputs.add(object(args, 0).address());
            if (op == 1) outputs.remove(object(args, 0).address());
            if (op == 2 && fractional.address() == 0) preferred = number(args, 0);
            rescale();
        });
        var manager = host.global("wp_fractional_scale_manager_v1");
        if (manager.address() != 0 && host.global("wp_viewporter").address() != 0) {
            viewport = host.create(host.global("wp_viewporter"), 1, "wp_viewport", surface);
            fractional = host.create(manager, 1, "wp_fractional_scale_v1", surface);
            host.listen(fractional, (op, args) -> {
                preferred = number(args, 0) / 120f;
                rescale();
            });
        }
        shell = host.create(host.global("xdg_wm_base"), 2, "xdg_surface", surface);
        host.listen(shell, (op, args) -> {
            host.request(shell, 4, number(args, 0));
            configured = true;
            Size next = pending == null ? metrics().logicalSize() : pending;
            pending = null;
            apply(next, metrics().scaleFactor());
        });
    }

    /// Awaits configure only for initial role mapping.
    void configure() {
        host.request(surface, 6);
        host.sync();
        if (!configured) host.sync();
    }

    /// Prefers compositor-assigned fractional scale to integer output scales and refreshes output cadence.
    void rescale() {
        refreshDisplayInterval();
        float factor = preferred;
        if (factor <= 0) {
            factor = 1;
            for (long output : outputs) factor = Math.max(factor, host.outputs.getOrDefault(output, 1));
        }
        if (factor != metrics().scaleFactor()) apply(metrics().logicalSize(), factor);
    }

    /// Updates composition pacing to match the fastest output containing this surface.
    void refreshDisplayInterval() {
        updateDisplayIntervalNanos(host.frameIntervalNanosForOutputs(outputs));
    }

    /// Keeps shell and physical extents synchronized.
    void apply(Size size, float factor) {
        if (viewport.address() != 0) {
            host.request(viewport, 2, Math.max(1, Math.round(size.width())), Math.max(1, Math.round(size.height())));
        } else if (host.version(surface) >= 3) {
            factor = Math.max(1, Math.round(factor));
        } else factor = 1;
        updateMetrics(size, factor);
    }

    /// Only compositors advertising text-input-v3 provide native composition.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == org.glavo.oruto.spi.ime.IMEInputCapability.class) return type.cast(ime);
        return super.queryCapability(type);
    }

    /// Wayland WSI family.
    @Override public NativeSurfaceKind nativeSurfaceKind() { return NativeSurfaceKind.WAYLAND_SURFACE; }
    /// Native wl_display.
    @Override public long nativeDisplayHandle() { return host.display.address(); }
    /// Native wl_surface.
    @Override public long nativeHandle() { return surface.address(); }

    /// Uses a compositor-owned copy only after wl_buffer.release.
    @Override protected long presentPixels(MemorySegment pixels, int width, int height, IntDamageRegion damage) {
        if (!configured) return 0;
        // A queued frame may predate the latest acknowledged configure or scale change.
        var extent = metrics().physicalSize();
        if (width != extent.width() || height != extent.height()) return 0;
        boolean integerScale = viewport.address() == 0 && host.version(surface) >= 3;
        int scale = integerScale ? Math.max(1, Math.round(metrics().scaleFactor())) : 1;
        if (integerScale && (width % scale != 0 || height % scale != 0)) return 0;
        if (!buffers.isEmpty() && (buffers.getFirst().width != width || buffers.getFirst().height != height)) trim();
        @Nullable WaylandShmBuffer free = null;
        for (var b : buffers) {
            b.pending = b.pending.unionBounded(damage);
            if (free == null && !b.busy) free = b;
        }
        waiting = waiting.unionBounded(damage);
        if (waiting.isEmpty()) return 0;
        if (free == null && buffers.size() < 2) {
            free = new WaylandShmBuffer(host, width, height, () -> {
                if (!waiting.isEmpty() && !isClosed()) flushWaiting();
            });
            buffers.add(free);
        }
        if (free == null) return 0;
        long bytes = free.attach(surface, pixels);
        if (integerScale && bufferScale != scale) {
            host.request(surface, 8, scale);
            bufferScale = scale;
        }
        if (host.version(surface) >= 4) {
            for (var r : waiting.rects()) host.request(surface, 9, r.x(), r.y(), r.width(), r.height());
        } else host.request(surface, 2, 0, 0, width, height);
        host.request(surface, 6);
        waiting = IntDamageRegion.EMPTY;
        return bytes;
    }

    /// Changes the pointer shape for the currently entered surface.
    @Override protected void cursorChanged(CursorShape shape) { host.seat.cursor(this, shape); }

    /// An empty input region allows click-through.
    @Override protected void inputChanged(@Nullable @Unmodifiable List<Rect> regions) {
        MemorySegment region = NULL;
        if (regions != null) {
            region = host.create(host.global("wl_compositor"), 1, "wl_region");
            for (var r : regions) host.request(region, 1, Math.round(r.x()), Math.round(r.y()),
                    Math.round(r.width()), Math.round(r.height()));
        }
        host.request(surface, 5, region);
        host.destroy(region, 0);
        host.request(surface, 6);
    }

    /// Releases all client mappings.
    @Override protected void trim() {
        waiting = IntDamageRegion.EMPTY;
        for (var buffer : buffers) buffer.close();
        buffers.clear();
    }

    /// Releases the role before its parent.
    @Override protected void destroy() {
        trim();
        if (ime != null) ime.close();
        host.surfaces.remove(surface.address());
        host.destroy(fractional, 0);
        host.destroy(viewport, 0);
        host.destroy(role, 0);
        host.destroy(shell, 0);
        host.destroy(surface, 0);
    }
}
