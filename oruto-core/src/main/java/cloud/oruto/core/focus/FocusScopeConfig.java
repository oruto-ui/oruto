package cloud.oruto.core.focus;

import org.jetbrains.annotations.NotNullByDefault;

/// A trapped subtree wraps traversal. Negative tab indices omit a target from sequential traversal.
@SuppressWarnings("exports")
@NotNullByDefault
public record FocusScopeConfig(boolean trapFocus, int tabIndex) {
    /// Natural document order.
    public static final FocusScopeConfig DEFAULT = new FocusScopeConfig(false, 0);
}
