package org.glavo.oruto.theme.fluent2.component;

import org.glavo.oruto.theme.fluent2.Fluent2Acrylic;

import java.util.Objects;
import java.util.Optional;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative Fluent 2 surface that reactively downgrades Acrylic backdrop blur to opaque
/// fallback fills whenever focus is lost, transparency is disabled, e-paper mode is active, battery
/// saver is enabled, or high-contrast mode is active.
@NotNullByDefault
public final class Fluent2Surface extends AbstractWidgetSpec<Fluent2Surface> {
    /// Material family backing this surface.
    private final Fluent2SurfaceKind kind;
    /// Child content spec materialized inside the surface.
    private final WidgetSpec child;
    /// Optional explicit corner radii (defaults to `8dp` for cards/Acrylic and `0dp` for Mica).
    private final @Nullable CornerRadii cornerRadii;
    /// Optional inline padding override.
    private final float paddingInline;
    /// Optional block padding override.
    private final float paddingBlock;
    /// Whether to draw the surface border.
    private final boolean elevationBorder;

    private Fluent2Surface(WidgetModifiers modifiers, Fluent2SurfaceKind kind, WidgetSpec child,
                           @Nullable CornerRadii cornerRadii, float paddingInline, float paddingBlock,
                           boolean elevationBorder) {
        super(modifiers);
        this.kind = Objects.requireNonNull(kind, "kind");
        this.child = Objects.requireNonNull(child, "child");
        this.cornerRadii = cornerRadii;
        this.paddingInline = paddingInline;
        this.paddingBlock = paddingBlock;
        this.elevationBorder = elevationBorder;
    }

    /// Creates a reactive Fluent 2 surface wrapping {@code child}.
    public static Fluent2Surface of(Fluent2SurfaceKind kind, WidgetSpec child) {
        boolean defaultBorder = switch (kind) {
            case CARD, CARD_SECONDARY, LAYER, ACRYLIC_DEFAULT, ACRYLIC_THIN, ACRYLIC_ACCENT -> true;
            case MICA, MICA_ALT -> false;
        };
        return new Fluent2Surface(WidgetModifiers.EMPTY, kind, child, null, 0f, 0f, defaultBorder);
    }

    /// Returns a copy with explicit corner radii.
    public Fluent2Surface cornerRadii(CornerRadii radii) {
        return new Fluent2Surface(modifiers, kind, child, Objects.requireNonNull(radii, "radii"),
                paddingInline, paddingBlock, elevationBorder);
    }

    /// Returns a copy with uniform corner radius.
    public Fluent2Surface cornerRadius(float radius) {
        return cornerRadii(CornerRadii.all(radius));
    }

    /// Returns a copy with uniform logical padding.
    public Fluent2Surface padding(float all) {
        return padding(all, all);
    }

    /// Returns a copy with explicit inline and block padding.
    public Fluent2Surface padding(float inline, float block) {
        return new Fluent2Surface(modifiers, kind, child, cornerRadii, inline, block, elevationBorder);
    }

    /// Returns a copy enabling or disabling the 1px Fluent 2 surface border.
    public Fluent2Surface elevationBorder(boolean enabled) {
        return new Fluent2Surface(modifiers, kind, child, cornerRadii, paddingInline, paddingBlock, enabled);
    }

    /// Material kind for this surface.
    public Fluent2SurfaceKind kind() {
        return kind;
    }

    @Override
    protected Fluent2Surface withModifiers(WidgetModifiers next) {
        return new Fluent2Surface(next, kind, child, cornerRadii, paddingInline, paddingBlock, elevationBorder);
    }

    @Override
    protected Widget createWidget() {
        var box = BoxWidget.create().child(child.materialize());
        CornerRadii resolvedRadii = cornerRadii != null ? cornerRadii : defaultRadii(kind);
        box.style(s -> {
            if (paddingInline != 0f) s.paddingInline(paddingInline);
            if (paddingBlock != 0f) s.paddingBlock(paddingBlock);
            if (!resolvedRadii.isZero()) s.set(StyleKey.CORNER_RADII, resolvedRadii);
            s.bind(StyleKey.OPTICAL_GLASS, () -> resolveGlass(box.environment(), kind));
            s.bind(StyleKey.BACKGROUND, () -> Brush.solid(resolveBackground(box.environment(), kind)));
            s.bind(StyleKey.BORDER_COLOR, () -> resolveBorderColor(box.environment(), kind, elevationBorder));
            s.bind(StyleKey.BORDER_WIDTH, () -> elevationBorder ? 1f : 0f);
        });
        return box;
    }

