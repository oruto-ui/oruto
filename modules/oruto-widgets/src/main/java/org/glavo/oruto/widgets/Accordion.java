package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative description for {@link AccordionWidget}.
@NotNullByDefault
public final class Accordion extends AbstractWidgetSpec<Accordion> {
    /// Accordion section items.
    private final @Unmodifiable List<AccordionItem> items;
    /// Optional controlled expanded section IDs signal.
    private final @Nullable ReadableSignal<@Unmodifiable Set<String>> expandedIds;
    /// Optional expansion change callback.
    private final @Nullable Consumer<@Unmodifiable Set<String>> onChange;

    /// Full immutable constructor.
    private Accordion(
            WidgetModifiers modifiers,
            List<AccordionItem> items,
            @Nullable ReadableSignal<@Unmodifiable Set<String>> expandedIds,
            @Nullable Consumer<@Unmodifiable Set<String>> onChange
    ) {
        super(modifiers);
        this.items = List.copyOf(Objects.requireNonNull(items, "items"));
        this.expandedIds = expandedIds;
        this.onChange = onChange;
    }

    /// Creates an uncontrolled accordion.
    public static Accordion of(List<AccordionItem> items) {
        return new Accordion(WidgetModifiers.EMPTY, items, null, null);
    }

    /// Creates a controlled accordion synchronized with {@code expandedIds}.
    public static Accordion controlled(
            List<AccordionItem> items,
            ReadableSignal<@Unmodifiable Set<String>> expandedIds,
            Consumer<@Unmodifiable Set<String>> onChange
    ) {
        return new Accordion(WidgetModifiers.EMPTY, items,
                Objects.requireNonNull(expandedIds, "expandedIds"),
                Objects.requireNonNull(onChange, "onChange"));
    }

    @Override
    protected Accordion withModifiers(WidgetModifiers next) {
        return new Accordion(next, items, expandedIds, onChange);
    }

    @Override
    protected Widget createWidget() {
        return expandedIds != null
                ? AccordionWidget.controlled(items, expandedIds, Objects.requireNonNull(onChange))
                : AccordionWidget.of(items);
    }
}
