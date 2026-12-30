package org.glavo.oruto.core.scene;

import org.glavo.oruto.scene.composition.*;
import org.glavo.oruto.scene.tree.TransformNode;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.RedactionReason;
import org.glavo.oruto.core.environment.RedactionReasons;
import org.jetbrains.annotations.Unmodifiable;
import org.jetbrains.annotations.UnmodifiableView;
import org.glavo.oruto.core.widgets.MeshGradientWidget;
import org.glavo.oruto.core.widgets.RichTextWidget;
import org.glavo.oruto.scene.MeshGradient;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.text.DecorationSegment;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.internal.CoreInternalAccess;
import org.glavo.oruto.core.internal.FlipLayoutTracker;
import org.glavo.oruto.core.internal.PaintOrder;
import org.glavo.oruto.core.internal.TransitionCoordinator;
import org.glavo.oruto.core.internal.TransitionCoordinator.Arrival;
import org.glavo.oruto.core.internal.ProjectedComposition;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.core.control.CompositionSubLayer;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ImageFit;
import org.glavo.oruto.core.widgets.ImageWidget;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.LayerSpec;
import org.glavo.oruto.scene.NinePatch;
import org.glavo.oruto.scene.RasterCachePolicy;
import org.glavo.oruto.scene.RectClip;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.scene.SolidBrush;
import org.glavo.oruto.scene.tree.ClipNode;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.LayerNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.scene.tree.SceneNode;
import org.glavo.oruto.scene.tree.ScrollNode;
import org.glavo.oruto.text.TextLayoutResult;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.core.style.StyleKey.*;

/// Single-writer projection from snapped layout to immutable scenes. Only the resulting scene
/// crosses the render-thread boundary. Cached fragments expire with their widget mounts.
@NotNullByDefault
public final class SceneProjector {
    /// Overlay fragment extracted from its document parent to flush at the nearest stacking boundary.
    @NotNullByDefault
    private record Elevated(int rank, SceneNode node) {}

    /// Placeholder returned by extracted overlays so their parent omits them from base paint order.
    private static final SceneNode EXTRACTED_PLACEHOLDER = new GroupNode(Long.MIN_VALUE, List.of());

    /// Local drawing commands are independent of descendant changes and translations.
    @NotNullByDefault
    private record Entry(SceneNode node, Rect bounds, float scale, @Nullable Consumer<Canvas> paint,
                         DisplayList tape, @Nullable Consumer<Canvas> foregroundPaint,
                         DisplayList foregroundTape, @Unmodifiable List<CompositionTrack> tracks,
                         @Unmodifiable List<SubDrawing> subLayers, @Nullable FlipLayoutTracker flip,
                         @Nullable Arrival arrival, boolean hasTransitions,
                         int extractRank, @Unmodifiable List<Elevated> elevated) {}

    /// Retains each skin-local ID and recording independently of sub-layer order.
    @NotNullByDefault
    private record SubDrawing(long id, long node, Consumer<Canvas> painter, DisplayList tape) {}

    /// Low bits of synthetic sub-layer nodes, unique across controls in this projection cache.
    private long nextSubLayer;

    /// Reused during single-writer projection.
    private final CompositionTrackTable.Builder tracks = new CompositionTrackTable.Builder();
    /// Host timestamp for all newly projected bindings.
    private long nowNanos;

    /// Most recent accepted projection for each live mount.
    private final Map<Widget, Entry> retained = new IdentityHashMap<>();
    /// Only nodes visited during this projection need a pending entry.
    private final List<Pending> staged = new ArrayList<>();

    /// Only transformed mounts need additional hit-test metadata.
    private @Nullable Map<Widget, ProjectedComposition> transforms;
    /// Copy-on-write updates, discarded if projection fails.
    private @Nullable Map<Widget, ProjectedComposition> pendingTransforms;

    /// Adding, removing or baking a visual transform invalidates paint-only hit reuse.
    public boolean transformsChanged() { return pendingTransforms != null; }

    static {
        CoreInternalAccess.registerSceneProjector(SceneProjector::bindTransitions,
                SceneProjector::projectedTransformsInternal, SceneProjector::stageWithOrder);
    }

    /// The exact slots and static matrices used by the candidate scene.
    private @UnmodifiableView Map<Widget, ProjectedComposition> projectedTransformsInternal() {
        @Nullable var result = pendingTransforms != null ? pendingTransforms : transforms;
        return result == null ? Map.of() : Collections.unmodifiableMap(result);
    }

    /// Stages a change only when the hit chain itself changes, independent of track timing.
    private void stageTransform(Widget widget, @Nullable ProjectedComposition transform) {
        @Nullable var prior = transforms == null ? null : transforms.get(widget);
        if (Objects.equals(prior, transform)) return;
        if (pendingTransforms == null) {
            pendingTransforms = transforms == null ? new IdentityHashMap<>() : new IdentityHashMap<>(transforms);
        }
        if (transform == null) pendingTransforms.remove(widget);
        else pendingTransforms.put(widget, transform);
    }

    /// One replacement fragment awaiting publication.
    @NotNullByDefault
    private record Pending(Widget widget, Entry entry) {}
    /// Owner of a failed projection, for error boundary selection.
    private @Nullable Widget failure;

    /// Starts with no retained fragments.
    public SceneProjector() {}

    /// Runtime-owned presence and transfer state, absent in standalone projections.
    private @Nullable TransitionCoordinator transitions;
    /// Number of active arrivals encountered in this pass, including elevated descendants.
    private int transitioning;

    /// Coordinates retained fragments with the runtime's transition publication.
    private SceneProjector bindTransitions(@Nullable TransitionCoordinator transitions) {
        this.transitions = transitions;
        return this;
    }

    /// Layout coordinates of a previously published fragment.
    public Rect lastBounds(Widget widget) { return Objects.requireNonNull(retained.get(widget)).bounds(); }

