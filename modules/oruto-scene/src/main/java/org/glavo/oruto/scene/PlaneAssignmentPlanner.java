package org.glavo.oruto.scene;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.tree.ClipNode;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.LayerNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.scene.tree.SceneNode;
import org.glavo.oruto.scene.tree.ScrollNode;
import org.glavo.oruto.scene.tree.TransformNode;
import org.glavo.oruto.spi.surface.PlaneBufferHandle;
import org.glavo.oruto.spi.surface.PlaneCapabilities;
import org.glavo.oruto.spi.surface.PlaneCompositionCapability;
import org.glavo.oruto.spi.surface.PlaneLayerSpec;
import org.glavo.oruto.spi.surface.PlanePixelFormat;
import org.glavo.oruto.spi.surface.PlaneRole;
import org.glavo.oruto.spi.surface.SurfaceRotation;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.jetbrains.annotations.UnmodifiableView;

/// Pure-Java layer/surface offload planner that scores offloadable scene layers against
/// {@link PlaneCapabilities}, rejects unsupported transforms/clips/backdrop overlaps, emits
/// underlay punch-through `CLEAR` rectangles for the primary UI pass, and runs atomic
/// validation drop-down fallback via {@link PlaneCompositionCapability#validateAssignment(List)}.
///
/// Instances reuse internal scratch buffers so steady-state planning avoids heap allocations.
@NotNullByDefault
public final class PlaneAssignmentPlanner {
    /// Floating-point tolerance when testing axis alignment and orthogonal rotations.
    private static final float EPS = 1e-3f;
    /// Format bonus multiplier for 10-bit planar YUV (`P010`).
    private static final double BONUS_P010 = 4.0;
    /// Format bonus multiplier for 8-bit planar YUV (`NV12`).
    private static final double BONUS_NV12 = 3.0;
    /// Format bonus multiplier for high-precision RGB formats (`RGBA16F`, `ABGR2101010`).
    private static final double BONUS_HDR_RGB = 1.5;
    /// Baseline format bonus multiplier for standard 8-bit RGB/RGBA formats.
    private static final double BONUS_RGB = 1.0;

    /// Resolves an external surface draw to a promotable hardware plane buffer and metadata.
    @FunctionalInterface
    @NotNullByDefault
    public interface CandidateResolver {
        /// Returns a candidate descriptor for {@code id}/{@code revision}, or {@code null} to keep standard compositing.
        @Nullable ExternalCandidate resolve(ExternalSurfaceId id, long revision);
    }

    /// Lightweight descriptor for an offloadable external surface (video frame, 3D viewport, camera feed).
    ///
    /// @param role preferred stacking role (`UNDERLAY` or `OVERLAY`)
    /// @param sourceRect crop rectangle in buffer pixels
    /// @param refreshWeight relative update frequency weight (`>= 0`, for example `60f` or `1.0f`)
    /// @param buffer backing hardware plane buffer handle
    @NotNullByDefault
    public record ExternalCandidate(
            PlaneRole role,
            Rect sourceRect,
            float refreshWeight,
            PlaneBufferHandle buffer
    ) {
        /// Validates preferred role, crop rect, and refresh weight.
        public ExternalCandidate {
            Objects.requireNonNull(role, "role");
            Objects.requireNonNull(sourceRect, "sourceRect");
            Objects.requireNonNull(buffer, "buffer");
            if (role != PlaneRole.UNDERLAY && role != PlaneRole.OVERLAY) {
                throw new IllegalArgumentException("External candidates must request UNDERLAY or OVERLAY role");
            }
            if (!Float.isFinite(refreshWeight) || refreshWeight < 0f) {
                throw new IllegalArgumentException("refreshWeight must be finite and non-negative");
            }
            if (sourceRect.isEmpty()) {
                throw new IllegalArgumentException("sourceRect must be non-empty");
            }
        }
    }

