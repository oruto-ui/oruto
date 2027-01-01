package org.glavo.oruto.platform.kms.internal;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.glavo.oruto.spi.surface.PlaneCapabilities;
import org.glavo.oruto.spi.surface.PlanePixelFormat;
import org.glavo.oruto.spi.surface.PlaneRole;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.kms.internal.KMSCall.*;
import static org.glavo.oruto.platform.kms.internal.KMSLayouts.*;

/// Optional DRM Universal Planes and Atomic Modesetting discovery, property parsing,
/// `IN_FORMATS` fourcc decoding, and framebuffer flip-retirement tracking.
@NotNullByDefault
public final class KMSPlaneDiscovery {
    /// `DRM_CLIENT_CAP_UNIVERSAL_PLANES` client capability selector.
    public static final long DRM_CLIENT_CAP_UNIVERSAL_PLANES = 2L;
    /// `DRM_CLIENT_CAP_ATOMIC` client capability selector.
    public static final long DRM_CLIENT_CAP_ATOMIC = 3L;
    /// `DRM_MODE_OBJECT_PLANE` object type identifier.
    public static final int DRM_MODE_OBJECT_PLANE = 0xeeeeeeee;
    /// Kernel plane type enum value for overlay/underlay planes.
    public static final int DRM_PLANE_TYPE_OVERLAY = 0;
    /// Kernel plane type enum value for primary scanout planes.
    public static final int DRM_PLANE_TYPE_PRIMARY = 1;
    /// Kernel plane type enum value for cursor planes.
    public static final int DRM_PLANE_TYPE_CURSOR = 2;
    /// Atomic commit dry-run flag.
    public static final int DRM_MODE_ATOMIC_TEST_ONLY = 0x0100;
    /// Atomic commit non-blocking flag.
    public static final int DRM_MODE_ATOMIC_NONBLOCK = 0x0200;
    /// Atomic / legacy flip completion event flag.
    public static final int DRM_MODE_PAGE_FLIP_EVENT = 0x0001;
    /// `DRM_MODE_ROTATE_0` bit.
    public static final long DRM_ROTATE_0 = 1L;
    /// `DRM_MODE_ROTATE_90` bit.
    public static final long DRM_ROTATE_90 = 2L;
    /// `DRM_MODE_ROTATE_180` bit.
    public static final long DRM_ROTATE_180 = 4L;
    /// `DRM_MODE_ROTATE_270` bit.
    public static final long DRM_ROTATE_270 = 8L;

    /// Immutable descriptor for one discovered DRM hardware plane.
    ///
    /// @param planeId DRM plane object ID
    /// @param role decoded plane role (`PRIMARY`, `UNDERLAY`, `OVERLAY`, `CURSOR`)
    /// @param zPos hardware stacking order (`zpos` property, or `0` if absent)
    /// @param possibleCrtcs CRTC index bitmask compatible with this plane
    /// @param supportsRotation90 whether `rotation` supports 90/270-degree rotation
    /// @param supportsAlpha whether a per-plane `alpha` property is exposed
    /// @param formats decoded supported pixel formats
    /// @param propertyIds map of property name to DRM property ID
    @NotNullByDefault
    public record PlaneInfo(
            int planeId,
            PlaneRole role,
            int zPos,
            int possibleCrtcs,
            boolean supportsRotation90,
            boolean supportsAlpha,
            @Unmodifiable Set<PlanePixelFormat> formats,
            @Unmodifiable Map<String, Integer> propertyIds
    ) {
        /// Defensively freezes format and property collections.
        public PlaneInfo {
            formats = Set.copyOf(formats);
            propertyIds = Map.copyOf(propertyIds);
        }

        /// Returns whether this plane can be attached to the given CRTC index.
        public boolean compatibleWithCrtcIndex(int crtcIndex) {
            return crtcIndex >= 0 && crtcIndex < 31 && (possibleCrtcs & (1 << crtcIndex)) != 0;
        }
    }

