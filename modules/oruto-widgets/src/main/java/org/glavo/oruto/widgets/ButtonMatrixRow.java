package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable horizontal row of weighted {@link ButtonMatrixCell} entries inside a {@link ButtonMatrixWidget}.
@NotNullByDefault
public record ButtonMatrixRow(@Unmodifiable List<ButtonMatrixCell> cells, float heightWeight) {
    /// Validates non-empty cells and finite positive row weight.
    public ButtonMatrixRow {
        cells = List.copyOf(Objects.requireNonNull(cells, "cells"));
        if (cells.isEmpty()) throw new IllegalArgumentException("ButtonMatrixRow must contain at least one cell");
        if (!Float.isFinite(heightWeight) || heightWeight <= 0f) {
            throw new IllegalArgumentException("ButtonMatrixRow heightWeight must be finite and > 0");
        }
    }

    /// Creates a row with default unit height weight.
    public static ButtonMatrixRow of(ButtonMatrixCell... cells) {
        return new ButtonMatrixRow(List.of(cells), 1f);
    }

    /// Creates a row from a list of cells with default unit height weight.
    public static ButtonMatrixRow of(List<ButtonMatrixCell> cells) {
        return new ButtonMatrixRow(cells, 1f);
    }

    /// Convenience factory turning text labels into unit-weight cells.
    public static ButtonMatrixRow labels(String... labels) {
        var list = new ArrayList<ButtonMatrixCell>(labels.length);
        for (String label : labels) {
            list.add(ButtonMatrixCell.of(label));
        }
        return new ButtonMatrixRow(list, 1f);
    }

    /// Returns a copy with an explicit relative row height weight.
    public ButtonMatrixRow heightWeight(float value) {
        return new ButtonMatrixRow(cells, value);
    }
}
