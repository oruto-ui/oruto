package org.glavo.oruto.widgets.collection;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link VirtualTreeTable}.
@NotNullByDefault
public final class VirtualTreeTableSpec<T> extends AbstractWidgetSpec<VirtualTreeTableSpec<T>> {
    /// Hierarchical data source.
    private final TreeDataSource<T> model;
    /// Flat or nested grouped column nodes.
    private final @Unmodifiable List<TableColumnNode<T>> columnNodes;
    /// Optional explicit tree column id.
    private final @Nullable String treeColumnId;
    /// Optional caller-owned selection model.
    private final @Nullable SelectionModel<Object> selection;
    /// Optional row height sizing policy.
    private final @Nullable RowExtentPolicy<TreeRow<T>> rowExtentPolicy;
    /// Optional indentation step per level.
    private final @Nullable Float indentStep;
    /// Optional guide line toggle.
    private final @Nullable Boolean showTreeGuides;

    /// Full immutable constructor.
    private VirtualTreeTableSpec(
            WidgetModifiers modifiers,
            TreeDataSource<T> model,
            List<? extends TableColumnNode<T>> columnNodes,
            @Nullable String treeColumnId,
            @Nullable SelectionModel<Object> selection,
            @Nullable RowExtentPolicy<TreeRow<T>> rowExtentPolicy,
            @Nullable Float indentStep,
            @Nullable Boolean showTreeGuides
    ) {
        super(modifiers);
        this.model = Objects.requireNonNull(model, "model");
        this.columnNodes = List.copyOf(Objects.requireNonNull(columnNodes, "columnNodes"));
        this.treeColumnId = treeColumnId;
        this.selection = selection;
        this.rowExtentPolicy = rowExtentPolicy;
        this.indentStep = indentStep;
        this.showTreeGuides = showTreeGuides;
    }

    /// Creates a spec over {@code model} and {@code columnNodes}.
    public static <T> VirtualTreeTableSpec<T> of(
            TreeDataSource<T> model,
            List<? extends TableColumnNode<T>> columnNodes
    ) {
        return new VirtualTreeTableSpec<>(WidgetModifiers.EMPTY, model, columnNodes,
                null, null, null, null, null);
    }

    @Override
    protected VirtualTreeTableSpec<T> withModifiers(WidgetModifiers next) {
        return new VirtualTreeTableSpec<>(next, model, columnNodes, treeColumnId,
                selection, rowExtentPolicy, indentStep, showTreeGuides);
    }

    /// Returns a copy selecting which column receives indentation and chevron disclosure.
    public VirtualTreeTableSpec<T> treeColumnId(@Nullable String id) {
        return new VirtualTreeTableSpec<>(modifiers, model, columnNodes, id,
                selection, rowExtentPolicy, indentStep, showTreeGuides);
    }

    /// Returns a copy binding a caller-owned selection model.
    public VirtualTreeTableSpec<T> selection(@Nullable SelectionModel<Object> selection) {
        return new VirtualTreeTableSpec<>(modifiers, model, columnNodes, treeColumnId,
                selection, rowExtentPolicy, indentStep, showTreeGuides);
    }

    /// Returns a copy configuring fixed or variable {@link RowExtentPolicy}.
    public VirtualTreeTableSpec<T> rowExtentPolicy(RowExtentPolicy<TreeRow<T>> policy) {
        return new VirtualTreeTableSpec<>(modifiers, model, columnNodes, treeColumnId,
                selection, Objects.requireNonNull(policy, "policy"), indentStep, showTreeGuides);
    }

    /// Returns a copy setting per-level indentation width.
    public VirtualTreeTableSpec<T> indentStep(float step) {
        return new VirtualTreeTableSpec<>(modifiers, model, columnNodes, treeColumnId,
                selection, rowExtentPolicy, step, showTreeGuides);
    }

    /// Returns a copy toggling subtle vertical tree guides.
    public VirtualTreeTableSpec<T> showTreeGuides(boolean enabled) {
        return new VirtualTreeTableSpec<>(modifiers, model, columnNodes, treeColumnId,
                selection, rowExtentPolicy, indentStep, enabled);
    }

    @Override
    protected Widget createWidget() {
        var sel = selection != null ? selection : new SelectionModel<>(SelectionMode.SINGLE);
        float rowHeight = rowExtentPolicy instanceof RowExtentPolicy.Fixed<TreeRow<T>> f ? f.rowHeight() : 32f;
        var treeTable = new VirtualTreeTable<>(model, columnNodes, rowHeight, sel, treeColumnId);
        if (rowExtentPolicy != null) treeTable.rowExtentPolicy(rowExtentPolicy);
        if (indentStep != null) treeTable.indentStep(indentStep);
        if (showTreeGuides != null) treeTable.showTreeGuides(showTreeGuides);
        return treeTable;
    }
}
