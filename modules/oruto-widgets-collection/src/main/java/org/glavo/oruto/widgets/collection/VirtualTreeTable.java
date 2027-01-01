package org.glavo.oruto.widgets.collection;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link VirtualTreeTableWidget}.
@NotNullByDefault
public final class VirtualTreeTable<T> extends AbstractWidgetSpec<VirtualTreeTable<T>> {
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
    /// Optional node filter predicate.
    private final @Nullable Predicate<T> filter;
    /// Optional sibling sort comparator.
    private final @Nullable Comparator<T> sortSiblings;

    /// Full immutable constructor.
    private VirtualTreeTable(
            WidgetModifiers modifiers,
            TreeDataSource<T> model,
            List<? extends TableColumnNode<T>> columnNodes,
            @Nullable String treeColumnId,
            @Nullable SelectionModel<Object> selection,
            @Nullable RowExtentPolicy<TreeRow<T>> rowExtentPolicy,
            @Nullable Float indentStep,
            @Nullable Boolean showTreeGuides,
            @Nullable Predicate<T> filter,
            @Nullable Comparator<T> sortSiblings
    ) {
        super(modifiers);
        this.model = Objects.requireNonNull(model, "model");
        this.columnNodes = List.copyOf(Objects.requireNonNull(columnNodes, "columnNodes"));
        this.treeColumnId = treeColumnId;
        this.selection = selection;
        this.rowExtentPolicy = rowExtentPolicy;
        this.indentStep = indentStep;
        this.showTreeGuides = showTreeGuides;
        this.filter = filter;
        this.sortSiblings = sortSiblings;
    }

    /// Creates a spec over {@code model} and {@code columnNodes}.
    public static <T> VirtualTreeTable<T> of(
            TreeDataSource<T> model,
            List<? extends TableColumnNode<T>> columnNodes
    ) {
        return new VirtualTreeTable<>(WidgetModifiers.EMPTY, model, columnNodes,
                null, null, null, null, null, null, null);
    }

    @Override
    protected VirtualTreeTable<T> withModifiers(WidgetModifiers next) {
        return new VirtualTreeTable<>(next, model, columnNodes, treeColumnId,
                selection, rowExtentPolicy, indentStep, showTreeGuides, filter, sortSiblings);
    }

    /// Returns a copy selecting which column receives indentation and chevron disclosure.
    public VirtualTreeTable<T> treeColumnId(@Nullable String id) {
        return new VirtualTreeTable<>(modifiers, model, columnNodes, id,
                selection, rowExtentPolicy, indentStep, showTreeGuides, filter, sortSiblings);
    }

    /// Returns a copy binding a caller-owned selection model.
    public VirtualTreeTable<T> selection(@Nullable SelectionModel<Object> selection) {
        return new VirtualTreeTable<>(modifiers, model, columnNodes, treeColumnId,
                selection, rowExtentPolicy, indentStep, showTreeGuides, filter, sortSiblings);
    }

    /// Returns a copy configuring fixed or variable {@link RowExtentPolicy}.
    public VirtualTreeTable<T> rowExtentPolicy(RowExtentPolicy<TreeRow<T>> policy) {
        return new VirtualTreeTable<>(modifiers, model, columnNodes, treeColumnId,
                selection, Objects.requireNonNull(policy, "policy"), indentStep, showTreeGuides, filter, sortSiblings);
    }

    /// Returns a copy setting per-level indentation width.
    public VirtualTreeTable<T> indentStep(float step) {
        return new VirtualTreeTable<>(modifiers, model, columnNodes, treeColumnId,
                selection, rowExtentPolicy, step, showTreeGuides, filter, sortSiblings);
    }

    /// Returns a copy toggling subtle vertical tree guides.
    public VirtualTreeTable<T> showTreeGuides(boolean enabled) {
        return new VirtualTreeTable<>(modifiers, model, columnNodes, treeColumnId,
                selection, rowExtentPolicy, indentStep, enabled, filter, sortSiblings);
    }

    /// Returns a copy configuring a node filter predicate.
    public VirtualTreeTable<T> filter(@Nullable Predicate<T> predicate) {
        return new VirtualTreeTable<>(modifiers, model, columnNodes, treeColumnId,
                selection, rowExtentPolicy, indentStep, showTreeGuides, predicate, sortSiblings);
    }

    /// Returns a copy configuring a sibling sort comparator.
    public VirtualTreeTable<T> sortSiblings(@Nullable Comparator<T> comparator) {
        return new VirtualTreeTable<>(modifiers, model, columnNodes, treeColumnId,
                selection, rowExtentPolicy, indentStep, showTreeGuides, filter, comparator);
    }

    @Override
    protected Widget createWidget() {
        var sel = selection != null ? selection : new SelectionModel<>(SelectionMode.SINGLE);
        float rowHeight = rowExtentPolicy instanceof RowExtentPolicy.Fixed<TreeRow<T>> f ? f.rowHeight() : 32f;
        var treeTable = new VirtualTreeTableWidget<>(model, columnNodes, rowHeight, sel, treeColumnId);
        if (rowExtentPolicy != null) treeTable.rowExtentPolicy(rowExtentPolicy);
        if (indentStep != null) treeTable.indentStep(indentStep);
        if (showTreeGuides != null) treeTable.showTreeGuides(showTreeGuides);
        if (filter != null) treeTable.filter(filter);
        if (sortSiblings != null) treeTable.sortSiblings(sortSiblings);
        return treeTable;
    }
}
