package org.glavo.oruto.core.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.scene.Brush;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable row descriptor for a document {@link FlowTableWidget}.
///
/// @param cells      ordered cell descriptors in this row
/// @param header     whether this row uses header styling
/// @param background optional explicit row background overriding table header/stripe fills
@NotNullByDefault
public record FlowTableRow(
        @Unmodifiable List<FlowTableCell> cells,
        boolean header,
        @Nullable Brush background
) {
    /// Copies and validates cell list.
    public FlowTableRow {
        cells = List.copyOf(Objects.requireNonNull(cells, "cells"));
    }

    /// Creates a body row from explicit cell descriptors.
    public static FlowTableRow of(FlowTableCell... cells) {
        return new FlowTableRow(List.of(cells), false, null);
    }

    /// Creates a body row from a list of cell descriptors.
    public static FlowTableRow of(List<FlowTableCell> cells) {
        return new FlowTableRow(cells, false, null);
    }

    /// Creates a body row wrapping each {@link WidgetSpec} in a default {@link FlowTableCell}.
    public static FlowTableRow cells(WidgetSpec... contents) {
        var list = new ArrayList<FlowTableCell>(contents.length);
        for (var content : contents) {
            list.add(FlowTableCell.of(content));
        }
        return new FlowTableRow(list, false, null);
    }

    /// Creates a header row wrapping each {@link WidgetSpec} in a header {@link FlowTableCell}.
    public static FlowTableRow header(WidgetSpec... contents) {
        var list = new ArrayList<FlowTableCell>(contents.length);
        for (var content : contents) {
            list.add(FlowTableCell.header(content));
        }
        return new FlowTableRow(list, true, null);
    }

    /// Returns a copy with header flag updated.
    public FlowTableRow header(boolean isHeader) {
        return new FlowTableRow(cells, isHeader, background);
    }

    /// Returns a copy with an explicit row background brush.
    public FlowTableRow background(@Nullable Brush brush) {
        return new FlowTableRow(cells, header, brush);
    }
}
