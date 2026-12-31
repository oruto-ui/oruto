package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.PortalTargetWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for a named {@link PortalTargetWidget} projection slot.
@NotNullByDefault
public final class PortalTarget extends AbstractWidgetSpec<PortalTarget> {
    /// Target slot key matched by {@link Portal#to(PortalKey, WidgetSpec)}.
    private final PortalKey key;
    /// Physical arrangement mode.
    private final PortalTargetWidget.LayoutMode mode;
    /// Gap between consecutive active projected items in row or column mode.
    private final float gap;
    /// Main-axis distribution for row or column mode.
    private final MainAxisAlignment mainAxisAlignment;
    /// Cross-axis alignment for row or column mode.
    private final CrossAxisAlignment crossAxisAlignment;
    /// Anchor alignment for stack mode.
    private final Alignment alignment;
    /// Optional fallback content rendered while zero projected portals are visible.
    private final @Nullable WidgetSpec emptyFallback;

    /// Full immutable constructor.
    private PortalTarget(WidgetModifiers modifiers, PortalKey key, PortalTargetWidget.LayoutMode mode,
                         float gap, MainAxisAlignment mainAxisAlignment,
                         CrossAxisAlignment crossAxisAlignment, Alignment alignment,
                         @Nullable WidgetSpec emptyFallback) {
        super(modifiers);
        this.key = Objects.requireNonNull(key, "key");
        this.mode = Objects.requireNonNull(mode, "mode");
        this.gap = gap;
        this.mainAxisAlignment = Objects.requireNonNull(mainAxisAlignment, "mainAxisAlignment");
        this.crossAxisAlignment = Objects.requireNonNull(crossAxisAlignment, "crossAxisAlignment");
        this.alignment = Objects.requireNonNull(alignment, "alignment");
        this.emptyFallback = emptyFallback;
    }

    /// Creates a stacked portal target slot for {@code key}.
    public static PortalTarget of(PortalKey key) {
        return stack(key);
    }

    /// Creates a stacked portal target slot for {@code key}.
    public static PortalTarget stack(PortalKey key) {
        return new PortalTarget(WidgetModifiers.EMPTY, key, PortalTargetWidget.LayoutMode.STACK,
                0f, MainAxisAlignment.START, CrossAxisAlignment.START, Alignment.TOP_LEFT, null);
    }

    /// Creates a horizontal row portal target slot for {@code key}.
    public static PortalTarget row(PortalKey key) {
        return new PortalTarget(WidgetModifiers.EMPTY, key, PortalTargetWidget.LayoutMode.ROW,
                0f, MainAxisAlignment.START, CrossAxisAlignment.START, Alignment.TOP_LEFT, null);
    }

    /// Creates a vertical column portal target slot for {@code key}.
    public static PortalTarget column(PortalKey key) {
        return new PortalTarget(WidgetModifiers.EMPTY, key, PortalTargetWidget.LayoutMode.COLUMN,
                0f, MainAxisAlignment.START, CrossAxisAlignment.START, Alignment.TOP_LEFT, null);
    }

    /// Returns a copy configuring spacing between consecutive active items in row or column mode.
    public PortalTarget gap(float gap) {
        if (Float.isNaN(gap) || Float.isInfinite(gap) || gap < 0f) {
            throw new IllegalArgumentException("gap must be finite and >= 0, got " + gap);
        }
        return new PortalTarget(modifiers, key, mode, gap, mainAxisAlignment, crossAxisAlignment, alignment, emptyFallback);
    }

    /// Returns a copy configuring main-axis distribution for row or column mode.
    public PortalTarget mainAxisAlignment(MainAxisAlignment alignment) {
        return new PortalTarget(modifiers, key, mode, gap, alignment, crossAxisAlignment, this.alignment, emptyFallback);
    }

    /// Returns a copy configuring cross-axis alignment for row or column mode.
    public PortalTarget crossAxisAlignment(CrossAxisAlignment alignment) {
        return new PortalTarget(modifiers, key, mode, gap, mainAxisAlignment, alignment, this.alignment, emptyFallback);
    }

    /// Returns a copy configuring anchor alignment for stack mode.
    public PortalTarget alignment(Alignment alignment) {
        return new PortalTarget(modifiers, key, mode, gap, mainAxisAlignment, crossAxisAlignment, alignment, emptyFallback);
    }

    /// Returns a copy configuring fallback content shown strictly while zero projected portals are visible.
    public PortalTarget emptyFallback(@Nullable WidgetSpec fallback) {
        return new PortalTarget(modifiers, key, mode, gap, mainAxisAlignment, crossAxisAlignment, alignment, fallback);
    }

    @Override
    protected PortalTarget withModifiers(WidgetModifiers next) {
        return new PortalTarget(next, key, mode, gap, mainAxisAlignment, crossAxisAlignment, alignment, emptyFallback);
    }

    @Override
    protected Widget createWidget() {
        PortalTargetWidget widget = switch (mode) {
            case STACK -> PortalTargetWidget.stack(key);
            case ROW -> PortalTargetWidget.row(key);
            case COLUMN -> PortalTargetWidget.column(key);
        };
        if (gap != 0f) widget.gap(gap);
        if (mainAxisAlignment != MainAxisAlignment.START) widget.mainAxisAlignment(mainAxisAlignment);
        if (crossAxisAlignment != CrossAxisAlignment.START) widget.crossAxisAlignment(crossAxisAlignment);
        if (alignment != Alignment.TOP_LEFT) widget.alignment(alignment);
        if (emptyFallback != null) widget.emptyFallback(emptyFallback);
        return widget;
    }
}
