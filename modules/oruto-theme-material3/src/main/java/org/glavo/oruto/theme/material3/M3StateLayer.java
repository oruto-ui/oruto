package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;

/// Material Design 3 interaction state-layer opacities and color compositing helpers.
@NotNullByDefault
public final class M3StateLayer {
    /// Hover overlay opacity (8%).
    public static final float HOVER_ALPHA = 0.08f;
    /// Focus overlay opacity (10%).
    public static final float FOCUS_ALPHA = 0.10f;
    /// Pressed overlay opacity (10%).
    public static final float PRESS_ALPHA = 0.10f;
    /// Dragged overlay opacity (16%).
    public static final float DRAG_ALPHA = 0.16f;

    /// Static helpers only.
    private M3StateLayer() {}

    /// Computes the highest applicable MD3 state-layer alpha for the given interaction flags.
    public static float alpha(boolean hovered, boolean focused, boolean pressed, boolean dragged) {
        if (dragged) return DRAG_ALPHA;
        if (pressed) return PRESS_ALPHA;
        if (focused) return FOCUS_ALPHA;
        if (hovered) return HOVER_ALPHA;
        return 0f;
    }

    /// Returns `contentColor` carrying the requested overlay alpha in its native color space.
    public static Color overlayColor(Color contentColor, float alpha) {
        return Color.of(contentColor.space(), contentColor.c0(), contentColor.c1(), contentColor.c2(),
                Math.clamp(alpha, 0f, 1f));
    }

    /// Alpha-composites a state layer tinted with `contentColor` over `container` in sRGB.
    public static Color composite(Color container, Color contentColor, float alpha) {
        float a = Math.clamp(alpha, 0f, 1f);
        if (a <= 0f) return container;
        var bg = container.toSrgb();
        var fg = contentColor.toSrgb();
        float r = fg.c0() * a + bg.c0() * (1f - a);
        float g = fg.c1() * a + bg.c1() * (1f - a);
        float b = fg.c2() * a + bg.c2() * (1f - a);
        return Color.srgb(Math.clamp(r, 0f, 1f), Math.clamp(g, 0f, 1f), Math.clamp(b, 0f, 1f), bg.alpha());
    }
}
