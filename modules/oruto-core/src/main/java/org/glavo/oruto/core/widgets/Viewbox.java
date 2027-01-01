package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link ViewboxWidget}.
@NotNullByDefault
public final class Viewbox extends AbstractWidgetSpec<Viewbox> {
    /// Wrapped child specification.
    private final @Nullable WidgetSpec child;
    /// Scaling strategy.
    private final ViewboxStretch stretch;
    /// Scaling direction constraint.
    private final ViewboxStretchDirection stretchDirection;
    /// Child alignment within the outer bounds.
    private final Alignment alignment;
    /// Optional explicit overflow clip override.
    private final @Nullable Boolean clipContent;

    /// Constructs a viewbox spec snapshot.
    private Viewbox(WidgetModifiers modifiers, @Nullable WidgetSpec child, ViewboxStretch stretch,
                    ViewboxStretchDirection stretchDirection, Alignment alignment, @Nullable Boolean clipContent) {
        super(modifiers);
        this.child = child;
        this.stretch = stretch;
        this.stretchDirection = stretchDirection;
        this.alignment = alignment;
        this.clipContent = clipContent;
    }

    /// Creates a viewbox wrapping {@code child} with default {@link ViewboxStretch#UNIFORM} scaling.
    public static Viewbox of(WidgetSpec child) {
        return new Viewbox(WidgetModifiers.EMPTY, Objects.requireNonNull(child, "child"),
                ViewboxStretch.UNIFORM, ViewboxStretchDirection.BOTH, Alignment.CENTER, null);
    }

    /// Returns a copy using {@code stretch}.
    public Viewbox stretch(ViewboxStretch stretch) {
        return new Viewbox(modifiers, child, Objects.requireNonNull(stretch, "stretch"),
                stretchDirection, alignment, clipContent);
    }

    /// Returns a copy using {@code direction}.
    public Viewbox stretchDirection(ViewboxStretchDirection direction) {
        return new Viewbox(modifiers, child, stretch,
                Objects.requireNonNull(direction, "direction"), alignment, clipContent);
    }

    /// Returns a copy aligning scaled content with {@code alignment}.
    public Viewbox alignment(Alignment alignment) {
        return new Viewbox(modifiers, child, stretch, stretchDirection,
                Objects.requireNonNull(alignment, "alignment"), clipContent);
    }

    /// Returns a copy explicitly enabling or disabling overflow clipping.
    public Viewbox clipContent(boolean clipContent) {
        return new Viewbox(modifiers, child, stretch, stretchDirection, alignment, clipContent);
    }

    @Override
    protected Viewbox withModifiers(WidgetModifiers next) {
        return new Viewbox(next, child, stretch, stretchDirection, alignment, clipContent);
    }

    @Override
    protected Widget createWidget() {
        var widget = ViewboxWidget.create()
                .stretch(stretch)
                .stretchDirection(stretchDirection)
                .alignment(alignment);
        if (clipContent != null) widget.clipContent(clipContent);
        if (child != null) widget.child(child);
        return widget;
    }
}
