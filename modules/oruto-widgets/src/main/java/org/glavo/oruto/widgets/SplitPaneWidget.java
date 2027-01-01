package org.glavo.oruto.widgets;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.*;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.core.style.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.TextDirection;
import java.util.List;
import java.util.Objects;
import java.util.function.*;

/// Proportional panes with keyboard-accessible dividers in logical order.
@NotNullByDefault
public final class SplitPaneWidget extends ContainerWidget {
    /// Pointer target around each one-unit rule.
    private static final float GRAB = 8;
    /// Logical pane order.
    private final @Unmodifiable List<SplitPaneItem> items;
    /// Axis independent of writing mode.
    private final boolean horizontal;
    /// Desired shares, actual extents and initial shares.
    private final float[] weights, sizes, defaults;
    /// Each divider remembers its last expanded position.
    private final float[] saved;
    /// Available length excluding the grab zones.
    private float space;
    /// Direction at the latest layout.
    private boolean reverse;
    /// Optional externally owned two-pane ratio.
    private @Nullable org.glavo.oruto.base.reactive.ReadableFloatSignal controlled;
    /// Receives proposals without taking ownership from the caller.
    private @Nullable Consumer<Float> change;
    /// Optional observer notified with normalized weights whenever an uncontrolled divider moves.
    private @Nullable Consumer<@Unmodifiable List<Float>> onRatiosChange;

    /// Alternates clipped panes and separately focusable separators.
    private SplitPaneWidget(SplitOrientation axis, List<SplitPaneItem> panes) {
        horizontal = Objects.requireNonNull(axis) == SplitOrientation.HORIZONTAL;
        items = List.copyOf(panes);
        int n = items.size();
        if (n < 2) throw new IllegalArgumentException("Expected at least two panes");
        weights = new float[n];
        sizes = new float[n];
        saved = new float[n-1];
        double sum = items.stream().mapToDouble(SplitPaneItem::initialWeight).sum();
        Widget[] nodes = new Widget[2*n-1];
        for (int i = 0; i < n; i++) {
            weights[i] = (float)(items.get(i).initialWeight() / sum);
            nodes[2*i] = BoxWidget.create().clipContent(true).child(items.get(i).content().materialize());
            if (i > 0) nodes[2*i-1] = new Divider(this, i-1);
        }
        defaults = weights.clone();
        children(nodes);
    }

    /// Creates a leading and trailing pane.
    public static SplitPaneWidget horizontal(Widget first, Widget second) {
        return of(SplitOrientation.HORIZONTAL, List.of(SplitPaneItem.of(first), SplitPaneItem.of(second)));
    }

    /// Creates upper and lower panes.
    public static SplitPaneWidget vertical(Widget first, Widget second) {
        return of(SplitOrientation.VERTICAL, List.of(SplitPaneItem.of(first), SplitPaneItem.of(second)));
    }

    /// Creates a split along the specified axis.
    public static SplitPaneWidget of(SplitOrientation axis, List<SplitPaneItem> items) { return new SplitPaneWidget(axis, items); }

    /// Changes the first divider's position.
    public SplitPaneWidget ratio(float value) {
        setRatio(0, value);
        if (!isMounted()) System.arraycopy(weights, 0, defaults, 0, weights.length);
        return this;
    }

    /// Binds the leading pane's share before mount.
    public SplitPaneWidget controlledRatio(ReadableSignal<Float> ratio, Consumer<Float> listener) {
        Objects.requireNonNull(ratio, "ratio");
        return controlledRatio(new org.glavo.oruto.base.reactive.ReadableFloatSignal() {
            @Override public float get() { return ratio.get(); }
            @Override public float peek() { return ratio.peek(); }
        }, listener);
    }

    /// Binds a two-pane split ratio to an unboxed primitive float signal.
    public SplitPaneWidget controlledRatio(org.glavo.oruto.base.reactive.ReadableFloatSignal ratio, Consumer<Float> listener) {
        if (isMounted() || items.size() != 2) throw new IllegalStateException("Bind a two-pane split before mounting");
        controlled = Objects.requireNonNull(ratio);
        change = Objects.requireNonNull(listener);
        return this;
    }

    @Override protected void onMount() {
    super.onMount();
        var ratio = controlled;
        if (ratio == null) return;
        watchLayout(() -> {
            float value = ratio.get();
            if (!Float.isFinite(value)) throw new IllegalArgumentException("Invalid ratio");
            weights[0] = Math.clamp(value, 0, 1);
            weights[1] = 1 - weights[0];
        });
        postWatch(ratio::get, (_, _) -> syncFocusScopes(0), WatchOptions.IMMEDIATE);
    }

