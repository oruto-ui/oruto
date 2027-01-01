package org.glavo.oruto.platform.kms.internal;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.glavo.oruto.spi.surface.PlaneBufferHandle;
import org.glavo.oruto.spi.surface.PlaneCapabilities;
import org.glavo.oruto.spi.surface.PlaneCompositionCapability;
import org.glavo.oruto.spi.surface.PlaneLayerSpec;
import org.glavo.oruto.spi.surface.PlaneRole;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.kms.internal.KMSCall.*;
import static org.glavo.oruto.platform.kms.internal.KMSPlaneDiscovery.*;

/// DRM atomic plane composition backend with legacy single-plane fallback and flip-safe FB retirement.
@NotNullByDefault
public final class KMSPlaneComposition implements PlaneCompositionCapability, AutoCloseable {
    /// Driver callback hook enabling deterministic off-host unit tests of atomic commit and fallback.
    @NotNullByDefault
    public interface AtomicDriver {
        /// Imports or creates a DRM framebuffer ID for a layer specification, or returns `0` if unsupported.
        int acquireFramebuffer(PlaneLayerSpec spec);

        /// Executes an atomic commit (`testOnly == true` for `DRM_MODE_ATOMIC_TEST_ONLY`).
        boolean atomicCommit(@Unmodifiable List<PlaneLayerSpec> planes, int[] fbIds, boolean testOnly, long serial);

        /// Destroys a retired DRM framebuffer ID after flip completion.
        void removeFramebuffer(int fbId);
    }

    /// Discovered DRM plane topology and capabilities.
    private final Discovery discovery;
    /// Optional injected driver backend for off-host unit testing.
    private final @Nullable AtomicDriver driver;
    /// DRM file descriptor for live native operation (`-1` when using an injected driver).
    private final int fd;
    /// Active CRTC object ID.
    private final int crtcId;
    /// Active framebuffer retirement queue.
    private final FBRetirementQueue retirement = new FBRetirementQueue();
    /// Currently active auxiliary framebuffer IDs keyed by logical layer ID.
    private final Map<Long, Integer> activeFBs = new HashMap<>();
    /// Monotonic atomic commit serial.
    private long serial;
    /// Whether the most recent commit fell back to legacy single-plane scanout.
    private boolean fellBackToLegacy;

    /// Creates a live DRM atomic plane compositor over an open DRM card descriptor.
    public KMSPlaneComposition(int fd, int crtcId, Discovery discovery) {
        this.fd = fd;
        this.crtcId = crtcId;
        this.discovery = Objects.requireNonNull(discovery, "discovery");
        this.driver = null;
    }

    /// Creates a testable plane compositor backed by an explicit {@link AtomicDriver}.
    public KMSPlaneComposition(Discovery discovery, AtomicDriver driver) {
        this.fd = -1;
        this.crtcId = 0;
        this.discovery = Objects.requireNonNull(discovery, "discovery");
        this.driver = Objects.requireNonNull(driver, "driver");
    }

    /// Advertised capabilities matching discovered planes and atomic driver support.
    @Override
    public PlaneCapabilities capabilities() {
        return discovery.capabilities();
    }

    /// Whether the last commit or validation fell back to legacy single-plane scanout.
    public boolean fellBackToLegacy() {
        return fellBackToLegacy;
    }

    /// Number of framebuffers waiting for atomic flip completion before removal.
    public int pendingRetirementCount() {
        return retirement.pendingCount();
    }

    /// Runs `DRM_MODE_ATOMIC_TEST_ONLY` validation against the active driver or returns `false` on legacy cards.
    @Override
    public synchronized boolean validateAssignment(@Unmodifiable List<PlaneLayerSpec> planes) {
        if (!discovery.atomicSupported() || planes.isEmpty()) {
            fellBackToLegacy = !discovery.atomicSupported();
            return false;
        }
        if (driver != null) {
            int[] fbs = acquireDriverFBs(planes);
            if (fbs == null) {
                fellBackToLegacy = true;
                return false;
            }
            try {
                boolean ok = driver.atomicCommit(planes, fbs, true, serial + 1L);
                if (!ok) {
                    fellBackToLegacy = true;
                }
                return ok;
            } finally {
                for (int fb : fbs) {
                    if (fb > 0 && !activeFBs.containsValue(fb)) {
                        driver.removeFramebuffer(fb);
                    }
                }
            }
        }
        return runNativeAtomic(planes, true, serial + 1L);
    }