    /// Result of probing universal planes and atomic modesetting on a DRM card.
    ///
    /// @param universalPlanes true when `DRM_CLIENT_CAP_UNIVERSAL_PLANES` succeeded
    /// @param atomicSupported true when `DRM_CLIENT_CAP_ATOMIC` and required libdrm symbols are available
    /// @param planes discovered planes compatible with the active CRTC
    /// @param capabilities aggregated plane capabilities advertised to the planner
    @NotNullByDefault
    public record Discovery(
            boolean universalPlanes,
            boolean atomicSupported,
            @Unmodifiable List<PlaneInfo> planes,
            PlaneCapabilities capabilities
    ) {
        /// Safe baseline when universal planes or atomic modesetting are unavailable.
        public static final Discovery LEGACY = new Discovery(false, false, List.of(), PlaneCapabilities.NONE);

        /// Copies plane list into an immutable snapshot.
        public Discovery {
            planes = List.copyOf(planes);
        }
    }

    /// Tracks framebuffer IDs awaiting retirement until their replacing atomic flip completes.
    @NotNullByDefault
    public static final class FBRetirementQueue {
        /// One deferred framebuffer release bound to an atomic flip serial.
        @NotNullByDefault
        private record Pending(long retireAfterSerial, int fbId) {}

        /// Pending framebuffers ordered by ascending serial.
        private final ArrayDeque<Pending> pending = new ArrayDeque<>();
        /// Completed serial observed most recently.
        private long completedSerial;

        /// Creates an empty retirement queue.
        public FBRetirementQueue() {}

        /// Schedules {@code fbId} for removal once a flip with serial {@code >= retireAfterSerial} completes.
        public void schedule(int fbId, long retireAfterSerial) {
            if (fbId == 0) return;
            if (retireAfterSerial <= completedSerial) {
                throw new IllegalArgumentException("Cannot defer FB behind an already completed serial");
            }
            pending.addLast(new Pending(retireAfterSerial, fbId));
        }

        /// Advances the completed flip serial and returns all FB IDs that are now safe to destroy.
        public @Unmodifiable List<Integer> completeThrough(long serial) {
            if (serial > completedSerial) {
                completedSerial = serial;
            }
            if (pending.isEmpty()) return List.of();
            ArrayList<Integer> retired = null;
            while (!pending.isEmpty() && pending.peekFirst().retireAfterSerial() <= completedSerial) {
                if (retired == null) retired = new ArrayList<>(4);
                retired.add(pending.removeFirst().fbId());
            }
            return retired == null ? List.of() : List.copyOf(retired);
        }

        /// Drains all tracked FB IDs unconditionally during teardown.
        public @Unmodifiable List<Integer> drainAll() {
            if (pending.isEmpty()) return List.of();
            var retired = new ArrayList<Integer>(pending.size());
            while (!pending.isEmpty()) {
                retired.add(pending.removeFirst().fbId());
            }
            return List.copyOf(retired);
        }

        /// Number of framebuffers currently waiting for flip completion.
        public int pendingCount() {
            return pending.size();
        }
    }

    /// Static utility class.
    private KMSPlaneDiscovery() {}

    /// Maps a DRM `type` property value and optional `zpos` ordering relative to the primary plane.
    public static PlaneRole parsePlaneRole(long typeValue, int zPos, int primaryZPos) {
        return switch ((int) typeValue) {
            case DRM_PLANE_TYPE_PRIMARY -> PlaneRole.PRIMARY;
            case DRM_PLANE_TYPE_CURSOR -> PlaneRole.CURSOR;
            default -> zPos < primaryZPos ? PlaneRole.UNDERLAY : PlaneRole.OVERLAY;
        };
    }

    /// Maps a raw DRM `type` property value without z-position disambiguation.
    public static PlaneRole parsePlaneRole(long typeValue) {
        return parsePlaneRole(typeValue, 1, 0);
    }

    /// Decodes a `rotation` property bitmask to determine 90/270-degree hardware support.
    public static boolean parseRotation90Support(long supportedMask) {
        return (supportedMask & (DRM_ROTATE_90 | DRM_ROTATE_270)) != 0L;
    }

