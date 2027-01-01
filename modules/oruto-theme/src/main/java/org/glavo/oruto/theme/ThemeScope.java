package org.glavo.oruto.theme;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusVisualStyle;
import org.glavo.oruto.core.interaction.Indication;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative subtree boundary that atomically overlays {@link Theme#KEY},
/// its owned {@link org.glavo.oruto.core.control.ControlSkinProvider}, {@link org.glavo.oruto.core.style.StyleSheet#THEME},
/// and (when active on the parent environment) a contrast-synced {@link Environment#FOCUS_VISUAL_STYLE}.
@NotNullByDefault
public final class ThemeScope extends AbstractWidgetSpec<ThemeScope> {
    /// Optional explicit static or dynamic theme overriding the inherited theme.
    private final @Nullable Theme fixedTheme;
    /// Optional reactive theme transformation applied to the inherited theme.
    private final @Nullable UnaryOperator<Theme> transform;
    /// Wrapped subtree specification.
    private final WidgetSpec child;
    /// When `true`, forces {@link Environment#HIGH_CONTRAST} to `false` inside this scope.
    private final boolean isolateHighContrast;

    /// Initializes a theme scope specification.
    private ThemeScope(WidgetModifiers modifiers, @Nullable Theme fixedTheme,
                       @Nullable UnaryOperator<Theme> transform, WidgetSpec child, boolean isolateHighContrast) {
        super(modifiers);
        this.fixedTheme = fixedTheme;
        this.transform = transform;
        this.child = Objects.requireNonNull(child, "child");
        this.isolateHighContrast = isolateHighContrast;
    }

    /// Creates a scope applying a fixed {@link Theme} snapshot to {@code child}.
    public static ThemeScope of(Theme theme, WidgetSpec child) {
        return new ThemeScope(WidgetModifiers.EMPTY, Objects.requireNonNull(theme, "theme"), null, child, false);
    }

    /// Creates a scope applying a reactive {@link ReadableSignal<Theme>} to {@code child} without remounting.
    public static ThemeScope of(ReadableSignal<Theme> theme, WidgetSpec child) {
        Objects.requireNonNull(theme, "theme");
        return new ThemeScope(WidgetModifiers.EMPTY, Theme.dynamic(theme), null, child, false);
    }

    /// Creates a scope overriding only the inherited theme's {@link ThemeAppearance}.
    public static ThemeScope appearance(ThemeAppearance appearance, WidgetSpec child) {
        Objects.requireNonNull(appearance, "appearance");
        return derive(current -> current.withAppearance(appearance), child);
    }

    /// Creates a scope overriding only the inherited theme's {@link Density}.
    public static ThemeScope density(Density density, WidgetSpec child) {
        Objects.requireNonNull(density, "density");
        return derive(current -> current.withDensity(density), child);
    }

    /// Creates a scope transforming only the inherited theme's {@link ThemePalette} while preserving all extensions.
    public static ThemeScope palette(UnaryOperator<ThemePalette> transform, WidgetSpec child) {
        Objects.requireNonNull(transform, "transform");
        return derive(current -> current.withPalette(
                Objects.requireNonNull(transform.apply(current.palette()), "ThemeScope palette transform returned null")),
                child);
    }

    /// Creates a scope transforming only the inherited theme's {@link ThemeMetrics} while preserving all extensions.
    public static ThemeScope metrics(UnaryOperator<ThemeMetrics> transform, WidgetSpec child) {
        Objects.requireNonNull(transform, "transform");
        return derive(current -> current.withMetrics(
                Objects.requireNonNull(transform.apply(current.metrics()), "ThemeScope metrics transform returned null")),
                child);
    }

    /// Cached derived skin registry preserving identity when parent skins are unchanged across appearance switches.
    @NotNullByDefault
    private record SkinOverrideCache(SkinRegistry parent, SkinRegistry derived) {}

    /// Creates a scope overriding one concrete control type's skin while inheriting all other skins and extensions.
    public static <C extends Control<?, ?>> ThemeScope skin(Class<C> controlType, ControlSkinFactory<C> factory,
                                                            WidgetSpec child) {
        Objects.requireNonNull(controlType, "controlType");
        Objects.requireNonNull(factory, "factory");
        var cache = new AtomicReference<@Nullable SkinOverrideCache>();
        return derive(current -> {
            var parentSkins = current.skins();
            @Nullable var existing = cache.get();
            if (existing != null && existing.parent() == parentSkins) {
                return current.withSkins(existing.derived());
            }
            var derived = parentSkins.with(controlType, factory);
            cache.set(new SkinOverrideCache(parentSkins, derived));
            return current.withSkins(derived);
        }, child);
    }

    /// Creates a scope reactively deriving a local theme from the inherited theme.
    public static ThemeScope derive(UnaryOperator<Theme> transform, WidgetSpec child) {
        return new ThemeScope(WidgetModifiers.EMPTY, null,
                Objects.requireNonNull(transform, "transform"), child, false);
    }

    /// Controls whether {@link Environment#HIGH_CONTRAST} is forced off inside this scope
    /// (for explicit light/dark theme preview islands).
    public ThemeScope isolateHighContrast(boolean enabled) {
        if (isolateHighContrast == enabled) return this;
        return new ThemeScope(modifiers, fixedTheme, transform, child, enabled);
    }

    @Override
    protected ThemeScope withModifiers(WidgetModifiers next) {
        return new ThemeScope(next, fixedTheme, transform, child, isolateHighContrast);
    }

    @Override
    protected Widget createWidget() {
        return new ThemeScopeWidget(fixedTheme, transform, child.materialize(), isolateHighContrast);
    }

    /// Host widget applying the atomic theme overlay directly via {@link #childEnvironment()},
    /// memoizing derived dynamic themes per parent environment and keeping
    /// {@link Environment#FOCUS_VISUAL_STYLE} synchronized across live dynamic theme updates.
    @NotNullByDefault
    private static final class ThemeScopeWidget extends ContainerWidget {
        /// Optional explicit theme supplied by {@link ThemeScope#of}.
        private final @Nullable Theme fixedTheme;
        /// Optional transform supplied by {@link ThemeScope#derive}.
        private final @Nullable UnaryOperator<Theme> transform;
        /// Whether forced-colors high contrast is suppressed inside this scope.
        private final boolean isolateHighContrast;

        /// Cached parent theme reference for memoizing derived dynamic themes.
        private @Nullable Theme cachedParentTheme;
        /// Cached parent high-contrast state for memoizing derived dynamic themes.
        private boolean cachedParentHighContrast;
        /// Memoized theme instance bound into the child environment.
        private @Nullable Theme cachedBoundTheme;
        /// Last synced dual-ring primary color observed from the active theme.
        private @Nullable Color lastFocusPrimary;
        /// Last synced dual-ring secondary color observed from the active theme.
        private @Nullable Color lastFocusSecondary;
        /// Last synced default indication observed from the active theme.
        private @Nullable Indication lastIndication;

        ThemeScopeWidget(@Nullable Theme fixedTheme, @Nullable UnaryOperator<Theme> transform,
                         Widget content, boolean isolateHighContrast) {
            this.fixedTheme = fixedTheme;
            this.transform = transform;
            this.isolateHighContrast = isolateHighContrast;
            children(content);
        }

        /// Computes and memoizes the overlaid descendant environment for the inherited parent snapshot.
        @Override
        protected Environment childEnvironment() {
            Environment effectiveParent = isolateHighContrast
                    ? environment().with(Environment.HIGH_CONTRAST, false)
                    : environment();
            Theme bound = resolveBoundTheme(effectiveParent);
            cachedBoundTheme = bound;
            Environment result = bound.overlayOnto(effectiveParent);
            lastIndication = result.get(Environment.INDICATION);
            @Nullable FocusVisualStyle syncedFocus = result.get(Environment.FOCUS_VISUAL_STYLE);
            if (syncedFocus != null) {
                lastFocusPrimary = syncedFocus.primaryColor();
                lastFocusSecondary = syncedFocus.secondaryColor();
            } else {
                lastFocusPrimary = null;
                lastFocusSecondary = null;
            }
            return result;
        }

        /// Resolves the theme to install, memoizing derived dynamic wrappers when parent inputs match.
        private Theme resolveBoundTheme(Environment effectiveParent) {
            if (fixedTheme != null) return fixedTheme;
            Theme parentTheme = effectiveParent.get(Theme.KEY);
            boolean parentHc = effectiveParent.get(Environment.HIGH_CONTRAST);
            if (cachedBoundTheme != null && cachedParentTheme == parentTheme && cachedParentHighContrast == parentHc) {
                return cachedBoundTheme;
            }
            cachedParentTheme = parentTheme;
            cachedParentHighContrast = parentHc;
            UnaryOperator<Theme> fn = Objects.requireNonNull(transform);
            return Theme.dynamic(Signal.computed(() -> Objects.requireNonNull(
                    fn.apply(Theme.from(effectiveParent)), "ThemeScope transform returned null")));
        }

        /// Refreshes {@link Environment#FOCUS_VISUAL_STYLE} after commit if a dynamic theme switches colors.
        @Override
        protected void onMount() {
            super.onMount();
            postEffect(() -> {
                @Nullable Theme bound = cachedBoundTheme;
                if (bound == null) return;
                // Read through Theme.from on the overlaid env to track dynamic theme updates.
                var env = isolateHighContrast
                        ? environment().with(Environment.HIGH_CONTRAST, false)
                        : environment();
                var active = Theme.from(env.with(Theme.KEY, bound));
                @Nullable Indication themeIndication = active.extension(Indication.class);
                Indication nextIndication = themeIndication != null ? themeIndication : StateLayerIndication.INSTANCE;
                boolean indicationChanged = nextIndication != lastIndication;
                @Nullable FocusVisualStyle parentFocus = env.get(Environment.FOCUS_VISUAL_STYLE);
                if (parentFocus == null) {
                    if (indicationChanged) refreshChildEnvironment();
                    return;
                }
                var nextPrimary = active.palette().focusRing();
                var nextSecondary = active.palette().canvas();
                if (indicationChanged || !nextPrimary.equals(lastFocusPrimary) || !nextSecondary.equals(lastFocusSecondary)) {
                    refreshChildEnvironment();
                }
            });
        }
    }
}
