package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.component.Widget.RowBinding;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.jetbrains.annotations.NotNullByDefault;

/// Mount-scoped row bindings and invalidation for layout descriptors.
@SuppressWarnings("exports")
@NotNullByDefault
public interface SliverHost {
    /// Creates the private inputs for a new slot.
    <T> RowBinding<T> bindRow(T value, int position);

    /// Refreshes retained inputs during structural reconciliation only.
    <T> void updateRow(RowBinding<T> binding, T value, int position);

    /// Requests layout after an external descriptor change.
    void markNeedsLayout();

    /// Main axis shared by all sections.
    ScrollAxis axis();
}