    /// Direct candidate input for callers supplying explicit layer descriptors without display-list replay.
    ///
    /// @param layerId stable logical identity
    /// @param role preferred role (`UNDERLAY` or `OVERLAY`)
    /// @param sourceRect crop rectangle in buffer pixel coordinates
    /// @param destinationRect destination rectangle in physical display coordinates
    /// @param zOrder requested stacking order (negative for underlays, positive for overlays)
    /// @param opacity per-plane opacity in `[0, 1]`
    /// @param transform affine transform mapping local surface axes to device space
    /// @param hasPathClip whether a complex non-rectangular clip path applies
    /// @param hasRoundedClip whether a rounded-rectangle clip applies
    /// @param hasRectClip whether an axis-aligned rectangular clip applies
    /// @param refreshWeight relative update frequency weight (`>= 0`)
    /// @param buffer backing buffer handle
    @NotNullByDefault
    public record Candidate(
            long layerId,
            PlaneRole role,
            Rect sourceRect,
            IntRect destinationRect,
            int zOrder,
            float opacity,
            Affine transform,
            boolean hasPathClip,
            boolean hasRoundedClip,
            boolean hasRectClip,
            float refreshWeight,
            PlaneBufferHandle buffer
    ) {
        /// Validates geometry, opacity, and refresh weight.
        public Candidate {
            Objects.requireNonNull(role, "role");
            Objects.requireNonNull(sourceRect, "sourceRect");
            Objects.requireNonNull(destinationRect, "destinationRect");
            Objects.requireNonNull(transform, "transform");
            Objects.requireNonNull(buffer, "buffer");
            if (!Float.isFinite(opacity) || opacity < 0f || opacity > 1f) {
                throw new IllegalArgumentException("opacity must be within [0, 1]");
            }
            if (!Float.isFinite(refreshWeight) || refreshWeight < 0f) {
                throw new IllegalArgumentException("refreshWeight must be finite and non-negative");
            }
        }
    }

    /// Reusable result view owned by the planner until its next invocation.
    @NotNullByDefault
    public static final class Plan {
        /// Mutable backing list of accepted plane specs in ascending z-order.
        private final ArrayList<PlaneLayerSpec> planes = new ArrayList<>(4);
        /// Read-only wrapper around {@link #planes}.
        private final @UnmodifiableView List<PlaneLayerSpec> planesView = Collections.unmodifiableList(planes);
        /// Mutable backing list of punch-through `CLEAR` rects for accepted underlay planes.
        private final ArrayList<IntRect> holes = new ArrayList<>(4);
        /// Read-only wrapper around {@link #holes}.
        private final @UnmodifiableView List<IntRect> holesView = Collections.unmodifiableList(holes);

        /// Creates an empty plan container.
        public Plan() {}

        /// Accepted hardware plane assignments sorted by ascending z-order.
        public @UnmodifiableView List<PlaneLayerSpec> planes() {
            return planesView;
        }

        /// Physical pixel rectangles where the primary UI pass must punch `alpha = 0` for assigned underlays.
        public @UnmodifiableView List<IntRect> holePunchRects() {
            return holesView;
        }

        /// Returns whether no auxiliary planes were assigned.
        public boolean isEmpty() {
            return planes.isEmpty();
        }

        /// Returns whether {@code layerId} received an active hardware plane assignment.
        public boolean isAssigned(long layerId) {
            for (int i = 0; i < planes.size(); i++) {
                if (planes.get(i).layerId() == layerId) {
                    return true;
                }
            }
            return false;
        }

        /// Resets both output lists without shrinking backing capacity.
        void clear() {
            planes.clear();
            holes.clear();
        }
    }

    /// Internal scored candidate entry reused across frames.
    @NotNullByDefault
    private static final class ScoredEntry {
        /// Candidate layer specification if accepted.
        @Nullable PlaneLayerSpec spec;
        /// Computed offload benefit score.
        double score;
        /// Destination area in physical pixels for deterministic tie-breaking.
        long area;
        /// Logical layer identifier for deterministic tie-breaking.
        long layerId;
        /// Whether this entry currently survives validation drop-down.
        boolean active;
    }

