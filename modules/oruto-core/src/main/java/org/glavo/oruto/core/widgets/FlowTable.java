package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.scene.Brush;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link FlowTableWidget}.
@NotNullByDefault
public final class FlowTable extends AbstractWidgetSpec<FlowTable> {
    /// Immutable row definitions.
    private final @Unmodifiable List<FlowTableRow> rows;
    /// Optional column layout mode.
    private final @Nullable TableLayoutMode layoutMode;
    /// Optional stretch flag.
    private final @Nullable Boolean stretchToWidth;
    /// Optional collapsed border width.
    private final @Nullable Float borderWidth;
    /// Optional border color.
    private final @Nullable Color borderColor;
    /// Optional header background brush.
    private final @Nullable Brush headerBackground;
    /// Optional alternating body row background brush.
    private final @Nullable Brush stripeBackground;
    /// Optional default cell inline padding.
    private final @Nullable Float cellPaddingInline;
    /// Optional default cell block padding.
    private final @Nullable Float cellPaddingBlock;
    /// Optional fixed-mode column weights.
    private final @Unmodifiable List<Float> columnWeights;

    /// Full immutable constructor.
    private FlowTable(
            WidgetModifiers modifiers,
            @Unmodifiable List<FlowTableRow> rows,
            @Nullable TableLayoutMode layoutMode,
            @Nullable Boolean stretchToWidth,
            @Nullable Float borderWidth,
            @Nullable Color borderColor,
            @Nullable Brush headerBackground,
            @Nullable Brush stripeBackground,
            @Nullable Float cellPaddingInline,
            @Nullable Float cellPaddingBlock,
            @Unmodifiable List<Float> columnWeights
    ) {
        super(modifiers);
        this.rows = rows;
        this.layoutMode = layoutMode;
        this.stretchToWidth = stretchToWidth;
        this.borderWidth = borderWidth;
        this.borderColor = borderColor;
        this.headerBackground = headerBackground;
        this.stripeBackground = stripeBackground;
        this.cellPaddingInline = cellPaddingInline;
        this.cellPaddingBlock = cellPaddingBlock;
        this.columnWeights = columnWeights;
    }

    /// Creates an empty document table specification.
    public static FlowTable create() {
        return new FlowTable(WidgetModifiers.EMPTY, List.of(), null, null, null, null, null, null, null, null, List.of());
    }

    /// Creates a document table specification populated with {@code rows}.
    public static FlowTable of(FlowTableRow... rows) {
        return of(List.of(rows));
    }

    /// Creates a document table specification populated with {@code rows}.
    public static FlowTable of(List<FlowTableRow> rows) {
        return create().rows(rows);
    }

    @Override
    protected FlowTable withModifiers(WidgetModifiers next) {
        return new FlowTable(next, rows, layoutMode, stretchToWidth, borderWidth, borderColor,
                headerBackground, stripeBackground, cellPaddingInline, cellPaddingBlock, columnWeights);
    }

    /// Returns a copy replacing all rows.
    public FlowTable rows(FlowTableRow... next) {
        return rows(List.of(next));
    }

    /// Returns a copy replacing all rows from a list snapshot.
    public FlowTable rows(List<FlowTableRow> next) {
        return new FlowTable(modifiers, List.copyOf(next), layoutMode, stretchToWidth, borderWidth,
                borderColor, headerBackground, stripeBackground, cellPaddingInline, cellPaddingBlock, columnWeights);
    }

    /// Returns a copy selecting {@link TableLayoutMode}.
    public FlowTable layoutMode(TableLayoutMode mode) {
        return new FlowTable(modifiers, rows, Objects.requireNonNull(mode, "mode"), stretchToWidth,
                borderWidth, borderColor, headerBackground, stripeBackground, cellPaddingInline, cellPaddingBlock, columnWeights);
    }

    /// Returns a copy toggling finite-width stretching.
    public FlowTable stretchToWidth(boolean enabled) {
        return new FlowTable(modifiers, rows, layoutMode, enabled, borderWidth, borderColor,
                headerBackground, stripeBackground, cellPaddingInline, cellPaddingBlock, columnWeights);
    }

    /// Returns a copy setting collapsed border width.
    public FlowTable borderWidth(float width) {
        return new FlowTable(modifiers, rows, layoutMode, stretchToWidth, width, borderColor,
                headerBackground, stripeBackground, cellPaddingInline, cellPaddingBlock, columnWeights);
    }

    /// Returns a copy setting collapsed border color.
    public FlowTable borderColor(Color color) {
        return new FlowTable(modifiers, rows, layoutMode, stretchToWidth, borderWidth,
                Objects.requireNonNull(color, "color"), headerBackground, stripeBackground, cellPaddingInline, cellPaddingBlock, columnWeights);
    }

    /// Returns a copy setting header background fill.
    public FlowTable headerBackground(@Nullable Brush brush) {
        return new FlowTable(modifiers, rows, layoutMode, stretchToWidth, borderWidth, borderColor,
                brush, stripeBackground, cellPaddingInline, cellPaddingBlock, columnWeights);
    }

    /// Returns a copy setting alternating row background fill.
    public FlowTable stripeBackground(@Nullable Brush brush) {
        return new FlowTable(modifiers, rows, layoutMode, stretchToWidth, borderWidth, borderColor,
                headerBackground, brush, cellPaddingInline, cellPaddingBlock, columnWeights);
    }

    /// Returns a copy setting default cell padding.
    public FlowTable cellPadding(float inline, float block) {
        return new FlowTable(modifiers, rows, layoutMode, stretchToWidth, borderWidth, borderColor,
                headerBackground, stripeBackground, inline, block, columnWeights);
    }

    /// Returns a copy setting fixed-mode column weights.
    public FlowTable columnWeights(List<Float> weights) {
        return new FlowTable(modifiers, rows, layoutMode, stretchToWidth, borderWidth, borderColor,
                headerBackground, stripeBackground, cellPaddingInline, cellPaddingBlock, List.copyOf(weights));
    }

    @Override
    protected Widget createWidget() {
        var table = FlowTableWidget.create();
        if (layoutMode != null) table.layoutMode(layoutMode);
        if (stretchToWidth != null) table.stretchToWidth(stretchToWidth);
        if (borderWidth != null) table.borderWidth(borderWidth);
        if (borderColor != null) table.borderColor(borderColor);
        if (headerBackground != null) table.headerBackground(headerBackground);
        if (stripeBackground != null) table.stripeBackground(stripeBackground);
        if (cellPaddingInline != null && cellPaddingBlock != null) {
            table.cellPadding(cellPaddingInline, cellPaddingBlock);
        }
        if (!columnWeights.isEmpty()) table.columnWeights(columnWeights);
        if (!rows.isEmpty()) table.rows(rows);
        return table;
    }
}
