package cloud.oruto.widgets.icon;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.core.DirtyDomain;
import cloud.oruto.core.control.Control;
import cloud.oruto.core.control.ControlBehavior;
import cloud.oruto.core.control.ControlSkin;
import cloud.oruto.core.input.HitTestPolicy;
import cloud.oruto.core.layout.BoxConstraints;
import cloud.oruto.core.layout.LayoutContext;
import cloud.oruto.core.layout.LayoutMetrics;
import cloud.oruto.scene.Canvas;
import cloud.oruto.widgets.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Decorative glyph that leaves input to the surrounding control.
@NotNullByDefault
@SuppressWarnings("exports")
public final class IconWidget extends Control<IconWidget, ControlBehavior<IconWidget>> {
    /// Shared vector geometry.
    private final StandardIcon icon;
    /// Preferred edge length.
    private float edge = 16;
    /// Optional foreground override.
    private @Nullable Color color;

    /// Makes a pointer-transparent glyph.
    private IconWidget(StandardIcon icon) {
        super(new Decorative(), new Skin());
        this.icon = icon;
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

    /// Tracks dynamic palette changes.
    @Override
    protected void onMount() {
        watchLayout(() -> Theme.from(environment()));
    }

    /// Decorative icons have no default actions.
    @NotNullByDefault
    private static final class Decorative implements ControlBehavior<IconWidget> {}

    /// Centers the shared icon in its allocated box.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<IconWidget> {
        /// Reports a square preference.
        @Override
        public LayoutMetrics measure(IconWidget icon, LayoutContext cx, BoxConstraints constraints) {
            var size = constraints.constrain(new Size(icon.edge, icon.edge));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Uses the local override when present and scales stroke width with icon size.
        @Override
        public void paint(IconWidget icon, Canvas canvas, Rect box, float scale) {
            var palette = Theme.from(icon.environment()).palette();
            boolean disabled = false;
            for (@Nullable cloud.oruto.core.component.Widget w = icon; w != null; w = w.parent()) {
                if (w.isDisabled()) {
                    disabled = true;
                    break;
                }
            }
            Color ink = disabled ? palette.textDisabled() : icon.color == null ? palette.textPrimary() : icon.color;
            float stroke = Math.clamp(Math.min(box.width(), box.height()) * (1.5f / 16f), 1.0f, 2.5f);
            VectorIcons.paint(canvas, icon.icon, box, ink, stroke);
        }
    }
}
