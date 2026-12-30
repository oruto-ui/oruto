package org.glavo.oruto.core.spec;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.SafeArea;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative specification for {@link SafeArea}.
@NotNullByDefault
public final class SafeAreaSpec extends AbstractWidgetSpec<SafeAreaSpec> {
    /// Wrapped child specification.
    private final WidgetSpec child;
    /// Enabled safe-area edges.
    private final boolean left, top, right, bottom;
    /// Whether insets are consumed for descendants.
    private final boolean consumeInsets;
    /// Minimum inset padding per edge.
    private final float minLeft, minTop, minRight, minBottom;

    /// Full immutable constructor.
    private SafeAreaSpec(WidgetModifiers modifiers, WidgetSpec child,
                         boolean left, boolean top, boolean right, boolean bottom,
                         boolean consumeInsets, float minLeft, float minTop, float minRight, float minBottom) {
        super(modifiers);
        this.child = Objects.requireNonNull(child, "child");
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
        this.consumeInsets = consumeInsets;
        this.minLeft = minLeft;
        this.minTop = minTop;
        this.minRight = minRight;
        this.minBottom = minBottom;
    }

    /// Creates a safe-area wrapper protecting all four edges.
    public static SafeAreaSpec of(WidgetSpec child) {
        return new SafeAreaSpec(WidgetModifiers.EMPTY, child, true, true, true, true, true, 0, 0, 0, 0);
    }

    @Override
    protected SafeAreaSpec withModifiers(WidgetModifiers next) {
        return new SafeAreaSpec(next, child, left, top, right, bottom, consumeInsets, minLeft, minTop, minRight, minBottom);
    }

    /// Selects which edges apply safe-area insets.
    public SafeAreaSpec edges(boolean left, boolean top, boolean right, boolean bottom) {
        return new SafeAreaSpec(modifiers, child, left, top, right, bottom, consumeInsets, minLeft, minTop, minRight, minBottom);
    }

    /// Controls whether applied insets are consumed for descendants.
    public SafeAreaSpec consumeInsets(boolean enabled) {
        return new SafeAreaSpec(modifiers, child, left, top, right, bottom, enabled, minLeft, minTop, minRight, minBottom);
    }

    /// Sets uniform minimum padding on all edges.
    public SafeAreaSpec minimum(float all) {
        return minimum(all, all, all, all);
    }

    /// Sets minimum padding per edge.
    public SafeAreaSpec minimum(float left, float top, float right, float bottom) {
        return new SafeAreaSpec(modifiers, child, this.left, this.top, this.right, this.bottom,
                consumeInsets, left, top, right, bottom);
    }

    @Override
    protected Widget createWidget() {
        return SafeArea.of(child.materialize())
                .left(left).top(top).right(right).bottom(bottom)
                .consumeInsets(consumeInsets)
                .minimum(minLeft, minTop, minRight, minBottom);
    }
}
