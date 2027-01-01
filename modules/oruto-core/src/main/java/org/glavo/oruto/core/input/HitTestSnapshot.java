package org.glavo.oruto.core.input;

import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.internal.CoreInternalAccess;
import org.glavo.oruto.core.internal.ProjectedComposition;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.internal.PaintOrder;
import org.glavo.oruto.core.component.ContentClipHost;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.glavo.oruto.scene.ClipShape;
import org.glavo.oruto.scene.RectClip;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable paint-order index in logical viewport coordinates. Geometry queries never inspect live state.
@NotNullByDefault
public final class HitTestSnapshot {
    /// Identifies a skin whose part declaration failed during projection.
    @NotNullByDefault
    public static final class PartFailure extends RuntimeException {
        /// Control to route to its nearest boundary.
        private final Widget owner;

        /// Keeps the original diagnostic available.
        private PartFailure(Widget owner, RuntimeException failure) {
            super(failure);
            this.owner = owner;
        }

        /// Failed control.
        public Widget owner() {
            return owner;
        }

        /// Failure raised by the skin.
        public RuntimeException failure() {
            return (RuntimeException) getCause();
        }
    }

    /// Absolute document offsets, including any outer scroll viewports.
    @NotNullByDefault
    private record ScrollContext(MountId viewport, double x, double y, @Nullable ScrollContext parent) {}

    /// All parts of the same widget share one scroll context.
    @NotNullByDefault
    private record Position(int index, @Nullable ScrollContext scroll) {}

    /// Captured part declarations shared with focus and semantic projection.
    private final @Unmodifiable Map<Widget, @Unmodifiable List<SubPart>> parts;
    /// Minimum touch diameter in logical units.
    private static final float TOUCH_RADIUS = 22;
    /// Logical publication and native surface generation.
    private final long commitVersion, surfaceGeneration;
    /// Advances once per publication with changed viewport offsets.
    private final long scrollEpoch;
    /// Logical viewport used by the matching scene.
    private final Size viewportSize;
    /// Device pixels per logical unit.
    private final float scaleFactor;
    /// Each widget is immediately followed by its parts in paint order.
    private final @Unmodifiable List<HitTestEntry> entries;
    /// Indexed only when visual decorators exist. Untransformed sibling entries use the static path.
    private final @Nullable @Unmodifiable List<@Nullable VisualGeometry> visuals;
    /// Original navigation order when local stacking changes visual traversal.
    private final @Unmodifiable List<HitTestEntry> documentEntries;
    /// Identity lookup avoids component equality and per-event composite keys.
    private final @Unmodifiable Map<Widget, Position> positions;
    /// Bounds of modal interceptors only.
    private final @Unmodifiable List<Integer> barriers;

    /// Captures all geometry before atomic publication, after layout and snapping.
    public HitTestSnapshot(long commitVersion, long surfaceGeneration, Size viewportSize,
                           float scaleFactor, @Nullable Widget root) {
        this(commitVersion, surfaceGeneration, viewportSize, scaleFactor, root, null);
    }

    /// Open overlays interested in outside presses.
    private final @Unmodifiable List<Widget> overlays;

    /// Open overlays at publication.
    public @Unmodifiable List<Widget> overlays() {
        return overlays;
    }

    static {
        CoreInternalAccess.registerHitTestSnapshot(HitTestSnapshot::new);
    }

    /// Extracted overlay entries and aligned visual scopes deferred until the enclosing stacking boundary.
    @NotNullByDefault
    private record ExtractedEntries(int rank, List<HitTestEntry> entries,
                                    @Nullable List<@Nullable VisualGeometry> scopes) {}

    /// Compares offsets against the last accepted geometry without retaining the previous frame.
    public HitTestSnapshot(long commitVersion, long surfaceGeneration, Size viewportSize,
                           float scaleFactor, @Nullable Widget root, @Nullable HitTestSnapshot previous) {
        this(commitVersion, surfaceGeneration, viewportSize, scaleFactor, root, previous, null, null, 0L);
    }

