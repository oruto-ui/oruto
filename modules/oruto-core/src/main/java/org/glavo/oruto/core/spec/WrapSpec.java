package org.glavo.oruto.core.spec;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.MainAxisAlignment;
import org.glavo.oruto.core.widgets.Wrap;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link Wrap}.
@NotNullByDefault
public final class WrapSpec extends AbstractWidgetSpec<WrapSpec> {
    /// Empty default wrap spec singleton.
    public static final WrapSpec EMPTY = new WrapSpec(WidgetModifiers.EMPTY, null, null, null, null, null, List.of());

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
    private WrapSpec(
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
    public static WrapSpec create() { return EMPTY; }

    /// Creates a wrap specification containing {@code children}.
    public static WrapSpec of(WidgetSpec... children) { return EMPTY.children(children); }

    @Override
    protected WrapSpec withModifiers(WidgetModifiers next) {
        return new WrapSpec(next, direction, spacing, runSpacing, mainAxisAlignment, crossAxisAlignment, children);
    }

    /// Returns a copy with flow direction.
    public WrapSpec direction(FlexDirection direction) {
        return new WrapSpec(modifiers, Objects.requireNonNull(direction, "direction"), spacing, runSpacing,
                mainAxisAlignment, crossAxisAlignment, children);
    }

    /// Returns a copy with main-axis item spacing.
    public WrapSpec spacing(float spacing) {
        return new WrapSpec(modifiers, direction, spacing, runSpacing, mainAxisAlignment, crossAxisAlignment, children);
    }

    /// Returns a copy with cross-axis run spacing.
    public WrapSpec runSpacing(float runSpacing) {
        return new WrapSpec(modifiers, direction, spacing, runSpacing, mainAxisAlignment, crossAxisAlignment, children);
    }

    /// Returns a copy with main-axis alignment.
    public WrapSpec mainAxisAlignment(MainAxisAlignment alignment) {
        return new WrapSpec(modifiers, direction, spacing, runSpacing,
                Objects.requireNonNull(alignment, "alignment"), crossAxisAlignment, children);
    }

    /// Returns a copy with cross-axis alignment.
    public WrapSpec crossAxisAlignment(CrossAxisAlignment alignment) {
        return new WrapSpec(modifiers, direction, spacing, runSpacing,
                mainAxisAlignment, Objects.requireNonNull(alignment, "alignment"), children);
    }

    /// Returns a copy replacing children in document order.
    public WrapSpec children(WidgetSpec... children) {
        return children(List.of(children));
    }

    /// Returns a copy replacing children from a list snapshot.
    public WrapSpec children(List<? extends WidgetSpec> children) {
        return new WrapSpec(modifiers, direction, spacing, runSpacing, mainAxisAlignment, crossAxisAlignment,
                List.copyOf(children));
    }

    @Override
    protected Widget createWidget() {
        var wrap = Wrap.create();
        if (direction != null) wrap.direction(direction);
        if (spacing != null) wrap.mainAxisGap(spacing);
        if (runSpacing != null) wrap.crossAxisGap(runSpacing);
        if (mainAxisAlignment != null) wrap.mainAxisAlignment(mainAxisAlignment);
        if (crossAxisAlignment != null) wrap.crossAxisAlignment(crossAxisAlignment);
        if (!children.isEmpty()) wrap.children(children);
        return wrap;
    }
}
