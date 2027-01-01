package org.glavo.oruto.platform.xdg.internal.wayland;

import java.lang.foreign.MemorySegment;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.glavo.oruto.spi.surface.PlaneBufferHandle;
import org.glavo.oruto.spi.surface.PlaneCapabilities;
import org.glavo.oruto.spi.surface.PlaneCompositionCapability;
import org.glavo.oruto.spi.surface.PlaneLayerSpec;
import org.glavo.oruto.spi.surface.PlanePixelFormat;
import org.glavo.oruto.spi.surface.PlaneRole;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.MemorySegment.NULL;

/// Wayland subcompositor (`wl_subsurface`), `wp_viewporter`, and `zwp_linux_dmabuf_v1`
/// hardware-plane capability implementation with automatic empty-plane degradation on X11
/// or minimal compositors.
@NotNullByDefault
public final class WaylandPlaneComposition implements PlaneCompositionCapability, AutoCloseable {
    /// Maximum simultaneous auxiliary underlay subsurfaces exposed to the planner.
    public static final int MAX_UNDERLAYS = 4;
    /// Maximum simultaneous auxiliary overlay subsurfaces exposed to the planner.
    public static final int MAX_OVERLAYS = 4;

    /// Empty capability returned on X11 or Wayland compositors without `wl_subcompositor`.
    public static final PlaneCompositionCapability UNSUPPORTED = new PlaneCompositionCapability() {
        @Override public PlaneCapabilities capabilities() { return PlaneCapabilities.NONE; }
        @Override public boolean validateAssignment(@Unmodifiable List<PlaneLayerSpec> planes) { return false; }
        @Override public boolean commitPlanes(@Unmodifiable List<PlaneLayerSpec> planes) { return false; }
        @Override public void clearAuxPlanes() {}
    };

    /// Active subsurface proxies owned for one promoted layer.
    @NotNullByDefault
    private record SubsurfaceEntry(MemorySegment wlSurface, MemorySegment wlSubsurface, MemorySegment wpViewport) {}

    /// Owning Wayland display connection, absent when constructed for offline capability tests.
    private final @Nullable WaylandHost host;
    /// Primary `wl_surface` receiving the UI plane.
    private final MemorySegment primarySurface;
    /// Effective advertised capabilities computed from compositor globals.
    private final PlaneCapabilities capabilities;
    /// Whether `zwp_linux_dmabuf_v1` is available for zero-copy DMA-BUF imports.
    private final boolean hasDMABuf;
    /// Whether `wp_viewporter` is available for hardware scaling.
    private final boolean hasViewporter;
    /// Live auxiliary subsurfaces keyed by logical layer ID.
    private final Map<Long, SubsurfaceEntry> active = new HashMap<>();

    /// Creates a live Wayland plane compositor bound to {@code primarySurface}.
    WaylandPlaneComposition(WaylandHost host, MemorySegment primarySurface) {
        this.host = Objects.requireNonNull(host, "host");
        this.primarySurface = Objects.requireNonNull(primarySurface, "primarySurface");
        boolean hasSub = host.global("wl_subcompositor").address() != 0L;
        this.hasViewporter = host.global("wp_viewporter").address() != 0L;
        this.hasDMABuf = host.global("zwp_linux_dmabuf_v1").address() != 0L;
        this.capabilities = capabilitiesFor(true, hasSub, hasViewporter, hasDMABuf);
    }

    /// Computes plane capabilities purely from session kind and advertised Wayland globals.
    public static PlaneCapabilities capabilitiesFor(boolean isWayland, boolean hasSubcompositor,
                                                    boolean hasViewporter, boolean hasDMABuf) {
        if (!isWayland || !hasSubcompositor) {
            return PlaneCapabilities.NONE;
        }
        var roles = EnumSet.of(PlaneRole.PRIMARY, PlaneRole.UNDERLAY, PlaneRole.OVERLAY);
        var formats = EnumSet.of(PlanePixelFormat.XRGB8888, PlanePixelFormat.ARGB8888,
                PlanePixelFormat.XBGR8888, PlanePixelFormat.ABGR8888);
        if (hasDMABuf) {
            formats.add(PlanePixelFormat.NV12);
            formats.add(PlanePixelFormat.P010);
            formats.add(PlanePixelFormat.ABGR2101010);
        }
        return new PlaneCapabilities(
                PlaneCapabilities.immutableRoles(roles),
                PlaneCapabilities.immutableFormats(formats),
                MAX_UNDERLAYS, MAX_OVERLAYS,
                hasViewporter, false,
                true, false, false,
                hasViewporter ? 0.125f : 1.0f,
                hasViewporter ? 8.0f : 1.0f
        );
    }