    /// Shares the staged scene's exact transform slots and static matrices without repeating skin callbacks.
    private HitTestSnapshot(long commitVersion, long surfaceGeneration, Size viewportSize,
                            float scaleFactor, @Nullable Widget root, @Nullable HitTestSnapshot previous,
                            @Nullable PaintOrder precomputedOrder, @Nullable Map<Widget, ProjectedComposition> transforms,
                            long nowNanos) {
        this.commitVersion = commitVersion;
        this.surfaceGeneration = surfaceGeneration;
        this.viewportSize = viewportSize;
        this.scaleFactor = scaleFactor;
        var list = new ArrayList<HitTestEntry>();
        var descriptors = new IdentityHashMap<Widget, @Unmodifiable List<SubPart>>();
        var index = new IdentityHashMap<Widget, Position>();
        var order = precomputedOrder == null ? new PaintOrder() : precomputedOrder;
        @Nullable List<@Nullable VisualGeometry> scopes = null;
        boolean[] extracted = new boolean[1];
        if (root != null) {
            if (precomputedOrder == null) order.index(root);
            var viewport = new Rect(0, 0, viewportSize.width(), viewportSize.height());
            // Keep scopes allocated so custom PathClip hosts enforce exact containment on static trees;
            // visuals remains null below when no transform or custom clip is encountered.
            scopes = new ArrayList<>();
            Map<Widget, Rect> clipWorldBounds = new IdentityHashMap<>();
            collect(root, 0, 0, viewport, false, null, list, descriptors, index, order, transforms,
                    scopes, VisualGeometry.viewport(viewport), scaleFactor,
                    nowNanos, clipWorldBounds, null, extracted);
            if (extracted[0]) {
                for (int i = 0; i < list.size(); i++) {
                    var e = list.get(i);
                    if (e.partId() == null) {
                        index.put(e.widget(), new Position(i, Objects.requireNonNull(index.get(e.widget())).scroll()));
                    }
                }
            }
        }
        boolean elevated = scopes != null && elevate(list, scopes, index);
        visuals = scopes == null || scopes.isEmpty() ? null : Collections.unmodifiableList(scopes);
        overlays = order.overlays();
        parts = Collections.unmodifiableMap(descriptors);
        long priorEpoch = previous == null ? 0 : previous.scrollEpoch;
        boolean moved = false;
        boolean localOrder = elevated || extracted[0];
        var modal = new ArrayList<Integer>();
        for (int i = 0; i < list.size(); i++) {
            var e = list.get(i);
            localOrder |= e.widget().hasLocalPaintPriority();
            if (!moved && e.widget().isViewportClipBoundary()) {
                var current = Objects.requireNonNull(index.get(e.widget()).scroll());
                @Nullable ScrollContext prior = previous == null ? null : previous.context(e.widget());
                moved = prior == null || !prior.viewport().equals(current.viewport())
                        ? current.x() != 0 || current.y() != 0
                        : current.x() != prior.x() || current.y() != prior.y();
            }
            if (e.policy() == HitTestPolicy.MODAL_BARRIER) modal.add(i);
        }
        scrollEpoch = moved ? Math.incrementExact(priorEpoch) : priorEpoch;
        entries = List.copyOf(list);
        positions = Collections.unmodifiableMap(index);
        barriers = List.copyOf(modal);
        if (localOrder && root != null) {
            var document = new ArrayList<HitTestEntry>(entries.size());
            collectDocument(root, document);
            documentEntries = List.copyOf(document);
        } else {
            documentEntries = entries;
        }
    }

    /// Places flying branches above normal siblings without crossing modal barriers or changing focus order.
    private static boolean elevate(List<HitTestEntry> list, List<@Nullable VisualGeometry> scopes,
                                   Map<Widget, Position> index) {
        int first = 0;
        while (first < scopes.size()) {
            @Nullable var scope = scopes.get(first);
            if (scope != null && scope.elevated()) break;
            first++;
        }
        if (first == scopes.size()) return false;
        while (scopes.size() < list.size()) scopes.add(null);
        var raised = new ArrayList<HitTestEntry>();
        var geometry = new ArrayList<VisualGeometry>();
        int write = first;
        for (int i = first; i <= list.size(); i++) {
            if (i == list.size() || list.get(i).policy() == HitTestPolicy.MODAL_BARRIER) {
                for (int j = 0; j < raised.size(); j++) {
                    list.set(write, raised.get(j));
                    scopes.set(write++, geometry.get(j));
                }
                raised.clear();
                geometry.clear();
                write = i + 1;
                continue;
            }
            @Nullable var scope = scopes.get(i);
            if (scope != null && scope.elevated()) {
                raised.add(list.get(i));
                geometry.add(scope);
            } else {
                list.set(write, list.get(i));
                scopes.set(write++, scope);
            }
        }
        for (int i = first; i < list.size(); i++) {
            var e = list.get(i);
            if (e.partId() == null) {
                index.put(e.widget(), new Position(i, Objects.requireNonNull(index.get(e.widget())).scroll()));
            }
        }
        return true;
    }

    /// Reuses the frozen geometry and keeps each control's parts next to its owner.
    private void collectDocument(Widget widget, List<HitTestEntry> document) {
        @Nullable var pos = positions.get(widget);
        if (pos == null) return;
        int i = pos.index();
        while (i < entries.size() && entries.get(i).widget() == widget) document.add(entries.get(i++));
        for (var child : widget.activeChildren()) collectDocument(child, document);
    }

    /// Navigation and accessibility order, independent of local viewport elevation.
    public @Unmodifiable List<HitTestEntry> documentEntries() { return documentEntries; }

