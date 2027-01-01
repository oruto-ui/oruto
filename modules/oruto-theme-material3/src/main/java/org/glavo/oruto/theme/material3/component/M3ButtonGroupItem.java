package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable descriptor for one item inside an {@link M3ButtonGroup}.
///
/// @param <K> stable item key type
/// @param key unique identifier emitted by action and selection callbacks
/// @param label visible caption text (may be empty for icon-only items)
/// @param icon optional resting icon glyph
/// @param selectedIcon optional icon glyph shown when selected (falls back to {@code icon} when null)
/// @param disabled whether this item rejects focus and activation
/// @param tooltip optional descriptive tooltip/accessible hint
/// @param weight flex distribution weight (`1f` default equal-flex, `0f` intrinsic sizing)
@NotNullByDefault
public record M3ButtonGroupItem<K>(
        K key,
        String label,
        @Nullable StandardIcon icon,
        @Nullable StandardIcon selectedIcon,
        boolean disabled,
        @Nullable String tooltip,
        float weight) {
    /// Validates non-null key/label and a finite non-negative flex weight.
    public M3ButtonGroupItem {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(label, "label");
        if (!Float.isFinite(weight) || weight < 0f) {
            throw new IllegalArgumentException("weight must be finite and >= 0");
        }
    }

    /// Creates an enabled equal-weight text item.
    public static <K> M3ButtonGroupItem<K> of(K key, String label) {
        return new M3ButtonGroupItem<>(key, label, null, null, false, null, 1f);
    }

    /// Creates an enabled equal-weight item with a resting icon.
    public static <K> M3ButtonGroupItem<K> of(K key, String label, @Nullable StandardIcon icon) {
        return new M3ButtonGroupItem<>(key, label, icon, null, false, null, 1f);
    }

    /// Creates an enabled equal-weight item with distinct resting and selected icons.
    public static <K> M3ButtonGroupItem<K> of(K key, String label,
                                              @Nullable StandardIcon icon, @Nullable StandardIcon selectedIcon) {
        return new M3ButtonGroupItem<>(key, label, icon, selectedIcon, false, null, 1f);
    }

    /// Returns a copy updating the disabled state.
    public M3ButtonGroupItem<K> withDisabled(boolean disabled) {
        return new M3ButtonGroupItem<>(key, label, icon, selectedIcon, disabled, tooltip, weight);
    }

    /// Returns a copy updating the optional tooltip/accessible hint.
    public M3ButtonGroupItem<K> withTooltip(@Nullable String tooltip) {
        return new M3ButtonGroupItem<>(key, label, icon, selectedIcon, disabled, tooltip, weight);
    }

    /// Returns a copy updating the flex distribution weight (`0f` for intrinsic sizing).
    public M3ButtonGroupItem<K> withWeight(float weight) {
        return new M3ButtonGroupItem<>(key, label, icon, selectedIcon, disabled, tooltip, weight);
    }
}
