package org.glavo.oruto.theme.fluent2;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.fluent2.component.Fluent2Surface;
import org.glavo.oruto.theme.fluent2.component.Fluent2SurfaceKind;
import org.jetbrains.annotations.NotNullByDefault;

/// Applies Fluent 2 in-app Acrylic backdrop blur with automatic solid-color fallback when the window is
/// unfocused, transparency is disabled, e-paper mode is active, or battery saver is enabled.
@NotNullByDefault
public final class Fluent2Acrylic {
    /// Material density presets for in-app Acrylic surfaces.
    @NotNullByDefault
    public enum AcrylicKind {
        /// Standard frosted Acrylic card or flyout surface.
        DEFAULT(24f, 0.72f, 0.68f),
        /// Lighter translucent Acrylic suitable for overlays and popovers.
        THIN(16f, 0.56f, 0.52f),
        /// Subtle accent-tinted Acrylic surface.
        ACCENT(24f, 0.75f, 0.70f);

        /// Frosted blur radius in logical pixels.
        private final float blurRadius;
        /// Light-mode luminosity tint alpha.
        private final float lightAlpha;
        /// Dark-mode luminosity tint alpha.
        private final float darkAlpha;

        AcrylicKind(float blurRadius, float lightAlpha, float darkAlpha) {
            this.blurRadius = blurRadius;
            this.lightAlpha = lightAlpha;
            this.darkAlpha = darkAlpha;
        }

        /// Returns the backdrop blur radius in logical pixels.
        public float blurRadius() {
            return blurRadius;
        }

        /// Returns the tint alpha for light or dark appearance.
        public float tintAlpha(boolean dark) {
            return dark ? darkAlpha : lightAlpha;
        }
    }

    /// Helper factory only.
    private Fluent2Acrylic() {}

    /// Creates a reactive declarative {@link Fluent2Surface} configured with the given Acrylic density.
    public static Fluent2Surface of(AcrylicKind kind, WidgetSpec child) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(child, "child");
        var surfaceKind = switch (kind) {
            case DEFAULT -> Fluent2SurfaceKind.ACRYLIC_DEFAULT;
            case THIN -> Fluent2SurfaceKind.ACRYLIC_THIN;
            case ACCENT -> Fluent2SurfaceKind.ACRYLIC_ACCENT;
        };
        return Fluent2Surface.of(surfaceKind, child);
    }

    /// Reports whether live Acrylic translucency is permitted in {@code env}.
    public static boolean isAcrylicActive(Environment env) {
        return env.get(Environment.WINDOW_FOCUSED)
                && env.get(Environment.TRANSPARENCY_ENABLED)
                && env.get(Environment.DISPLAY_MEDIUM) != DisplayMedium.E_PAPER
                && !env.get(Environment.SYSTEM_POWER).powerSaver();
    }

    /// Applies one-shot Fluent 2 Acrylic styling (or solid fallback) to {@code box}.
    public static BoxWidget apply(BoxWidget box, AcrylicKind kind, Environment env) {
        Objects.requireNonNull(box, "box");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(env, "env");
        var theme = Theme.from(env);
        boolean dark = theme.appearance() == ThemeAppearance.DARK;
        Color fallback = fallbackColor(theme, kind);
        if (theme.appearance() != ThemeAppearance.HIGH_CONTRAST && isAcrylicActive(env)) {
            Color tintBase = kind == AcrylicKind.ACCENT ? theme.palette().accent() : fallback;
            Color tint = Color.of(tintBase.space(), tintBase.c0(), tintBase.c1(), tintBase.c2(), kind.tintAlpha(dark));
            box.opticalGlass(OpticalGlassSpec.frosted(kind.blurRadius(), tint));
            box.style(s -> s.background(Brush.solid(tint)));
        } else {
            box.opticalGlass(null);
            box.style(s -> s.background(Brush.solid(fallback)));
        }
        return box;
    }

    /// Returns the opaque fallback color used when live Acrylic is inactive.
    public static Color fallbackColor(Theme theme, AcrylicKind kind) {
        if (kind == AcrylicKind.ACCENT) return theme.palette().accent();
        return theme.palette().surfaceElevated();
    }
}
