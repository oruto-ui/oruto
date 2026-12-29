package org.glavo.oruto.widgets.theme;

import java.util.Objects;
import java.util.function.Function;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.AdaptiveContext;
import org.glavo.oruto.widgets.AdaptiveNavigationMode;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.widgets.AdaptiveNavigationMode.*;

/// Theme defaults for navigation and supporting panes. All distances are positive, finite logical pixels.
@NotNullByDefault
public record AdaptivePolicy(
        Function<AdaptiveContext, AdaptiveNavigationMode> navigationModeResolver,
        float listDetailBreakpoint, float inspectorBreakpoint,
        float drawerWidth, float railWidth, float sidebarWidth, float inspectorWidth) {
    /// Neutral desktop navigation.
    public static final AdaptivePolicy DEFAULT = new AdaptivePolicy(
            desktop(600, 840), 840, 1000, 268, 76, 248, 320);

    /// Compact landscape phones use a rail to preserve vertical space.
    public static final AdaptivePolicy MATERIAL_3 = new AdaptivePolicy(
            ctx -> ctx.isWidthAtLeast(840) ? SIDEBAR
                    : ctx.isWidthAtLeast(600) || (ctx.isLandscape() && ctx.isHeightBelow(480)) ? RAIL : BOTTOM_BAR,
            840, 1000, 320, 80, 280, 320);

    /// Fluent minimal, compact and expanded navigation.
    public static final AdaptivePolicy FLUENT_2 = new AdaptivePolicy(
            desktop(641, 1008), 900, 1008, 320, 48, 260, 320);

    /// Spectrum navigation and property panels.
    public static final AdaptivePolicy SPECTRUM_2 = new AdaptivePolicy(
            desktop(768, 1024), 900, 1024, 280, 64, 240, 300);

    /// Compact tab bar or permanent sidebar.
    public static final AdaptivePolicy APPLE_HIG = new AdaptivePolicy(
            ctx -> ctx.isWidthBelow(700) ? BOTTOM_BAR : SIDEBAR, 700, 960, 280, 72, 240, 300);

    /// Rejects missing resolvers and invalid extents.
    public AdaptivePolicy {
        Objects.requireNonNull(navigationModeResolver);
        validate(listDetailBreakpoint);
        validate(inspectorBreakpoint);
        validate(drawerWidth);
        validate(railWidth);
        validate(sidebarWidth);
        validate(inspectorWidth);
    }

    /// Requires a positive distance.
    private static void validate(float value) {
        if (!(value > 0 && Float.isFinite(value))) throw new IllegalArgumentException("Invalid adaptive extent");
    }

    /// Selects the active theme's policy, tracking dynamic themes.
    public static AdaptivePolicy from(Environment environment) {
        return Objects.requireNonNullElse(Theme.from(environment).extension(AdaptivePolicy.class), DEFAULT);
    }

    /// Selects a drawer, rail or sidebar at the given inclusive thresholds.
    private static Function<AdaptiveContext, AdaptiveNavigationMode> desktop(float rail, float sidebar) {
        return ctx -> ctx.isWidthBelow(rail) ? DRAWER : ctx.isWidthBelow(sidebar) ? RAIL : SIDEBAR;
    }

    /// Returns a copy with a new navigation mode resolver.
    public AdaptivePolicy withNavigationModeResolver(Function<AdaptiveContext, AdaptiveNavigationMode> value) {
        return new AdaptivePolicy(value, listDetailBreakpoint, inspectorBreakpoint,
                drawerWidth, railWidth, sidebarWidth, inspectorWidth);
    }

    /// Returns a copy with a new list detail breakpoint.
    public AdaptivePolicy withListDetailBreakpoint(float value) {
        return new AdaptivePolicy(navigationModeResolver, value, inspectorBreakpoint,
                drawerWidth, railWidth, sidebarWidth, inspectorWidth);
    }

    /// Returns a copy with a new inspector breakpoint.
    public AdaptivePolicy withInspectorBreakpoint(float value) {
        return new AdaptivePolicy(navigationModeResolver, listDetailBreakpoint, value,
                drawerWidth, railWidth, sidebarWidth, inspectorWidth);
    }

    /// Returns a copy with a new drawer width.
    public AdaptivePolicy withDrawerWidth(float value) {
        return new AdaptivePolicy(navigationModeResolver, listDetailBreakpoint, inspectorBreakpoint,
                value, railWidth, sidebarWidth, inspectorWidth);
    }

    /// Returns a copy with a new rail width.
    public AdaptivePolicy withRailWidth(float value) {
        return new AdaptivePolicy(navigationModeResolver, listDetailBreakpoint, inspectorBreakpoint,
                drawerWidth, value, sidebarWidth, inspectorWidth);
    }

    /// Returns a copy with a new sidebar width.
    public AdaptivePolicy withSidebarWidth(float value) {
        return new AdaptivePolicy(navigationModeResolver, listDetailBreakpoint, inspectorBreakpoint,
                drawerWidth, railWidth, value, inspectorWidth);
    }

    /// Returns a copy with a new inspector width.
    public AdaptivePolicy withInspectorWidth(float value) {
        return new AdaptivePolicy(navigationModeResolver, listDetailBreakpoint, inspectorBreakpoint,
                drawerWidth, railWidth, sidebarWidth, value);
    }
}
