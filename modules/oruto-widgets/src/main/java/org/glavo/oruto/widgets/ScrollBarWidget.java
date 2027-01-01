package org.glavo.oruto.widgets;

import org.glavo.oruto.core.animation.TransactionPolicy;
import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.core.style.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.text.*;
import org.glavo.oruto.theme.*;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;

/// Controlled physical scrollbar. Track clicks page by 90 percent of the viewport.
@NotNullByDefault
public final class ScrollBarWidget extends ThemedControl<ScrollBarWidget> {
    /// Physical axis.
    private final boolean vertical;
    /// Controlled dimensions and position in the same logical units.
    private final ReadableDoubleSignal content, viewport, offset;
    /// Receiver of clamped offset requests.
    private final DoubleConsumer change;
    /// Captured thumb pointer, or -1.
    private int pointer = -1;
    /// Distance from the leading thumb edge.
    private double grab;

    /// Binds live primitive range data.
    private ScrollBarWidget(ScrollAxis axis, ReadableDoubleSignal content, ReadableDoubleSignal viewport,
                      ReadableDoubleSignal offset, DoubleConsumer change) {
        super(new Behavior(), new Skin());
        transactionPolicy(TransactionPolicy.IGNORE_IMPLICIT);
        vertical = axis == ScrollAxis.VERTICAL;
        this.content = Objects.requireNonNull(content, "content");
        this.viewport = Objects.requireNonNull(viewport, "viewport");
        this.offset = Objects.requireNonNull(offset, "offset");
        this.change = Objects.requireNonNull(change, "change");
    }

    /// Adapts a boxed double signal to primitive reads.
    private static ReadableDoubleSignal unbox(ReadableSignal<Double> signal) {
        Objects.requireNonNull(signal, "signal");
        return new ReadableDoubleSignal() {
            @Override public double get() { return signal.get(); }
            @Override public double peek() { return signal.peek(); }
        };
    }

    /// Creates a vertical track with reactive primitive extents.
    public static ScrollBarWidget vertical(ReadableDoubleSignal content, ReadableDoubleSignal viewport,
                                     ReadableDoubleSignal offset, DoubleConsumer change) {
        return new ScrollBarWidget(ScrollAxis.VERTICAL, content, viewport, offset, change);
    }

    /// Creates a vertical track with fixed extents and a primitive offset signal.
    public static ScrollBarWidget vertical(double content, double viewport, ReadableDoubleSignal offset,
                                     DoubleConsumer change) {
        return vertical(Signal.ofDouble(content), Signal.ofDouble(viewport), offset, change);
    }

    /// Creates a vertical track with reactive extents.
    public static ScrollBarWidget vertical(ReadableSignal<Double> content, ReadableSignal<Double> viewport,
                                     ReadableSignal<Double> offset, Consumer<Double> change) {
        return vertical(unbox(content), unbox(viewport), unbox(offset),
                Objects.requireNonNull(change, "change")::accept);
    }

    /// Creates a vertical track with fixed extents.
    public static ScrollBarWidget vertical(double content, double viewport, ReadableSignal<Double> offset,
                                     Consumer<Double> change) {
        return vertical(Signal.ofDouble(content), Signal.ofDouble(viewport), unbox(offset),
                Objects.requireNonNull(change, "change")::accept);
    }

    /// Creates a horizontal track with reactive primitive extents.
    public static ScrollBarWidget horizontal(ReadableDoubleSignal content, ReadableDoubleSignal viewport,
                                     ReadableDoubleSignal offset, DoubleConsumer change) {
        return new ScrollBarWidget(ScrollAxis.HORIZONTAL, content, viewport, offset, change);
    }

    /// Creates a horizontal track with fixed extents and a primitive offset signal.
    public static ScrollBarWidget horizontal(double content, double viewport, ReadableDoubleSignal offset,
                                     DoubleConsumer change) {
        return horizontal(Signal.ofDouble(content), Signal.ofDouble(viewport), offset, change);
    }

