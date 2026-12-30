package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.dnd.DragDataKey;
import org.glavo.oruto.core.dnd.DragEffect;
import org.glavo.oruto.core.dnd.DragEvent;
import org.glavo.oruto.core.dnd.DragPayload;
import org.glavo.oruto.core.dnd.WidgetDropHandler;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.Theme;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Themed container accepting typed in-app drag payloads with reactive highlight and insertion cues.
@NotNullByDefault
public final class DropZoneWidget<T> extends Component {
    /// Wrapped content subtree.
    private final Widget child;
    /// Fast compatibility matcher checked during ancestor hit walks.
    private final Predicate<DragPayload> matcher;
    /// Extracts the typed value passed to {@link #onDrop(BiConsumer)} when accepted.
    private final Function<DragPayload, @Nullable T> extractor;
    /// Reactive hover state indicating an active accepting drag is over this zone.
    private final BooleanSignal dragOver = Signal.ofBoolean(false);
    /// Active insertion indicator state updated during drag enter/over/leave.
    private final Signal<DropIndicator> activeIndicator = Signal.of(DropIndicator.NONE);
    /// Optional dynamic veto predicate checked on each hover move.
    private @Nullable Predicate<DragEvent> acceptFilter;
    /// Optional custom effect negotiation function.
    private Function<DragEvent, DragEffect> effectResolver = DragEvent::preferredEffect;
    /// Optional insertion indicator resolver evaluated while hovering.
    private Function<DragEvent, DropIndicator> indicatorResolver = event -> DropIndicator.NONE;
    /// Drop handler callback.
    private @Nullable BiConsumer<T, DragEvent> dropListener;
    /// Flow axis controlling BEFORE/AFTER indicator line orientation.
    private FlexDirection axis = FlexDirection.BLOCK;
    /// Border corner radius for the highlight frame.
    private float cornerRadius = 8f;
    /// Whether themed selection fill and accent border appear while hovering.
    private boolean highlightWhileOver = true;

    /// Constructs a drop zone with explicit matcher and typed value extractor.
    private DropZoneWidget(Widget child, Predicate<DragPayload> matcher, Function<DragPayload, @Nullable T> extractor) {
        this.child = Objects.requireNonNull(child, "child");
        this.matcher = Objects.requireNonNull(matcher, "matcher");
        this.extractor = Objects.requireNonNull(extractor, "extractor");
    }

    /// Creates a drop zone accepting drags that contain the given typed key.
    public static <T> DropZoneWidget<T> of(Widget child, DragDataKey<T> key) {
        Objects.requireNonNull(key, "key");
        return new DropZoneWidget<>(child, payload -> payload.contains(key), payload -> payload.get(key));
    }

    /// Creates a drop zone accepting drags matched by an arbitrary payload predicate.
    public static DropZoneWidget<DragPayload> matching(Widget child, Predicate<DragPayload> matcher) {
        return new DropZoneWidget<>(child, matcher, payload -> payload);
    }

    /// Registers a typed callback invoked when a compatible item is dropped onto this zone.
    public DropZoneWidget<T> onDrop(BiConsumer<T, DragEvent> listener) {
        checkMutation();
        dropListener = Objects.requireNonNull(listener, "listener");
        return this;
    }

    /// Adds a positional or source-aware guard that can reject a drag with {@link DragEffect#NONE}.
    public DropZoneWidget<T> accept(Predicate<DragEvent> filter) {
        checkMutation();
        acceptFilter = Objects.requireNonNull(filter, "filter");
        return this;
    }

    /// Overrides how the accepted {@link DragEffect} is chosen for each hover position.
    public DropZoneWidget<T> effectResolver(Function<DragEvent, DragEffect> resolver) {
        checkMutation();
        effectResolver = Objects.requireNonNull(resolver, "resolver");
        return this;
    }

    /// Sets a static insertion indicator shown whenever an accepting drag hovers over this zone.
    public DropZoneWidget<T> indicator(DropIndicator indicator) {
        Objects.requireNonNull(indicator, "indicator");
        return indicatorResolver(event -> indicator);
    }

