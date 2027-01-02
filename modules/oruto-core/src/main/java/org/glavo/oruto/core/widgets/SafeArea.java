package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative specification for {@link SafeAreaWidget}.
@NotNullByDefault
public final class SafeArea extends AbstractWidgetSpec<SafeArea> {
    /// Wrapped child specification.
    private final WidgetSpec child;
    /// Enabled safe-area edges.
    private final boolean left, top, right, bottom;
    /// Whether insets are consumed for descendants.
    private final boolean consumeInsets;
    /// Whether dynamic software-keyboard IME insets are also applied and consumed.
    private final boolean ime;
    /// Minimum inset padding per edge.
    private final float minLeft, minTop, minRight, minBottom;

    /// Full immutable constructor.
    private SafeArea(WidgetModifiers modifiers, WidgetSpec child,
                         boolean left, boolean top, boolean right, boolean bottom,
                         boolean consumeInsets, boolean ime,
                         float minLeft, float minTop, float minRight, float minBottom) {
        super(modifiers);
        this.child = Objects.requireNonNull(child, "child");
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
        this.consumeInsets = consumeInsets;
        this.ime = ime;
        this.minLeft = minLeft;
        this.minTop = minTop;
        this.minRight = minRight;
        this.minBottom = minBottom;
    }

    /// Creates a safe-area wrapper protecting all four edges.
    public static SafeArea of(WidgetSpec child) {
        return new SafeArea(WidgetModifiers.EMPTY, child, true, true, true, true, true, false, 0, 0, 0, 0);
    }

    @Override
    protected SafeArea withModifiers(WidgetModifiers next) {
        return new SafeArea(next, child, left, top, right, bottom, consumeInsets, ime, minLeft, minTop, minRight, minBottom);
    }

    /// Selects which edges apply safe-area insets.
    public SafeArea edges(boolean left, boolean top, boolean right, boolean bottom) {
        return new SafeArea(modifiers, child, left, top, right, bottom, consumeInsets, ime, minLeft, minTop, minRight, minBottom);
    }

    /// Controls whether applied insets are consumed for descendants.
    public SafeArea consumeInsets(boolean enabled) {
        return new SafeArea(modifiers, child, left, top, right, bottom, enabled, ime, minLeft, minTop, minRight, minBottom);
    }

    /// Controls whether dynamic {@link org.glavo.oruto.core.environment.Environment#IME_INSETS} are also applied
    /// using {@code max(safeInset, imeInset)} and consumed for descendants (default {@code false}).
    public SafeArea ime(boolean enabled) {
        return new SafeArea(modifiers, child, left, top, right, bottom, consumeInsets, enabled, minLeft, minTop, minRight, minBottom);
    }

    /// Sets uniform minimum padding on all edges.
    public SafeArea minimum(float all) {
        return minimum(all, all, all, all);
    }

    /// Sets minimum padding per edge.
    public SafeArea minimum(float left, float top, float right, float bottom) {
        return new SafeArea(modifiers, child, this.left, this.top, this.right, this.bottom,
                consumeInsets, ime, left, top, right, bottom);
    }

    @Override
    protected Widget createWidget() {
        return SafeAreaWidget.of(child.materialize())
                .left(left).top(top).right(right).bottom(bottom)
                .consumeInsets(consumeInsets)
                .ime(ime)
                .minimum(minLeft, minTop, minRight, minBottom);
    }
}