    /// Creates a horizontal track with reactive extents.
    public static ScrollBarWidget horizontal(ReadableSignal<Double> content, ReadableSignal<Double> viewport,
                                     ReadableSignal<Double> offset, Consumer<Double> change) {
        return horizontal(unbox(content), unbox(viewport), unbox(offset),
                Objects.requireNonNull(change, "change")::accept);
    }

    /// Creates a horizontal track with fixed extents.
    public static ScrollBarWidget horizontal(double content, double viewport, ReadableSignal<Double> offset,
                                     Consumer<Double> change) {
        return horizontal(Signal.ofDouble(content), Signal.ofDouble(viewport), unbox(offset),
                Objects.requireNonNull(change, "change")::accept);
    }

    /// Keeps the thumb and accessible range synchronized without relayout.
    @Override protected void onMount() {
        super.onMount();
        watchPaint(content::get);
        watchPaint(viewport::get);
        watchPaint(offset::get);
    }
    @Override public boolean hasDynamicHitGeometry() { return false; }

    /// Forgets a cancelled gesture.
    @Override protected void onUnmount() { pointer = -1; super.onUnmount(); }
    /// Whether scrolling is along the physical vertical axis.
    public boolean isVertical() { return vertical; }

    /// Total scrollable content length.
    public double contentExtent() { return content.peek(); }

    /// Visible length of the scrollable content.
    public double viewportExtent() { return viewport.peek(); }

    /// Current position in content units.
    public double scrollOffset() { return offset.peek(); }

    /// Whether a pointer is dragging the thumb.
    public boolean isDragging() { return pointer >= 0; }

    /// Exposes an adjustable range.
    @Override public SemanticRole semanticRole() { return SemanticRole.SLIDER; }
    /// Start of the scroll range.
    @Override public Double semanticValueMin() { return 0d; }
    /// End of the scroll range.
    @Override public Double semanticValueMax() { return maximum(); }
    /// Current offset.
    @Override public Double semanticValueNow() { return offset.peek(); }
    /// Content beyond the viewport.
    private double maximum() { return Math.max(0, content.peek() - viewport.peek()); }
    /// Extent along the scrolling axis.
    private float span(Rect b) { return vertical ? b.height() : b.width(); }
    /// Thumb covers the full track when there is no overflow.
    private float thumb(float span) {
        if (maximum() == 0) return span;
        return Math.clamp((float) (span * viewport.peek() / content.peek()), Math.min(span, 24), span);
    }
    /// Position along the track.
    private float start(float travel) {
        return maximum() == 0 ? 0 : travel * (float) Math.clamp(offset.peek() / maximum(), 0, 1);
    }
    /// Requests a bounded position.
    private void update(double value) { change.accept(Math.clamp(value, 0, maximum())); }
    /// Advances by tenths of the visible range.
    private void move(int count) { update(offset.peek() + count * viewport.peek() / 10); }

