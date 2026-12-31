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

/// Immutable declarative specification for {@link WrapWidget}.
@NotNullByDefault
public final class Wrap extends AbstractWidgetSpec<Wrap> {
    /// Empty default wrap spec singleton.
    public static final Wrap EMPTY = new Wrap(WidgetModifiers.EMPTY, null, null, null, null, null, List.of());

    /// Optional flow direction.
    private final @Nullable FlexDirection direction;
    /// Optional main-axis gap between items.
    private final @Nullable Float spacing;
    /// Optional cross-axis gap between runs.
    private final @Nullable Float runSpacing;
    /// Optional main-axis alignment.
    private final @Nullable MainAxisAlignment mainAxisAlignment;
    /// Optional cross-axis alignment.
    private final @Nullable CrossAxisAlignment crossAxisAlignment;
    /// Ordered immutable child specifications.
    private final @Unmodifiable List<WidgetSpec> children;

    /// Full immutable constructor.
    private Wrap(
            WidgetModifiers modifiers,
            @Nullable FlexDirection direction,
            @Nullable Float spacing,
            @Nullable Float runSpacing,
            @Nullable MainAxisAlignment mainAxisAlignment,
            @Nullable CrossAxisAlignment crossAxisAlignment,
            @Unmodifiable List<WidgetSpec> children
    ) {
        super(modifiers);
        this.direction = direction;
        this.spacing = spacing;
        this.runSpacing = runSpacing;
        this.mainAxisAlignment = mainAxisAlignment;
        this.crossAxisAlignment = crossAxisAlignment;
        this.children = children;
    }

    /// Creates an empty wrap specification.
    public static Wrap create() { return EMPTY; }

    /// Creates a wrap specification containing {@code children}.
    public static Wrap of(WidgetSpec... children) { return EMPTY.children(children); }

    @Override
    protected Wrap withModifiers(WidgetModifiers next) {
        return new Wrap(next, direction, spacing, runSpacing, mainAxisAlignment, crossAxisAlignment, children);
    }

    /// Returns a copy with flow direction.
    public Wrap direction(FlexDirection direction) {
        return new Wrap(modifiers, Objects.requireNonNull(direction, "direction"), spacing, runSpacing,
                mainAxisAlignment, crossAxisAlignment, children);
    }

    /// Returns a copy setting both main-axis and cross-axis gaps.
    public Wrap gap(float gap) {
        return new Wrap(modifiers, direction, gap, gap, mainAxisAlignment, crossAxisAlignment, children);
    }

    /// Returns a copy with main-axis item spacing.
    public Wrap spacing(float spacing) {
        return new Wrap(modifiers, direction, spacing, runSpacing, mainAxisAlignment, crossAxisAlignment, children);
    }

    /// Returns a copy with cross-axis run spacing.
    public Wrap runSpacing(float runSpacing) {
        return new Wrap(modifiers, direction, spacing, runSpacing, mainAxisAlignment, crossAxisAlignment, children);
    }

    /// Returns a copy with main-axis alignment.
    public Wrap mainAxisAlignment(MainAxisAlignment alignment) {
        return new Wrap(modifiers, direction, spacing, runSpacing,
                Objects.requireNonNull(alignment, "alignment"), crossAxisAlignment, children);
    }

    /// Returns a copy with cross-axis alignment.
    public Wrap crossAxisAlignment(CrossAxisAlignment alignment) {
        return new Wrap(modifiers, direction, spacing, runSpacing,
                mainAxisAlignment, Objects.requireNonNull(alignment, "alignment"), children);
    }

    /// Returns a copy replacing children in document order.
    public Wrap children(WidgetSpec... children) {
        return children(List.of(children));
    }

    /// Returns a copy replacing children from a list snapshot.
    public Wrap children(List<? extends WidgetSpec> children) {
        return new Wrap(modifiers, direction, spacing, runSpacing, mainAxisAlignment, crossAxisAlignment,
                List.copyOf(children));
    }

    @Override
    protected Widget createWidget() {
        var wrap = WrapWidget.create();
        if (direction != null) wrap.direction(direction);
        if (spacing != null) wrap.mainAxisGap(spacing);
        if (runSpacing != null) wrap.crossAxisGap(runSpacing);
        if (mainAxisAlignment != null) wrap.mainAxisAlignment(mainAxisAlignment);
        if (crossAxisAlignment != null) wrap.crossAxisAlignment(crossAxisAlignment);
        if (!children.isEmpty()) wrap.children(children);
        return wrap;
    }
}