    /// Collapsed panes cannot receive keyboard focus.
    private void syncFocusScopes(int divider) {
        for (int j = divider; j <= divider + 1; j++) {
            var box = children().get(2 * j);
            boolean inert = items.get(j).collapsible() && weights[j] == 0;
            if (box.focusScope().inert() != inert) box.focusScope(box.focusScope().withInert(inert));
        }
    }

    /// Cumulative divider positions as fractions of usable space.
    public @Unmodifiable List<Float> ratios() {
        var result = new java.util.ArrayList<Float>();
        for (int i = 0; i < saved.length; i++) result.add(position(i));
        return List.copyOf(result);
    }

    /// Logical end of pane i.
    private float position(int i) {
        float result = 0;
        for (int j = 0; j <= i; j++) result += space > 0 ? sizes[j]/space : weights[j];
        return result;
    }

    /// Computes the legal boundary between adjacent panes.
    private float limit(int i, boolean upper) {
        var a = items.get(i);
        var b = items.get(i+1);
        float start = position(i-1), end = position(i+1);
        if (space <= 0) return upper ? end : start;
        return upper ? Math.min(end - b.minExtent()/space, start + a.maxExtent()/space)
                : Math.max(start + a.minExtent()/space, end - b.maxExtent()/space);
    }

    /// Installs a listener notified with normalized pane weights after uncontrolled divider adjustments.
    public SplitPaneWidget onRatiosChange(Consumer<@Unmodifiable List<Float>> listener) {
        checkMutation();
        onRatiosChange = Objects.requireNonNull(listener, "listener");
        return this;
    }

    /// Adjusts only the panes on either side of the indexed divider.
    public void setRatio(int dividerIndex, float fraction) {
        checkMutation();
        int i = Objects.checkIndex(dividerIndex, saved.length);
        if (!Float.isFinite(fraction)) throw new IllegalArgumentException("Invalid ratio");
        float start = position(i-1), end = position(i+1);
        float lo = limit(i, false), hi = limit(i, true);
        if (fraction <= start && items.get(i).collapsible()) fraction = start;
        else if (fraction >= end && items.get(i+1).collapsible()) fraction = end;
        else fraction = lo <= hi ? Math.clamp(fraction, lo, hi) : position(i);
        if (change != null) { change.accept(fraction); return; }
        if (space > 0) for (int j = 0; j < weights.length; j++) weights[j] = sizes[j]/space;
        weights[i] = Math.max(0, fraction - start);
        weights[i+1] = Math.max(0, end - fraction);
        if (space > 0) {
            sizes[i] = weights[i]*space;
            sizes[i+1] = weights[i+1]*space;
        }
        if (isMounted()) {
            syncFocusScopes(i);
            markDirty(DirtyDomain.LAYOUT);
        }
        if (onRatiosChange != null) {
            onRatiosChange.accept(ratios());
        }
    }

    /// Resets the divider or toggles the adjacent collapsible pane.
    private void toggle(int i, boolean reset) {
        float initial = 0;
        for (int j = 0; j <= i; j++) initial += defaults[j];
        if (items.get(i).collapsible() || items.get(i+1).collapsible()) {
            if (sizes[i] == 0 || sizes[i+1] == 0) setRatio(i, saved[i] > 0 ? saved[i] : initial);
            else {
                saved[i] = position(i);
                setRatio(i, items.get(i).collapsible() ? position(i-1) : position(i+1));
            }
        } else if (reset) setRatio(i, initial);
    }

