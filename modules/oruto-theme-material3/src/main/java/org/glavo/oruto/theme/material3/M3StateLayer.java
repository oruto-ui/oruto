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
    /// Disabled content/icon/outline opacity (38%).
    public static final float DISABLED_CONTENT_ALPHA = 0.38f;
    /// Disabled container opacity in standard MD3 (12%).
    public static final float DISABLED_CONTAINER_ALPHA = 0.12f;
    /// Disabled container opacity in MD3 Expressive (10%).
    public static final float EXPRESSIVE_DISABLED_CONTAINER_ALPHA = 0.10f;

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

    /// Alpha-composites a state layer tinted with `contentColor` over `container` using Porter-Duff source-over in sRGB.
    public static Color composite(Color container, Color contentColor, float alpha) {
        float srcA = Math.clamp(alpha, 0f, 1f);
        if (srcA <= 0f) return container;
        var bg = container.toSRGB();
        var fg = contentColor.toSRGB();
        float dstA = bg.alpha();
        float outA = srcA + dstA * (1f - srcA);
        if (outA <= 0f) return Color.TRANSPARENT;
        float r = (fg.c0() * srcA + bg.c0() * dstA * (1f - srcA)) / outA;
        float g = (fg.c1() * srcA + bg.c1() * dstA * (1f - srcA)) / outA;
        float b = (fg.c2() * srcA + bg.c2() * dstA * (1f - srcA)) / outA;
        return Color.srgb(Math.clamp(r, 0f, 1f), Math.clamp(g, 0f, 1f), Math.clamp(b, 0f, 1f),
                Math.clamp(outA, 0f, 1f));
    }
}
