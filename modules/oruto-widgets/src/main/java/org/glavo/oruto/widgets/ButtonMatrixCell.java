package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable descriptor for one cell (or invisible weighted spacer) inside a {@link ButtonMatrixRow}.
@NotNullByDefault
public record ButtonMatrixCell(
        String id,
        String label,
        @Nullable StandardIcon icon,
        @Nullable String accessibleName,
        float widthWeight,
        boolean checkable,
        boolean disabled,
        boolean hidden,
        boolean repeatable,
        @Nullable ControlVariant variant
) {
    /// Validates cell ID, label, and finite positive weight.
    public ButtonMatrixCell {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(label, "label");
        if (id.isBlank()) throw new IllegalArgumentException("ButtonMatrixCell id must be non-blank");
        if (!Float.isFinite(widthWeight) || widthWeight <= 0f) {
            throw new IllegalArgumentException("ButtonMatrixCell widthWeight must be finite and > 0");
        }
    }

    /// Creates a visible button cell using {@code label} as both ID and text.
    public static ButtonMatrixCell of(String label) {
        return of(label, label);
    }

    /// Creates a visible button cell with an explicit stable ID and display label.
    public static ButtonMatrixCell of(String id, String label) {
        return new ButtonMatrixCell(id, label, null, null, 1f, false, false, false, false, null);
    }

    /// Creates an icon-only button cell with an explicit accessible name.
    public static ButtonMatrixCell icon(String id, StandardIcon icon, String accessibleName) {
        return new ButtonMatrixCell(id, "", Objects.requireNonNull(icon, "icon"),
                Objects.requireNonNull(accessibleName, "accessibleName"), 1f, false, false, false, false, null);
    }

    /// Creates an invisible alignment spacer that still reserves {@code widthWeight} in its row.
    public static ButtonMatrixCell spacer(String id, float widthWeight) {
        return new ButtonMatrixCell(id, "", null, null, widthWeight, false, true, true, false, null);
    }

    /// Returns the resolved accessible name (explicit name, then label, then ID).
    public String resolvedAccessibleName() {
        if (accessibleName != null && !accessibleName.isEmpty()) return accessibleName;
        if (!label.isEmpty()) return label;
        return id;
    }

    /// Returns a copy with updated relative horizontal weight.
    public ButtonMatrixCell weight(float value) {
        return new ButtonMatrixCell(id, label, icon, accessibleName, value,
                checkable, disabled, hidden, repeatable, variant);
    }

    /// Returns a copy with an optional vector icon.
    public ButtonMatrixCell icon(@Nullable StandardIcon value) {
        return new ButtonMatrixCell(id, label, value, accessibleName, widthWeight,
                checkable, disabled, hidden, repeatable, variant);
    }

    /// Returns a copy with an optional semantic emphasis variant.
    public ButtonMatrixCell variant(@Nullable ControlVariant value) {
        return new ButtonMatrixCell(id, label, icon, accessibleName, widthWeight,
                checkable, disabled, hidden, repeatable, value);
    }

    /// Returns a copy controlling whether this cell toggles in {@link ButtonMatrixSelectionMode#NONE}.
    public ButtonMatrixCell checkable(boolean value) {
        return new ButtonMatrixCell(id, label, icon, accessibleName, widthWeight,
                value, disabled, hidden, repeatable, variant);
    }

    /// Returns a copy controlling whether this cell is disabled.
    public ButtonMatrixCell disabled(boolean value) {
        return new ButtonMatrixCell(id, label, icon, accessibleName, widthWeight,
                checkable, value, hidden, repeatable, variant);
    }

    /// Returns a copy controlling hold-to-repeat activation.
    public ButtonMatrixCell repeatable(boolean value) {
        return new ButtonMatrixCell(id, label, icon, accessibleName, widthWeight,
                checkable, disabled, hidden, value, variant);
    }

    /// Returns a copy with an explicit accessible name.
    public ButtonMatrixCell accessibleName(@Nullable String value) {
        return new ButtonMatrixCell(id, label, icon, value, widthWeight,
                checkable, disabled, hidden, repeatable, variant);
    }
}