    /// Solves the monotone sum of clamped weighted sizes. Compresses minimums only if infeasible.
    private void distribute() {
        double minimum = 0, high = space;
        for (int i = 0; i < sizes.length; i++) {
            var item = items.get(i);
            if (weights[i] != 0 || !item.collapsible()) minimum += item.minExtent();
            if (weights[i] > 0) high = Math.max(high, space / (double) weights[i]);
        }
        double low = 0;
        for (int pass = 0; pass < 48; pass++) {
            double unit = (low + high) * .5, sum = 0;
            for (int i = 0; i < sizes.length; i++) {
                var item = items.get(i);
                sizes[i] = weights[i] == 0 && item.collapsible() ? 0
                        : minimum > space ? (float)(space * (double)item.minExtent() / minimum)
                        : (float)Math.clamp(unit * weights[i], item.minExtent(), item.maxExtent());
                sum += sizes[i];
            }
            if (Math.abs(sum - space) < .0001 || minimum > space) break;
            if (sum < space) low = unit;
            else high = unit;
        }
    }

    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        reverse = horizontal && environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        float w = limits.maxWidth(), h = limits.maxHeight();
        float length = horizontal ? w : h;
        if (!Float.isFinite(length)) {
            length = GRAB * saved.length;
            var kind = horizontal != cx.writingMode().isVertical() ? IntrinsicKind.MAX_INLINE : IntrinsicKind.MAX_BLOCK;
            for (int i = 0; i < items.size(); i++) {
                float extent = cx.intrinsic(children().get(2*i), kind, horizontal ? h : w);
                length += Math.clamp(extent, items.get(i).minExtent(), items.get(i).maxExtent());
            }
            length = Math.max(length, horizontal ? limits.minWidth() : limits.minHeight());
            if (horizontal) w = length; else h = length;
        }
        float grab = Math.min(GRAB, length / saved.length);
        space = Math.max(0, length - grab * saved.length);
        distribute();
        boolean freeCross = !Float.isFinite(horizontal ? h : w);
        if (freeCross) {
            float cross = horizontal ? limits.minHeight() : limits.minWidth();
            for (int i = 0; i < sizes.length; i++) {
                float extent = sizes[i];
                var metrics = cx.layout(children().get(2*i), horizontal
                        ? new BoxConstraints(extent, extent, 0, h)
                        : new BoxConstraints(0, w, extent, extent));
                cross = Math.max(cross, horizontal ? metrics.height() : metrics.width());
            }
            if (horizontal) h = cross; else w = cross;
        }
        float cursor = 0;
        for (int i = 0; i < children().size(); i++) {
            float extent = (i & 1) == 0 ? sizes[i/2] : grab;
            var child = children().get(i);
            if (!freeCross || (i & 1) != 0) cx.layout(child, BoxConstraints.tightFor(horizontal ? extent : w, horizontal ? h : extent));
            cx.place(child, horizontal ? reverse ? length - cursor - extent : cursor : 0, horizontal ? 0 : cursor);
            cursor += extent;
        }
        return LayoutMetrics.of(w, h);
    }

    /// Divider interaction state is independent for every grab zone.
    @NotNullByDefault
    private static final class Divider extends ThemedControl<Divider>
            implements org.glavo.oruto.core.focus.FocusEditable {
        @Override public boolean supportsEditMode(@Nullable PartId id) {
            return !SkinDrawing.isEffectivelyDisabled(pane) && (id == null || id == part);
        }

        @Override public boolean handleEditStep(@Nullable PartId id, int delta) {
            if (!supportsEditMode(id)) return false;
            move(delta * 16f);
            return true;
        }

        @Override public boolean handleEditStep2D(@Nullable PartId id, int dx, int dy) {
            if (!supportsEditMode(id)) return false;
            int delta = pane.horizontal ? dx : dy;
            if (delta == 0) return false;
            move(delta * 16f);
            return true;
        }
        /// Accessible range part.
        final PartId part;
        /// Owning layout.
        final SplitPaneWidget pane;
        /// Logical divider index.
        final int index;
        /// Current drag pointer.
        int pointer = -1;
        /// Grab point and initial ratio.
        float down, initial;
        /// Previous press time for double clicks.
        long last = Long.MIN_VALUE;

        /// Creates the separator with axis-specific cursor.
        Divider(SplitPaneWidget pane, int index) {
            super(new Drag(), new Rule());
            this.pane = pane;
            this.index = index;
            part = PartId.of("Divider " + (index+1));
            style(s -> s.cursor(pane.horizontal ? CursorShape.RESIZE_EW : CursorShape.RESIZE_NS));
            hitInsets(pane.horizontal ? Insets.horizontal(4f) : Insets.vertical(4f));
        }

        @Override public boolean isTabStop(@Nullable PartId id) { return id == part; }

        /// Applies a physical nudge in logical order.
        void move(float dp) {
            if (pane.space > 0) pane.setRatio(index, pane.position(index) + (pane.reverse ? -dp : dp) / pane.space);
        }
    }

    /// All input methods use the same constraint solver.
    @NotNullByDefault
    private static final class Drag implements ControlBehavior<Divider> {
        @Override public void pointer(Divider d, RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            var p = d.pane;
            float x = p.horizontal ? cx.logicalX() : cx.logicalY();
            var input = d.pane.runtime().inputDispatcher();
            if (e.action() == PointerAction.DOWN && e.button() <= 1 && d.pointer < 0) {
                cx.preventDefault();
                d.focusManager().requestFocus(new org.glavo.oruto.core.focus.FocusTarget(d, d.part), false);
                long now = e.timestampNanos();
                if (d.last != Long.MIN_VALUE && now >= d.last && now - d.last <= 400_000_000L && Math.abs(d.down-x) <= 4) {
                    d.last = Long.MIN_VALUE;
                    p.toggle(d.index, true);
                    return;
                }
                d.last = now;
                d.down = x;
                d.initial = p.position(d.index);
                d.pointer = e.pointerId();
                input.setPointerCapture(d.pointer, d, d.part);
                d.markDirty(DirtyDomain.PAINT);
            } else if (e.pointerId() == d.pointer) {
                if (e.action() == PointerAction.MOVE && p.space > 0) {
                    if (Math.abs(x-d.down) > 4) d.last = Long.MIN_VALUE;
                    p.setRatio(d.index, d.initial + (x-d.down) * (p.reverse ? -1 : 1) / p.space);
                } else if (e.action() == PointerAction.UP || e.action() == PointerAction.CANCEL) {
                    int id = d.pointer;
                    d.pointer = -1;
                    input.releasePointerCapture(id);
                    d.markDirty(DirtyDomain.PAINT);
                }
            }
        }

        @Override public void key(Divider d, RoutedEventContext<KeyEvent> cx) {
            var e = cx.event();
            if (e.action() == KeyAction.UP) return;
            float step = (e.modifiersMask() & KeyEvent.SHIFT) == 0 ? 16 : 48;
            var p = d.pane;
            switch (e.physicalKey()) {
                case LEFT, RIGHT -> {
                    if (!p.horizontal) return;
                    d.move(e.physicalKey() == PhysicalKey.LEFT ? -step : step);
                }
                case UP, DOWN -> {
                    if (p.horizontal) return;
                    d.move(e.physicalKey() == PhysicalKey.UP ? -step : step);
                }
                case HOME -> p.setRatio(d.index, 0);
                case END -> p.setRatio(d.index, 1);
                case ENTER -> p.toggle(d.index, false);
                default -> { return; }
            }
            cx.preventDefault();
        }

        @Override public boolean perform(Divider d, @Nullable PartId part, SemanticAction action, @Nullable Object arg) {
            switch (action) {
                case INCREMENT -> d.move(d.pane.reverse ? -16 : 16);
                case DECREMENT -> d.move(d.pane.reverse ? 16 : -16);
                case SET_VALUE -> {
                    if (!(arg instanceof Number n)) return false;
                    d.pane.setRatio(d.index, n.floatValue()/100);
                }
                default -> { return false; }
            }
            return true;
        }
    }

    /// One physical separator inside a wider pointer target.
    @NotNullByDefault
    private static final class Rule implements ControlSkin<Divider> {
        @Override public LayoutMetrics measure(Divider d, LayoutContext cx, BoxConstraints l) {
            return LayoutMetrics.of(l.minWidth(), l.minHeight());
        }

        @Override public @Unmodifiable List<SubPart> subParts(Divider d, Rect b) {
            var p = d.pane;
            int i = d.index;
            double now = p.position(i)*100d;
            return List.of(new SubPart(d.part, b, true, false, SemanticRole.SEPARATOR, d.part.name(),
                    Math.min(now, p.limit(i, false)*100d), Math.max(now, p.limit(i, true)*100d), now));
        }

        @Override public void paint(Divider d, Canvas canvas, Rect b, float scale) {
            int mask = d.partPseudoStateMask(d.part) | d.pseudoStateMask();
            boolean hot = d.pointer >= 0 || (mask & (PseudoState.HOVERED.mask() | PseudoState.FOCUS_VISIBLE.mask())) != 0;
            var palette = d.theme().palette();
            float half = hot ? 1 : .5f;
            var line = d.pane.horizontal ? new Rect(b.centerX()-half, b.y(), 2*half, b.height())
                    : new Rect(b.x(), b.centerY()-half, b.width(), 2*half);
            canvas.fillRect(line, Brush.solid(hot ? palette.accent() : palette.border()));
        }
    }
}