    /// Commits auxiliary planes atomically alongside the primary UI scanout, retiring old FBs after flip.
    @Override
    public synchronized boolean commitPlanes(@Unmodifiable List<PlaneLayerSpec> planes) {
        if (!discovery.atomicSupported() || planes.isEmpty()) {
            fellBackToLegacy = true;
            clearAuxPlanes();
            return false;
        }
        long nextSerial = ++serial;
        if (driver != null) {
            int[] fbs = acquireDriverFBs(planes);
            if (fbs == null || !driver.atomicCommit(planes, fbs, false, nextSerial)) {
                fellBackToLegacy = true;
                return false;
            }
            fellBackToLegacy = false;
            rotateActiveFBs(planes, fbs, nextSerial);
            return true;
        }
        boolean ok = runNativeAtomic(planes, false, nextSerial);
        fellBackToLegacy = !ok;
        return ok;
    }

    /// Marks flip serial {@code completedSerial} as completed and frees retired framebuffer IDs.
    public synchronized void onFlipCompleted(long completedSerial) {
        for (int fbId : retirement.completeThrough(completedSerial)) {
            destroyFB(fbId);
        }
    }

    /// Schedules all active auxiliary plane framebuffers for retirement and clears active mappings.
    @Override
    public synchronized void clearAuxPlanes() {
        if (activeFBs.isEmpty()) return;
        long retireSerial = serial + 1L;
        for (int fbId : activeFBs.values()) {
            retirement.schedule(fbId, retireSerial);
        }
        activeFBs.clear();
        if (driver == null && fd >= 0 && discovery.atomicSupported()) {
            // Detach auxiliary planes on the next atomic commit when available.
            serial = retireSerial;
        }
    }

    /// Acquires framebuffer IDs from the injected driver hook, returning null if any layer fails import.
    private int @Nullable [] acquireDriverFBs(@Unmodifiable List<PlaneLayerSpec> planes) {
        var fbs = new int[planes.size()];
        for (int i = 0; i < planes.size(); i++) {
            int fb = driver.acquireFramebuffer(planes.get(i));
            if (fb <= 0) return null;
            fbs[i] = fb;
        }
        return fbs;
    }

    /// Updates cached active FB IDs and schedules replaced FBs for retirement strictly after flip completion.
    private void rotateActiveFBs(@Unmodifiable List<PlaneLayerSpec> planes, int[] newFBs, long commitSerial) {
        var nextMap = new HashMap<Long, Integer>(planes.size());
        for (int i = 0; i < planes.size(); i++) {
            long layerId = planes.get(i).layerId();
            int fb = newFBs[i];
            nextMap.put(layerId, fb);
            @Nullable Integer prev = activeFBs.remove(layerId);
            if (prev != null && prev != fb) {
                retirement.schedule(prev, commitSerial);
            }
        }
        for (int stale : activeFBs.values()) {
            retirement.schedule(stale, commitSerial);
        }
        activeFBs.clear();
        activeFBs.putAll(nextMap);
    }

    /// Executes a native `drmModeAtomicCommit` using libdrm optional symbols.
    private boolean runNativeAtomic(@Unmodifiable List<PlaneLayerSpec> planes, boolean testOnly, long nextSerial) {
        if (fd < 0 || !atomicSymbolsBound() || !drmModeAddFB2.bound() || !drmPrimeFDToHandle.bound()) {
            return false;
        }
        var req = drmModeAtomicAlloc.pointer();
        if (req.address() == 0) return false;
        var fbs = new int[planes.size()];
        boolean committed = false;
        try (var arena = Arena.ofConfined()) {
            for (int i = 0; i < planes.size(); i++) {
                var spec = planes.get(i);
                @Nullable var target = findPlane(spec.role());
                if (target == null) return false;
                int fb = createFB2(arena, spec);
                if (fb <= 0) return false;
                fbs[i] = fb;
                if (!addPlaneProps(req, target, spec, fb)) return false;
            }
            int flags = testOnly ? DRM_MODE_ATOMIC_TEST_ONLY : (DRM_MODE_ATOMIC_NONBLOCK | DRM_MODE_PAGE_FLIP_EVENT);
            committed = drmModeAtomicCommit.result(fd, req, flags,
                    testOnly ? NULL : MemorySegment.ofAddress(nextSerial)) == 0;
            if (committed && !testOnly) {
                rotateActiveFBs(planes, fbs, nextSerial);
            }
            return committed;
        } finally {
            drmModeAtomicFree.run(req);
            if (!committed || testOnly) {
                for (int fb : fbs) {
                    if (fb > 0 && !activeFBs.containsValue(fb)) {
                        destroyFB(fb);
                    }
                }
            }
        }
    }