    /// Outermost moving rectangle of a previously published fragment.
    public @Nullable MotionTransformTrack lastMotion(Widget widget) {
        var entry = Objects.requireNonNull(retained.get(widget));
        if (entry.arrival() != null && entry.arrival().binding().transformTrack() instanceof MotionTransformTrack track) {
            return track;
        }
        if (entry.flip() != null && entry.flip().transform() != null) return entry.flip().transform();
        @Nullable var geometry = transforms == null ? null : transforms.get(widget);
        if (geometry == null) return null;
        if (geometry.inner() != null) geometry = geometry.inner();
        @Nullable var own = geometry.transform() == null ? geometry.style() : geometry.transform();
        if (own != null && own.slot() != 0) {
            for (var track : entry.tracks()) {
                if (track.slotId() == own.slot() && track instanceof MotionTransformTrack motion) return motion;
            }
        }
        return null;
    }

    /// Last accepted node for a live mount, or null before its first publication.
    public @Nullable SceneNode lastNode(Widget widget) {
        @Nullable Entry entry = retained.get(widget);
        return entry == null ? null : entry.node();
    }

    /// Innermost widget responsible for the last failure, until the next projection.
    public @Nullable Widget failedWidget() {
        return failure;
    }

    /// Projects and immediately accepts a standalone scene.
    public Scene project(@Nullable Widget root, long version, Size viewport, float scale, Color background) {
        var result = stage(root, version, viewport, scale, background);
        acceptProjection();
        return result;
    }

    /// Produces a candidate scene without overwriting published cache entries.
    public Scene stage(@Nullable Widget root, long version, Size viewport, float scale, Color background) {
        return stage(root, version, viewport, scale, background, null);
    }

    /// Encodes a non-colliding synthetic scene node ID with a role tag in the high byte.
    private static long taggedId(long id, long role) {
        return (role << 56) | (id & 0x00FF_FFFF_FFFF_FFFFL);
    }

    /// Produces a candidate scene with an optional non-hit-testable top overlay (such as a drag preview).
    public Scene stage(@Nullable Widget root, long version, Size viewport, float scale, Color background,
                       @Nullable Consumer<Canvas> topOverlay) {
        return stage(root, version, viewport, scale, background, topOverlay, System.nanoTime());
    }

    /// Projects all independent motion against one host timestamp.
    public Scene stage(@Nullable Widget root, long version, Size viewport, float scale, Color background,
                       @Nullable Consumer<Canvas> topOverlay, long frameTimeNanos) {
        return stageWithOrder(root, version, viewport, scale, background, topOverlay, null, null, frameTimeNanos, null);
    }

    /// Projection visits and recordings in the latest stage.
    private int lastProjectedNodes, lastRecordedDisplayLists;

    /// Includes visits that reuse a complete fragment.
    public int lastProjectedNodes() { return lastProjectedNodes; }

    /// Includes decorations and overlays.
    public int lastRecordedDisplayLists() { return lastRecordedDisplayLists; }

    /// Counts each new tape once.
    private DisplayList recordList(Consumer<Canvas> drawing) {
        lastRecordedDisplayLists++;
        return DisplayList.record(drawing);
    }

    /// Uses the host's elevated branches when available.
    private Scene stageWithOrder(@Nullable Widget root, long version, Size viewport, float scale, Color background,
                                 @Nullable Consumer<Canvas> topOverlay,
                                 @Nullable SceneNode overlayNode, @Nullable Point overlayOffset,
                                 long frameTimeNanos, @Nullable PaintOrder precomputedOrder) {
        lastProjectedNodes = lastRecordedDisplayLists = 0;
        staged.clear();
        pendingTransforms = null;
        tracks.clear();
        nowNanos = frameTimeNanos;
        transitioning = 0;
        if (transitions != null) {
            transitions.begin(nowNanos, root != null && root.environment().get(Environment.REDUCED_MOTION));
        }
        failure = null;
        try {
            var order = precomputedOrder == null ? new PaintOrder() : precomputedOrder;
            if (precomputedOrder == null && root != null) order.index(root);
            var node = root == null ? new GroupNode(0, List.of()) : visit(root, scale, order, null, null);
            if (transitions != null) node = transitions.overlay(node, tracks);
            if (overlayNode != null && overlayOffset != null) {
                var moved = new TransformNode(Long.MAX_VALUE - 2,
                        Affine.translate(overlayOffset.x(), overlayOffset.y()), overlayNode);
                var translucent = new LayerNode(Long.MAX_VALUE - 3, LayerSpec.opacity(0.88f), moved);
                node = new GroupNode(Long.MAX_VALUE - 4, List.of(node, translucent));
            }
            if (topOverlay != null) {
                var overlayList = recordList(topOverlay);
                if (!overlayList.isEmpty()) {
                    node = new GroupNode(Long.MAX_VALUE - 1, List.of(node,
                            new DisplayListNode(Long.MAX_VALUE, new Point(0, 0), overlayList)));
                }
            }
            return Scene.of(version, viewport, scale, background, node, tracks.build());
        } catch (RuntimeException | Error ex) {
            pendingTransforms = null;
            staged.clear();
            throw ex;
        }
    }

    /// Accepts cached fragments together with their scene.
    public void acceptProjection() {
        if (pendingTransforms != null) {
            transforms = pendingTransforms.isEmpty() ? null : pendingTransforms;
            pendingTransforms = null;
        }
        staged.forEach(pending -> {
            var widget = pending.widget();
            var entry = pending.entry();
            if (retained.put(widget, entry) == null) {
                widget.mountScope().onDispose(() -> {
                    retained.remove(widget);
                    if (transforms != null) {
                        transforms.remove(widget);
                        if (transforms.isEmpty()) transforms = null;
                    }
                });
            }
        });
        staged.clear();
    }

    /// Discards a candidate without touching the last accepted fragments.
    public void rejectProjection() {
        pendingTransforms = null;
        staged.clear();
        failure = null;
    }