    /// Reusable transform stack coefficients (`m00, m01, m02, m10, m11, m12`).
    private float[] transformStack = new float[6 * 16];
    /// Current depth into {@link #transformStack}.
    private int transformDepth;
    /// Reusable opacity stack.
    private float[] opacityStack = new float[16];
    /// Current depth into {@link #opacityStack}.
    private int opacityDepth;
    /// Reusable clip flags stack (`bit 0 = rect`, `bit 1 = rounded`, `bit 2 = path`).
    private int[] clipFlagsStack = new int[16];
    /// Current depth into {@link #clipFlagsStack}.
    private int clipDepth;
    /// Reusable glass / backdrop-blur bounding rectangles in physical pixels (`x0, y0, x1, y1`).
    private float[] glassBounds = new float[4 * 8];
    /// Number of valid glass rectangles recorded in {@link #glassBounds}.
    private int glassCount;
    /// True if an unbounded backdrop blur lens affects the entire viewport.
    private boolean unboundedGlass;
    /// Active scene scale factor for logical-to-physical conversion.
    private float scaleFactor = 1.0f;
    /// Active viewport width in physical pixels.
    private int viewportWidth;
    /// Active viewport height in physical pixels.
    private int viewportHeight;
    /// Reusable scored candidate pool.
    private final ArrayList<ScoredEntry> scoredPool = new ArrayList<>(8);
    /// Active count in {@link #scoredPool}.
    private int scoredCount;
    /// Active candidate indices sorted by descending score.
    private int[] order = new int[8];
    /// Reusable result instance returned from {@code plan(...)}.
    private final Plan result = new Plan();
    /// Current frame resolver during scene traversal.
    private @Nullable CandidateResolver activeResolver;
    /// Current frame capabilities during scene traversal.
    private PlaneCapabilities activeCapabilities = PlaneCapabilities.NONE;
    /// Current frame pose sample during scene traversal.
    private @Nullable EvaluatedPose activePose;
    /// Reusable display-list sink avoiding per-frame allocations.
    private final CollectorSink sink = new CollectorSink();
    /// Active z-order counters for collected underlays and overlays.
    private int nextUnderlayZ;
    /// Active z-order counter for collected overlays.
    private int nextOverlayZ;

    /// Constructs a reusable planner instance.
    public PlaneAssignmentPlanner() {}

    /// Computes the offload benefit score for a candidate layer.
    public static double score(long destinationArea, float refreshWeight, PlanePixelFormat format) {
        if (destinationArea <= 0L || refreshWeight <= 0f || !Float.isFinite(refreshWeight)) {
            return 0.0;
        }
        double formatBonus = switch (format) {
            case P010 -> BONUS_P010;
            case NV12 -> BONUS_NV12;
            case RGBA16F, ABGR2101010 -> BONUS_HDR_RGB;
            case XRGB8888, ARGB8888, XBGR8888, ABGR8888 -> BONUS_RGB;
        };
        return destinationArea * (double) refreshWeight * formatBonus;
    }

