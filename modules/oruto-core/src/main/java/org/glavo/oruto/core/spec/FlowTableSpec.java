package org.glavo.oruto.core.spec;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.widgets.FlowTable;
import org.glavo.oruto.core.widgets.FlowTableRow;
import org.glavo.oruto.core.widgets.TableLayoutMode;
import org.glavo.oruto.scene.Brush;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link FlowTable}.
@NotNullByDefault
public final class FlowTableSpec extends AbstractWidgetSpec<FlowTableSpec> {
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
    private FlowTableSpec(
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
    public static FlowTableSpec create() {
        return new FlowTableSpec(WidgetModifiers.EMPTY, List.of(), null, null, null, null, null, null, null, null, List.of());
    }

    /// Creates a document table specification populated with {@code rows}.
    public static FlowTableSpec of(FlowTableRow... rows) {
        return of(List.of(rows));
    }

    /// Creates a document table specification populated with {@code rows}.
    public static FlowTableSpec of(List<FlowTableRow> rows) {
        return create().rows(rows);
    }

    @Override
    protected FlowTableSpec withModifiers(WidgetModifiers next) {
        return new FlowTableSpec(next, rows, layoutMode, stretchToWidth, borderWidth, borderColor,
                headerBackground, stripeBackground, cellPaddingInline, cellPaddingBlock, columnWeights);
    }

    /// Returns a copy replacing all rows.
    public FlowTableSpec rows(FlowTableRow... next) {
        return rows(List.of(next));
    }

    /// Returns a copy replacing all rows from a list snapshot.
    public FlowTableSpec rows(List<FlowTableRow> next) {
        return new FlowTableSpec(modifiers, List.copyOf(next), layoutMode, stretchToWidth, borderWidth,
                borderColor, headerBackground, stripeBackground, cellPaddingInline, cellPaddingBlock, columnWeights);
    }

    /// Returns a copy selecting {@link TableLayoutMode}.
    public FlowTableSpec layoutMode(TableLayoutMode mode) {
        return new FlowTableSpec(modifiers, rows, Objects.requireNonNull(mode, "mode"), stretchToWidth,
                borderWidth, borderColor, headerBackground, stripeBackground, cellPaddingInline, cellPaddingBlock, columnWeights);
    }

    /// Returns a copy toggling finite-width stretching.
    public FlowTableSpec stretchToWidth(boolean enabled) {
        return new FlowTableSpec(modifiers, rows, layoutMode, enabled, borderWidth, borderColor,
                headerBackground, stripeBackground, cellPaddingInline, cellPaddingBlock, columnWeights);
    }

    /// Returns a copy setting collapsed border width.
    public FlowTableSpec borderWidth(float width) {
        return new FlowTableSpec(modifiers, rows, layoutMode, stretchToWidth, width, borderColor,
                headerBackground, stripeBackground, cellPaddingInline, cellPaddingBlock, columnWeights);
    }

    /// Returns a copy setting collapsed border color.
    public FlowTableSpec borderColor(Color color) {
        return new FlowTableSpec(modifiers, rows, layoutMode, stretchToWidth, borderWidth,
                Objects.requireNonNull(color, "color"), headerBackground, stripeBackground, cellPaddingInline, cellPaddingBlock, columnWeights);
    }

    /// Returns a copy setting header background fill.
    public FlowTableSpec headerBackground(@Nullable Brush brush) {
        return new FlowTableSpec(modifiers, rows, layoutMode, stretchToWidth, borderWidth, borderColor,
                brush, stripeBackground, cellPaddingInline, cellPaddingBlock, columnWeights);
    }

    /// Returns a copy setting alternating row background fill.
    public FlowTableSpec stripeBackground(@Nullable Brush brush) {
        return new FlowTableSpec(modifiers, rows, layoutMode, stretchToWidth, borderWidth, borderColor,
                headerBackground, brush, cellPaddingInline, cellPaddingBlock, columnWeights);
    }

    /// Returns a copy setting default cell padding.
    public FlowTableSpec cellPadding(float inline, float block) {
        return new FlowTableSpec(modifiers, rows, layoutMode, stretchToWidth, borderWidth, borderColor,
                headerBackground, stripeBackground, inline, block, columnWeights);
    }

    /// Returns a copy setting fixed-mode column weights.
    public FlowTableSpec columnWeights(List<Float> weights) {
        return new FlowTableSpec(modifiers, rows, layoutMode, stretchToWidth, borderWidth, borderColor,
                headerBackground, stripeBackground, cellPaddingInline, cellPaddingBlock, List.copyOf(weights));
    }

    @Override
    protected Widget createWidget() {
        var table = FlowTable.create();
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