    /// Finds the first discovered plane matching the requested role.
    private @Nullable PlaneInfo findPlane(PlaneRole role) {
        for (var plane : discovery.planes()) {
            if (plane.role() == role) return plane;
        }
        return null;
    }

    /// Imports DMA-BUF plane FDs via `drmPrimeFDToHandle` and registers a multi-plane FB via `drmModeAddFB2`.
    private int createFB2(Arena arena, PlaneLayerSpec spec) {
        if (!(spec.buffer() instanceof PlaneBufferHandle.DMABufHandle dma)) {
            return 0;
        }
        int[] fds = dma.planeFDs();
        int[] offsets = dma.planeOffsets();
        int[] strides = dma.planeStrides();
        var handles = arena.allocate(16, 4);
        var pitches = arena.allocate(16, 4);
        var offs = arena.allocate(16, 4);
        var outFb = arena.allocate(4, 4);
        for (int i = 0; i < fds.length; i++) {
            var h = arena.allocate(4, 4);
            if (drmPrimeFDToHandle.result(fd, fds[i], h) != 0) {
                return 0;
            }
            handles.setAtIndex(JAVA_INT, i, h.get(JAVA_INT, 0));
            pitches.setAtIndex(JAVA_INT, i, strides[i]);
            offs.setAtIndex(JAVA_INT, i, offsets[i]);
        }
        int rc = drmModeAddFB2.result(fd, dma.width(), dma.height(), spec.format().drmFourCC(),
                handles, pitches, offs, outFb, 0);
        return rc == 0 ? outFb.get(JAVA_INT, 0) : 0;
    }

    /// Adds atomic CRTC/FB/SRC/CRTC geometry properties for one plane.
    private boolean addPlaneProps(MemorySegment req, PlaneInfo plane, PlaneLayerSpec spec, int fbId) {
        var props = plane.propertyIds();
        @Nullable Integer fbProp = props.get("FB_ID");
        @Nullable Integer crtcProp = props.get("CRTC_ID");
        @Nullable Integer cx = props.get("CRTC_X");
        @Nullable Integer cy = props.get("CRTC_Y");
        @Nullable Integer cw = props.get("CRTC_W");
        @Nullable Integer ch = props.get("CRTC_H");
        @Nullable Integer sx = props.get("SRC_X");
        @Nullable Integer sy = props.get("SRC_Y");
        @Nullable Integer sw = props.get("SRC_W");
        @Nullable Integer sh = props.get("SRC_H");
        if (fbProp == null || crtcProp == null || cx == null || cy == null || cw == null || ch == null
                || sx == null || sy == null || sw == null || sh == null) {
            return false;
        }
        var dst = spec.destinationRect();
        var src = spec.sourceRect();
        return drmModeAtomicAddProperty.result(req, plane.planeId(), fbProp, fbId) >= 0
                && drmModeAtomicAddProperty.result(req, plane.planeId(), crtcProp, crtcId) >= 0
                && drmModeAtomicAddProperty.result(req, plane.planeId(), cx, dst.x()) >= 0
                && drmModeAtomicAddProperty.result(req, plane.planeId(), cy, dst.y()) >= 0
                && drmModeAtomicAddProperty.result(req, plane.planeId(), cw, dst.width()) >= 0
                && drmModeAtomicAddProperty.result(req, plane.planeId(), ch, dst.height()) >= 0
                && drmModeAtomicAddProperty.result(req, plane.planeId(), sx, ((long) Math.round(src.x())) << 16) >= 0
                && drmModeAtomicAddProperty.result(req, plane.planeId(), sy, ((long) Math.round(src.y())) << 16) >= 0
                && drmModeAtomicAddProperty.result(req, plane.planeId(), sw, ((long) Math.round(src.width())) << 16) >= 0
                && drmModeAtomicAddProperty.result(req, plane.planeId(), sh, ((long) Math.round(src.height())) << 16) >= 0;
    }

    /// Removes one framebuffer ID via the injected driver or `drmModeRmFB`.
    private void destroyFB(int fbId) {
        if (fbId <= 0) return;
        if (driver != null) {
            driver.removeFramebuffer(fbId);
        } else if (fd >= 0) {
            drmModeRmFB.result(fd, fbId);
        }
    }

    /// Drains all active and pending auxiliary framebuffers during teardown.
    @Override
    public synchronized void close() {
        for (int fbId : activeFBs.values()) {
            destroyFB(fbId);
        }
        activeFBs.clear();
        for (int fbId : retirement.drainAll()) {
            destroyFB(fbId);
        }
    }
}
