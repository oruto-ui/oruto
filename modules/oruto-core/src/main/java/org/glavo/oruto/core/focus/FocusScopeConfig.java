package org.glavo.oruto.core.focus;

import java.util.Objects;
import org.jetbrains.annotations.*;

/// Negative tab indices omit the target from sequential traversal.
@NotNullByDefault
public record FocusScopeConfig(boolean trapFocus, int tabIndex, boolean rememberLastFocus,
                               boolean autoFocus, boolean inert, FocusBoundaryPolicy boundaryPolicy,
                               @Nullable NavigationGroupId navigationGroup,
                               FocusPolicy focusPolicy, FocusScopeRole role,
                               TabNavigationMode tabNavigation) {
    /// Natural document order.
    public static final FocusScopeConfig DEFAULT = new FocusScopeConfig(false, 0);

    /// Validates required non-null policy enums.
    public FocusScopeConfig {
        Objects.requireNonNull(boundaryPolicy, "boundaryPolicy");
        Objects.requireNonNull(focusPolicy, "focusPolicy");
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(tabNavigation, "tabNavigation");
    }

    /// Trapped scopes wrap by default.
    public FocusScopeConfig(boolean trapFocus, int tabIndex) {
        this(trapFocus, tabIndex, false, false, false,
                trapFocus ? FocusBoundaryPolicy.WRAP : FocusBoundaryPolicy.EXIT_TO_PARENT, null,
                FocusPolicy.INHERIT, FocusScopeRole.INHERIT, TabNavigationMode.CONTINUE);
    }

    /// Backward-compatible constructor inheriting focus policy, scope role, and sequential tab mode.
    public FocusScopeConfig(boolean trapFocus, int tabIndex, boolean rememberLastFocus,
                            boolean autoFocus, boolean inert, FocusBoundaryPolicy boundaryPolicy,
                            @Nullable NavigationGroupId navigationGroup) {
        this(trapFocus, tabIndex, rememberLastFocus, autoFocus, inert, boundaryPolicy, navigationGroup,
                FocusPolicy.INHERIT, FocusScopeRole.INHERIT, TabNavigationMode.CONTINUE);
    }

    /// Enables trapFocus on the default scope.
    public static FocusScopeConfig trap() {
        return DEFAULT.withTrapFocus(true);
    }

    /// Enables rememberLastFocus on the default scope.
    public static FocusScopeConfig pane() {
        return DEFAULT.withRememberLastFocus(true);
    }

    /// Enables autoFocus on the default scope.
    public static FocusScopeConfig autoFocusScope() {
        return DEFAULT.withAutoFocus(true);
    }

    /// Enables inert on the default scope.
    public static FocusScopeConfig inertScope() {
        return DEFAULT.withInert(true);
    }

    /// Creates a scope assigning {@code group} to this subtree.
    public static FocusScopeConfig navigationGroup(NavigationGroupId group) {
        return DEFAULT.withNavigationGroup(Objects.requireNonNull(group, "group"));
    }

    /// Non-focus-stealing auxiliary toolbar scope occupying a single sequential tab stop with focus memory.
    public static FocusScopeConfig toolbar() {
        return DEFAULT.withRememberLastFocus(true)
                .withFocusPolicy(FocusPolicy.KEYBOARD_ONLY)
                .withRole(FocusScopeRole.AUXILIARY)
                .withTabNavigation(TabNavigationMode.ONCE);
    }

    /// Auxiliary pane scope preserving {@link FocusManager#lastPrimaryFocus()} and remembering its own last target.
    public static FocusScopeConfig auxiliaryPane() {
        return DEFAULT.withRememberLastFocus(true).withRole(FocusScopeRole.AUXILIARY);
    }

    /// Container occupying a single sequential tab stop while remembering its last focused child.
    public static FocusScopeConfig tabOnce() {
        return DEFAULT.withRememberLastFocus(true).withTabNavigation(TabNavigationMode.ONCE);
    }

    /// Scope that never accepts focus from any input or programmatic request.
    public static FocusScopeConfig neverActivate() {
        return DEFAULT.withFocusPolicy(FocusPolicy.NEVER_ACTIVATE);
    }

    /// Returns a copy with updated trapFocus.
    public FocusScopeConfig withTrapFocus(boolean value) {
        return new FocusScopeConfig(value, tabIndex, rememberLastFocus, autoFocus, inert,
                boundaryPolicy == FocusBoundaryPolicy.CLAMP ? boundaryPolicy
                        : value ? FocusBoundaryPolicy.WRAP : FocusBoundaryPolicy.EXIT_TO_PARENT,
                navigationGroup, focusPolicy, role, tabNavigation);
    }

    /// Returns a copy with updated tabIndex.
    public FocusScopeConfig withTabIndex(int value) {
        return new FocusScopeConfig(trapFocus, value, rememberLastFocus, autoFocus, inert,
                boundaryPolicy, navigationGroup, focusPolicy, role, tabNavigation);
    }

    /// Returns a copy with updated rememberLastFocus.
    public FocusScopeConfig withRememberLastFocus(boolean value) {
        return new FocusScopeConfig(trapFocus, tabIndex, value, autoFocus, inert,
                boundaryPolicy, navigationGroup, focusPolicy, role, tabNavigation);
    }

    /// Returns a copy with updated autoFocus.
    public FocusScopeConfig withAutoFocus(boolean value) {
        return new FocusScopeConfig(trapFocus, tabIndex, rememberLastFocus, value, inert,
                boundaryPolicy, navigationGroup, focusPolicy, role, tabNavigation);
    }

    /// Returns a copy with updated inert.
    public FocusScopeConfig withInert(boolean value) {
        return new FocusScopeConfig(trapFocus, tabIndex, rememberLastFocus, autoFocus, value,
                boundaryPolicy, navigationGroup, focusPolicy, role, tabNavigation);
    }

    /// Returns a copy with updated boundaryPolicy.
    public FocusScopeConfig withBoundaryPolicy(FocusBoundaryPolicy value) {
        return new FocusScopeConfig(trapFocus, tabIndex, rememberLastFocus, autoFocus, inert,
                value, navigationGroup, focusPolicy, role, tabNavigation);
    }

    /// Returns a copy with updated {@code navigationGroup}.
    public FocusScopeConfig withNavigationGroup(@Nullable NavigationGroupId group) {
        return new FocusScopeConfig(trapFocus, tabIndex, rememberLastFocus, autoFocus, inert,
                boundaryPolicy, group, focusPolicy, role, tabNavigation);
    }

    /// Returns a copy with updated {@code focusPolicy}.
    public FocusScopeConfig withFocusPolicy(FocusPolicy value) {
        return new FocusScopeConfig(trapFocus, tabIndex, rememberLastFocus, autoFocus, inert,
                boundaryPolicy, navigationGroup, value, role, tabNavigation);
    }

    /// Returns a copy with updated {@code role}.
    public FocusScopeConfig withRole(FocusScopeRole value) {
        return new FocusScopeConfig(trapFocus, tabIndex, rememberLastFocus, autoFocus, inert,
                boundaryPolicy, navigationGroup, focusPolicy, value, tabNavigation);
    }

    /// Returns a copy with updated {@code tabNavigation}.
    public FocusScopeConfig withTabNavigation(TabNavigationMode value) {
        return new FocusScopeConfig(trapFocus, tabIndex, rememberLastFocus, autoFocus, inert,
                boundaryPolicy, navigationGroup, focusPolicy, role, value);
    }
}