    /// Applies one translation per scroll-space boundary and mirrors SceneProjector's scoped overlay extraction.
    private static void collect(Widget widget, double dx, double dy, Rect clip, boolean disabled,
                                @Nullable ScrollContext context, List<HitTestEntry> out,
                                Map<Widget, @Unmodifiable List<SubPart>> descriptors, Map<Widget, Position> index,
                                PaintOrder order, @Nullable Map<Widget, ProjectedComposition> transforms,
                                @Nullable List<@Nullable VisualGeometry> scopes, @Nullable VisualGeometry visual,
                                float scale, long nowNanos, @Nullable Map<Widget, Rect> clipWorldBounds,
                                @Nullable List<ExtractedEntries> parentBucket, boolean[] extractedFlag) {
        var box = PaintOrder.bounds(widget);
        int ownRank = order.ownRank(widget);
        boolean extractSelf = parentBucket != null && ownRank > 0;
        List<HitTestEntry> targetOut = extractSelf ? new ArrayList<>() : out;
        @Nullable List<@Nullable VisualGeometry> targetScopes = extractSelf
                ? (scopes == null ? null : new ArrayList<>()) : scopes;
        @Nullable ProjectedComposition transform = null;
        if (visual != null) {
            transform = transforms == null ? standaloneTransform(widget, box) : transforms.get(widget);
            if (transform != null) {
                if (transform.elevated()) {
                    visual = visual.viewportOnly();
                } else if (!visual.transformed()) {
                    // Materialize outer clips only for branches that actually enter a visual space.
                    visual = materializeAncestorClips(visual, widget, clipWorldBounds, scale);
                }
                visual = visual.transformed(transform, (float) dx, (float) dy);
            }
        }
        double x = dx + box.x(), y = dy + box.y();
        var world = new Rect((float) x, (float) y, box.width(), box.height());
        disabled |= widget.isDisabled();
        var policy = widget.hitTestPolicy();
        if (widget instanceof ScrollableViewport viewport) {
            // Epochs follow absolute travel even when placement rebases the document origin.
            @Nullable var hx = viewport.horizontalScrollPosition();
            @Nullable var vy = viewport.verticalScrollPosition();
            context = new ScrollContext(widget.mountId(), hx == null ? 0 : hx.offset(), vy == null ? 0 : vy.offset(), context);
            dx = x - viewport.scrollTranslationX();
            dy = y - viewport.scrollTranslationY();
        } else if (widget.isViewportClipBoundary()) {
            context = new ScrollContext(widget.mountId(), widget.viewportOffsetX(), widget.viewportOffsetY(), context);
            dx = x;
            dy = y;
        }
        int start = targetOut.size();
        index.put(widget, new Position(start, context));
        targetOut.add(new HitTestEntry(widget, widget.mountId(), null, world, clip, policy, disabled,
                widget.touchSlopEnabled(), widget.hitShape(), widget.hitInsets()));
        if (widget instanceof Control<?, ?> control) {
            try {
                var declarations = control.subParts();
                if (!declarations.isEmpty()) descriptors.put(widget, declarations);
                for (int i = 0; i < declarations.size(); i++) {
                    var part = declarations.get(i);
                    for (int j = 0; j < i; j++) {
                        if (part.id() == declarations.get(j).id()) throw new IllegalArgumentException("Duplicate PartId");
                    }
                    var b = part.localBounds();
                    var bounds = new Rect((float) (x + b.x()), (float) (y + b.y()), b.width(), b.height());
                    targetOut.add(new HitTestEntry(widget, widget.mountId(), part.id(), bounds, clip, policy,
                            disabled || widget.isPartDisabled(part.id())
                            || (control.partPseudoStateMask(part.id()) & PseudoState.DISABLED.mask()) != 0,
                            part.touchSlopEnabled(), part.hitShape(), part.hitInsets()));
                }
            } catch (RuntimeException failure) {
                throw new PartFailure(widget, failure);
            }
        }
        if (targetScopes != null && visual != null && visual.transformed()) {
            while (targetScopes.size() < start) targetScopes.add(null);
            while (targetScopes.size() < targetOut.size()) targetScopes.add(visual);
        }
        @Nullable ClipShape visualClip = null;
        @Nullable ClipShape hitClip = null;
        if (!widget.isViewportClipBoundary() && widget instanceof ContentClipHost host && !widget.children().isEmpty()) {
            visualClip = host.resolveContentClip(world, scale);
            if (host.clipsContentHitTest()) hitClip = visualClip;
        }
        boolean hitClips = widget.isViewportClipBoundary() || hitClip != null;
        boolean stackingClips = widget.isViewportClipBoundary() || visualClip != null;
        if (hitClips) {
            if (clipWorldBounds != null) clipWorldBounds.put(widget, world);
            if (hitClip != null) {
                clip = clip.intersect(hitClip.bounds());
                boolean nonRect = !(hitClip instanceof RectClip);
                if (visual != null && (visual.transformed() || nonRect)) {
                    if (!visual.transformed()) {
                        visual = materializeAncestorClips(visual, widget, clipWorldBounds, scale);
                    }
                    visual = visual.clipped(hitClip);
                }
            } else {
                clip = clip.intersect(world);
                if (visual != null && visual.transformed()) visual = visual.clipped(widget, world, scale);
            }
        }
        @Nullable List<ExtractedEntries> childBucket = order.hasElevated(widget) ? new ArrayList<>() : null;
        for (var child : order.children(widget)) {
            collect(child, dx, dy, clip, disabled, context, targetOut, descriptors, index, order, transforms,
                    targetScopes, visual, scale, nowNanos, clipWorldBounds, childBucket, extractedFlag);
        }
        boolean isBoundary = parentBucket == null
                || PaintOrder.isStackingBoundary(widget, ownRank, stackingClips,
                        PaintOrder.hasOpacityLayer(widget, nowNanos), transform != null);
        int flushedMaxRank = 0;
        if (childBucket != null && !childBucket.isEmpty()) {
            childBucket.sort(Comparator.comparingInt(ExtractedEntries::rank));
            for (int i = 0; i < childBucket.size(); i++) {
                flushedMaxRank = Math.max(flushedMaxRank, childBucket.get(i).rank());
            }
            if (isBoundary) {
                for (var item : childBucket) {
                    if (targetScopes != null && hasAnyScope(item.scopes())) {
                        while (targetScopes.size() < targetOut.size()) targetScopes.add(null);
                        targetScopes.addAll(Objects.requireNonNull(item.scopes()));
                        while (targetScopes.size() < targetOut.size() + item.entries().size()) targetScopes.add(null);
                    }
                    targetOut.addAll(item.entries());
                }
                extractedFlag[0] = true;
            } else {
                parentBucket.addAll(childBucket);
            }
        }
        if (extractSelf) {
            int extractRank = (ownRank == PaintOrder.RANK_MODAL_BARRIER
                    || flushedMaxRank == PaintOrder.RANK_MODAL_BARRIER)
                    ? PaintOrder.RANK_MODAL_BARRIER
                    : ownRank;
            parentBucket.add(new ExtractedEntries(extractRank, targetOut, targetScopes));
            extractedFlag[0] = true;
        }
    }

