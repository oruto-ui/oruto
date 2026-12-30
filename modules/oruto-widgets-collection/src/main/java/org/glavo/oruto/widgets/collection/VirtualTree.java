package org.glavo.oruto.widgets.collection;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link VirtualTreeWidget}.
///
/// Materializes an independent {@link VirtualTreeWidget} on every {@link #materialize()} invocation.
@NotNullByDefault
public final class VirtualTree<T> extends AbstractWidgetSpec<VirtualTree<T>> {
    /// Hierarchical data source.
    private final TreeDataSource<T> model;
    /// Fixed row height in logical units.
    private final float rowHeight;
    /// Vertical overscan distance.
    private final float overscanExtent;
    /// Per-commit realization limit.
    private final int maxRealizationsPerCommit;
    /// Optional caller-owned selection model.
    private final @Nullable SelectionModel<Object> selection;
    /// Optional vertical scroll controller.
    private final @Nullable ScrollController controller;

    /// Full immutable constructor.
    private VirtualTree(
            WidgetModifiers modifiers,
            TreeDataSource<T> model,
            float rowHeight,
            float overscanExtent,
            int maxRealizationsPerCommit,
            @Nullable SelectionModel<Object> selection,
            @Nullable ScrollController controller
    ) {
        super(modifiers);
        this.model = Objects.requireNonNull(model, "model");
        this.rowHeight = rowHeight;
        this.overscanExtent = overscanExtent;
        this.maxRealizationsPerCommit = maxRealizationsPerCommit;
        this.selection = selection;
        this.controller = controller;
    }

    /// Creates a declarative virtual tree over {@code model}.
    public static <T> VirtualTree<T> of(TreeDataSource<T> model) {
        return new VirtualTree<>(WidgetModifiers.EMPTY, model, 32f, 32f, 32, null, null);
    }

    @Override
    protected VirtualTree<T> withModifiers(WidgetModifiers next) {
        return new VirtualTree<>(next, model, rowHeight, overscanExtent, maxRealizationsPerCommit, selection, controller);
    }

    /// Returns a copy setting fixed row height.
    public VirtualTree<T> rowHeight(float rowHeight) {
        return new VirtualTree<>(modifiers, model, rowHeight, overscanExtent, maxRealizationsPerCommit, selection, controller);
    }

    /// Returns a copy setting vertical overscan distance.
    public VirtualTree<T> overscanExtent(float extent) {
        return new VirtualTree<>(modifiers, model, rowHeight, extent, maxRealizationsPerCommit, selection, controller);
    }

    /// Returns a copy setting per-commit realization limit.
    public VirtualTree<T> maxRealizationsPerCommit(int limit) {
        return new VirtualTree<>(modifiers, model, rowHeight, overscanExtent, limit, selection, controller);
    }

    /// Returns a copy binding a caller-owned {@link SelectionModel}.
    public VirtualTree<T> selection(@Nullable SelectionModel<Object> selection) {
        return new VirtualTree<>(modifiers, model, rowHeight, overscanExtent, maxRealizationsPerCommit, selection, controller);
    }

    /// Returns a copy binding an optional vertical {@link ScrollController}.
    public VirtualTree<T> controller(@Nullable ScrollController controller) {
        return new VirtualTree<>(modifiers, model, rowHeight, overscanExtent, maxRealizationsPerCommit, selection, controller);
    }

    @Override
    protected Widget createWidget() {
        var sel = selection != null ? selection : new SelectionModel<>(SelectionMode.SINGLE);
        var tree = new VirtualTreeWidget<>(model, rowHeight, overscanExtent, maxRealizationsPerCommit, sel);
        if (controller != null) tree.controller(controller);
        return tree;
    }
}
