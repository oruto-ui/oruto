package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;

/// Pluggable theme skin resolving container, row, header, and highlight styling for popup pickers
/// backed by {@link PickerResults} (such as {@link AutocompleteWidget} and {@link CommandPaletteWidget}).
///
/// Themes may register an implementation via {@code Theme.withExtension(PickerPopupSkin.class, skin)};
/// when absent, {@link #DEFAULT} provides neutral Spectrum 2-compatible styling.
@NotNullByDefault
public interface PickerPopupSkin {
    /// Shared transparent shadow sentinel.
    Shadow NO_SHADOW = Shadow.outer(0f, 0f, 0f, Color.TRANSPARENT);

    /// Default theme-neutral picker popup skin.
    PickerPopupSkin DEFAULT = new PickerPopupSkin() {};

    /// Resolves the active {@link PickerPopupSkin} registered on {@code theme}, falling back to {@link #DEFAULT}.
    static PickerPopupSkin resolve(Theme theme) {
        PickerPopupSkin skin = theme.extension(PickerPopupSkin.class);
        return skin != null ? skin : DEFAULT;
    }

    /// Resolves the popup container surface fill color.
    default Color containerBackground(Theme theme) {
        return theme.palette().surfaceElevated();
    }

    /// Resolves the popup container border stroke color.
    default Color borderColor(Theme theme) {
        return theme.appearance() == ThemeAppearance.HIGH_CONTRAST
                ? theme.palette().border() : theme.palette().borderSubtle();
    }

    /// Resolves the popup container border stroke width in logical dp.
    default float borderWidth(Theme theme) {
        return 1f;
    }

    /// Resolves rounded corner radii for the popup container.
    default CornerRadii cornerRadii(Theme theme) {
        return CornerRadii.all(theme.metrics().popoverRadius());
    }

    /// Resolves the elevation shadow rendered behind the popup container.
    default Shadow shadow(Theme theme) {
        return theme.metrics().elevationMd();
    }

    /// Resolves vertical container padding in logical dp.
    default float verticalPadding(Theme theme) {
        return 4f;
    }

    /// Resolves horizontal container padding in logical dp.
    default float horizontalPadding(Theme theme) {
        return 4f;
    }

    /// Resolves the row height in logical dp.
    default float rowHeight(Theme theme) {
        return 36f;
    }

    /// Resolves the corner radii for individual option row highlights.
    default CornerRadii rowCornerRadii(Theme theme) {
        return CornerRadii.all(5f);
    }

    /// Resolves the horizontal padding inside each option row in logical dp.
    default float rowHorizontalPadding(Theme theme) {
        return 8f;
    }

    /// Resolves the group heading row height in logical dp.
    default float groupHeaderHeight(Theme theme) {
        return 24f;
    }

    /// Resolves the group heading font size in logical dp.
    default float groupHeaderFontSize(Theme theme) {
        return 11f;
    }

    /// Resolves the group heading font weight.
    default float groupHeaderFontWeight(Theme theme) {
        return 600f;
    }

    /// Resolves the group heading foreground color.
    default Color groupHeaderColor(Theme theme) {
        return theme.palette().textSecondary();
    }

    /// Resolves the background fill for the currently highlighted (active) row.
    default Color activeRowBackground(Theme theme) {
        return theme.palette().selectionFill();
    }

    /// Resolves the background fill for an already-selected (checked) row when not active.
    default Color selectedRowBackground(Theme theme) {
        return Color.TRANSPARENT;
    }

    /// Resolves the row foreground ink color for the given interaction state.
    default Color rowForeground(Theme theme, boolean active, boolean selected, boolean disabled) {
        return disabled ? theme.palette().textDisabled() : theme.palette().textPrimary();
    }

    /// Resolves the accent color used for fuzzy match highlights and check marks.
    default Color accentColor(Theme theme) {
        return theme.palette().accent();
    }
}