    /// Returns true if {@code scopes} contains at least one non-null visual geometry entry.
    private static boolean hasAnyScope(@Nullable List<@Nullable VisualGeometry> scopes) {
        if (scopes == null || scopes.isEmpty()) return false;
        for (int i = 0; i < scopes.size(); i++) {
            if (scopes.get(i) != null) return true;
        }
        return false;
    }

    /// Materializes enclosing clip shapes onto {@code visual} when a branch first enters visual space.
    private static VisualGeometry materializeAncestorClips(VisualGeometry visual, Widget widget,
                                                           @Nullable Map<Widget, Rect> clipWorldBounds, float scale) {
        for (@Nullable var ancestor = widget.parent(); ancestor != null; ancestor = ancestor.parent()) {
            @Nullable var ancestorBounds = clipWorldBounds == null ? null : clipWorldBounds.get(ancestor);
            if (ancestorBounds == null) continue;
            visual = visual.clipped(ancestor, ancestorBounds, scale);
        }
        return visual;
    }

    /// Standalone snapshots have no staged scene from which to borrow resolved decorators.
    private static @Nullable ProjectedComposition standaloneTransform(Widget widget, Rect box) {
        @Nullable var binding = CoreInternalAccess.projectedComposition(widget, box, 0);
        return ProjectedComposition.resolve(box, binding, ProjectedComposition.styleTrack(widget, box, 0),
                !widget.animationsEnabled());
    }

    /// Whether any hit branch uses a visual transform or composition clip.
    public boolean hasVisualTransforms() { return visuals != null; }

    /// Siblings after the last transformed entry need no storage.
    private @Nullable VisualGeometry visual(int index) {
        return visuals != null && index < visuals.size() ? visuals.get(index) : null;
    }

    /// Monotonic scroll revision shared with the published scene's geometry.
    public long scrollEpoch() {
        return scrollEpoch;
    }

    /// Frozen scroll ancestry for a widget and all of its parts.
    private @Nullable ScrollContext context(Widget widget) {
        @Nullable Position position = positions.get(widget);
        return position == null ? null : position.scroll();
    }

    /// Speculative clicks require resynchronization anywhere inside a scroll viewport.
    public boolean inScrollContext(Widget widget) {
        return context(widget) != null;
    }

    /// An unrelated viewport can advance the global epoch without moving this target.
    boolean sameScrollContext(HitTestSnapshot previous, Widget widget) {
        return Objects.equals(context(widget), previous.context(widget));
    }

    /// Descriptor frozen at the same version as its hit bounds.
    public @Nullable SubPart part(Widget widget, PartId id) {
        @Nullable @Unmodifiable List<SubPart> list = parts.get(widget);
        if (list != null) {
            for (int i = 0; i < list.size(); i++) if (list.get(i).id() == id) return list.get(i);
        }
        return null;
    }

