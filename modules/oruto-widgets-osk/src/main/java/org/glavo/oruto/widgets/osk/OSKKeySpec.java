package org.glavo.oruto.widgets.osk;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable definition of one virtual keycap.
@NotNullByDefault
public record OSKKeySpec(
        String label,
        @Nullable String shiftedLabel,
        OSKKeyAction action,
        float widthWeight,
        boolean repeatable,
        @Nullable String semanticName
) {
    /// Validates label, action, and layout weight.
    public OSKKeySpec {
        Objects.requireNonNull(label);
        Objects.requireNonNull(action);
        if (!Float.isFinite(widthWeight) || widthWeight <= 0f) {
            throw new IllegalArgumentException("Key widthWeight must be positive and finite");
        }
    }

    /// Creates a standard unit-width text key with distinct unshifted and shifted labels.
    public static OSKKeySpec text(String label, @Nullable String shiftedLabel) {
        return new OSKKeySpec(label, shiftedLabel, new OSKKeyAction.Text(label), 1f, false, label);
    }

    /// Creates a weighted text key inserting the exact provided label.
    public static OSKKeySpec text(String label, float widthWeight) {
        return new OSKKeySpec(label, null, new OSKKeyAction.Text(label), widthWeight, false, label);
    }

    /// Creates an action key with the given display label, width weight, and auto-repeat flag.
    public static OSKKeySpec action(String label, OSKKeyAction action, float widthWeight, boolean repeatable) {
        return new OSKKeySpec(label, null, action, widthWeight, repeatable, label);
    }

    /// Creates an action key with an explicit accessibility semantic name.
    public static OSKKeySpec action(String label, OSKKeyAction action, float widthWeight, boolean repeatable,
                                    String semanticName) {
        return new OSKKeySpec(label, null, action, widthWeight, repeatable, semanticName);
    }

    /// Effective text/label for the given shift state.
    public String effectiveLabel(boolean shifted) {
        return shifted && shiftedLabel != null ? shiftedLabel : label;
    }

    /// Effective semantic label announced to assistive technology.
    public String accessibleName(boolean shifted) {
        if (semanticName != null && !semanticName.isBlank()) {
            return shifted && shiftedLabel != null && semanticName.equals(label) ? shiftedLabel : semanticName;
        }
        return effectiveLabel(shifted);
    }
}
