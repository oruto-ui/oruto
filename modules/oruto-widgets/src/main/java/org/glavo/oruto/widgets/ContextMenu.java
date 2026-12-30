package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative description for {@link ContextMenuWidget}.
@NotNullByDefault
public final class ContextMenu extends AbstractWidgetSpec<ContextMenu> {
    /// Wrapped target widget description.
    private final WidgetSpec content;
    /// Ordered context menu items.
    private final @Unmodifiable List<MenuItem> items;

    /// Full immutable constructor.
    private ContextMenu(WidgetModifiers modifiers, WidgetSpec content, List<MenuItem> items) {
        super(modifiers);
        this.content = Objects.requireNonNull(content, "content");
        this.items = List.copyOf(Objects.requireNonNull(items, "items"));
    }

    /// Creates a context menu wrapping {@code content} with {@code items}.
    public static ContextMenu of(WidgetSpec content, List<MenuItem> items) {
        return new ContextMenu(WidgetModifiers.EMPTY, content, items);
    }

    @Override
    protected ContextMenu withModifiers(WidgetModifiers next) {
        return new ContextMenu(next, content, items);
    }

    @Override
    protected Widget createWidget() {
        return new ContextMenuWidget(content.materialize(), items);
    }
}