    /// Preserves the innermost failing mount while unwinding ancestors.
    private SceneNode visit(Widget widget, float scale, PaintOrder order, @Nullable FlipLayoutTracker.Change change,
                            @Nullable List<Elevated> parentElevated) {
        try {
            return compose(widget, scale, order, change, parentElevated);
        } catch (RuntimeException ex) {
            if (failure == null) failure = widget;
            throw ex;
        }
    }

    /// Combines a widget's local decoration with its spatial descendants in paint order.
    private SceneNode compose(Widget widget, float scale, PaintOrder order, @Nullable FlipLayoutTracker.Change change,
                              @Nullable List<Elevated> parentElevated) {
        lastProjectedNodes++;
        var bounds = PaintOrder.bounds(widget);
        int ownRank = order.ownRank(widget);
        @Nullable Entry prior = retained.get(widget);
        @Nullable var previous = prior == null ? null : prior.flip();
        int before = transitioning;
        @Nullable var arrival = transitions == null ? null : transitions.arrival(widget, bounds, nowNanos,
                prior == null, prior == null ? null : prior.arrival());
        if (arrival != null) transitioning++;
        @Nullable var flip = arrival != null && arrival.shared() ? null
                : FlipLayoutTracker.stage(widget, bounds, nowNanos, previous, change);
        if (prior != null && arrival == null && !prior.hasTransitions()
                && previous == flip && change == null && !widget.subtreePaintDirty()
                && bounds.equals(prior.bounds()) && scale == prior.scale()
                && (prior.extractRank() == 0) == (ownRank == 0 || parentElevated == null)) {
            for (int i = 0; i < prior.tracks().size(); i++) tracks.add(prior.tracks().get(i));
            if (prior.extractRank() > 0 && parentElevated != null) {
                parentElevated.add(new Elevated(prior.extractRank(), prior.node()));
                return EXTRACTED_PLACEHOLDER;
            }
            if (!prior.elevated().isEmpty() && parentElevated != null) {
                parentElevated.addAll(prior.elevated());
            }
            return prior.node();
        }

        int start = tracks.size();
        long id = widget.nodeId();
        boolean ePaper = widget.environment().get(Environment.DISPLAY_MEDIUM) == DisplayMedium.E_PAPER;
        @Nullable Consumer<Canvas> paint = drawing(widget, bounds, scale, ePaper);
        if (widget instanceof UnderlayPainter underlay) {
            var area = new Rect(0, 0, bounds.width(), bounds.height());
            var decoration = paint;
            paint = canvas -> {
                underlay.paintUnderlay(canvas, area);
                if (decoration != null) decoration.accept(canvas);
            };
        }
        DisplayList tape = DisplayList.EMPTY;
        @Nullable Consumer<Canvas> foregroundPaint = null;
        DisplayList foregroundTape = DisplayList.EMPTY;
        if (paint != null) {
            boolean repaint = (widget.dirtyMask() & DirtyDomain.PAINT.mask()) != 0
                    || widget instanceof Control<?, ?> && widget.subtreePaintDirty();
            tape = !repaint && prior != null && paint.equals(prior.paint())
                    ? prior.tape() : recordList(paint);
        }
        if (widget instanceof BoxWidget box && !widget.children().isEmpty()) {
            var shadow = ePaper ? NO_SHADOW : box.presented(SHADOW);
            float bw = box.borderWidth().toLogical(scale);
            var borderColor = box.presented(BORDER_COLOR);
            boolean insetShadow = shadow.inset() && shadow.color().alpha() > 0;
            boolean hasBorder = bw > 0 && borderColor.alpha() > 0;
            if (insetShadow || hasBorder) {
                var area = new Rect(0, 0, bounds.width(), bounds.height());
                var shape = RoundedRect.of(area, box.presented(CORNER_RADII));
                foregroundPaint = new ForegroundDecoration(shape, shadow, bw, borderColor);
                boolean repaint = (widget.dirtyMask() & DirtyDomain.PAINT.mask()) != 0;
                foregroundTape = !repaint && prior != null && foregroundPaint.equals(prior.foregroundPaint())
                        ? prior.foregroundTape() : recordList(foregroundPaint);
            }
        }

        @Nullable List<Elevated> childElevated = order.hasElevated(widget) ? new ArrayList<>() : null;
        SceneNode result;
        if (widget.children().isEmpty() && !widget.isViewportClipBoundary()) {
            result = new DisplayListNode(id, new Point(bounds.x(), bounds.y()), tape);
        } else {
            var children = new ArrayList<SceneNode>(widget.children().size());
            var ordered = order.children(widget);
            if (widget.isViewportClipBoundary()) change = null;
            else if (flip != null) change = flip.childChange(previous, change);
            for (int i = 0; i < ordered.size(); i++) {
                var childNode = visit(ordered.get(i), scale, order, change, childElevated);
                if (childNode != EXTRACTED_PLACEHOLDER) children.add(childNode);
            }
            SceneNode content = new GroupNode(id, children);
            if (widget instanceof ScrollableViewport viewport) {
                content = new ScrollNode(id, bounds, viewport.scrollTranslationX(), viewport.scrollTranslationY(), content);
            } else if (widget.isViewportClipBoundary()) {
                content = new ScrollNode(id, bounds, 0, 0, content);
            } else if (widget instanceof BoxWidget box && box.clipContent()) {
                content = new ClipNode(id, PaintOrder.contentClip(box, bounds, scale), content);
            }
            if (tape.isEmpty() && foregroundTape.isEmpty()) {
                result = content;
            } else {
                var parts = new ArrayList<SceneNode>(3);
                // Decoration is outside the content clip so the outer shadow remains visible.
                if (!tape.isEmpty()) parts.add(new DisplayListNode(taggedId(id, 1), new Point(bounds.x(), bounds.y()), tape));
                parts.add(content);
                if (!foregroundTape.isEmpty()) {
                    parts.add(new DisplayListNode(taggedId(id, 2),
                            new Point(bounds.x(), bounds.y()), foregroundTape));
                }
                result = new GroupNode(id, parts);
            }
        }
        boolean hasOverlayOutput = false;
        if (widget instanceof OverlayPainter painter) {
            var area = new Rect(0, 0, bounds.width(), bounds.height());
            var overlay = recordList(canvas -> painter.paintOverlay(canvas, area));
            if (!overlay.isEmpty()) {
                hasOverlayOutput = true;
                long overlayNodeId = taggedId(id, 3);
                long clipNodeId = taggedId(id, 4);
                var node = new DisplayListNode(overlayNodeId, new Point(bounds.x(), bounds.y()), overlay);
                result = new GroupNode(id, List.of(result, new ClipNode(clipNodeId, new RectClip(bounds), node)));
            }
        }
        boolean reduced = widget.environment().get(Environment.REDUCED_MOTION);
        @Unmodifiable List<SubDrawing> drawings = List.of();
        boolean hasSubLayers = false;
        if (widget instanceof Control<?, ?> control) {
            var layers = control.compositionSubLayers(bounds, scale, nowNanos);
            if (!layers.isEmpty()) {
                hasSubLayers = true;
                var next = new ArrayList<SubDrawing>(layers.size());
                var parts = new ArrayList<SceneNode>(layers.size() + 1);
                parts.add(result);
                for (var layer : layers) {
                    if (findDrawing(next, layer.subLayerId()) != null) {
                        throw new IllegalArgumentException("Duplicate composition sub-layer ID");
                    }
                    var drawing = subDrawing(control, layer, prior, bounds, scale);
                    next.add(drawing);
                    var node = new DisplayListNode(taggedId(drawing.node(), 10),
                            new Point(bounds.x(), bounds.y()), drawing.tape());
                    var geometry = ProjectedComposition.resolve(bounds, layer.binding(), null, reduced);
                    parts.add(decorate(drawing.node(), 11, node, layer.binding(), geometry, reduced));
                }
                drawings = List.copyOf(next);
                result = new GroupNode(taggedId(id, 14), parts);
            }
        }

        @Nullable var opacity = widget.offloadedMotion(OPACITY);
        boolean activeOpacity = !reduced && opacity != null && opacity.isActiveAt(nowNanos);
        float alpha = opacity == null ? widget.presented(OPACITY) : opacity.endpointValue();
        boolean hasOpacityLayer = activeOpacity || alpha != 1f;
        @Nullable var style = ProjectedComposition.styleTrack(widget, bounds, nowNanos);
        @Nullable var binding = widget.projectedComposition(bounds, nowNanos);
        @Nullable var projected = ProjectedComposition.resolve(bounds, binding, style, reduced);
        boolean hasTransformOrClip = projected != null
                || (flip != null && (flip.transform() != null || flip.clip() != null))
                || arrival != null;
        boolean clips = widget.isViewportClipBoundary() || widget instanceof BoxWidget box && box.clipContent();
        RasterCachePolicy cachePolicy = widget.rasterCachePolicy();
        boolean hasRasterCache = cachePolicy != RasterCachePolicy.NONE;
        boolean isBoundary = parentElevated == null || ownRank > 0 || clips || hasOpacityLayer
                || hasTransformOrClip || hasRasterCache;

        // Flush extracted overlays after base borders and OverlayPainter chrome, yet inside this node's layers/transforms.
        int flushedMaxRank = 0;
        @Unmodifiable List<Elevated> propagatedElevated = List.of();
        if (childElevated != null && !childElevated.isEmpty()) {
            childElevated.sort(Comparator.comparingInt(Elevated::rank));
            for (int i = 0; i < childElevated.size(); i++) {
                flushedMaxRank = Math.max(flushedMaxRank, childElevated.get(i).rank());
            }
            if (isBoundary) {
                var elevatedNodes = new ArrayList<SceneNode>(childElevated.size());
                for (int i = 0; i < childElevated.size(); i++) {
                    elevatedNodes.add(childElevated.get(i).node());
                }
                if (widget.isViewportClipBoundary()) {
                    double sx = widget instanceof ScrollableViewport vp ? vp.scrollTranslationX() : 0d;
                    double sy = widget instanceof ScrollableViewport vp ? vp.scrollTranslationY() : 0d;
                    if (tape.isEmpty() && foregroundTape.isEmpty() && !hasOverlayOutput && !hasSubLayers
                            && result instanceof ScrollNode scrollNode
                            && scrollNode.child() instanceof GroupNode group) {
                        var merged = new ArrayList<SceneNode>(group.children().size() + elevatedNodes.size());
                        merged.addAll(group.children());
                        merged.addAll(elevatedNodes);
                        result = new ScrollNode(id, bounds, sx, sy, new GroupNode(id, merged));
                    } else {
                        var elevatedScroll = new ScrollNode(taggedId(id, 25), bounds, sx, sy,
                                new GroupNode(taggedId(id, 26), elevatedNodes));
                        result = new GroupNode(taggedId(id, 27), List.of(result, elevatedScroll));
                    }
                } else if (widget instanceof BoxWidget box && box.clipContent()) {
                    var elevatedClip = new ClipNode(taggedId(id, 25), PaintOrder.contentClip(box, bounds, scale),
                            new GroupNode(taggedId(id, 26), elevatedNodes));
                    result = new GroupNode(taggedId(id, 27), List.of(result, elevatedClip));
                } else {
                    var combined = new ArrayList<SceneNode>(1 + elevatedNodes.size());
                    combined.add(result);
                    combined.addAll(elevatedNodes);
                    result = new GroupNode(taggedId(id, parentElevated == null ? 24 : 27), combined);
                }
            } else {
                propagatedElevated = List.copyOf(childElevated);
            }
        }

        if (activeOpacity) {
            long slot = widget.styleOpacitySlot();
            tracks.add(new MotionOpacityTrack(slot, Objects.requireNonNull(opacity)));
            result = new LayerNode(taggedId(id, 8), LayerSpec.opacity(1).withCachePolicy(cachePolicy), result, slot);
        } else if (alpha != 1f) {
            result = new LayerNode(id, LayerSpec.opacity(alpha).withCachePolicy(cachePolicy), result);
        } else if (hasRasterCache) {
            result = new LayerNode(taggedId(id, 28), LayerSpec.staticCache(), result);
        }
        if (projected != null && projected.style() != null) {
            var matrix = projected.style();
            result = new TransformNode(taggedId(id, 9), matrix.matrix(), result, matrix.slot());
            if (matrix.slot() != 0) tracks.add(Objects.requireNonNull(style));
        }
        if (binding != null) result = decorate(id, 5, result, binding, projected, reduced);
        if (flip != null && (flip.transform() != null || flip.clip() != null)) {
            // The aperture travels with the moving box, outside user and style decorators.
            if (flip.clip() != null) {
                tracks.add(flip.clip());
                result = new ClipNode(taggedId(id, 16), new RectClip(bounds), result, flip.clipSlot());
            }
            if (flip.transform() != null) {
                tracks.add(flip.transform());
                result = new TransformNode(taggedId(id, 15), Affine.IDENTITY, result, flip.transformSlot());
            }
            projected = ProjectedComposition.withLayout(projected, flip);
        }
        if (arrival != null && transitions != null) {
            result = decorateArrival(id, bounds, result, arrival);
            projected = ProjectedComposition.withPresence(projected, arrival.binding(), bounds, arrival.elevated());
            transitions.place(widget, arrival, result);
        }
        int extractRank = 0;
        if (parentElevated != null && !(arrival != null && arrival.elevated()) && ownRank > 0) {
            // Containers wrapping a MODAL_BARRIER (Dialog, Modal, M3Dialog, M3BottomSheet) extract together at rank 3.
            extractRank = (ownRank == 3 || flushedMaxRank == 3) ? 3 : ownRank;
        }
        if (transforms != null || projected != null) stageTransform(widget, projected);
        staged.add(new Pending(widget, new Entry(result, bounds, scale, paint, tape, foregroundPaint, foregroundTape,
                tracks.snapshotFrom(start), drawings, flip, arrival, transitioning != before,
                extractRank, propagatedElevated)));
        if (arrival != null && arrival.elevated()) return new GroupNode(taggedId(id, 21), List.of());
        if (extractRank > 0 && parentElevated != null) {
            parentElevated.add(new Elevated(extractRank, result));
            return EXTRACTED_PLACEHOLDER;
        }
        if (!propagatedElevated.isEmpty() && parentElevated != null) {
            parentElevated.addAll(propagatedElevated);
        }
        return result;
    }