    /// Version of the matching immutable scene.
    public long commitVersion() {
        return commitVersion;
    }

    /// Physical surface identity at publication.
    public long surfaceGeneration() {
        return surfaceGeneration;
    }

    /// Logical dimensions of the surface.
    public Size viewportSize() {
        return viewportSize;
    }

    /// Device mapping shared with layout.
    public float scaleFactor() {
        return scaleFactor;
    }

    /// Includes transparent wrappers for coordinate-free navigation.
    public @Unmodifiable List<HitTestEntry> entries() {
        return entries;
    }

    /// Finds the published position of one captured generation or part.
    private int position(Widget widget, @Nullable PartId part) {
        @Nullable Position start = positions.get(widget);
        if (start == null) return -1;
        for (int i = start.index(); i < entries.size(); i++) {
            var entry = entries.get(i);
            if (entry.widget() != widget) break;
            if (entry.partId() == part) return i;
        }
        return -1;
    }

    /// Returns null when the requested widget or part was not projected.
    public @Nullable HitTestEntry entry(Widget widget, @Nullable PartId part) {
        int index = position(widget, part);
        return index < 0 ? null : entries.get(index);
    }

    /// Tests whether a widget is an ancestor of or equal to the given branch.
    private static boolean within(Widget widget, Widget branch) {
        for (@Nullable Widget w = widget; w != null; w = w.parent()) {
            if (w == branch) return true;
        }
        return false;
    }

    /// Maps a viewport rectangle through its owner's visual ancestry.
    public Rect projectBounds(Widget widget, Rect worldBounds, @Nullable EvaluatedPose pose) {
        int index = position(widget, null);
        @Nullable var geometry = index < 0 ? null : visual(index);
        return geometry == null ? worldBounds : geometry.project(worldBounds, false, pose);
    }

    /// Returns the axis-aligned envelope of a visually transformed entry.
    public Rect visualBounds(int index, @Nullable EvaluatedPose pose) {
        var bounds = entries.get(index).worldBounds();
        @Nullable var geometry = visual(index);
        return geometry == null ? bounds : geometry.project(bounds, false, pose);
    }

    /// Returns the visual bounds or null when the owner or part was not projected.
    public @Nullable Rect visualBounds(Widget widget, @Nullable PartId part, @Nullable EvaluatedPose pose) {
        int index = position(widget, part);
        return index < 0 ? null : visualBounds(index, pose);
    }

    /// Returns the affine transform mapping the widget or part's local origin `(0, 0)`
    /// into viewport world coordinates at {@code pose}, or {@code null} if not projected.
    public @Nullable org.glavo.oruto.base.geometry.Affine visualTransform(
            Widget widget, @Nullable PartId part, @Nullable EvaluatedPose pose) {
        int index = position(widget, part);
        if (index < 0) return null;
        var bounds = entries.get(index).worldBounds();
        @Nullable var geometry = visual(index);
        var translate = org.glavo.oruto.base.geometry.Affine.translate(bounds.x(), bounds.y());
        return geometry == null ? translate : geometry.worldTransform(pose).multiply(translate);
    }

    /// Returns `(0, 0, width, height)` for the projected widget or part, or {@code null} if absent.
    public @Nullable Rect targetLocalBounds(Widget widget, @Nullable PartId part) {
        int index = position(widget, part);
        if (index < 0) return null;
        var bounds = entries.get(index).worldBounds();
        return new Rect(0f, 0f, bounds.width(), bounds.height());
    }

    /// Intersects visual bounds with each enclosing clip's projected envelope.
    public Rect visualClippedBounds(int index, @Nullable EvaluatedPose pose) {
        var entry = entries.get(index);
        @Nullable var geometry = visual(index);
        return geometry == null ? entry.worldBounds().intersect(entry.clipBounds())
                : geometry.project(entry.worldBounds(), true, pose);
    }

    /// Returns clipped visual bounds or null when the widget or part was not projected.
    public @Nullable Rect visualClippedBounds(Widget widget, @Nullable PartId part, @Nullable EvaluatedPose pose) {
        int index = position(widget, part);
        return index < 0 ? null : visualClippedBounds(index, pose);
    }

    /// Maps a visual position to logical viewport or part-relative coordinates without allocating.
    private long logical(int index, float x, float y, @Nullable EvaluatedPose pose, boolean local) {
        if (index < 0) return VisualGeometry.pair(Float.NaN, Float.NaN);
        @Nullable var geometry = visual(index);
        long point = geometry == null ? VisualGeometry.pair(x, y) : geometry.inverse(x, y, pose);
        if (!local) return point;
        var bounds = entries.get(index).worldBounds();
        return VisualGeometry.pair(VisualGeometry.x(point) - bounds.x(), VisualGeometry.y(point) - bounds.y());
    }

