package org.glavo.oruto.core.spec;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.Alignment;
import org.glavo.oruto.core.widgets.Stack;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link Stack}.
@NotNullByDefault
public final class StackSpec extends AbstractWidgetSpec<StackSpec> {
    /// Empty default stack spec singleton.
    public static final StackSpec EMPTY = new StackSpec(WidgetModifiers.EMPTY, null, List.of());

    /// Optional child alignment.
    private final @Nullable Alignment alignment;
    /// Ordered immutable child specifications.
    private final @Unmodifiable List<WidgetSpec> children;

    /// Full immutable constructor.
    private StackSpec(WidgetModifiers modifiers, @Nullable Alignment alignment, @Unmodifiable List<WidgetSpec> children) {
        super(modifiers);
        this.alignment = alignment;
        this.children = children;
    }

    /// Creates an empty stack specification.
    public static StackSpec create() { return EMPTY; }

    /// Creates a stack specification with {@code children}.
    public static StackSpec of(WidgetSpec... children) { return EMPTY.children(children); }

    @Override
    protected StackSpec withModifiers(WidgetModifiers next) {
        return new StackSpec(next, alignment, children);
    }

    /// Returns a copy with child alignment.
    public StackSpec alignment(Alignment alignment) {
        return new StackSpec(modifiers, Objects.requireNonNull(alignment, "alignment"), children);
    }

    /// Returns a copy replacing children in document order.
    public StackSpec children(WidgetSpec... children) {
        return children(List.of(children));
    }

    /// Returns a copy replacing children from a list snapshot.
    public StackSpec children(List<? extends WidgetSpec> children) {
        return new StackSpec(modifiers, alignment, List.copyOf(children));
    }

    @Override
    protected Widget createWidget() {
        var stack = Stack.create();
        if (alignment != null) stack.alignment(alignment);
        if (!children.isEmpty()) stack.children(children);
        return stack;
    }
}
