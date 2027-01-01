package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for a platform-aware multi-role {@link ButtonBarWidget}.
@NotNullByDefault
public final class ButtonBar extends AbstractWidgetSpec<ButtonBar> {
    /// Immutable action items.
    private final @Unmodifiable List<ButtonBarItem> items;
    /// Optional uniform minimum button width.
    private final @Nullable Float minButtonWidth;
    /// Optional inter-button spacing.
    private final @Nullable Float gap;
    /// Optional auto-focus-cancel preference.
    private final @Nullable Boolean autoFocusCancel;
    /// Optional explicit auto-focus target item ID.
    private final @Nullable String autoFocusItemId;

    /// Full immutable constructor.
    private ButtonBar(
            WidgetModifiers modifiers,
            List<ButtonBarItem> items,
            @Nullable Float minButtonWidth,
            @Nullable Float gap,
            @Nullable Boolean autoFocusCancel,
            @Nullable String autoFocusItemId
    ) {
        super(modifiers);
        this.items = List.copyOf(Objects.requireNonNull(items, "items"));
        this.minButtonWidth = minButtonWidth;
        this.gap = gap;
        this.autoFocusCancel = autoFocusCancel;
        this.autoFocusItemId = autoFocusItemId;
    }

    /// Creates a button bar spec from a list of items.
    public static ButtonBar of(List<ButtonBarItem> items) {
        return new ButtonBar(WidgetModifiers.EMPTY, items, null, null, null, null);
    }

    /// Creates a button bar spec from varargs items.
    public static ButtonBar of(ButtonBarItem... items) {
        return new ButtonBar(WidgetModifiers.EMPTY, List.of(Objects.requireNonNull(items, "items")), null, null, null, null);
    }

    @Override
    protected ButtonBar withModifiers(WidgetModifiers next) {
        return new ButtonBar(next, items, minButtonWidth, gap, autoFocusCancel, autoFocusItemId);
    }

    /// Returns a copy specifying uniform minimum button width.
    public ButtonBar minButtonWidth(float width) {
        if (!(width >= 0f) || !Float.isFinite(width)) {
            throw new IllegalArgumentException("minButtonWidth must be finite and >= 0");
        }
        return new ButtonBar(modifiers, items, width, gap, autoFocusCancel, autoFocusItemId);
    }

    /// Returns a copy specifying spacing between neighboring buttons.
    public ButtonBar gap(float value) {
        if (!(value >= 0f) || !Float.isFinite(value)) {
            throw new IllegalArgumentException("gap must be finite and >= 0");
        }
        return new ButtonBar(modifiers, items, minButtonWidth, value, autoFocusCancel, autoFocusItemId);
    }

    /// Returns a copy toggling automatic initial focus on the cancel button.
    public ButtonBar autoFocusCancel(boolean enabled) {
        return new ButtonBar(modifiers, items, minButtonWidth, gap, enabled, autoFocusItemId);
    }

    /// Returns a copy naming the item ID that should receive initial focus.
    public ButtonBar autoFocusItem(@Nullable String id) {
        return new ButtonBar(modifiers, items, minButtonWidth, gap, autoFocusCancel, id);
    }

    @Override
    protected Widget createWidget() {
        var bar = ButtonBarWidget.of(items);
        if (minButtonWidth != null) bar.minButtonWidth(minButtonWidth);
        if (gap != null) bar.gap(gap);
        if (autoFocusCancel != null) bar.autoFocusCancel(autoFocusCancel);
        if (autoFocusItemId != null) bar.autoFocusItem(autoFocusItemId);
        return bar;
    }
}
