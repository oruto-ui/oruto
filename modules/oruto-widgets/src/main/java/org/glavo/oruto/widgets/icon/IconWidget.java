package org.glavo.oruto.widgets.icon;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.SkinDrawing;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Decorative glyph that leaves input to the surrounding control.
@NotNullByDefault
public final class IconWidget extends Control<IconWidget, ControlBehavior<IconWidget>> {
    /// Shared stateless interaction handler.
    private static final ControlBehavior<IconWidget> BEHAVIOR = new Decorative();
    /// Shared stateless default skin.
    private static final ControlSkin<IconWidget> SKIN = new Skin();
    /// Shared vector geometry.
    private final StandardIcon icon;
    /// Preferred edge length.
    private float edge = 16;
    /// Optional foreground override.
    private @Nullable Color color;
    /// Whether directional glyphs mirror automatically in RTL layouts.
    private boolean mirrorRtl;

    /// Makes a pointer-transparent glyph.
    private IconWidget(StandardIcon icon) {
        super(BEHAVIOR, SKIN);
        this.icon = Objects.requireNonNull(icon, "icon");
        focusable(false);
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
    }

    /// Creates a 16 dp icon.
    public static IconWidget of(StandardIcon icon) {
        return new IconWidget(icon);
    }

    /// Changes the preferred edge length.
    public IconWidget size(float value) {
        checkMutation();
        if (!(value > 0) || !Float.isFinite(value)) throw new IllegalArgumentException("Invalid icon size");
        edge = value;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Overrides the theme foreground, or passes null to revert to theme coloring.
    public IconWidget color(@Nullable Color value) {
        checkMutation();
        color = value;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Enables or disables automatic horizontal mirroring for directional icons in RTL layouts.
    public IconWidget mirrorRtl(boolean value) {
        checkMutation();
        mirrorRtl = value;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Tracks dynamic palette changes without forcing layout re-measurement.
    @Override
    protected void onMount() {
        super.onMount();
        watchPaint(() -> Theme.from(environment()));
    }

    /// Icons expose no moving hit-test subparts.
    @Override
    public boolean hasDynamicHitGeometry() {
        return false;
    }

    /// Decorative icons have no default actions.
    @NotNullByDefault
    private static final class Decorative implements ControlBehavior<IconWidget> {}

    /// Centers the shared icon in its allocated box.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<IconWidget> {
        /// Reports the square preferred edge.
        @Override
        public float intrinsic(IconWidget icon, IntrinsicKind kind, float crossExtent) {
            return icon.edge;
        }

        /// Reports a square preference.
        @Override
        public LayoutMetrics measure(IconWidget icon, LayoutContext cx, BoxConstraints constraints) {
            var size = constraints.constrain(new Size(icon.edge, icon.edge));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Uses the explicit color, styled foreground override, or theme primary text color.
        @Override
        public void paint(IconWidget icon, Canvas canvas, Rect box, float scale) {
            var palette = Theme.from(icon.environment()).palette();
            boolean disabled = SkinDrawing.isEffectivelyDisabled(icon);
            boolean hasFgOverride = false;
            for (@Nullable org.glavo.oruto.core.component.Widget w = icon; w != null; w = w.parent()) {
                if (w.overridesStyle(StyleKey.FOREGROUND)) {
                    hasFgOverride = true;
                    break;
                }
            }
            Color ink = disabled ? palette.textDisabled()
                    : icon.color != null ? icon.color
                    : hasFgOverride ? icon.presented(StyleKey.FOREGROUND)
                    : palette.textPrimary();
            StandardIcon resolved = icon.icon;
            if (icon.mirrorRtl && icon.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL) {
                resolved = switch (resolved) {
                    case CHEVRON_RIGHT -> StandardIcon.CHEVRON_LEFT;
                    case CHEVRON_LEFT -> StandardIcon.CHEVRON_RIGHT;
                    default -> resolved;
                };
            }
            float stroke = Math.clamp(Math.min(box.width(), box.height()) * (1.5f / 16f), 1.0f, 2.5f);
            VectorIcons.paint(canvas, resolved, box, ink, stroke);
        }
    }
}