    /// Returns null for an absent or non-invertible entry.
    private static @Nullable Point point(long packed) {
        float x = VisualGeometry.x(packed), y = VisualGeometry.y(packed);
        return Float.isFinite(x) && Float.isFinite(y) ? new Point(x, y) : null;
    }

    /// Maps a visual position into the entry's original logical viewport space.
    public @Nullable Point visualToLogical(HitTestEntry entry, float x, float y, @Nullable EvaluatedPose pose) {
        return point(logical(position(entry.widget(), entry.partId()), x, y, pose, false));
    }

    /// Returns an offset relative to a widget or part, or null if the mapping is not invertible.
    public @Nullable Point visualLocalPoint(Widget widget, @Nullable PartId part, float x, float y,
                                            @Nullable EvaluatedPose pose) {
        return point(logical(position(widget, part), x, y, pose, true));
    }

    /// Horizontal logical viewport coordinate, or NaN for a missing or singular entry.
    public float logicalX(Widget widget, @Nullable PartId part, float x, float y, @Nullable EvaluatedPose pose) {
        return VisualGeometry.x(logical(position(widget, part), x, y, pose, false));
    }

    /// Vertical logical viewport coordinate, or NaN for a missing or singular entry.
    public float logicalY(Widget widget, @Nullable PartId part, float x, float y, @Nullable EvaluatedPose pose) {
        return VisualGeometry.y(logical(position(widget, part), x, y, pose, false));
    }

    /// Horizontal part-relative coordinate, or NaN for a missing or singular entry.
    public float visualLocalX(Widget widget, @Nullable PartId part, float x, float y, @Nullable EvaluatedPose pose) {
        return VisualGeometry.x(logical(position(widget, part), x, y, pose, true));
    }

    /// Vertical part-relative coordinate, or NaN for a missing or singular entry.
    public float visualLocalY(Widget widget, @Nullable PartId part, float x, float y, @Nullable EvaluatedPose pose) {
        return VisualGeometry.y(logical(position(widget, part), x, y, pose, true));
    }

    /// Tests higher visual barriers, optionally excluding an unmounting branch.
    private boolean covered(int index, float x, float y, @Nullable Widget ignoredBranch, @Nullable EvaluatedPose pose) {
        for (int i = barriers.size() - 1; i >= 0; i--) {
            int next = barriers.get(i);
            if (next <= index) break;
            var barrier = entries.get(next);
            if (ignoredBranch != null && within(barrier.widget(), ignoredBranch)) continue;
            if (inside(next, x, y, PointerKind.MOUSE, pose)) return true;
        }
        return false;
    }

    /// Revalidates live ownership and enabled ancestors for actions, capture and focus.
    public boolean isBlocked(Widget widget, @Nullable PartId part) {
        return isBlocked(widget, part, null);
    }

    /// Tests live ownership and modal coverage at the presented pose.
    public boolean isBlocked(Widget widget, @Nullable PartId part, @Nullable EvaluatedPose pose) {
        return blocked(widget, part, null, pose);
    }

    /// Revalidates ownership while ignoring modal barriers owned by an unmounting branch.
    public boolean isBlockedIgnoring(Widget widget, @Nullable PartId part, Widget ignoredBranch) {
        return blocked(widget, part, ignoredBranch, null);
    }

    /// Ignores retiring modal interceptors while evaluating the remaining visual barriers.
    public boolean isBlockedIgnoring(Widget widget, @Nullable PartId part, Widget ignoredBranch,
                                     @Nullable EvaluatedPose pose) {
        return blocked(widget, part, ignoredBranch, pose);
    }

    /// Checks live state, part disabled flags, ancestors, and covering modal barriers.
    private boolean blocked(Widget widget, @Nullable PartId part, @Nullable Widget ignoredBranch,
                            @Nullable EvaluatedPose pose) {
        int index = position(widget, part);
        if (index < 0 || !widget.isMounted()) return true;
        var entry = entries.get(index);
        if (!entry.mountId().equals(widget.mountId()) || entry.disabled()) return true;
        if (part != null && (widget.isPartDisabled(part)
                || widget instanceof Control<?, ?> control
                        && (control.partPseudoStateMask(part) & PseudoState.DISABLED.mask()) != 0)) {
            return true;
        }
        for (@Nullable Widget node = widget; node != null; node = node.parent()) {
            if (node.isDisabled()) return true;
        }
        @Nullable var geometry = visual(index);
        if (geometry != null && !Float.isFinite(VisualGeometry.x(geometry.inverse(0, 0, pose)))) return true;
        if (barriers.isEmpty()) return false;
        var bounds = entry.worldBounds();
        var clip = entry.clipBounds();
        if (geometry != null) {
            long visible = geometry.visibleCenter(bounds, pose);
            if (Float.isFinite(VisualGeometry.x(visible))) {
                return covered(index, VisualGeometry.x(visible), VisualGeometry.y(visible), ignoredBranch, pose);
            }
            long center = geometry.forward(bounds.centerX(), bounds.centerY(), pose);
            if (covered(index, VisualGeometry.x(center), VisualGeometry.y(center), ignoredBranch, pose)) return true;
            long area = geometry.visibleCenter(null, pose);
            return covered(index, VisualGeometry.x(area), VisualGeometry.y(area), ignoredBranch, pose);
        }
        if (bounds.intersects(clip)) {
            float x = (Math.max(bounds.x(), clip.x()) + Math.min(bounds.maxX(), clip.maxX())) * .5f;
            float y = (Math.max(bounds.y(), clip.y()) + Math.min(bounds.maxY(), clip.maxY())) * .5f;
            return covered(index, x, y, ignoredBranch, pose);
        }
        // An offscreen widget behind a modal must remain blocked.
        return covered(index, bounds.centerX(), bounds.centerY(), ignoredBranch, pose)
                || !clip.isEmpty() && covered(index, clip.centerX(), clip.centerY(), ignoredBranch, pose);
    }

