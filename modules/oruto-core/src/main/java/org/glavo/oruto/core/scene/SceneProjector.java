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
import org.glavo.oruto.core.widgets.TextMarqueeConfig;
import org.glavo.oruto.core.widgets.TextMarqueeMode;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.text.TextDirection;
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
                         int extractRank, @Unmodifiable List<Elevated> elevated,
                         boolean marqueeActive, @Nullable TextLayoutResult marqueeLayout,
                         @Nullable MotionTransformTrack marqueeTrack) {}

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
        boolean marqueeActive = widget instanceof TextWidget tw
                && tw.isMarqueeActive()
                && SceneProjector.effectiveRedaction(tw) == null;
        @Nullable TextLayoutResult marqueeLayout = marqueeActive
                ? ((TextWidget) widget).marqueeFullLayout() : null;
        if (prior != null && arrival == null && !prior.hasTransitions()
                && previous == flip && change == null && !widget.subtreePaintDirty()
                && bounds.equals(prior.bounds()) && scale == prior.scale()
                && marqueeActive == prior.marqueeActive()
                && (!marqueeActive || marqueeLayout == prior.marqueeLayout())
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
        @Nullable Consumer<Canvas> paint = SceneNodePainters.drawing(widget, bounds, scale, ePaper);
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
        @Nullable MotionTransformTrack activeMarqueeTrack = null;
        if (marqueeActive && marqueeLayout != null) {
            var tw = (TextWidget) widget;
            var cfg = tw.marqueeConfig();
            boolean vertical = marqueeLayout.writingMode().isVertical();
            boolean rtl = !vertical && tw.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float dirX = vertical ? 0f : (rtl ? 1f : -1f);
            float dirY = vertical ? -1f : 0f;
            float naturalInline = tw.marqueeNaturalInline();
            float viewportInline = tw.marqueeViewportInline();
            float baseX = rtl ? -(naturalInline - viewportInline) : 0f;
            float secondOffsetX = cfg.mode() == TextMarqueeMode.CIRCULAR
                    ? -dirX * (naturalInline + cfg.circularGapDp()) : 0f;
            float secondOffsetY = cfg.mode() == TextMarqueeMode.CIRCULAR
                    ? -dirY * (naturalInline + cfg.circularGapDp()) : 0f;
            paint = SceneNodePainters.marqueeText(marqueeLayout, tw.presented(FOREGROUND),
                    baseX, secondOffsetX, secondOffsetY);
            boolean repaint = (widget.dirtyMask() & DirtyDomain.PAINT.mask()) != 0;
            tape = !repaint && prior != null && prior.marqueeActive() && paint.equals(prior.paint())
                    ? prior.tape() : recordList(paint);
            boolean reuseTrack = prior != null && prior.marqueeActive()
                    && prior.marqueeLayout() == marqueeLayout
                    && prior.bounds().equals(bounds)
                    && prior.marqueeTrack() != null;
            activeMarqueeTrack = reuseTrack
                    ? prior.marqueeTrack()
                    : buildMarqueeTrack(tw.marqueeSlotId(), cfg, dirX, dirY,
                            naturalInline, viewportInline, nowNanos);
        } else if (paint != null) {
            boolean repaint = (widget.dirtyMask() & DirtyDomain.PAINT.mask()) != 0
                    || widget instanceof Control<?, ?> && widget.subtreePaintDirty();
            tape = !repaint && prior != null && paint.equals(prior.paint())
                    ? prior.tape() : recordList(paint);
        }
        if (widget instanceof BoxWidget box && !widget.children().isEmpty()) {
            var shadow = ePaper ? SceneNodePainters.NO_SHADOW : box.presented(SHADOW);
            float bw = box.borderWidth().toLogical(scale);
            var borderColor = box.presented(BORDER_COLOR);
            boolean insetShadow = shadow.inset() && shadow.color().alpha() > 0;
            boolean hasBorder = bw > 0 && borderColor.alpha() > 0;
            if (insetShadow || hasBorder) {
                var area = new Rect(0, 0, bounds.width(), bounds.height());
                var shape = RoundedRect.of(area, box.presented(CORNER_RADII));
                foregroundPaint = new SceneNodePainters.ForegroundDecoration(shape, shadow, bw, borderColor);
                boolean repaint = (widget.dirtyMask() & DirtyDomain.PAINT.mask()) != 0;
                foregroundTape = !repaint && prior != null && foregroundPaint.equals(prior.foregroundPaint())
                        ? prior.foregroundTape() : recordList(foregroundPaint);
            }
        }

        @Nullable List<Elevated> childElevated = order.hasElevated(widget) ? new ArrayList<>() : null;
        SceneNode result;
        if (widget.children().isEmpty() && !widget.isViewportClipBoundary()) {
            if (activeMarqueeTrack != null) {
                tracks.add(activeMarqueeTrack);
                var textNode = new DisplayListNode(taggedId(id, 31), new Point(bounds.x(), bounds.y()), tape);
                var moved = new TransformNode(taggedId(id, 29), Affine.IDENTITY, textNode,
                        activeMarqueeTrack.slotId());
                result = new ClipNode(taggedId(id, 30), new RectClip(bounds), moved);
            } else {
                result = new DisplayListNode(id, new Point(bounds.x(), bounds.y()), tape);
            }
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
                extractRank, propagatedElevated, marqueeActive, marqueeLayout, activeMarqueeTrack)));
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

    /// Synthesizes a zero-commit {@link MotionTransformTrack} using {@link ScalarMotion.Keyframes}.
    private static MotionTransformTrack buildMarqueeTrack(long slotId, TextMarqueeConfig config,
                                                          float dirX, float dirY,
                                                          float naturalInline, float viewportInline,
                                                          long nowNanos) {
        double dwellSec = config.dwellDuration().toNanos() * 1e-9;
        var linear = new CompositionCurve.Linear();
        ScalarMotion motion;
        if (config.mode() == TextMarqueeMode.PING_PONG) {
            float distance = Math.max(0f, naturalInline - viewportInline);
            float target = (dirX != 0f ? dirX : dirY) * distance;
            double scrollSec = distance / config.speedDpPerSecond();
            double halfSec = Math.max(1e-6, dwellSec + scrollSec + dwellSec);
            long durationNanos = Math.max(1L, Math.round(halfSec * 1e9));
            List<ScalarMotion.Keyframe> stops;
            if (dwellSec > 0.0) {
                float dwellFrac = (float) Math.clamp(dwellSec / halfSec, 1e-4, 0.499);
                stops = List.of(
                        new ScalarMotion.Keyframe(0f, 0f, linear),
                        new ScalarMotion.Keyframe(dwellFrac, 0f, linear),
                        new ScalarMotion.Keyframe(1f - dwellFrac, target, linear),
                        new ScalarMotion.Keyframe(1f, target, linear));
            } else {
                stops = List.of(
                        new ScalarMotion.Keyframe(0f, 0f, linear),
                        new ScalarMotion.Keyframe(1f, target, linear));
            }
            motion = new ScalarMotion.Keyframes(stops, nowNanos, durationNanos, CompositionRepeat.PING_PONG);
        } else {
            float cycleDistance = naturalInline + config.circularGapDp();
            float target = (dirX != 0f ? dirX : dirY) * cycleDistance;
            double scrollSec = cycleDistance / config.speedDpPerSecond();
            double totalSec = Math.max(1e-6, dwellSec + scrollSec);
            long durationNanos = Math.max(1L, Math.round(totalSec * 1e9));
            List<ScalarMotion.Keyframe> stops;
            if (dwellSec > 0.0) {
                float dwellFrac = (float) Math.clamp(dwellSec / totalSec, 1e-4, 0.999);
                stops = List.of(
                        new ScalarMotion.Keyframe(0f, 0f, linear),
                        new ScalarMotion.Keyframe(dwellFrac, 0f, linear),
                        new ScalarMotion.Keyframe(1f, target, linear));
            } else {
                stops = List.of(
                        new ScalarMotion.Keyframe(0f, 0f, linear),
                        new ScalarMotion.Keyframe(1f, target, linear));
            }
            motion = new ScalarMotion.Keyframes(stops, nowNanos, durationNanos, CompositionRepeat.LOOP);
        }
        return dirX != 0f
                ? MotionTransformTrack.translation(slotId, motion, new ScalarMotion.Constant(0f))
                : MotionTransformTrack.translation(slotId, new ScalarMotion.Constant(0f), motion);
    }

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
}