    /// Decodes fourcc entries from a `drmModePlane.formats` array.
    public static @Unmodifiable Set<PlanePixelFormat> parsePlaneFormats(MemorySegment formatsArray, int count) {
        if (count <= 0 || formatsArray.byteSize() < (long) count * 4L) {
            return Set.of();
        }
        var result = EnumSet.noneOf(PlanePixelFormat.class);
        for (int i = 0; i < count; i++) {
            @Nullable var fmt = PlanePixelFormat.fromDRMFourCC(formatsArray.getAtIndex(JAVA_INT, i));
            if (fmt != null) result.add(fmt);
        }
        return Set.copyOf(result);
    }

    /// Decodes supported pixel formats from a kernel `IN_FORMATS` (`drm_format_modifier_blob`) segment.
    public static @Unmodifiable Set<PlanePixelFormat> parseInFormatsBlob(MemorySegment blob) {
        if (blob.byteSize() < FORMAT_MODIFIER_BLOB.byteSize()) {
            return Set.of();
        }
        int version = blob.get(JAVA_INT, 0);
        if (version != 1) {
            return Set.of();
        }
        int countFormats = blob.get(JAVA_INT, 8);
        int formatsOffset = blob.get(JAVA_INT, 12);
        if (countFormats <= 0 || formatsOffset < FORMAT_MODIFIER_BLOB.byteSize()) {
            return Set.of();
        }
        long end = (long) formatsOffset + (long) countFormats * 4L;
        if (end > blob.byteSize()) {
            return Set.of();
        }
        var result = EnumSet.noneOf(PlanePixelFormat.class);
        for (int i = 0; i < countFormats; i++) {
            int fourCC = blob.get(JAVA_INT, (long) formatsOffset + i * 4L);
            @Nullable var fmt = PlanePixelFormat.fromDRMFourCC(fourCC);
            if (fmt != null) result.add(fmt);
        }
        return Set.copyOf(result);
    }

    /// Aggregates plane metadata for {@code crtcIndex} into a planner-facing {@link PlaneCapabilities} record.
    public static PlaneCapabilities buildCapabilities(List<PlaneInfo> allPlanes, int crtcIndex, boolean atomicSupported) {
        if (!atomicSupported || allPlanes.isEmpty()) {
            return PlaneCapabilities.NONE;
        }
        var roles = EnumSet.noneOf(PlaneRole.class);
        var formats = EnumSet.noneOf(PlanePixelFormat.class);
        int underlays = 0;
        int overlays = 0;
        boolean rotation90 = false;
        boolean alpha = false;
        for (var plane : allPlanes) {
            if (!plane.compatibleWithCrtcIndex(crtcIndex)) continue;
            roles.add(plane.role());
            formats.addAll(plane.formats());
            if (plane.role() == PlaneRole.UNDERLAY) underlays++;
            if (plane.role() == PlaneRole.OVERLAY) overlays++;
            rotation90 |= plane.supportsRotation90();
            alpha |= plane.supportsAlpha();
        }
        if (roles.isEmpty()) {
            return PlaneCapabilities.NONE;
        }
        if (formats.isEmpty()) {
            formats.add(PlanePixelFormat.XRGB8888);
            formats.add(PlanePixelFormat.ARGB8888);
        }
        return new PlaneCapabilities(
                PlaneCapabilities.immutableRoles(roles),
                PlaneCapabilities.immutableFormats(formats),
                underlays, overlays,
                underlays > 0 || overlays > 0,
                rotation90,
                true, false, alpha,
                0.25f, 4.0f
        );
    }

    /// Whether all optional libdrm symbols required for atomic plane commits are bound.
    public static boolean atomicSymbolsBound() {
        return drmSetClientCap.bound()
                && drmModeGetPlaneResources.bound()
                && drmModeFreePlaneResources.bound()
                && drmModeGetPlane.bound()
                && drmModeFreePlane.bound()
                && drmModeObjectGetProperties.bound()
                && drmModeFreeObjectProperties.bound()
                && drmModeGetProperty.bound()
                && drmModeFreeProperty.bound()
                && drmModeAtomicAlloc.bound()
                && drmModeAtomicFree.bound()
                && drmModeAtomicAddProperty.bound()
                && drmModeAtomicCommit.bound();
    }

