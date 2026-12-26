package org.glavo.oruto.core.focus;

import org.jetbrains.annotations.*;

/// Negative tab indices omit the target from sequential traversal.
@NotNullByDefault
@SuppressWarnings("exports")
public record FocusScopeConfig(boolean trapFocus, int tabIndex, boolean rememberLastFocus,
                               boolean autoFocus, boolean inert, FocusBoundaryPolicy boundaryPolicy) {
    /// Natural document order.
    public static final FocusScopeConfig DEFAULT = new FocusScopeConfig(false, 0);

    /// Requires an explicit boundary policy.
    public FocusScopeConfig {
        java.util.Objects.requireNonNull(boundaryPolicy);
    }

    /// Trapped scopes wrap by default.
    public FocusScopeConfig(boolean trapFocus, int tabIndex) {
        this(trapFocus, tabIndex, false, false, false,
                trapFocus ? FocusBoundaryPolicy.WRAP : FocusBoundaryPolicy.EXIT_TO_PARENT);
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

    /// Returns a copy with updated trapFocus.
    public FocusScopeConfig withTrapFocus(boolean value) {
        return new FocusScopeConfig(value, tabIndex, rememberLastFocus, autoFocus, inert,
                boundaryPolicy == FocusBoundaryPolicy.CLAMP ? boundaryPolicy
                        : value ? FocusBoundaryPolicy.WRAP : FocusBoundaryPolicy.EXIT_TO_PARENT);
    }

    /// Returns a copy with updated tabIndex.
    public FocusScopeConfig withTabIndex(int value) {
        return new FocusScopeConfig(trapFocus, value, rememberLastFocus, autoFocus, inert, boundaryPolicy);
    }

    /// Returns a copy with updated rememberLastFocus.
    public FocusScopeConfig withRememberLastFocus(boolean value) {
        return new FocusScopeConfig(trapFocus, tabIndex, value, autoFocus, inert, boundaryPolicy);
    }

    /// Returns a copy with updated autoFocus.
    public FocusScopeConfig withAutoFocus(boolean value) {
        return new FocusScopeConfig(trapFocus, tabIndex, rememberLastFocus, value, inert, boundaryPolicy);
    }

    /// Returns a copy with updated inert.
    public FocusScopeConfig withInert(boolean value) {
        return new FocusScopeConfig(trapFocus, tabIndex, rememberLastFocus, autoFocus, value, boundaryPolicy);
    }

    /// Returns a copy with updated boundaryPolicy.
    public FocusScopeConfig withBoundaryPolicy(FocusBoundaryPolicy value) {
        return new FocusScopeConfig(trapFocus, tabIndex, rememberLastFocus, autoFocus, inert, value);
    }
}
