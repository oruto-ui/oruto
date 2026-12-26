package org.glavo.oruto.widgets.collection;

import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;

/// Ordered tree with unique, stable keys. Collapsed descendants need not be loaded.
@NotNullByDefault
@SuppressWarnings("exports")
public interface TreeDataSource<T> {
    /// Top-level entries.
    List<T> roots();
    /// Business identity across projections.
    Object keyOf(T item);
    /// Whether to display a disclosure affordance.
    boolean hasChildren(T item);
    /// Children requested only for expanded parents.
    List<T> childrenOf(T item);
}
