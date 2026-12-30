package org.glavo.oruto.widgets.collection;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable nested header group spanning one or more child {@link TableColumnNode}s.
///
/// When {@link #pin()} is specified, all descendant leaf columns must share the same pin zone so a
/// header group never splits across pinned and scrollable regions.
@NotNullByDefault
public record TableColumnGroup<T>(
        String id,
        String title,
        @Unmodifiable List<TableColumnNode<T>> children,
        @Nullable ColumnPin pin
) implements TableColumnNode<T> {
    /// Validates non-empty children and pin consistency across descendants.
    public TableColumnGroup {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(title, "title");
        children = List.copyOf(Objects.requireNonNull(children, "children"));
        if (children.isEmpty()) {
            throw new IllegalArgumentException("Column group must contain at least one child: " + id);
        }
        if (pin != null) {
            validatePin(children, pin, id);
        }
    }

    private static <T> void validatePin(List<TableColumnNode<T>> nodes, ColumnPin expected, String groupId) {
        for (var node : nodes) {
            switch (node) {
                case TableColumn<T> leaf -> {
                    if (leaf.pin() != expected) {
                        throw new IllegalArgumentException("Column '" + leaf.id() + "' pin " + leaf.pin()
                                + " conflicts with group '" + groupId + "' pin " + expected);
                    }
                }
                case TableColumnGroup<T> sub -> {
                    if (sub.pin() != null && sub.pin() != expected) {
                        throw new IllegalArgumentException("Subgroup '" + sub.id() + "' pin " + sub.pin()
                                + " conflicts with group '" + groupId + "' pin " + expected);
                    }
                    validatePin(sub.children(), expected, groupId);
                }
            }
        }
    }

    /// Creates an unpinned column group containing {@code children}.
    @SafeVarargs
    public static <T> TableColumnGroup<T> of(String id, String title, TableColumnNode<T>... children) {
        return new TableColumnGroup<>(id, title, List.of(children), null);
    }

    /// Creates an unpinned column group containing {@code children}.
    public static <T> TableColumnGroup<T> of(String id, String title, List<TableColumnNode<T>> children) {
        return new TableColumnGroup<>(id, title, children, null);
    }

    /// Returns a copy enforcing {@code nextPin} across all descendant leaf columns.
    public TableColumnGroup<T> withPin(@Nullable ColumnPin nextPin) {
        return new TableColumnGroup<>(id, title, children, nextPin);
    }

    @Override
    public @Nullable ColumnPin effectivePin() {
        return pin;
    }
}