    /// Evaluates {@code scene} with optional {@code pose} against {@code capabilities} and an optional
    /// driver validator. Returns a borrowed {@link Plan} valid until the next call on this planner.
    public Plan evaluate(Scene scene, @Nullable EvaluatedPose pose, PlaneCapabilities capabilities,
                         @Nullable PlaneCompositionCapability validator, CandidateResolver resolver) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(capabilities, "capabilities");
        Objects.requireNonNull(resolver, "resolver");
        result.clear();
        if (!capabilities.supportsAuxiliaryPlanes()) {
            return result;
        }
        resetTraversal(scene, pose, capabilities, resolver);
        walk(scene.root());
        activeResolver = null;
        activePose = null;
        return finalizePlan(capabilities, validator);
    }

    /// Evaluates an explicit candidate list and optional glass-overlap bounds against {@code capabilities}
    /// and an optional driver validator. Returns a borrowed {@link Plan} valid until the next call.
    public Plan evaluateCandidates(List<Candidate> candidates, @Unmodifiable List<Rect> glassRegions,
                                   PlaneCapabilities capabilities,
                                   @Nullable PlaneCompositionCapability validator) {
        Objects.requireNonNull(candidates, "candidates");
        Objects.requireNonNull(glassRegions, "glassRegions");
        Objects.requireNonNull(capabilities, "capabilities");
        result.clear();
        if (candidates.isEmpty() || !capabilities.supportsAuxiliaryPlanes()) {
            return result;
        }
        scoredCount = 0;
        glassCount = 0;
        unboundedGlass = false;
        activeCapabilities = capabilities;
        for (int i = 0; i < glassRegions.size(); i++) {
            var g = glassRegions.get(i);
            if (!g.isEmpty()) {
                recordGlass(g.x(), g.y(), g.maxX(), g.maxY());
            }
        }
        for (int i = 0; i < candidates.size(); i++) {
            var c = candidates.get(i);
            considerCandidate(c.layerId(), c.role(), c.sourceRect(), c.destinationRect(), c.zOrder(),
                    c.opacity(), c.transform(), c.hasPathClip(), c.hasRoundedClip(), c.hasRectClip(),
                    c.refreshWeight(), c.buffer());
        }
        return finalizePlan(capabilities, validator);
    }

    /// Prepares reusable stacks before traversing a scene.
    private void resetTraversal(Scene scene, @Nullable EvaluatedPose pose,
                                PlaneCapabilities capabilities, CandidateResolver resolver) {
        scoredCount = 0;
        glassCount = 0;
        unboundedGlass = false;
        transformDepth = 0;
        opacityDepth = 0;
        clipDepth = 0;
        nextUnderlayZ = -1;
        nextOverlayZ = 1;
        scaleFactor = scene.scaleFactor();
        viewportWidth = Math.max(0, Math.round(scene.viewportSize().width() * scaleFactor));
        viewportHeight = Math.max(0, Math.round(scene.viewportSize().height() * scaleFactor));
        activePose = pose == null || pose.isEmpty() ? null : pose;
        activeCapabilities = capabilities;
        activeResolver = resolver;
        pushTransform(scaleFactor, 0f, 0f, 0f, scaleFactor, 0f);
        pushOpacity(1.0f);
        pushClipFlags(0);
    }

    /// Recursively traverses scene nodes applying pose overrides, clips, transforms, and backdrop blur bounds.
    private void walk(SceneNode node) {
        switch (node) {
            case GroupNode g -> {
                var children = g.children();
                for (int i = 0; i < children.size(); i++) {
                    walk(children.get(i));
                }
            }
            case TransformNode t -> {
                boolean pushed = false;
                int slot = poseIndex(t.compositionSlot());
                if (slot >= 0 && activePose != null && activePose.isTransform(slot)) {
                    pushTransform(activePose.m00(slot), activePose.m01(slot), activePose.m02(slot),
                            activePose.m10(slot), activePose.m11(slot), activePose.m12(slot));
                    pushed = true;
                } else {
                    var a = t.transform();
                    pushTransform(a.m00(), a.m01(), a.m02(), a.m10(), a.m11(), a.m12());
                    pushed = true;
                }
                walk(t.child());
                if (pushed) popTransform();
            }
            case ScrollNode s -> {
                pushTransform(1f, 0f, (float) -s.scrollX(), 0f, 1f, (float) -s.scrollY());
                walk(s.child());
                popTransform();
            }
            case ClipNode c -> {
                int bits = clipBitsFor(c.clip());
                int slot = poseIndex(c.compositionSlot());
                if (slot >= 0 && activePose != null && activePose.isClip(slot)) {
                    bits = activePose.clipRadius(slot) > 0f ? 2 : 1;
                }
                pushClipFlags(bits);
                walk(c.child());
                popClipFlags();
            }
            case LayerNode l -> {
                var spec = l.spec();
                float op = spec.opacity();
                int slot = poseIndex(l.compositionSlot());
                if (slot >= 0 && activePose != null && activePose.isOpacity(slot)) {
                    op = activePose.opacity(slot);
                }
                pushOpacity(op);
                if (spec.backdropBlurRadius() > 0f) {
                    var b = spec.bounds();
                    if (b == null || b.isEmpty()) {
                        unboundedGlass = true;
                    } else {
                        recordMappedGlass(b.x(), b.y(), b.maxX(), b.maxY());
                    }
                }
                walk(l.child());
                popOpacity();
            }
            case DisplayListNode leaf -> {
                var dl = leaf.displayList();
                if (!dl.hasExternalSurfaces() && dl.lensArea().isEmpty() && !dl.hasUnboundedLens()) {
                    return;
                }
                var origin = leaf.offset();
                pushTransform(1f, 0f, origin.x(), 0f, 1f, origin.y());
                if (dl.hasUnboundedLens()) {
                    unboundedGlass = true;
                }
                dl.replayFlattened(sink);
                popTransform();
            }
        }
    }

    /// Resolves a composition slot index or `-1` when no pose is active.
    private int poseIndex(long slotId) {
        if (slotId == 0L || activePose == null) {
            return -1;
        }
        return activePose.indexOf(slotId);
    }

    /// Maps a scene clip shape into bitmask flags (`1 = rect`, `2 = rounded`, `4 = path`).
    private static int clipBitsFor(ClipShape shape) {
        return switch (shape) {
            case RectClip _ -> 1;
            case RoundedRectClip r -> {
                var radii = r.roundedRect().radii();
                yield (radii.topLeft() == 0f && radii.topRight() == 0f
                        && radii.bottomRight() == 0f && radii.bottomLeft() == 0f) ? 1 : 2;
            }
            case PathClip _ -> 4;
        };
    }

    /// Evaluates one candidate against hardware rules and adds accepted entries to {@link #scoredPool}.
    private void considerCandidate(long layerId, PlaneRole role, Rect sourceRect, IntRect destRect,
                                   int zOrder, float opacity, Affine transform,
                                   boolean hasPathClip, boolean hasRoundedClip, boolean hasRectClip,
                                   float refreshWeight, PlaneBufferHandle buffer) {
        var caps = activeCapabilities;
        var format = buffer.format();
        if (unboundedGlass) return;
        if (!caps.supportsRole(role) || !caps.supportsFormat(format)) return;
        if (role == PlaneRole.UNDERLAY && caps.maxUnderlays() <= 0) return;
        if (role == PlaneRole.OVERLAY && caps.maxOverlays() <= 0) return;
        if (hasPathClip) return;
        if (hasRoundedClip && !caps.supportsRoundedClip()) return;
        if (hasRectClip && !caps.supportsRectClip()) return;
        if (opacity < 1.0f - EPS && !caps.supportsPerPlaneAlpha()) return;
        @Nullable var rotation = extractAxisAlignedRotation(transform);
        if (rotation == null) return;
        if (rotation != SurfaceRotation.DEGREES_0 && !caps.supportsRotation90()) return;
        float dstW = rotation.swapsAxes() ? destRect.height() : destRect.width();
        float dstH = rotation.swapsAxes() ? destRect.width() : destRect.height();
        if (!caps.supportsScale(sourceRect.width(), dstW) || !caps.supportsScale(sourceRect.height(), dstH)) return;
        if (overlapsGlass(destRect.x(), destRect.y(), destRect.right(), destRect.bottom())) return;
        long area = (long) destRect.width() * destRect.height();
        double entryScore = score(area, refreshWeight, format);
        if (entryScore <= 0.0) return;
        var entry = nextEntry();
        entry.spec = new PlaneLayerSpec(layerId, role, sourceRect, destRect, zOrder,
                Math.clamp(opacity, 0f, 1f), rotation, format, buffer);
        entry.score = entryScore;
        entry.area = area;
        entry.layerId = layerId;
        entry.active = false;
    }

    /// Sorts scored candidates, enforces role budgets, and runs atomic drop-down validation.
    private Plan finalizePlan(PlaneCapabilities caps, @Nullable PlaneCompositionCapability validator) {
        if (scoredCount == 0 || unboundedGlass) {
            return result;
        }
        if (order.length < scoredCount) {
            order = new int[scoredCount];
        }
        for (int i = 0; i < scoredCount; i++) {
            order[i] = i;
        }
        // Insertion sort is zero-allocation and optimal for small hardware plane candidate counts.
        for (int i = 1; i < scoredCount; i++) {
            int key = order[i];
            var ke = scoredPool.get(key);
            int j = i - 1;
            while (j >= 0 && compareDesc(scoredPool.get(order[j]), ke) > 0) {
                order[j + 1] = order[j];
                j--;
            }
            order[j + 1] = key;
        }
        int usedUnderlays = 0;
        int usedOverlays = 0;
        int selectedCount = 0;
        for (int i = 0; i < scoredCount; i++) {
            var entry = scoredPool.get(order[i]);
            var spec = entry.spec;
            if (spec == null) continue;
            // Re-check glass overlap in case a glass command appeared after the candidate in display-list order.
            var d = spec.destinationRect();
            if (overlapsGlass(d.x(), d.y(), d.right(), d.bottom())) continue;
            if (spec.role() == PlaneRole.UNDERLAY) {
                if (usedUnderlays >= caps.maxUnderlays()) continue;
                usedUnderlays++;
            } else if (spec.role() == PlaneRole.OVERLAY) {
                if (usedOverlays >= caps.maxOverlays()) continue;
                usedOverlays++;
            }
            entry.active = true;
            selectedCount++;
        }
        if (selectedCount == 0) {
            return result;
        }
        rebuildOutputs();
        if (validator != null) {
            while (!result.planes.isEmpty() && !validator.validateAssignment(result.planesView)) {
                if (!dropLowestActive()) break;
                rebuildOutputs();
            }
        }
        return result;
    }

    /// Rebuilds the sorted {@link Plan#planes} and {@link Plan#holes} lists in-place.
    private void rebuildOutputs() {
        result.clear();
        for (int i = 0; i < scoredCount; i++) {
            var entry = scoredPool.get(order[i]);
            if (entry.active && entry.spec != null) {
                result.planes.add(entry.spec);
            }
        }
        // Sort accepted planes by ascending z-order (underlays < 0 before overlays > 0).
        for (int i = 1; i < result.planes.size(); i++) {
            var key = result.planes.get(i);
            int j = i - 1;
            while (j >= 0 && compareZ(result.planes.get(j), key) > 0) {
                result.planes.set(j + 1, result.planes.get(j));
                j--;
            }
            result.planes.set(j + 1, key);
        }
        for (int i = 0; i < result.planes.size(); i++) {
            var spec = result.planes.get(i);
            if (spec.role() == PlaneRole.UNDERLAY) {
                result.holes.add(spec.destinationRect());
            }
        }
    }

    /// Deactivates the lowest-scoring currently active entry.
    private boolean dropLowestActive() {
        for (int i = scoredCount - 1; i >= 0; i--) {
            var entry = scoredPool.get(order[i]);
            if (entry.active) {
                entry.active = false;
                return true;
            }
        }
        return false;
    }

    /// Orders entries by descending score, then descending area, then ascending layerId.
    private static int compareDesc(ScoredEntry a, ScoredEntry b) {
        int s = Double.compare(b.score, a.score);
        if (s != 0) return s;
        int ar = Long.compare(b.area, a.area);
        if (ar != 0) return ar;
        return Long.compare(a.layerId, b.layerId);
    }

    /// Orders accepted specs by ascending zOrder, then ascending layerId.
    private static int compareZ(PlaneLayerSpec a, PlaneLayerSpec b) {
        int z = Integer.compare(a.zOrder(), b.zOrder());
        if (z != 0) return z;
        return Long.compare(a.layerId(), b.layerId());
    }

    /// Returns a reusable {@link ScoredEntry} slot from {@link #scoredPool}.
    private ScoredEntry nextEntry() {
        if (scoredCount == scoredPool.size()) {
            scoredPool.add(new ScoredEntry());
        }
        return scoredPool.get(scoredCount++);
    }

    /// Extracts an exact 90-degree-increment rotation if {@code t} is axis-aligned (no skew/arbitrary rotation/flip).
    private static @Nullable SurfaceRotation extractAxisAlignedRotation(Affine t) {
        return extractAxisAlignedRotation(t.m00(), t.m01(), t.m10(), t.m11());
    }

    /// Extracts a 90-degree-increment rotation from a 2x2 linear matrix, or {@code null} if unsupported.
    private static @Nullable SurfaceRotation extractAxisAlignedRotation(float m00, float m01, float m10, float m11) {
        boolean horiz = Math.abs(m01) <= EPS && Math.abs(m10) <= EPS;
        boolean vert = Math.abs(m00) <= EPS && Math.abs(m11) <= EPS;
        if (horiz) {
            if (m00 > EPS && m11 > EPS) return SurfaceRotation.DEGREES_0;
            if (m00 < -EPS && m11 < -EPS) return SurfaceRotation.DEGREES_180;
            return null;
        }
        if (vert) {
            if (m10 > EPS && m01 < -EPS) return SurfaceRotation.DEGREES_90;
            if (m10 < -EPS && m01 > EPS) return SurfaceRotation.DEGREES_270;
            return null;
        }
        return null;
    }

    /// Checks whether a physical rectangle intersects any recorded optical glass or backdrop-blur bounds.
    private boolean overlapsGlass(float x0, float y0, float x1, float y1) {
        for (int i = 0; i < glassCount; i++) {
            int o = i * 4;
            if (x0 < glassBounds[o + 2] && x1 > glassBounds[o]
                    && y0 < glassBounds[o + 3] && y1 > glassBounds[o + 1]) {
                return true;
            }
        }
        return false;
    }

    /// Appends a glass bounding box in physical coordinates.
    private void recordGlass(float x0, float y0, float x1, float y1) {
        if (x1 <= x0 || y1 <= y0) return;
        if ((glassCount + 1) * 4 > glassBounds.length) {
            glassBounds = Arrays.copyOf(glassBounds, glassBounds.length * 2);
        }
        int o = glassCount * 4;
        glassBounds[o] = x0;
        glassBounds[o + 1] = y0;
        glassBounds[o + 2] = x1;
        glassBounds[o + 3] = y1;
        glassCount++;
    }

    /// Maps a local rectangle through the top of {@link #transformStack} and stores it as a glass region.
    private void recordMappedGlass(float lx0, float ly0, float lx1, float ly1) {
        int o = (transformDepth - 1) * 6;
        float m00 = transformStack[o], m01 = transformStack[o + 1], m02 = transformStack[o + 2];
        float m10 = transformStack[o + 3], m11 = transformStack[o + 4], m12 = transformStack[o + 5];
        float ax = m00 * lx0 + m01 * ly0 + m02, ay = m10 * lx0 + m11 * ly0 + m12;
        float bx = m00 * lx1 + m01 * ly0 + m02, by = m10 * lx1 + m11 * ly0 + m12;
        float cx = m00 * lx0 + m01 * ly1 + m02, cy = m10 * lx0 + m11 * ly1 + m12;
        float dx = m00 * lx1 + m01 * ly1 + m02, dy = m10 * lx1 + m11 * ly1 + m12;
        recordGlass(
                Math.min(Math.min(ax, bx), Math.min(cx, dx)),
                Math.min(Math.min(ay, by), Math.min(cy, dy)),
                Math.max(Math.max(ax, bx), Math.max(cx, dx)),
                Math.max(Math.max(ay, by), Math.max(cy, dy)));
    }

    /// Pushes a concatenated transform onto {@link #transformStack}.
    private void pushTransform(float m00, float m01, float m02, float m10, float m11, float m12) {
        if ((transformDepth + 1) * 6 > transformStack.length) {
            transformStack = Arrays.copyOf(transformStack, transformStack.length * 2);
        }
        int dst = transformDepth * 6;
        if (transformDepth == 0) {
            transformStack[dst] = m00;
            transformStack[dst + 1] = m01;
            transformStack[dst + 2] = m02;
            transformStack[dst + 3] = m10;
            transformStack[dst + 4] = m11;
            transformStack[dst + 5] = m12;
        } else {
            int p = dst - 6;
            float p00 = transformStack[p], p01 = transformStack[p + 1], p02 = transformStack[p + 2];
            float p10 = transformStack[p + 3], p11 = transformStack[p + 4], p12 = transformStack[p + 5];
            transformStack[dst] = p00 * m00 + p01 * m10;
            transformStack[dst + 1] = p00 * m01 + p01 * m11;
            transformStack[dst + 2] = p00 * m02 + p01 * m12 + p02;
            transformStack[dst + 3] = p10 * m00 + p11 * m10;
            transformStack[dst + 4] = p10 * m01 + p11 * m11;
            transformStack[dst + 5] = p10 * m02 + p11 * m12 + p12;
        }
        transformDepth++;
    }

    /// Pops the top transform from {@link #transformStack}.
    private void popTransform() {
        transformDepth--;
    }

    /// Pushes a multiplied opacity onto {@link #opacityStack}.
    private void pushOpacity(float opacity) {
        if (opacityDepth == opacityStack.length) {
            opacityStack = Arrays.copyOf(opacityStack, opacityStack.length * 2);
        }
        float parent = opacityDepth == 0 ? 1.0f : opacityStack[opacityDepth - 1];
        opacityStack[opacityDepth++] = Math.clamp(parent * opacity, 0f, 1f);
    }

    /// Pops the top opacity from {@link #opacityStack}.
    private void popOpacity() {
        opacityDepth--;
    }

    /// Pushes OR-accumulated clip flags onto {@link #clipFlagsStack}.
    private void pushClipFlags(int bits) {
        if (clipDepth == clipFlagsStack.length) {
            clipFlagsStack = Arrays.copyOf(clipFlagsStack, clipFlagsStack.length * 2);
        }
        int parent = clipDepth == 0 ? 0 : clipFlagsStack[clipDepth - 1];
        clipFlagsStack[clipDepth++] = parent | bits;
    }

    /// Pops the top clip flag mask from {@link #clipFlagsStack}.
    private void popClipFlags() {
        clipDepth--;
    }

    /// Reusable {@link DisplayListSink} collecting external surface candidates and optical glass bounds.
    @NotNullByDefault
    private final class CollectorSink implements DisplayListSink {
        @Override public void pushTransform(float m00, float m01, float m02, float m10, float m11, float m12) {
            PlaneAssignmentPlanner.this.pushTransform(m00, m01, m02, m10, m11, m12);
        }

        @Override public void popTransform() {
            PlaneAssignmentPlanner.this.popTransform();
        }

        @Override public void pushRectClip(float x, float y, float width, float height) {
            pushClipFlags(1);
        }

        @Override public void pushRoundedRectClip(float x, float y, float width, float height,
                                                  float tl, float tr, float br, float bl) {
            boolean zero = tl == 0f && tr == 0f && br == 0f && bl == 0f;
            pushClipFlags(zero ? 1 : 2);
        }

        @Override public void pushPathClip(Path path, FillRule fillRule) {
            pushClipFlags(4);
        }

        @Override public void popClip() {
            popClipFlags();
        }

        @Override public void pushLayer(float opacity, BlendMode blendMode, boolean hasBounds,
                                        float bx, float by, float bw, float bh, float backdropBlurRadius) {
            pushOpacity(opacity);
            if (backdropBlurRadius > 0f) {
                if (!hasBounds || bw <= 0f || bh <= 0f) {
                    unboundedGlass = true;
                } else {
                    recordMappedGlass(bx, by, bx + bw, by + bh);
                }
            }
        }

        @Override public void popLayer() {
            popOpacity();
        }

        @Override public void drawOpticalGlass(RoundedRect bounds, OpticalGlassSpec spec) {
            var r = bounds.bounds();
            recordMappedGlass(r.x(), r.y(), r.maxX(), r.maxY());
        }

        @Override public boolean shouldReplay(DisplayList child) {
            return child.hasExternalSurfaces() || !child.lensArea().isEmpty() || child.hasUnboundedLens();
        }

        @Override public void drawExternalSurface(ExternalSurfaceId id, long revision, Rect destination,
                                                  ImageSampling sampling, float opacity) {
            @Nullable var resolver = activeResolver;
            if (resolver == null || destination.isEmpty()) return;
            @Nullable var candidate = resolver.resolve(id, revision);
            if (candidate == null) return;
            int o = (transformDepth - 1) * 6;
            float m00 = transformStack[o], m01 = transformStack[o + 1], m02 = transformStack[o + 2];
            float m10 = transformStack[o + 3], m11 = transformStack[o + 4], m12 = transformStack[o + 5];
            @Nullable var rotation = extractAxisAlignedRotation(m00, m01, m10, m11);
            if (rotation == null) return;
            float lx0 = destination.x(), ly0 = destination.y(), lx1 = destination.maxX(), ly1 = destination.maxY();
            float ax = m00 * lx0 + m01 * ly0 + m02, ay = m10 * lx0 + m11 * ly0 + m12;
            float bx = m00 * lx1 + m01 * ly0 + m02, by = m10 * lx1 + m11 * ly0 + m12;
            float cx = m00 * lx0 + m01 * ly1 + m02, cy = m10 * lx0 + m11 * ly1 + m12;
            float dx = m00 * lx1 + m01 * ly1 + m02, dy = m10 * lx1 + m11 * ly1 + m12;
            int x0 = Math.max(0, Math.round(Math.min(Math.min(ax, bx), Math.min(cx, dx))));
            int y0 = Math.max(0, Math.round(Math.min(Math.min(ay, by), Math.min(cy, dy))));
            int x1 = Math.round(Math.max(Math.max(ax, bx), Math.max(cx, dx)));
            int y1 = Math.round(Math.max(Math.max(ay, by), Math.max(cy, dy)));
            if (viewportWidth > 0) x1 = Math.min(viewportWidth, x1);
            if (viewportHeight > 0) y1 = Math.min(viewportHeight, y1);
            if (x1 <= x0 || y1 <= y0) return;
            int clips = clipFlagsStack[clipDepth - 1];
            float totalOpacity = Math.clamp(opacityStack[opacityDepth - 1] * opacity, 0f, 1f);
            int zOrder = candidate.role() == PlaneRole.UNDERLAY ? nextUnderlayZ-- : nextOverlayZ++;
            var affine = new Affine(m00, m01, m02, m10, m11, m12);
            considerCandidate(id.value(), candidate.role(), candidate.sourceRect(),
                    new IntRect(x0, y0, x1 - x0, y1 - y0), zOrder, totalOpacity, affine,
                    (clips & 4) != 0, (clips & 2) != 0, (clips & 1) != 0,
                    candidate.refreshWeight(), candidate.buffer());
        }

        @Override public void fillRect(float x, float y, float width, float height, Brush brush) {}
        @Override public void fillRoundedRect(float x, float y, float width, float height,
                                              float tl, float tr, float br, float bl, Brush brush) {}
        @Override public void strokeRoundedRect(float x, float y, float width, float height,
                                                float tl, float tr, float br, float bl, float strokeWidth, Brush brush) {}
        @Override public void drawShadow(float x, float y, float width, float height,
                                         float tl, float tr, float br, float bl,
                                         float offsetX, float offsetY, float blurRadius, float spreadRadius,
                                         org.glavo.oruto.base.color.Color color, boolean inset) {}
        @Override public void fillPath(Path path, FillRule fillRule, Brush brush) {}
        @Override public void strokePath(Path path, Stroke stroke, Brush brush) {}
        @Override public void drawImage(ImageResourceId imageId, float dstX, float dstY, float dstW, float dstH,
                                        boolean hasSourceRect, float srcX, float srcY, float srcW, float srcH,
                                        ImageSampling sampling, float opacity) {}
        @Override public void drawGlyphRun(GlyphRun run, float x, float y, Brush brush) {}
        @Override public void drawDisplayList(DisplayList child) {}
    }
}