    /// Probes DRM universal planes and atomic modesetting for {@code crtcIndex}, degrading cleanly to {@link Discovery#LEGACY}.
    @SuppressWarnings("restricted")
    static Discovery discover(int fd, int crtcIndex) {
        if (!atomicSymbolsBound()) {
            return Discovery.LEGACY;
        }
        boolean universal = drmSetClientCap.result(fd, DRM_CLIENT_CAP_UNIVERSAL_PLANES, 1L) == 0;
        if (!universal) {
            return Discovery.LEGACY;
        }
        boolean atomic = drmSetClientCap.result(fd, DRM_CLIENT_CAP_ATOMIC, 1L) == 0;
        var resPtr = drmModeGetPlaneResources.pointer(fd);
        if (resPtr.address() == 0) {
            return new Discovery(true, atomic, List.of(), PlaneCapabilities.NONE);
        }
        try {
            var res = resPtr.reinterpret(PLANE_RESOURCES.byteSize());
            int count = res.get(JAVA_INT, 0);
            if (count <= 0) {
                return new Discovery(true, atomic, List.of(), PlaneCapabilities.NONE);
            }
            var planeIdsSeg = res.get(ADDRESS, 8).reinterpret((long) count * 4L);
            var rawPlanes = new ArrayList<RawPlane>(count);
            int primaryZ = 0;
            for (int i = 0; i < count; i++) {
                int planeId = planeIdsSeg.getAtIndex(JAVA_INT, i);
                @Nullable var raw = readPlane(fd, planeId);
                if (raw == null) continue;
                rawPlanes.add(raw);
                if (raw.typeValue == DRM_PLANE_TYPE_PRIMARY && (raw.possibleCrtcs & (1 << crtcIndex)) != 0) {
                    primaryZ = raw.zPos;
                }
            }
            var planes = new ArrayList<PlaneInfo>(rawPlanes.size());
            for (var raw : rawPlanes) {
                if ((raw.possibleCrtcs & (1 << crtcIndex)) == 0) continue;
                var role = parsePlaneRole(raw.typeValue, raw.zPos, primaryZ);
                planes.add(new PlaneInfo(raw.planeId, role, raw.zPos, raw.possibleCrtcs,
                        raw.rotation90, raw.hasAlpha, raw.formats, raw.propertyIds));
            }
            return new Discovery(true, atomic, planes, buildCapabilities(planes, crtcIndex, atomic));
        } finally {
            drmModeFreePlaneResources.run(resPtr);
        }
    }

    /// Raw intermediate plane record prior to primary `zpos` disambiguation.
    @NotNullByDefault
    private record RawPlane(
            int planeId,
            long typeValue,
            int zPos,
            int possibleCrtcs,
            boolean rotation90,
            boolean hasAlpha,
            @Unmodifiable Set<PlanePixelFormat> formats,
            @Unmodifiable Map<String, Integer> propertyIds
    ) {}

