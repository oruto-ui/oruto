package org.glavo.oruto.widgets.spec;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.ButtonBar;
import org.glavo.oruto.widgets.ButtonBarItem;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for a platform-aware multi-role {@link ButtonBar}.
@NotNullByDefault
public final class ButtonBarSpec extends AbstractWidgetSpec<ButtonBarSpec> {
    /// Immutable action items.
    private final @Unmodifiable List<ButtonBarItem> items;
    /// Optional uniform minimum button width.
    private final @Nullable Float minButtonWidth;
    /// Optional inter-button spacing.
    private final @Nullable Float gap;

    /// Full immutable constructor.
    private ButtonBarSpec(
            WidgetModifiers modifiers,
            List<ButtonBarItem> items,
            @Nullable Float minButtonWidth,
            @Nullable Float gap
    ) {
        super(modifiers);
        this.items = List.copyOf(Objects.requireNonNull(items, "items"));
        this.minButtonWidth = minButtonWidth;
        this.gap = gap;
    }

    /// Creates a button bar spec from a list of items.
    public static ButtonBarSpec of(List<ButtonBarItem> items) {
        return new ButtonBarSpec(WidgetModifiers.EMPTY, items, null, null);
    }

    /// Creates a button bar spec from varargs items.
    public static ButtonBarSpec of(ButtonBarItem... items) {
        return new ButtonBarSpec(WidgetModifiers.EMPTY, List.of(Objects.requireNonNull(items, "items")), null, null);
    }

    @Override
    protected ButtonBarSpec withModifiers(WidgetModifiers next) {
        return new ButtonBarSpec(next, items, minButtonWidth, gap);
    }

    /// Returns a copy specifying uniform minimum button width.
    public ButtonBarSpec minButtonWidth(float width) {
        if (!(width >= 0f) || !Float.isFinite(width)) {
            throw new IllegalArgumentException("minButtonWidth must be finite and >= 0");
        }
        return new ButtonBarSpec(modifiers, items, width, gap);
    }

    /// Returns a copy specifying spacing between neighboring buttons.
    public ButtonBarSpec gap(float value) {
        if (!(value >= 0f) || !Float.isFinite(value)) {
            throw new IllegalArgumentException("gap must be finite and >= 0");
        }
        return new ButtonBarSpec(modifiers, items, minButtonWidth, value);
    }

    @Override
    protected Widget createWidget() {
        var bar = ButtonBar.of(items);
        if (minButtonWidth != null) bar.minButtonWidth(minButtonWidth);
        if (gap != null) bar.gap(gap);
        return bar;
    }
}
