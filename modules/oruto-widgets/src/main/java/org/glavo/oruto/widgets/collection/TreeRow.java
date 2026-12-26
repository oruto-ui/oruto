package org.glavo.oruto.widgets.collection;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A visible node in preorder. Roots have depth zero and no parent.
@NotNullByDefault
@SuppressWarnings("exports")
public record TreeRow<T>(T item, Object key, int depth, boolean expandable, boolean expanded,
                         @Nullable Object parentKey) {}
