package org.glavo.oruto.theme.spectrum2;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.widgets.theme.ThemePalette;
import org.jetbrains.annotations.NotNullByDefault;

/// Spectrum 2 sRGB swatches. Semantic status colors stay independent of the accent.
@NotNullByDefault
final class Spectrum2Palettes {
    /// Fixed forced colors take priority over the user's accent.
    private static final ThemePalette CONTRAST = new ThemePalette(
            Color.BLACK, Color.BLACK, Color.BLACK, Color.BLACK, rgb(0x222222), rgb(0x393939),
            Color.argb8(0xcc000000), Color.WHITE, Color.WHITE, Color.WHITE, Color.WHITE, Color.WHITE,
            rgb(0xB1B1B1), rgb(0x5CE1FF), Color.WHITE, rgb(0x41C9E9), Color.BLACK,
            rgb(0x5CE1FF), rgb(0x64FFB0), rgb(0xFFD400), rgb(0xFF9088), Color.WHITE, Color.BLACK,
            rgb(0xFFD400), rgb(0x003746));

    /// Static swatches only.
    private Spectrum2Palettes() {}

    /// Opaque sRGB token.
    private static Color rgb(int value) { return Color.argb8(0xff000000 | value); }

    /// Interactive accent colors in resting, hovered, pressed, focused and selected order.
    @NotNullByDefault
    private record Ramp(int fill, int hover, int active, int focus, int selection) {}

    /// Dark and darkest share interactive colors.
    private static Ramp ramp(Spectrum2Accent accent, boolean dark) {
        return switch (accent) {
            case BLUE -> dark
                    ? new Ramp(0x4B75FF, 0x648BFF, 0x3B63FB, 0x6B93FF, 0x1E2C5E)
                    : new Ramp(0x3B63FB, 0x274DEA, 0x1E3FD0, 0x3B63FB, 0xE0E7FF);
            case INDIGO -> dark
                    ? new Ramp(0x6B72FF, 0x858BFF, 0x5258E4, 0x959AFF, 0x29295E)
                    : new Ramp(0x5258E4, 0x4146CA, 0x3337A9, 0x5258E4, 0xE5E6FF);
            case PURPLE -> dark
                    ? new Ramp(0x9B62F7, 0xB380FF, 0x8040DD, 0xBE94FF, 0x392458)
                    : new Ramp(0x8040DD, 0x6B2DC1, 0x58219F, 0x8040DD, 0xF0E4FF);
            case MAGENTA -> dark
                    ? new Ramp(0xE84D96, 0xF970AD, 0xCB2276, 0xFF8ABE, 0x51213A)
                    : new Ramp(0xCB2276, 0xAE175F, 0x90104E, 0xCB2276, 0xFFE1F0);
            case RED -> dark
                    ? new Ramp(0xF4503E, 0xFF7261, 0xD73220, 0xFF9081, 0x55251E)
                    : new Ramp(0xD73220, 0xB82515, 0x991B0D, 0xD73220, 0xFFE3DF);
            case ORANGE -> dark
                    ? new Ramp(0xF27D24, 0xFF9948, 0xD85A00, 0xFFAA67, 0x502E15)
                    : new Ramp(0xD85A00, 0xB74800, 0x963900, 0xB74800, 0xFFE7D4);
            case GREEN -> dark
                    ? new Ramp(0x199B68, 0x31B780, 0x07784C, 0x49CE99, 0x143E2E)
                    : new Ramp(0x07784C, 0x05643F, 0x045234, 0x07784C, 0xD6F5E7);
        };
    }

    /// Combines the selected neutral and interactive ramps.
    static ThemePalette resolve(Spectrum2Appearance appearance, Spectrum2Accent accent) {
        if (appearance == Spectrum2Appearance.HIGH_CONTRAST) return CONTRAST;
        boolean dark = appearance != Spectrum2Appearance.LIGHT;
        var r = ramp(accent, dark);
        if (!dark) {
            return new ThemePalette(
                    rgb(0xF8F8F8), Color.WHITE, Color.WHITE, rgb(0xF3F3F3), rgb(0xE9E9E9), rgb(0xE1E1E1),
                    Color.argb8(0x66000000), rgb(0xE1E1E1), rgb(0xB1B1B1), rgb(0x717171),
                    rgb(0x292929), rgb(0x505050), rgb(0x8F8F8F),
                    rgb(r.fill), rgb(r.hover), rgb(r.active), Color.WHITE,
                    rgb(0x3B63FB), rgb(0x07784C), rgb(0xA65E00), rgb(0xD73220), rgb(0xB82515), Color.WHITE,
                    rgb(r.focus), rgb(r.selection));
        }
        boolean deepest = appearance == Spectrum2Appearance.DARKEST;
        return new ThemePalette(
                rgb(deepest ? 0x111111 : 0x1B1B1B), rgb(deepest ? 0x181818 : 0x222222),
                rgb(deepest ? 0x222222 : 0x2C2C2C), rgb(deepest ? 0x1F1F1F : 0x292929),
                rgb(deepest ? 0x2D2D2D : 0x393939), rgb(deepest ? 0x3B3B3B : 0x494949),
                Color.argb8(0x99000000), rgb(deepest ? 0x2E2E2E : 0x393939),
                rgb(deepest ? 0x505050 : 0x5C5C5C), rgb(deepest ? 0x7E7E7E : 0x8A8A8A),
                rgb(deepest ? 0xF0F0F0 : 0xEBEBEB), rgb(deepest ? 0xB2B2B2 : 0xB6B6B6),
                rgb(deepest ? 0x6A6A6A : 0x707070),
                rgb(r.fill), rgb(r.hover), rgb(r.active), Color.WHITE,
                rgb(0x5B82FF), rgb(0x26A975), rgb(0xF29D28), rgb(0xF25848), rgb(0xFF7261), Color.BLACK,
                rgb(r.focus), rgb(r.selection));
    }
}
