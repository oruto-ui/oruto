package org.glavo.oruto.core.widgets;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link IndexedStackWidget}.
@NotNullByDefault
public final class IndexedStack extends AbstractWidgetSpec<IndexedStack> {
    private final int staticIndex;
    private final @Nullable ReadableIntSignal indexSignal;
    private final Alignment alignment;
    private final boolean hibernateInactive;
    private final @Unmodifiable List<WidgetSpec> children;

    private IndexedStack(WidgetModifiers modifiers, int staticIndex, @Nullable ReadableIntSignal indexSignal,
                         Alignment alignment, boolean hibernateInactive, List<WidgetSpec> children) {
        super(modifiers);
        this.staticIndex = staticIndex;
        this.indexSignal = indexSignal;
        this.alignment = alignment;
        this.hibernateInactive = hibernateInactive;
        this.children = List.copyOf(children);
    }

    /// Creates an indexed stack spec pinned at {@code index}.
    public static IndexedStack of(int index, WidgetSpec... children) {
        return new IndexedStack(WidgetModifiers.EMPTY, index, null,
                Alignment.TOP_LEFT, true, List.of(children));
    }

    /// Creates a reactive indexed stack spec controlled by {@code index}.
    public static IndexedStack of(ReadableIntSignal index, List<? extends WidgetSpec> children) {
        return new IndexedStack(WidgetModifiers.EMPTY, 0, Objects.requireNonNull(index, "index"),
                Alignment.TOP_LEFT, true, List.copyOf(children));
    }

    @Override
    protected IndexedStack withModifiers(WidgetModifiers next) {
        return new IndexedStack(next, staticIndex, indexSignal, alignment, hibernateInactive, children);
    }

    /// Returns a copy setting child alignment.
    public IndexedStack alignment(Alignment value) {
        return new IndexedStack(modifiers, staticIndex, indexSignal,
                Objects.requireNonNull(value, "value"), hibernateInactive, children);
    }

    /// Returns a copy enabling or disabling {@link ActivityWidget} hibernation for inactive children.
    public IndexedStack hibernateInactive(boolean enabled) {
        return new IndexedStack(modifiers, staticIndex, indexSignal, alignment, enabled, children);
    }

    @Override
    protected Widget createWidget() {
        IndexedStackWidget widget = indexSignal != null
                ? IndexedStackWidget.of(indexSignal, children)
                : IndexedStackWidget.of(staticIndex, children.toArray(WidgetSpec[]::new));
        return widget.alignment(alignment).hibernateInactive(hibernateInactive);
    }
}