    /// Computes a dynamic insertion indicator from the current pointer position and target bounds.
    public DropZoneWidget<T> indicatorResolver(Function<DragEvent, DropIndicator> resolver) {
        checkMutation();
        indicatorResolver = Objects.requireNonNull(resolver, "resolver");
        return this;
    }

    /// Sets the axis used to orient {@link DropIndicator#BEFORE} and {@link DropIndicator#AFTER} bars.
    public DropZoneWidget<T> orientation(FlexDirection axis) {
        checkMutation();
        this.axis = Objects.requireNonNull(axis, "axis");
        return this;
    }

    /// Sets the highlight frame corner radius in logical units.
    public DropZoneWidget<T> cornerRadius(float radius) {
        checkMutation();
        cornerRadius = Math.max(0f, radius);
        return this;
    }

    /// Enables or disables the automatic themed selection fill and accent border while hovering.
    public DropZoneWidget<T> highlightWhileOver(boolean enabled) {
        checkMutation();
        highlightWhileOver = enabled;
        return this;
    }

    /// Returns whether an accepting drag is currently hovering over this drop zone.
    public ReadableBooleanSignal isDragOver() {
        return dragOver;
    }

    /// Evaluates the negotiated effect for an active drag event.
    private DragEffect negotiate(DragEvent event) {
        if (acceptFilter != null && !acceptFilter.test(event)) return DragEffect.NONE;
        return effectResolver.apply(event);
    }

    /// Clears hover feedback flags.
    private void clearHover() {
        dragOver.set(false);
        activeIndicator.set(DropIndicator.NONE);
    }

    /// Builds the overlay-capable drop target container wrapping the child widget.
    @Override
    protected Widget build(BuildContext cx) {
        var surface = new IndicatorBox(this, child);
        surface.dropTarget(new WidgetDropHandler() {
            @Override
            public boolean canAccept(DragPayload payload) {
                return matcher.test(payload);
            }

            @Override
            public DragEffect onDragEnter(DragEvent event) {
                return onDragOver(event);
            }

            @Override
            public DragEffect onDragOver(DragEvent event) {
                DragEffect effect = negotiate(event);
                boolean accepted = effect != DragEffect.NONE;
                DropIndicator nextIndicator = accepted ? indicatorResolver.apply(event) : DropIndicator.NONE;
                boolean changed = dragOver.peek() != accepted || activeIndicator.peek() != nextIndicator;
                if (dragOver.peek() != accepted) dragOver.set(accepted);
                if (activeIndicator.peek() != nextIndicator) activeIndicator.set(nextIndicator);
                if (changed) surface.markDirty(DirtyDomain.PAINT);
                return effect;
            }

            @Override
            public void onDragLeave(DragPayload payload, Widget source) {
                clearHover();
                surface.markDirty(DirtyDomain.PAINT);
            }

            @Override
            public DragEffect onDrop(DragEvent event) {
                DragEffect effect = negotiate(event);
                clearHover();
                surface.markDirty(DirtyDomain.PAINT);
                if (effect == DragEffect.NONE) return DragEffect.NONE;
                @Nullable T value = extractor.apply(event.payload());
                if (value == null) return DragEffect.NONE;
                if (dropListener != null) dropListener.accept(value, event);
                return effect;
            }
        });
        surface.style(s -> s.rounded(cornerRadius));
        return surface;
    }

    /// Retains the zone child and paints non-layout-shifting drop borders and insertion lines above it.
    @NotNullByDefault
    private static final class IndicatorBox extends ContainerWidget implements OverlayPainter {
        /// Owning drop zone configuration and reactive hover state.
        private final DropZoneWidget<?> owner;
        /// Child box placed at full target bounds, carrying the reactive hover fill.
        private final BoxWidget inner;

