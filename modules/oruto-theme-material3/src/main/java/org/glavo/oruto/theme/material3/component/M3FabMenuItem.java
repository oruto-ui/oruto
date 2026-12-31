package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable item displayed inside an expanded Material Design 3 Expressive {@link M3FabMenu}.
@NotNullByDefault
public record M3FabMenuItem(WidgetSpec icon, String label, Runnable onClick, boolean disabled) {
    /// Rejects null icon, label, or click handler.
    public M3FabMenuItem {
        Objects.requireNonNull(icon, "icon");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(onClick, "onClick");
    }

    /// Creates an enabled FAB menu item using a custom icon spec.
    public static M3FabMenuItem of(WidgetSpec icon, String label, Runnable onClick) {
        return new M3FabMenuItem(icon, label, onClick, false);
    }

    /// Creates an enabled FAB menu item using a {@link StandardIcon} glyph.
    public static M3FabMenuItem of(StandardIcon icon, String label, Runnable onClick) {
        Objects.requireNonNull(icon, "icon");
        WidgetSpec spec = () -> new StandardGlyph(icon, 20f);
        return new M3FabMenuItem(spec, label, onClick, false);
    }

    /// Lightweight fixed-size vector icon inheriting its foreground style tint.
    @NotNullByDefault
    private static final class StandardGlyph extends org.glavo.oruto.core.component.Widget
            implements org.glavo.oruto.core.scene.OverlayPainter {
        /// Standard vector glyph to paint.
        private final StandardIcon icon;
        /// Square logical edge length in dp.
        private final float size;

        StandardGlyph(StandardIcon icon, float size) {
            this.icon = icon;
            this.size = size;
            focusable(false);
            hitTestPolicy(org.glavo.oruto.core.input.HitTestPolicy.PASSTHROUGH);
        }

        @Override
        public org.glavo.oruto.core.layout.LayoutMetrics measure(
                org.glavo.oruto.core.layout.LayoutContext cx,
                org.glavo.oruto.core.layout.BoxConstraints limits) {
            var s = limits.constrain(new org.glavo.oruto.base.geometry.Size(size, size));
            return org.glavo.oruto.core.layout.LayoutMetrics.of(s.width(), s.height());
        }

        @Override
        public void paintOverlay(org.glavo.oruto.scene.Canvas canvas, org.glavo.oruto.base.geometry.Rect bounds) {
            if (!bounds.isEmpty()) {
                var ink = presented(org.glavo.oruto.core.style.StyleKey.FOREGROUND);
                VectorIcons.paint(canvas, icon, bounds, ink, 1.8f);
            }
        }
    }

    /// Returns a copy with updated disabled state.
    public M3FabMenuItem disabled(boolean value) {
        return disabled == value ? this : new M3FabMenuItem(icon, label, onClick, value);
    }
}
