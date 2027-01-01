package org.glavo.oruto.platform.macos.internal;

import java.lang.foreign.Arena;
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
import static org.glavo.oruto.platform.macos.internal.MacOSObjc.*;
import static org.glavo.oruto.platform.macos.internal.MacOSStructs.box;

/// Core Animation `CALayer` / `IOSurface` sublayer compositor for macOS 10.12+,
/// preserving OS X 10.10 / 10.11 fallback by advertising zero auxiliary planes.
@NotNullByDefault
@SuppressWarnings("try")
public final class MacOSPlaneComposition implements PlaneCompositionCapability, AutoCloseable {
    /// Maximum simultaneous auxiliary underlay `CALayer` sublayers.
    public static final int MAX_UNDERLAYS = 2;
    /// Maximum simultaneous auxiliary overlay `CALayer` sublayers.
    public static final int MAX_OVERLAYS = 2;

    /// Root UI backing `CALayer`, or {@link MemorySegment#NULL} in offline capability tests.
    private final MemorySegment rootLayer;
    /// Scale factor converting physical destination pixels into Core Animation points.
    private float scaleFactor;
    /// Effective advertised capabilities computed from the OS release and `CALayer` availability.
    private final PlaneCapabilities capabilities;
    /// Attached auxiliary `CALayer` pointers keyed by logical layer ID.
    private final Map<Long, MemorySegment> activeLayers = new HashMap<>();

    /// Creates a live Core Animation plane compositor bound to {@code rootLayer}.
    public MacOSPlaneComposition(MemorySegment rootLayer, float scaleFactor) {
        this.rootLayer = Objects.requireNonNull(rootLayer, "rootLayer");
        this.scaleFactor = Math.max(1.0f, scaleFactor);
        boolean hasCA = rootLayer.address() != 0L
                && cls("CATransaction").address() != 0L
                && cls("CALayer").address() != 0L;
        this.capabilities = capabilitiesFor(MacOSVersion.current(), hasCA);
    }

    /// Creates an offline capability instance for deterministic cross-platform unit tests.
    public MacOSPlaneComposition(MacOSVersion version, boolean hasCoreAnimation) {
        this.rootLayer = NULL;
        this.scaleFactor = 1.0f;
        this.capabilities = capabilitiesFor(version, hasCoreAnimation);
    }

    /// Computes plane capabilities purely from the macOS release and Core Animation availability.
    /// OS X 10.10 and 10.11 safely degrade to {@link PlaneCapabilities#NONE}.
    public static PlaneCapabilities capabilitiesFor(MacOSVersion version, boolean hasCoreAnimation) {
        if (!hasCoreAnimation || !version.isAtLeast(10, 12)) {
            return PlaneCapabilities.NONE;
        }
        var roles = EnumSet.of(PlaneRole.PRIMARY, PlaneRole.UNDERLAY, PlaneRole.OVERLAY);
        var formats = EnumSet.of(
                PlanePixelFormat.XRGB8888,
                PlanePixelFormat.ARGB8888,
                PlanePixelFormat.XBGR8888,
                PlanePixelFormat.ABGR8888,
                PlanePixelFormat.ABGR2101010,
                PlanePixelFormat.RGBA16F,
                PlanePixelFormat.NV12,
                PlanePixelFormat.P010
        );
        return new PlaneCapabilities(
                PlaneCapabilities.immutableRoles(roles),
                PlaneCapabilities.immutableFormats(formats),
                MAX_UNDERLAYS, MAX_OVERLAYS,
                true, false,
                true, true, true,
                0.125f, 8.0f
        );
    }

    /// Updates the backing scale factor converting physical pixels into Core Animation points.
    public void setScaleFactor(float scaleFactor) {
        if (Float.isFinite(scaleFactor) && scaleFactor > 0f) {
            this.scaleFactor = scaleFactor;
        }
    }

    /// Advertised plane capabilities for this macOS surface.
    @Override
    public PlaneCapabilities capabilities() {
        return capabilities;
    }

    /// Dry-run validates requested sublayers against Core Animation capabilities and limits.
    @Override
    public synchronized boolean validateAssignment(@Unmodifiable List<PlaneLayerSpec> planes) {
        if (!capabilities.supportsAuxiliaryPlanes() || planes.isEmpty()) {
            return false;
        }
        int underlays = 0;
        int overlays = 0;
        for (var spec : planes) {
            if (!capabilities.supportsRole(spec.role()) || !capabilities.supportsFormat(spec.format())) {
                return false;
            }
            if (!(spec.buffer() instanceof PlaneBufferHandle.IOSurfaceHandle)
                    && !(spec.buffer() instanceof PlaneBufferHandle.PlanarYUVBuffer)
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

    /// Updates sub-`CALayer` geometry, z-position, opacity, and `IOSurface` contents inside a `CATransaction`.
    @Override
    public synchronized boolean commitPlanes(@Unmodifiable List<PlaneLayerSpec> planes) {
        if (!validateAssignment(planes)) {
            return false;
        }
        if (rootLayer.address() == 0L) {
            return true;
        }
        var transaction = cls("CATransaction");
        var caLayer = cls("CALayer");
        try (var scope = pool(); var arena = Arena.ofConfined()) {
            send(transaction, "begin");
            set(transaction, "setDisableActions:", true);
            try {
                var keep = new HashMap<Long, MemorySegment>(planes.size());
                for (var spec : planes) {
                    @Nullable var sub = activeLayers.remove(spec.layerId());
                    if (sub == null) {
                        sub = ptr(caLayer, "layer");
                        if (sub.address() == 0L) {
                            return false;
                        }
                        send(sub, "retain");
                        send(rootLayer, "addSublayer:", sub);
                    }
                    var dst = spec.destinationRect();
                    float s = scaleFactor;
                    msg("vR", sub, "setFrame:", box(arena, dst.x() / s, dst.y() / s, dst.width() / s, dst.height() / s));
                    msg("vf", sub, "setOpacity:", spec.opacity());
                    msg("vd", sub, "setZPosition:", spec.role() == PlaneRole.UNDERLAY ? -1.0 : 1.0);
                    if (spec.buffer() instanceof PlaneBufferHandle.IOSurfaceHandle ioSurface) {
                        send(sub, "setContents:", MemorySegment.ofAddress(ioSurface.ioSurfaceRef()));
                    }
                    keep.put(spec.layerId(), sub);
                }
                detachLayers(activeLayers);
                activeLayers.clear();
                activeLayers.putAll(keep);
                return true;
            } finally {
                send(transaction, "commit");
            }
        }
    }

    /// Detaches all active auxiliary `CALayer` sublayers inside a `CATransaction`.
    @Override
    public synchronized void clearAuxPlanes() {
        if (activeLayers.isEmpty()) return;
        if (rootLayer.address() != 0L) {
            var transaction = cls("CATransaction");
            try (var scope = pool()) {
                send(transaction, "begin");
                set(transaction, "setDisableActions:", true);
                try {
                    detachLayers(activeLayers);
                } finally {
                    send(transaction, "commit");
                }
            }
        }
        activeLayers.clear();
    }

    /// Removes and releases every sublayer in {@code layers}.
    private static void detachLayers(Map<Long, MemorySegment> layers) {
        for (var sub : layers.values()) {
            send(sub, "removeFromSuperlayer");
            send(sub, "release");
        }
    }

    /// Releases all attached auxiliary `CALayer` instances during surface teardown.
    @Override
    public void close() {
        clearAuxPlanes();
    }
}