    /// Fades both sides independently within one shared moving coordinate system.
    private SceneNode decorateArrival(long id, Rect bounds, SceneNode result, Arrival arrival) {
        var binding = arrival.binding();
        if (binding.opacityTrack() != null) {
            tracks.add(binding.opacityTrack());
            result = new LayerNode(taggedId(id, 17), LayerSpec.opacity(1), result, binding.opacityTrack().slotId());
        }
        if (arrival.companion() != null) {
            var fade = Objects.requireNonNull(arrival.fadeOut());
            tracks.add(fade);
            var source = new LayerNode(taggedId(id, 18), LayerSpec.opacity(1), arrival.companion(), fade.slotId());
            result = new GroupNode(taggedId(id, 23), List.of(result, source));
        }
        if (binding.clipTrack() != null) {
            tracks.add(binding.clipTrack());
            result = new ClipNode(taggedId(id, 19), new RectClip(bounds), result, binding.clipTrack().slotId());
        }
        if (binding.transformTrack() != null) {
            tracks.add(binding.transformTrack());
            result = new TransformNode(taggedId(id, 20), Affine.IDENTITY, result, binding.transformTrack().slotId());
        }
        return result;
    }

    /// Finds a stable skin-local identity even after reordering.
    private static @Nullable SubDrawing findDrawing(List<SubDrawing> drawings, long id) {
        for (var drawing : drawings) if (drawing.id() == id) return drawing;
        return null;
    }