    /// Reads one plane's formats and properties from libdrm.
    @SuppressWarnings("restricted")
    private static @Nullable RawPlane readPlane(int fd, int planeId) {
        var ptr = drmModeGetPlane.pointer(fd, planeId);
        if (ptr.address() == 0) return null;
        try {
            var plane = ptr.reinterpret(PLANE.byteSize());
            int formatCount = plane.get(JAVA_INT, 0);
            var formats = EnumSet.noneOf(PlanePixelFormat.class);
            if (formatCount > 0) {
                var fmtSeg = plane.get(ADDRESS, 8).reinterpret((long) formatCount * 4L);
                formats.addAll(parsePlaneFormats(fmtSeg, formatCount));
            }
            int possibleCrtcs = plane.get(JAVA_INT, 40);
            long typeValue = DRM_PLANE_TYPE_OVERLAY;
            int zPos = 0;
            boolean rotation90 = false;
            boolean hasAlpha = false;
            var propIds = new HashMap<String, Integer>();
            var propsPtr = drmModeObjectGetProperties.pointer(fd, planeId, DRM_MODE_OBJECT_PLANE);
            if (propsPtr.address() != 0) {
                try {
                    var props = propsPtr.reinterpret(OBJECT_PROPERTIES.byteSize());
                    int count = props.get(JAVA_INT, 0);
                    if (count > 0) {
                        var idSeg = props.get(ADDRESS, 8).reinterpret((long) count * 4L);
                        var valSeg = props.get(ADDRESS, 16).reinterpret((long) count * 8L);
                        for (int i = 0; i < count; i++) {
                            int propId = idSeg.getAtIndex(JAVA_INT, i);
                            long propVal = valSeg.getAtIndex(JAVA_LONG, i);
                            var pPtr = drmModeGetProperty.pointer(fd, propId);
                            if (pPtr.address() == 0) continue;
                            try {
                                var p = pPtr.reinterpret(PROPERTY.byteSize());
                                String name = readCString(p, 8, 32);
                                propIds.put(name, propId);
                                switch (name) {
                                    case "type" -> typeValue = propVal;
                                    case "zpos" -> zPos = (int) propVal;
                                    case "alpha" -> hasAlpha = true;
                                    case "rotation" -> {
                                        int enumCount = p.get(JAVA_INT, 56);
                                        if (enumCount > 0) {
                                            var enums = p.get(ADDRESS, 64).reinterpret(enumCount * PROPERTY_ENUM.byteSize());
                                            long mask = 0L;
                                            for (int e = 0; e < enumCount; e++) {
                                                mask |= enums.get(JAVA_LONG, e * PROPERTY_ENUM.byteSize());
                                            }
                                            rotation90 = parseRotation90Support(mask);
                                        }
                                    }
                                    case "IN_FORMATS" -> {
                                        if (drmModeGetPropertyBlob.bound() && drmModeFreePropertyBlob.bound() && propVal != 0L) {
                                            var blobPtr = drmModeGetPropertyBlob.pointer(fd, (int) propVal);
                                            if (blobPtr.address() != 0) {
                                                try {
                                                    var blobRes = blobPtr.reinterpret(PROPERTY_BLOB.byteSize());
                                                    int len = blobRes.get(JAVA_INT, 4);
                                                    if (len > 0) {
                                                        var data = blobRes.get(ADDRESS, 8).reinterpret(len);
                                                        formats.addAll(parseInFormatsBlob(data));
                                                    }
                                                } finally {
                                                    drmModeFreePropertyBlob.run(blobPtr);
                                                }
                                            }
                                        }
                                    }
                                    default -> {}
                                }
                            } finally {
                                drmModeFreeProperty.run(pPtr);
                            }
                        }
                    }
                } finally {
                    drmModeFreeObjectProperties.run(propsPtr);
                }
            }
            return new RawPlane(planeId, typeValue, zPos, possibleCrtcs, rotation90, hasAlpha,
                    Set.copyOf(formats), Map.copyOf(propIds));
        } finally {
            drmModeFreePlane.run(ptr);
        }
    }

    /// Reads a NUL-terminated ASCII/UTF-8 string from a fixed-size native field.
    private static String readCString(MemorySegment segment, long offset, int maxBytes) {
        byte[] buffer = new byte[maxBytes];
        int length = 0;
        while (length < maxBytes) {
            byte b = segment.get(JAVA_BYTE, offset + length);
            if (b == 0) break;
            buffer[length++] = b;
        }
        return new String(buffer, 0, length, StandardCharsets.UTF_8);
    }

    /// Builds a synthetic `drm_format_modifier_blob` in {@code arena} for unit testing.
    public static MemorySegment encodeInFormatsBlobForTest(Arena arena, int @Unmodifiable [] fourCCs) {
        long headerSize = FORMAT_MODIFIER_BLOB.byteSize();
        long size = headerSize + (long) fourCCs.length * 4L;
        var seg = arena.allocate(size, 4);
        seg.set(JAVA_INT, 0, 1); // version = 1
        seg.set(JAVA_INT, 4, 0); // flags = 0
        seg.set(JAVA_INT, 8, fourCCs.length);
        seg.set(JAVA_INT, 12, (int) headerSize);
        seg.set(JAVA_INT, 16, 0); // count_modifiers
        seg.set(JAVA_INT, 20, (int) size);
        for (int i = 0; i < fourCCs.length; i++) {
            seg.set(JAVA_INT, headerSize + i * 4L, fourCCs[i]);
        }
        return seg;
    }
}
