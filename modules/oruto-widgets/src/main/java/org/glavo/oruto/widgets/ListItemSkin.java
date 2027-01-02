package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;

/// Pluggable theme skin resolving visual tokens and metrics for lookless {@link ListItemWidget} rows.
///
/// Themes may register an implementation via {@code Theme.withExtension(ListItemSkin.class, skin)};
/// when absent, {@link #DEFAULT} provides neutral Spectrum 2-compatible styling.
@NotNullByDefault
public interface ListItemSkin {
    /// Default theme-neutral list item skin.
    ListItemSkin DEFAULT = new ListItemSkin() {};

    /// Resolves the active {@link ListItemSkin} registered on {@code theme}, falling back to {@link #DEFAULT}.
    static ListItemSkin resolve(Theme theme) {
        ListItemSkin skin = theme.extension(ListItemSkin.class);
        return skin != null ? skin : DEFAULT;
    }

    /// Resolves the row background fill color for the current selection state.
    default Color background(Theme theme, boolean selected) {
        return selected ? theme.palette().selectionFill() : Color.TRANSPARENT;
    }

    /// Resolves the row background fill color with access to the owning {@link ListItemWidget} instance.
    default Color background(ListItemWidget item, Theme theme, boolean selected) {
        return background(theme, selected);
    }

    /// Resolves the rounded corner radii for the row surface and indication overlay.
    default CornerRadii cornerRadii(Theme theme) {
        return CornerRadii.all(theme.metrics().radiusSm());
    }

    /// Resolves corner radii with access to the owning {@link ListItemWidget} and interaction state.
    default CornerRadii cornerRadii(ListItemWidget item, Theme theme, boolean selected, boolean pressed) {
        return cornerRadii(theme);
    }

    /// Reports whether the skin suppresses the row's bottom hairline divider (for example, inside segmented lists).
    default boolean suppressesDivider(ListItemWidget item, Theme theme) {
        return false;
    }

    /// Resolves the minimum row block height in logical dp for {@code lineCount} (1..3) and density.
    default float minHeight(int lineCount, boolean dense) {
        return switch (lineCount) {
            case 1 -> dense ? 40f : 56f;
            case 2 -> dense ? 56f : 72f;
            default -> dense ? 72f : 88f;
        };
    }

    /// Resolves horizontal inline padding in logical dp.
    default float horizontalPadding(boolean dense) {
        return dense ? 12f : 16f;
    }

    /// Resolves vertical block padding in logical dp.
    default float verticalPadding(boolean dense) {
        return dense ? 6f : 8f;
    }

    /// Resolves gap between leading/trailing slots and text content in logical dp.
    default float gap(boolean dense) {
        return dense ? 10f : 14f;
    }

    /// Resolves the trailing check-mark color for selectable rows.
    default Color selectionMarkerColor(Theme theme) {
        return theme.palette().accent();
    }
}