    /// Tests clipped geometry without allocating expanded rectangles.
    public boolean inside(HitTestEntry entry, float x, float y, PointerKind kind) {
        return inside(entry, x, y, kind, null);
    }

    /// Tests a frozen widget or part in the presented coordinate space.
    public boolean inside(HitTestEntry entry, float x, float y, PointerKind kind, @Nullable EvaluatedPose pose) {
        if (visuals == null) return staticInside(entry, x, y, kind);
        int index = position(entry.widget(), entry.partId());
        return index >= 0 && inside(index, x, y, kind, pose);
    }

    /// Tests visual clips first, then inverts the full transform chain for the target itself.
    public boolean inside(int index, float x, float y, PointerKind kind, @Nullable EvaluatedPose pose) {
        var entry = entries.get(index);
        @Nullable var geometry = visual(index);
        if (geometry == null) return staticInside(entry, x, y, kind);
        var bounds = entry.worldBounds();
        if (bounds.isEmpty() || !geometry.accepts(x, y, pose)) return false;
        long local = geometry.inverse(x, y, pose);
        float lx = VisualGeometry.x(local), ly = VisualGeometry.y(local);
        if (directContains(entry, lx, ly)) return true;
        if (entry.policy() == HitTestPolicy.MODAL_BARRIER
                || !Float.isFinite(VisualGeometry.x(geometry.visibleCenter(bounds, pose)))) {
            return false;
        }
        return expandedContains(entry, lx, ly)
                || kind == PointerKind.TOUCH && entry.touchSlopEnabled() && slop(bounds, lx, ly);
    }

    /// Static trees need only bounds, optional local HitShape/hitInsets, and the pre-intersected clip.
    private static boolean staticInside(HitTestEntry entry, float x, float y, PointerKind kind) {
        var bounds = entry.worldBounds();
        if (!entry.clipBounds().contains(x, y) || bounds.isEmpty()) return false;
        if (directContains(entry, x, y)) return true;
        if (entry.policy() == HitTestPolicy.MODAL_BARRIER || !bounds.intersects(entry.clipBounds())) {
            return false;
        }
        return expandedContains(entry, x, y)
                || kind == PointerKind.TOUCH && entry.touchSlopEnabled() && slop(bounds, x, y);
    }

    /// Tests unexpanded bounds and optional local {@link HitShape} mask without allocating.
    private static boolean directContains(HitTestEntry entry, float lx, float ly) {
        var bounds = entry.worldBounds();
        if (!bounds.contains(lx, ly)) return false;
        @Nullable var shape = entry.hitShape();
        return shape == null || shape.contains(lx - bounds.x(), ly - bounds.y(), bounds.width(), bounds.height());
    }

    /// Tests device-agnostic outward {@link org.glavo.oruto.base.geometry.Insets} expansion without allocating.
    private static boolean expandedContains(HitTestEntry entry, float lx, float ly) {
        @Nullable var insets = entry.hitInsets();
        if (insets == null || insets.isZero()) return false;
        var b = entry.worldBounds();
        return lx >= b.x() - insets.left() && lx < b.maxX() + insets.right()
                && ly >= b.y() - insets.top() && ly < b.maxY() + insets.bottom();
    }

    /// Expands the target in its own logical space.
    private static boolean slop(Rect bounds, float x, float y) {
        float halfW = Math.max(TOUCH_RADIUS, bounds.width() / 2);
        float halfH = Math.max(TOUCH_RADIUS, bounds.height() / 2);
        float dx = x - bounds.centerX(), dy = y - bounds.centerY();
        return dx >= -halfW && dx < halfW && dy >= -halfH && dy < halfH;
    }

    /// Searches below a prior translucent hit.
    public int hitIndex(float x, float y, PointerKind kind, int beforeExclusive) {
        return hitIndex(x, y, kind, beforeExclusive, null);
    }