    /// Painters can read live control state, so a paint invalidation also retires their recordings.
    private SubDrawing subDrawing(Control<?, ?> control, CompositionSubLayer layer, @Nullable Entry prior,
                                  Rect bounds, float scale) {
        @Nullable var old = prior == null ? null : findDrawing(prior.subLayers(), layer.subLayerId());
        if (old != null && prior != null && (control.dirtyMask() & DirtyDomain.PAINT.mask()) == 0
                && prior.scale() == scale && prior.bounds().width() == bounds.width()
                && prior.bounds().height() == bounds.height() && old.painter().equals(layer.painter())) return old;
        return new SubDrawing(layer.subLayerId(), old == null ? ++nextSubLayer : old.node(),
                layer.painter(), recordList(layer.painter()));
    }

    /// Applies explicit visual decorators equally to whole widgets and isolated skin drawings.
    private SceneNode decorate(long id, int role, SceneNode result, CompositionBinding binding,
                               @Nullable ProjectedComposition geometry, boolean reduced) {
        if (geometry != null && geometry.transform() != null) {
            var transform = geometry.transform();
            result = new TransformNode(taggedId(id, role), transform.matrix(), result, transform.slot());
            if (transform.slot() != 0) tracks.add(Objects.requireNonNull(binding.transformTrack()));
        }
        @Nullable var fade = binding.opacityTrack();
        if (fade != null) {
            var node = new LayerNode(taggedId(id, role + 1), LayerSpec.opacity(1), result, fade.slotId());
            if (reduced || fade instanceof MotionOpacityTrack motion && motion.opacity().isConstant()) {
                result = new LayerNode(node.nodeId(), LayerSpec.opacity(node.effectiveOpacity(endpoint(fade))), result);
            } else {
                tracks.add(fade);
                result = node;
            }
        }
        if (geometry != null && geometry.clip() != null) {
            result = new ClipNode(taggedId(id, role + 2), geometry.clip(), result, geometry.clipSlot());
            if (geometry.clipSlot() != 0) tracks.add(Objects.requireNonNull(binding.clipTrack()));
        }
        return result;
    }

