package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link StackWidget}.
@NotNullByDefault
public final class Stack extends AbstractWidgetSpec<Stack> {
    /// Empty default stack spec singleton.
    public static final Stack EMPTY = new Stack(WidgetModifiers.EMPTY, null, List.of());

    /// Optional child alignment.
    private final @Nullable Alignment alignment;
    /// Ordered immutable child specifications.
    private final @Unmodifiable List<WidgetSpec> children;

    /// Full immutable constructor.
    private Stack(WidgetModifiers modifiers, @Nullable Alignment alignment, @Unmodifiable List<WidgetSpec> children) {
        super(modifiers);
        this.alignment = alignment;
        this.children = children;
    }

    /// Creates an empty stack specification.
    public static Stack create() { return EMPTY; }

    /// Creates a stack specification with {@code children}.
    public static Stack of(WidgetSpec... children) { return EMPTY.children(children); }

    @Override
    protected Stack withModifiers(WidgetModifiers next) {
        return new Stack(next, alignment, children);
    }

    /// Returns a copy with child alignment.
    public Stack alignment(Alignment alignment) {
        return new Stack(modifiers, Objects.requireNonNull(alignment, "alignment"), children);
    }

    /// Returns a copy replacing children in document order.
    public Stack children(WidgetSpec... children) {
        return children(List.of(children));
    }

    /// Returns a copy replacing children from a list snapshot.
    public Stack children(List<? extends WidgetSpec> children) {
        return new Stack(modifiers, alignment, List.copyOf(children));
    }

    @Override
    protected Widget createWidget() {
        var stack = StackWidget.create();
        if (alignment != null) stack.alignment(alignment);
        if (!children.isEmpty()) stack.children(children);
        return stack;
    }
}