    /// Enforces 3-tier hit precedence: direct geometry ({@link HitShape}/bounds) > explicit {@code hitInsets} > touch slop.
    public int hitIndex(float x, float y, PointerKind kind, int beforeExclusive, @Nullable EvaluatedPose pose) {
        int best = -1;
        int bestTier = 3;
        double distance = Double.POSITIVE_INFINITY;
        for (int i = beforeExclusive - 1; i >= 0; i--) {
            var e = entries.get(i);
            if (e.policy() == HitTestPolicy.PASSTHROUGH) continue;
            var b = e.worldBounds();
            if (b.isEmpty()) continue;
            @Nullable var geometry = visual(i);
            float lx;
            float ly;
            if (geometry == null) {
                if (!e.clipBounds().contains(x, y)) continue;
                lx = x;
                ly = y;
            } else {
                if (!geometry.accepts(x, y, pose)) continue;
                long local = geometry.inverse(x, y, pose);
                lx = VisualGeometry.x(local);
                ly = VisualGeometry.y(local);
            }
            if (directContains(e, lx, ly)) {
                if (best >= 0 && e.policy() != HitTestPolicy.MODAL_BARRIER
                        && isAncestorOrOwningWidget(e, entries.get(best))) {
                    continue;
                }
                return i;
            }
            if (e.policy() == HitTestPolicy.MODAL_BARRIER) continue;
            boolean visible = geometry == null
                    ? b.intersects(e.clipBounds())
                    : Float.isFinite(VisualGeometry.x(geometry.visibleCenter(b, pose)));
            if (!visible) continue;
            if (bestTier >= 1 && expandedContains(e, lx, ly)) {
                long center = geometry == null ? VisualGeometry.pair(b.centerX(), b.centerY())
                        : geometry.forward(b.centerX(), b.centerY(), pose);
                if (!covered(i, VisualGeometry.x(center), VisualGeometry.y(center), null, pose)) {
                    float nx = Math.clamp(lx, b.x(), b.maxX());
                    float ny = Math.clamp(ly, b.y(), b.maxY());
                    long nearest = geometry == null ? VisualGeometry.pair(nx, ny)
                            : geometry.forward(nx, ny, pose);
                    double dx = x - VisualGeometry.x(nearest);
                    double dy = y - VisualGeometry.y(nearest);
                    double squared = dx * dx + dy * dy;
                    if (bestTier > 1 || squared < distance) {
                        best = i;
                        bestTier = 1;
                        distance = squared;
                    }
                }
                continue;
            }
            if (bestTier >= 2 && kind == PointerKind.TOUCH && e.touchSlopEnabled() && slop(b, lx, ly)) {
                long center = geometry == null ? VisualGeometry.pair(b.centerX(), b.centerY())
                        : geometry.forward(b.centerX(), b.centerY(), pose);
                float cx = VisualGeometry.x(center), cy = VisualGeometry.y(center);
                if (covered(i, cx, cy, null, pose)) continue;
                double dx = x - cx, dy = y - cy;
                double squared = dx * dx + dy * dy;
                if (bestTier > 2 || squared < distance) {
                    best = i;
                    bestTier = 2;
                    distance = squared;
                }
            }
        }
        return best;
    }

    /// Returns true when candidate is an ancestor widget of target, or the whole widget owning target's part.
    private static boolean isAncestorOrOwningWidget(HitTestEntry candidate, HitTestEntry target) {
        var widget = candidate.widget();
        if (widget == target.widget()) return candidate.partId() == null && target.partId() != null;
        for (@Nullable var p = target.widget().parent(); p != null; p = p.parent()) {
            if (p == widget) return true;
        }
        return false;
    }

    /// Topmost geometric hit, or null outside all interactive regions.
    public @Nullable HitTestEntry hitTest(float x, float y, PointerKind kind) {
        return hitTest(x, y, kind, null);
    }

    /// Topmost visible hit at the supplied composition pose.
    public @Nullable HitTestEntry hitTest(float x, float y, PointerKind kind, @Nullable EvaluatedPose pose) {
        int index = hitIndex(x, y, kind, entries.size(), pose);
        return index < 0 ? null : entries.get(index);
    }

    /// Republishes immutable geometry for paint-only updates.
    public HitTestSnapshot withVersion(long version) {
        return new HitTestSnapshot(this, version);
    }

    /// Shares all geometry with the previous publication.
    private HitTestSnapshot(HitTestSnapshot previous, long version) {
        commitVersion = version;
        surfaceGeneration = previous.surfaceGeneration;
        scrollEpoch = previous.scrollEpoch;
        viewportSize = previous.viewportSize;
        scaleFactor = previous.scaleFactor;
        entries = previous.entries;
        visuals = previous.visuals;
        documentEntries = previous.documentEntries;
        positions = previous.positions;
        barriers = previous.barriers;
        overlays = previous.overlays;
        parts = previous.parts;
    }
}