    /// Freezes repeating effects at their origin and resolves finite transitions immediately.
    private static EvaluatedPose endpoint(CompositionTrack track) {
        return EvaluatedPose.sampleEndpoints(new CompositionTrackTable.Builder().add(track).build());
    }

    /// Transparent zero-radius shadow substituted on e-paper displays.
    private static final Shadow NO_SHADOW = new Shadow(0f, 0f, 0f, 0f, Color.TRANSPARENT, false);

    /// Resolves the effective redaction reason for a widget, respecting {@link Widget#unredacted(boolean)}.
    static @Nullable RedactionReason effectiveRedaction(Widget widget) {
        if (widget.isUnredacted()) return null;
        RedactionReasons reasons = widget.environment().get(Environment.REDACTION_REASONS);
        if (reasons.contains(RedactionReason.PRIVACY) && widget.isSensitive()) {
            return RedactionReason.PRIVACY;
        }
        if (reasons.contains(RedactionReason.PLACEHOLDER)) {
            return RedactionReason.PLACEHOLDER;
        }
        return null;
    }

    /// Captures drawing inputs in local coordinates, without retaining a widget in the scene.
    private static @Nullable Consumer<Canvas> drawing(Widget widget, Rect bounds, float scale, boolean ePaper) {
        var area = new Rect(0, 0, bounds.width(), bounds.height());
        return switch (widget) {
            case Control<?, ?> control -> new SkinDrawing(control, area, scale);
            case Component component when component.paintsDecoration() ->
                    new Decoration(RoundedRect.of(area, component.presented(CORNER_RADII)), null,
                            ePaper ? NO_SHADOW : component.presented(SHADOW), component.presented(BACKGROUND),
                            null, ImageSampling.LINEAR, null,
                            component.presented(BORDER_WIDTH), component.presented(BORDER_COLOR), true);
            case BoxWidget box -> new Decoration(RoundedRect.of(area, box.resolvedCornerRadii(scale)),
                    ePaper || !box.environment().get(Environment.TRANSPARENCY_ENABLED) ? null : box.opticalGlass(),
                    ePaper ? NO_SHADOW : box.presented(SHADOW),
                    box.presented(BACKGROUND), box.ninePatchBackground(), box.ninePatchSampling(),
                    box.meshGradientBackground(),
                    box.children().isEmpty() ? box.borderWidth().toLogical(scale) : 0f,
                    box.presented(BORDER_COLOR), box.children().isEmpty());
            case MeshGradientWidget mesh -> new MeshDrawing(mesh.gradient(), area);
            case TextWidget text -> new Text(Objects.requireNonNull(text.lastLayoutResult(), "Missing text layout"),
                    text.presented(FOREGROUND), null, null, effectiveRedaction(text));
            case RichTextWidget text -> new Text(Objects.requireNonNull(text.lastLayoutResult()),
                    text.presented(FOREGROUND), text.highlights(), text.spanBoxes(), effectiveRedaction(text));
            case ImageWidget image -> {
                @Nullable var redaction = effectiveRedaction(image);
                if (redaction != null) {
                    yield new RedactedImage(area, redaction);
                }
                yield image.ninePatch() != null
                        ? new NinePatchImage(area, image.ninePatch(), image.sampling())
                        : new Image(area, image.imageId(), image.intrinsicSize(), image.fit(), image.sampling());
            }
            default -> null;
        };
    }

    /// Only recorded primitives cross the publication boundary.
    @NotNullByDefault
    private record SkinDrawing(Control<?, ?> control, Rect area, float scale) implements Consumer<Canvas> {
        /// Records the currently selected skin in control-local coordinates.
        @Override
        public void accept(Canvas canvas) {
            control.paint(canvas, area, scale);
        }
    }

    /// Leaf drawing record for a {@link MeshGradientWidget}.
    @NotNullByDefault
    private record MeshDrawing(MeshGradient gradient, Rect area) implements Consumer<Canvas> {
        /// Tessellates and emits the gradient triangles across {@code area}.
        @Override
        public void accept(Canvas canvas) {
            canvas.drawMeshGradient(gradient, area);
        }
    }

    /// Rounded decoration with a border entirely inside the snapped outer bounds.
    @NotNullByDefault
    private record Decoration(RoundedRect shape, @Nullable org.glavo.oruto.scene.OpticalGlassSpec glass, Shadow shadow,
                              Brush background, @Nullable NinePatch ninePatch, ImageSampling ninePatchSampling,
                              @Nullable MeshGradient meshGradient,
                              float width, Color border, boolean includeForeground)
            implements Consumer<Canvas> {
        /// Keeps inset shadows above the background and outside shadows below it.
        @Override
        public void accept(Canvas canvas) {
            if (shape.bounds().isEmpty()) return;
            if (!shadow.inset() && shadow.color().alpha() > 0) canvas.drawShadow(shape, shadow);
            if (glass != null) canvas.drawOpticalGlass(shape, glass);
            if (!(background instanceof SolidBrush solid) || solid.color().alpha() > 0) {
                canvas.fillRoundedRect(shape, background);
            }
            if (meshGradient != null) {
                if (shape.normalizedRadii().isZero()) {
                    canvas.drawMeshGradient(meshGradient, shape.bounds());
                } else {
                    canvas.withClip(shape, clip -> clip.drawMeshGradient(meshGradient, shape.bounds()));
                }
            }
            if (ninePatch != null) {
                canvas.drawNinePatch(ninePatch, shape.bounds(), ninePatchSampling, 1f);
            }
            if (includeForeground) paintForeground(canvas, shape, shadow, width, border);
        }
    }

    /// 9-patch border-slice image filling the widget area directly.
    @NotNullByDefault
    private record NinePatchImage(Rect area, NinePatch patch, ImageSampling sampling) implements Consumer<Canvas> {
        /// Expands the 9-patch specification across the allocated widget bounds.
        @Override
        public void accept(Canvas canvas) {
            if (area.isEmpty()) return;
            canvas.drawNinePatch(patch, area, sampling, 1f);
        }
    }