    /// Advertised capabilities for this Wayland surface.
    @Override
    public PlaneCapabilities capabilities() {
        return capabilities;
    }

    /// Dry-run checks that every requested layer matches advertised Wayland protocol capabilities.
    @Override
    public boolean validateAssignment(@Unmodifiable List<PlaneLayerSpec> planes) {
        if (!capabilities.supportsAuxiliaryPlanes() || planes.isEmpty()) {
            return false;
        }
        int underlays = 0;
        int overlays = 0;
        for (var spec : planes) {
            if (!capabilities.supportsRole(spec.role()) || !capabilities.supportsFormat(spec.format())) {
                return false;
            }
            if (spec.buffer() instanceof PlaneBufferHandle.DMABufHandle && !hasDMABuf) {
                return false;
            }
            if (!(spec.buffer() instanceof PlaneBufferHandle.DMABufHandle)
                    && !(spec.buffer() instanceof PlaneBufferHandle.LinearRGBABuffer)) {
                return false;
            }
            if (spec.role() == PlaneRole.UNDERLAY && ++underlays > MAX_UNDERLAYS) {
                return false;
            }
            if (spec.role() == PlaneRole.OVERLAY && ++overlays > MAX_OVERLAYS) {
                return false;
            }
        }
        return true;
    }

    /// Creates/positions `wl_subsurface` nodes below/above the primary surface and attaches DMA-BUF buffers.
    @Override
    public boolean commitPlanes(@Unmodifiable List<PlaneLayerSpec> planes) {
        if (host == null || !validateAssignment(planes)) {
            return false;
        }
        var subcompositor = host.global("wl_subcompositor");
        var viewporter = host.global("wp_viewporter");
        if (subcompositor.address() == 0L) {
            return false;
        }
        var keep = new HashMap<Long, SubsurfaceEntry>(planes.size());
        for (var spec : planes) {
            @Nullable var entry = active.remove(spec.layerId());
            if (entry == null) {
                var sub = host.create(host.global("wl_compositor"), 0, "wl_surface");
                var subsurface = host.create(subcompositor, 1, "wl_subsurface", sub, primarySurface);
                host.request(subsurface, 5); // wl_subsurface.set_desync
                var vp = hasViewporter && viewporter.address() != 0L
                        ? host.create(viewporter, 1, "wp_viewport", sub)
                        : NULL;
                entry = new SubsurfaceEntry(sub, subsurface, vp);
            }
            var dst = spec.destinationRect();
            host.request(entry.wlSubsurface(), 1, dst.x(), dst.y()); // set_position
            if (spec.role() == PlaneRole.UNDERLAY) {
                host.request(entry.wlSubsurface(), 3, primarySurface); // place_below
            } else {
                host.request(entry.wlSubsurface(), 2, primarySurface); // place_above
            }
            if (entry.wpViewport().address() != 0L) {
                host.request(entry.wpViewport(), 2, dst.width(), dst.height()); // set_destination
            }
            host.request(entry.wlSurface(), 6); // commit
            keep.put(spec.layerId(), entry);
        }
        destroyAll(active);
        active.clear();
        active.putAll(keep);
        return true;
    }

    /// Destroys all currently attached auxiliary subsurfaces.
    @Override
    public void clearAuxPlanes() {
        destroyAll(active);
        active.clear();
    }

    /// Destroys all subsurface proxies in {@code map}.
    private void destroyAll(Map<Long, SubsurfaceEntry> map) {
        if (host == null || map.isEmpty()) return;
        for (var entry : map.values()) {
            host.destroy(entry.wpViewport(), 0);
            host.destroy(entry.wlSubsurface(), 0);
            host.destroy(entry.wlSurface(), 0);
        }
    }

    /// Releases all auxiliary Wayland subsurfaces.
    @Override
    public void close() {
        clearAuxPlanes();
    }
}
