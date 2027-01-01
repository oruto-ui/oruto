package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Declarative Material Design 3 list item spec backed by {@link M3ListItemWidget} with unboxed boolean selection.
@NotNullByDefault
public final class M3ListItem extends AbstractWidgetSpec<M3ListItem> {
    /// Primary headline text.
    private final String headline;
    /// Optional overline text.
    private final @Nullable String overline;
    /// Optional supporting description text.
    private final @Nullable String supporting;
    /// Optional leading slot spec.
    private final @Nullable WidgetSpec leading;
    /// Optional trailing slot spec.
    private final @Nullable WidgetSpec trailing;
    /// Optional bottom hairline divider flag.
    private final @Nullable Boolean divider;
    /// Optional inset divider flag.
    private final @Nullable Boolean insetDivider;
    /// Optional unboxed reactive selection state.
    private final @Nullable ReadableBooleanSignal selected;
    /// Optional click handler.
    private final @Nullable Runnable onClick;

    private M3ListItem(WidgetModifiers modifiers, String headline, @Nullable String overline,
                       @Nullable String supporting, @Nullable WidgetSpec leading, @Nullable WidgetSpec trailing,
                       @Nullable Boolean divider, @Nullable Boolean insetDivider,
                       @Nullable ReadableBooleanSignal selected, @Nullable Runnable onClick) {
        super(modifiers);
        this.headline = Objects.requireNonNull(headline, "headline");
        this.overline = overline;
        this.supporting = supporting;
        this.leading = leading;
        this.trailing = trailing;
        this.divider = divider;
        this.insetDivider = insetDivider;
        this.selected = selected;
        this.onClick = onClick;
    }

    /// Creates a Material 3 list item spec with {@code headline}.
    public static M3ListItem of(String headline) {
        return new M3ListItem(WidgetModifiers.EMPTY, headline, null, null, null, null, null, null, null, null);
    }

    /// Returns a copy setting the overline text.
    public M3ListItem overline(@Nullable String value) {
        return new M3ListItem(modifiers, headline, value, supporting, leading, trailing, divider, insetDivider, selected, onClick);
    }

    /// Returns a copy setting the supporting text.
    public M3ListItem supporting(@Nullable String value) {
        return new M3ListItem(modifiers, headline, overline, value, leading, trailing, divider, insetDivider, selected, onClick);
    }

    /// Returns a copy setting the leading slot.
    public M3ListItem leading(@Nullable WidgetSpec spec) {
        return new M3ListItem(modifiers, headline, overline, supporting, spec, trailing, divider, insetDivider, selected, onClick);
    }

    /// Returns a copy setting the trailing slot.
    public M3ListItem trailing(@Nullable WidgetSpec spec) {
        return new M3ListItem(modifiers, headline, overline, supporting, leading, spec, divider, insetDivider, selected, onClick);
    }

    /// Returns a copy enabling or disabling the bottom divider.
    public M3ListItem divider(boolean enabled) {
        return new M3ListItem(modifiers, headline, overline, supporting, leading, trailing, enabled, insetDivider, selected, onClick);
    }

    /// Returns a copy enabling or disabling an inset bottom divider.
    public M3ListItem insetDivider(boolean enabled) {
        return new M3ListItem(modifiers, headline, overline, supporting, leading, trailing, divider, enabled, selected, onClick);
    }

    /// Returns a copy binding selection to an unboxed {@link ReadableBooleanSignal}.
    public M3ListItem selected(ReadableBooleanSignal signal) {
        return new M3ListItem(modifiers, headline, overline, supporting, leading, trailing, divider, insetDivider,
                Objects.requireNonNull(signal, "signal"), onClick);
    }

    /// Returns a copy registering an activation handler.
    public M3ListItem onClick(@Nullable Runnable action) {
        return new M3ListItem(modifiers, headline, overline, supporting, leading, trailing, divider, insetDivider, selected, action);
    }

    @Override
    protected M3ListItem withModifiers(WidgetModifiers next) {
        return new M3ListItem(next, headline, overline, supporting, leading, trailing, divider, insetDivider, selected, onClick);
    }

    @Override
    protected Widget createWidget() {
        if (insetDivider != null && insetDivider) {
            var item = M3ListItemWidget.of(headline);
            if (overline != null) item.overline(overline);
            if (supporting != null) item.supporting(supporting);
            if (leading != null) item.leading(leading.materialize());
            if (trailing != null) item.trailing(trailing.materialize());
            if (divider != null) item.divider(divider);
            item.insetDivider(true);
            if (selected != null) item.selected(selected);
            if (onClick != null) item.onClick(onClick);
            return item;
        }
        var spec = org.glavo.oruto.widgets.ListItem.of(headline);
        if (overline != null) spec = spec.overline(overline);
        if (supporting != null) spec = spec.supportingText(supporting);
        if (leading != null) spec = spec.leading(leading);
        if (trailing != null) spec = spec.trailing(trailing);
        if (divider != null) spec = spec.showDivider(divider);
        if (selected != null) spec = spec.selected(selected);
        if (onClick != null) spec = spec.onClick(onClick);
        return spec.materialize();
    }
}
