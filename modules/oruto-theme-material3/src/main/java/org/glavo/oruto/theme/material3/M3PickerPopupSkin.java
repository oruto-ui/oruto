package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.PickerPopupSkin;
import org.jetbrains.annotations.NotNullByDefault;

/// Material Design 3 {@link PickerPopupSkin} bringing neutral {@code Autocomplete} and
/// {@code CommandPalette} popups into visual parity with MD3 menus and Expressive motion tokens.
@NotNullByDefault
final class M3PickerPopupSkin implements PickerPopupSkin {
    /// Shared stateless singleton registered on Material 3 themes.
    static final M3PickerPopupSkin INSTANCE = new M3PickerPopupSkin();

    /// Material 3 Level 2 elevation shadow.
    private static final Shadow LEVEL_2_SHADOW = Shadow.outer(0f, 2f, 6f, Color.argb8(0x2E000000));

    private M3PickerPopupSkin() {}

    @Override
    public Color containerBackground(Theme theme) {
        var tokens = theme.extension(Material3Tokens.class);
        return tokens != null ? tokens.colors().surfaceContainer() : PickerPopupSkin.super.containerBackground(theme);
    }

    @Override
    public Color borderColor(Theme theme) {
        var tokens = theme.extension(Material3Tokens.class);
        if (tokens == null) return PickerPopupSkin.super.borderColor(theme);
        return theme.appearance() == ThemeAppearance.HIGH_CONTRAST ? tokens.colors().outline() : Color.TRANSPARENT;
    }

    @Override
    public float borderWidth(Theme theme) {
        return theme.appearance() == ThemeAppearance.HIGH_CONTRAST ? 1f : 0f;
    }

    @Override
    public CornerRadii cornerRadii(Theme theme) {
        var tokens = theme.extension(Material3Tokens.class);
        if (tokens == null) return PickerPopupSkin.super.cornerRadii(theme);
        float radius = tokens.motion().expressive() ? tokens.shapes().large() : tokens.shapes().extraSmall();
        return CornerRadii.all(radius);
    }

    @Override
    public Shadow shadow(Theme theme) {
        return theme.appearance() == ThemeAppearance.HIGH_CONTRAST ? NO_SHADOW : LEVEL_2_SHADOW;
    }

    @Override
    public float verticalPadding(Theme theme) {
        return 8f;
    }

    @Override
    public float horizontalPadding(Theme theme) {
        var tokens = theme.extension(Material3Tokens.class);
        return tokens != null && tokens.motion().expressive() ? 4f : 0f;
    }

    @Override
    public float rowHeight(Theme theme) {
        var tokens = theme.extension(Material3Tokens.class);
        return tokens != null && tokens.motion().expressive() ? 44f : 48f;
    }

    @Override
    public CornerRadii rowCornerRadii(Theme theme) {
        var tokens = theme.extension(Material3Tokens.class);
        return tokens != null && tokens.motion().expressive()
                ? CornerRadii.all(tokens.shapes().medium())
                : CornerRadii.ZERO;
    }

    @Override
    public float rowHorizontalPadding(Theme theme) {
        return 12f;
    }

    @Override
    public float groupHeaderHeight(Theme theme) {
        return 28f;
    }

    @Override
    public float groupHeaderFontSize(Theme theme) {
        var tokens = theme.extension(Material3Tokens.class);
        return tokens != null ? tokens.typography().labelMedium().fontSize() : PickerPopupSkin.super.groupHeaderFontSize(theme);
    }

    @Override
    public float groupHeaderFontWeight(Theme theme) {
        var tokens = theme.extension(Material3Tokens.class);
        return tokens != null ? tokens.typography().labelMedium().fontWeight() : PickerPopupSkin.super.groupHeaderFontWeight(theme);
    }

    @Override
    public Color groupHeaderColor(Theme theme) {
        var tokens = theme.extension(Material3Tokens.class);
        return tokens != null ? tokens.colors().onSurfaceVariant() : PickerPopupSkin.super.groupHeaderColor(theme);
    }

    @Override
    public Color activeRowBackground(Theme theme) {
        var tokens = theme.extension(Material3Tokens.class);
        if (tokens == null) return PickerPopupSkin.super.activeRowBackground(theme);
        var c = tokens.colors();
        return M3StateLayer.overlayColor(c.onSurface(), M3StateLayer.HOVER_ALPHA);
    }

    @Override
    public Color selectedRowBackground(Theme theme) {
        var tokens = theme.extension(Material3Tokens.class);
        return tokens != null ? tokens.colors().secondaryContainer() : PickerPopupSkin.super.selectedRowBackground(theme);
    }

    @Override
    public Color rowForeground(Theme theme, boolean active, boolean selected, boolean disabled) {
        var tokens = theme.extension(Material3Tokens.class);
        if (tokens == null) return PickerPopupSkin.super.rowForeground(theme, active, selected, disabled);
        var c = tokens.colors();
        if (disabled) return M3StateLayer.overlayColor(c.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA);
        return selected ? c.onSecondaryContainer() : c.onSurface();
    }

    @Override
    public Color accentColor(Theme theme) {
        var tokens = theme.extension(Material3Tokens.class);
        return tokens != null ? tokens.colors().primary() : PickerPopupSkin.super.accentColor(theme);
    }
}