    /// Supports thumb drag and track paging.
    @NotNullByDefault
    private static final class Behavior implements ControlBehavior<ScrollBarWidget> {
        /// Preserves the grab point even outside the track.
        @Override public void pointer(ScrollBarWidget c, RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            var b = c.hitEntry().worldBounds();
            float pos = c.vertical ? cx.localY() : cx.localX();
            float thumb = c.thumb(c.span(b)), travel = c.span(b) - thumb;
            var dispatcher = c.runtime().inputDispatcher();
            if (e.action() == PointerAction.DOWN && e.button() <= 1 && c.pointer < 0 && travel > 0) {
                c.focusManager().requestFocus(new FocusTarget(c), false);
                c.grab = pos - c.start(travel);
                if (c.grab < 0 || c.grab > thumb) c.move(c.grab < 0 ? -9 : 9);
                else {
                    c.pointer = e.pointerId();
                    dispatcher.setPointerCapture(c.pointer, c, null);
                    c.setPseudoState(PseudoState.PRESSED, true);
                }
            } else if (c.pointer == e.pointerId() && e.action() == PointerAction.MOVE && travel > 0) {
                c.update((pos - c.grab) / travel * c.maximum());
            } else if (c.pointer == e.pointerId() && (e.action() == PointerAction.UP || e.action() == PointerAction.CANCEL)) {
                dispatcher.releasePointerCapture(c.pointer);
                c.pointer = -1;
                c.setPseudoState(PseudoState.PRESSED, false);
            } else return;
            cx.preventDefault();
            cx.stopPropagation();
        }
        /// Moves along the physical axis.
        @Override public void key(ScrollBarWidget c, RoutedEventContext<KeyEvent> cx) {
            if (cx.event().action() == KeyAction.UP) return;
            switch (cx.event().physicalKey()) {
                case HOME -> c.update(0);
                case END -> c.update(c.maximum());
                case PAGE_UP -> c.move(-9);
                case PAGE_DOWN -> c.move(9);
                case UP -> c.move(-1);
                case DOWN -> c.move(1);
                case RIGHT -> c.move(1);
                case LEFT -> c.move(-1);
                default -> { return; }
            }
            cx.preventDefault();
        }

        /// Applies accessible adjustment requests.
        @Override public boolean perform(ScrollBarWidget c, @Nullable PartId part, SemanticAction action, @Nullable Object arg) {
            switch (action) {
                case INCREMENT -> c.move(1);
                case DECREMENT -> c.move(-1);
                case SET_VALUE -> {
                    if (!(arg instanceof Number n) || !Double.isFinite(n.doubleValue())) return false;
                    c.update(n.doubleValue());
                }
                default -> { return false; }
            }
            return true;
        }
    }

    /// Overlay scrollbar expanding on pointer interaction.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<ScrollBarWidget> {
        /// Keeps the full hit region independent of the visible thumb thickness.
        @Override public LayoutMetrics measure(ScrollBarWidget c, LayoutContext cx, BoxConstraints limits) {
            float span = c.isVertical() ? limits.maxHeight() : limits.maxWidth();
            if (!Float.isFinite(span)) span = 160;
            var size = limits.constrain(c.isVertical() ? new Size(10, span) : new Size(span, 10));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Matches the physical scroll axis and minimum drag length of the behavior.
        @Override public void paint(ScrollBarWidget c, Canvas canvas, Rect b, float scale) {
            if (b.isEmpty()) return;
            var p = c.theme().palette();
            boolean active = !c.isEffectivelyDisabled() && (c.isDragging() || c.hasPseudoState(PseudoState.HOVERED));
            boolean vertical = c.isVertical();
            float span = vertical ? b.height() : b.width();
            double range = c.contentExtent() - c.viewportExtent();
            float thumb = range <= 0 ? span : Math.clamp((float) (span * c.viewportExtent() / c.contentExtent()),
                    Math.min(span, 24), span);
            float at = range <= 0 ? 0 : (span - thumb) * (float) Math.clamp(c.scrollOffset() / range, 0, 1);
            float width = Math.min(active ? 7 : 4, vertical ? b.width() : b.height());
            if (active) {
                var ink = p.textPrimary();
                canvas.fillRoundedRect(SkinDrawing.rounded(b, 5),
                        Brush.solid(org.glavo.oruto.base.color.Color.of(ink.space(), ink.c0(), ink.c1(), ink.c2(), .08f)));
            }
            var pill = vertical ? new Rect(b.centerX() - width / 2, b.y() + at, width, thumb)
                    : new Rect(b.x() + at, b.centerY() - width / 2, thumb, width);
            var color = c.isEffectivelyDisabled() ? p.textDisabled() : c.isDragging() ? p.textPrimary()
                    : active ? p.textSecondary() : p.borderStrong();
            canvas.fillRoundedRect(SkinDrawing.rounded(pill, width / 2), Brush.solid(color));
            DefaultSkinDrawing.focus(c, canvas, b, b, 5, null);
        }
    }
}