        /// Wraps the zone child in a container that paints highlight borders and insertion cues in overlay order.
        IndicatorBox(DropZoneWidget<?> owner, Widget child) {
            this.owner = owner;
            inner = BoxWidget.create().child(new ContentSlotWidget(child));
            inner.style(s -> {
                s.rounded(owner.cornerRadius);
                if (owner.highlightWhileOver) {
                    s.bind(StyleKey.BACKGROUND, () -> {
                        if (!owner.dragOver.get()) return Brush.solid(Color.TRANSPARENT);
                        var accent = Theme.from(inner.environment()).palette().accent();
                        return Brush.solid(Color.of(accent.space(), accent.c0(), accent.c1(), accent.c2(), 0.10f));
                    });
                }
            });
            children(inner);
        }

        /// Tracks hover and indicator state for overlay repainting.
        @Override
        protected void onMount() {
            super.onMount();
            watchPaint(() -> {
                owner.dragOver.get();
                owner.activeIndicator.get();
            });
        }

        /// Ensures hover feedback resets safely if this zone unmounts mid-drag.
        @Override
        protected void onUnmount() {
            if (!runtime().isClosed()
                    && (owner.dragOver.peek() || owner.activeIndicator.peek() != DropIndicator.NONE)) {
                runtime().scheduleAfterCommit(owner::clearHover);
            }
            super.onUnmount();
        }

        /// Mirrors the inner box sizing directly.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
            if (children().isEmpty()) {
                return LayoutMetrics.of(constraints.minWidth(), constraints.minHeight());
            }
            var m = cx.layout(children().getFirst(), constraints, cx.parentUsesBaseline());
            cx.place(children().getFirst(), 0, 0);
            return m;
        }

        /// Delegates natural extents to the wrapped content box.
        @Override
        public float computeIntrinsic(org.glavo.oruto.core.layout.IntrinsicContext cx,
                                      org.glavo.oruto.core.layout.IntrinsicKind kind, float crossExtent) {
            return children().isEmpty() ? 0f : cx.intrinsic(children().getFirst());
        }

        /// Paints drop highlight border and BEFORE/AFTER/INSIDE insertion indicators cleanly without shifting layout.
        @Override
        public void paintOverlay(Canvas canvas, Rect bounds) {
            if (!owner.dragOver.peek() || bounds.isEmpty()) return;
            var accent = Theme.from(environment()).palette().accent();
            var indicator = owner.activeIndicator.peek();
            if (owner.highlightWhileOver || indicator == DropIndicator.INSIDE) {
                float bw = indicator == DropIndicator.INSIDE ? 2.5f : 1.5f;
                var outline = bounds.inset(bw * 0.5f, bw * 0.5f);
                if (!outline.isEmpty()) {
                    canvas.strokeRoundedRect(
                            RoundedRect.of(outline, CornerRadii.all(Math.max(0f, owner.cornerRadius - bw * 0.5f))),
                            bw, Brush.solid(accent));
                }
            }
            if (indicator == DropIndicator.BEFORE || indicator == DropIndicator.AFTER) {
                var brush = Brush.solid(accent);
                float thickness = 2.5f;
                boolean inline = owner.axis == FlexDirection.INLINE;
                boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
                if (inline) {
                    boolean startEdge = (indicator == DropIndicator.BEFORE) != rtl;
                    float x = startEdge ? bounds.x() + 1f : bounds.x() + bounds.width() - thickness - 1f;
                    canvas.fillRoundedRect(RoundedRect.of(x, bounds.y() + 2f, thickness,
                            Math.max(0f, bounds.height() - 4f), thickness * 0.5f), brush);
                    canvas.fillCircle(x + thickness * 0.5f, bounds.y() + 3f, 3.5f, brush);
                } else {
                    float y = indicator == DropIndicator.BEFORE
                            ? bounds.y() + 1f
                            : bounds.y() + bounds.height() - thickness - 1f;
                    canvas.fillRoundedRect(RoundedRect.of(bounds.x() + 2f, y,
                            Math.max(0f, bounds.width() - 4f), thickness, thickness * 0.5f), brush);
                    canvas.fillCircle(bounds.x() + 3f, y + thickness * 0.5f, 3.5f, brush);
                }
            }
        }
    }
}