    /// Default corner radii per Fluent 2 surface family.
    private static CornerRadii defaultRadii(Fluent2SurfaceKind kind) {
        return switch (kind) {
            case MICA, MICA_ALT -> CornerRadii.ZERO;
            case CARD, CARD_SECONDARY, LAYER, ACRYLIC_DEFAULT, ACRYLIC_THIN, ACRYLIC_ACCENT -> CornerRadii.all(8f);
        };
    }

    /// Resolves optional live backdrop blur strictly when Acrylic is permitted and contrast mode is off.
    static Optional<OpticalGlassSpec> resolveGlass(Environment env, Fluent2SurfaceKind kind) {
        @Nullable var acrylic = toAcrylicKind(kind);
        if (acrylic == null) return Optional.empty();
        var theme = Theme.from(env);
        if (theme.appearance() == ThemeAppearance.HIGH_CONTRAST || !Fluent2Acrylic.isAcrylicActive(env)) {
            return Optional.empty();
        }
        boolean dark = theme.appearance() == ThemeAppearance.DARK;
        Color base = Fluent2Acrylic.fallbackColor(theme, acrylic);
        Color tint = Color.of(base.space(), base.c0(), base.c1(), base.c2(), acrylic.tintAlpha(dark));
        return Optional.of(OpticalGlassSpec.frosted(acrylic.blurRadius(), tint));
    }

    /// Resolves either the translucent Acrylic tint or the opaque fallback surface color.
    static Color resolveBackground(Environment env, Fluent2SurfaceKind kind) {
        var theme = Theme.from(env);
        var p = theme.palette();
        @Nullable var acrylic = toAcrylicKind(kind);
        if (acrylic != null) {
            Color fallback = Fluent2Acrylic.fallbackColor(theme, acrylic);
            if (theme.appearance() != ThemeAppearance.HIGH_CONTRAST && Fluent2Acrylic.isAcrylicActive(env)) {
                boolean dark = theme.appearance() == ThemeAppearance.DARK;
                return Color.of(fallback.space(), fallback.c0(), fallback.c1(), fallback.c2(), acrylic.tintAlpha(dark));
            }
            return fallback;
        }
        return switch (kind) {
            case MICA -> p.canvas();
            case MICA_ALT, CARD_SECONDARY -> p.surfaceSubtle();
            case CARD -> p.surface();
            case LAYER -> p.surfaceElevated();
            case ACRYLIC_DEFAULT, ACRYLIC_THIN, ACRYLIC_ACCENT -> p.surfaceElevated();
        };
    }

    /// Resolves the hairline/elevation border color for the surface.
    static Color resolveBorderColor(Environment env, Fluent2SurfaceKind kind, boolean enabled) {
        if (!enabled) return Color.TRANSPARENT;
        var theme = Theme.from(env);
        var p = theme.palette();
        if (theme.appearance() == ThemeAppearance.HIGH_CONTRAST) return p.border();
        return switch (kind) {
            case CARD, ACRYLIC_DEFAULT, ACRYLIC_THIN -> p.border();
            case ACRYLIC_ACCENT -> {
                Color accent = p.accent();
                yield Color.of(accent.space(), accent.c0(), accent.c1(), accent.c2(), 0.45f);
            }
            case CARD_SECONDARY, LAYER, MICA, MICA_ALT -> p.borderSubtle();
        };
    }

    /// Maps Acrylic surface kinds to {@link Fluent2Acrylic.AcrylicKind}.
    private static @Nullable Fluent2Acrylic.AcrylicKind toAcrylicKind(Fluent2SurfaceKind kind) {
        return switch (kind) {
            case ACRYLIC_DEFAULT -> Fluent2Acrylic.AcrylicKind.DEFAULT;
            case ACRYLIC_THIN -> Fluent2Acrylic.AcrylicKind.THIN;
            case ACRYLIC_ACCENT -> Fluent2Acrylic.AcrylicKind.ACCENT;
            case MICA, MICA_ALT, CARD, CARD_SECONDARY, LAYER -> null;
        };
    }
}