    /// Foreground inset shadow and border rendered above clipped box children.
    @NotNullByDefault
    private record ForegroundDecoration(RoundedRect shape, Shadow shadow, float width, Color border)
            implements Consumer<Canvas> {
        /// Records the inset shadow followed by the inner-aligned border.
        @Override
        public void accept(Canvas canvas) {
            if (shape.bounds().isEmpty()) return;
            paintForeground(canvas, shape, shadow, width, border);
        }
    }

    /// Draws inset shadows and borders entirely within the rounded box outline.
    private static void paintForeground(Canvas canvas, RoundedRect shape, Shadow shadow, float width, Color border) {
        if (shadow.inset() && shadow.color().alpha() > 0) canvas.drawShadow(shape, shadow);
        if (width > 0 && border.alpha() > 0) {
            var inner = shape.bounds().inset(width / 2, width / 2);
            if (inner.isEmpty()) {
                canvas.fillRoundedRect(shape, Brush.solid(border));
                return;
            }
            var r = shape.normalizedRadii();
            var radii = new CornerRadii(Math.max(0, r.topLeft() - width / 2),
                    Math.max(0, r.topRight() - width / 2), Math.max(0, r.bottomRight() - width / 2),
                    Math.max(0, r.bottomLeft() - width / 2));
            canvas.strokeRoundedRect(RoundedRect.of(inner, radii), width, Brush.solid(border));
        }
    }

    /// Layout-preserving placeholder rectangle emitted instead of redacted image draws.
    @NotNullByDefault
    private record RedactedImage(Rect area, RedactionReason reason) implements Consumer<Canvas> {
        /// Paints a muted rounded block without referencing the underlying image resource.
        @Override
        public void accept(Canvas canvas) {
            if (area.isEmpty()) return;
            float alpha = reason == RedactionReason.PRIVACY ? 0.38f : 0.22f;
            float radius = Math.min(6f, Math.min(area.width(), area.height()) * 0.25f);
            canvas.fillRoundedRect(RoundedRect.of(area, CornerRadii.all(radius)), Brush.solid(Color.srgb(0.5f, 0.52f, 0.56f, alpha)));
        }
    }

    /// Text layout offsets already include each span's origin.
    @NotNullByDefault
    private record Text(TextLayoutResult layout, Color foreground,
                        java.util.@Nullable @org.jetbrains.annotations.Unmodifiable List<RichTextWidget.Highlight> highlights,
                        java.util.@Nullable @org.jetbrains.annotations.Unmodifiable List<RichTextWidget.SpanBox> spanBoxes,
                        @Nullable RedactionReason redaction) implements Consumer<Canvas> {
        /// Kappa constant for circular quarter-arc cubic Bézier approximation.
        private static final float KAPPA = 0.55228475f;

        /// Emits a sliced border path omitting split interior vertical edges.
        private static void strokeSlicedBox(Canvas canvas, Rect rect, CornerRadii radii,
                                            boolean drawLeft, boolean drawRight, float width, Brush brush) {
            float half = width * 0.5f;
            float l = rect.x() + (drawLeft ? half : 0f);
            float r = rect.x() + rect.width() - (drawRight ? half : 0f);
            float t = rect.y() + half;
            float b = rect.y() + rect.height() - half;
            if (r <= l || b <= t) return;
            float maxR = Math.min(r - l, b - t) * 0.5f;
            float tl = drawLeft ? Math.min(radii.topLeft(), maxR) : 0f;
            float tr = drawRight ? Math.min(radii.topRight(), maxR) : 0f;
            float br = drawRight ? Math.min(radii.bottomRight(), maxR) : 0f;
            float bl = drawLeft ? Math.min(radii.bottomLeft(), maxR) : 0f;
            var path = Path.builder();
            // Top edge + optional right side.
            path.moveTo(l + tl, t);
            path.lineTo(r - tr, t);
            if (drawRight) {
                if (tr > 0f) {
                    float c = tr * KAPPA;
                    path.cubicTo(r - tr + c, t, r, t + tr - c, r, t + tr);
                }
                path.lineTo(r, b - br);
                if (br > 0f) {
                    float c = br * KAPPA;
                    path.cubicTo(r, b - br + c, r - br + c, b, r - br, b);
                }
                path.lineTo(l + bl, b);
            } else {
                path.moveTo(r, b);
                path.lineTo(l + bl, b);
            }
            if (drawLeft) {
                if (bl > 0f) {
                    float c = bl * KAPPA;
                    path.cubicTo(l + bl - c, b, l, b - bl + c, l, b - bl);
                }
                path.lineTo(l, t + tl);
                if (tl > 0f) {
                    float c = tl * KAPPA;
                    path.cubicTo(l, t + tl - c, l + tl - c, t, l + tl, t);
                }
            }
            canvas.strokePath(path.build(), Stroke.width(width), brush);
        }

        /// Samples the live foreground even if the layout itself was reused.
        @Override
        public void accept(Canvas canvas) {
            if (redaction != null) {
                float alpha = redaction == RedactionReason.PRIVACY ? 0.38f : 0.22f;
                var maskBrush = Brush.solid(Color.of(foreground.space(),
                        foreground.c0(), foreground.c1(), foreground.c2(), foreground.alpha() * alpha));
                boolean vertical = layout.writingMode().isVertical();
                for (var line : layout.lines()) {
                    var b = line.bounds();
                    if (b.isEmpty()) continue;
                    float inset = (vertical ? b.width() : b.height()) * 0.15f;
                    var bar = vertical ? b.inset(inset, 0f) : b.inset(0f, inset);
                    if (bar.isEmpty()) continue;
                    float radius = Math.min(4f, Math.min(bar.width(), bar.height()) * 0.5f);
                    canvas.fillRoundedRect(RoundedRect.of(bar, CornerRadii.all(radius)), maskBrush);
                }
                return;
            }
            if (spanBoxes != null) {
                for (var box : spanBoxes) {
                    var b = box.bounds();
                    if (b.isEmpty()) continue;
                    if (box.background() != null) {
                        if (box.cornerRadii().isZero()) canvas.fillRect(b, box.background());
                        else canvas.fillRoundedRect(RoundedRect.of(b, box.cornerRadii()), box.background());
                    }
                    if (box.borderColor() != null && box.borderWidth() > 0f) {
                        var strokeBrush = Brush.solid(box.borderColor());
                        float bw = box.borderWidth();
                        if (box.drawLeftBorder() && box.drawRightBorder()) {
                            float half = bw * 0.5f;
                            var inner = b.inset(half, half);
                            if (!inner.isEmpty()) {
                                canvas.strokeRoundedRect(RoundedRect.of(inner, box.cornerRadii().inset(half)), bw, strokeBrush);
                            }
                        } else {
                            strokeSlicedBox(canvas, b, box.cornerRadii(),
                                    box.drawLeftBorder(), box.drawRightBorder(), bw, strokeBrush);
                        }
                    }
                }
            }
            if (highlights != null) {
                for (var h : highlights) canvas.fillRect(h.bounds(), Brush.solid(h.color()));
            }
            var fallback = Brush.solid(foreground);
            for (var span : layout.positionedGlyphRuns()) {
                var brush = highlights == null ? fallback : Brush.solid(span.color());
                var run = span.glyphRun();
                float skew = run.syntheticObliqueSkew();
                float sx = span.horizontalScale();
                if (skew == 0 && sx == 1) draw(canvas, run, brush);
                else if (run.orientation() == org.glavo.oruto.base.resource.GlyphOrientation.ROTATED_90_CW) {
                    float originX = run.glyphCount() > 0 ? run.xOffset(0) : 0f;
                    canvas.withTransform(new Affine(1, 0, 0, skew, 1, -skew * originX), c -> draw(c, run, brush));
                } else {
                    // Positive Y points down. Keep the baseline fixed and move ascenders right.
                    canvas.withTransform(new Affine(sx, -skew, (1 - sx) * span.x() + skew * span.y(), 0, 1, 0), c -> draw(c, run, brush));
                }
            }
            for (var mark : layout.decorations()) {
                if (mark.width() <= 0 || mark.thickness() <= 0) continue;
                var ink = mark.color() == null ? fallback : Brush.solid(mark.color());
                if (layout.writingMode().isVertical()) {
                    canvas.withTransform(new Affine(0, 1, mark.x(), 1, 0, mark.y()),
                            c -> decorate(c, mark, 0, 0, ink));
                } else decorate(canvas, mark, mark.x(), mark.y(), ink);
            }
        }

        /// Synthetic weight uses the same outline on every renderer.
        private static void draw(Canvas canvas, GlyphRun run, Brush brush) {
            canvas.drawGlyphRun(run, 0, 0, brush);
            if (run.syntheticBold()) {
                float offset = Math.max(.5f, run.fontSize() * .035f);
                boolean rotated = run.orientation() == org.glavo.oruto.base.resource.GlyphOrientation.ROTATED_90_CW;
                canvas.drawGlyphRun(run, rotated ? 0 : offset, rotated ? offset : 0, brush);
            }
        }

        /// Draws each mark around its metric center, limiting the final pattern to the run advance.
        private static void decorate(Canvas canvas, DecorationSegment mark, float x, float y, Brush ink) {
            float t = mark.thickness(), width = mark.width(), top = y - t * .5f;
            switch (mark.style()) {
                case SOLID -> canvas.fillRect(new Rect(x, top, width, t), ink);
                case DOTTED, DASHED -> {
                    boolean dotted = mark.style() == org.glavo.oruto.text.TextDecorationStyle.DOTTED;
                    float length = dotted ? t : 3 * t;
                    float step = Math.max(.5f, length + t);
                    for (float start = 0; start < width; start += step) {
                        float w = Math.min(length, width - start);
                        if (dotted) canvas.fillCircle(x + start + w / 2, y, w / 2, ink);
                        else canvas.fillRect(new Rect(x + start, top, w, t), ink);
                    }
                }
                case WAVY -> {
                    var path = Path.builder();
                    path.moveTo(x, y);
                    float step = Math.max(2, 3 * t), amplitude = 2 * t;
                    for (float start = 0; start < width; start += step) {
                        float end = Math.min(width, start + step);
                        path.quadTo(x + (start + end) / 2, y + amplitude * ((end - start) / step), x + end, y);
                        amplitude = -amplitude;
                    }
                    canvas.strokePath(path.build(), Stroke.width(t), ink);
                }
            }
        }
    }

    /// Centered image fit in a snapped destination.
    @NotNullByDefault
    private record Image(Rect area, ImageResourceId id, Size size, ImageFit fit, ImageSampling sampling)
            implements Consumer<Canvas> {
        /// Computes an optional source crop before recording the image reference.
        @Override
        public void accept(Canvas canvas) {
            if (area.isEmpty() || size.isEmpty()) return;
            float w = size.width(), h = size.height();
            float xScale = area.width() / w, yScale = area.height() / h;
            Rect destination = area;
            @Nullable Rect source = null;
            switch (fit) {
                case FILL -> {}
                case CONTAIN -> {
                    float ratio = Math.min(xScale, yScale);
                    destination = center(area.width(), area.height(), w * ratio, h * ratio);
                }
                case COVER -> {
                    float ratio = Math.max(xScale, yScale);
                    source = center(w, h, area.width() / ratio, area.height() / ratio);
                }
                case NONE -> {
                    float dw = Math.min(w, area.width()), dh = Math.min(h, area.height());
                    destination = center(area.width(), area.height(), dw, dh);
                    source = center(w, h, dw, dh);
                }
            }
            canvas.drawImage(id, destination, source, sampling, 1);
        }

        /// Centers a rectangle in a source or destination box.
        private static Rect center(float w, float h, float width, float height) {
            return new Rect((w - width) / 2, (h - height) / 2, width, height);
        }
    }
}
