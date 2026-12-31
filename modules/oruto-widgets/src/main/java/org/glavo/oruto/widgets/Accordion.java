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
    /// Optional allow-multiple flag.
    private final @Nullable Boolean allowMultiple;
    /// Optional allow-collapse-all flag.
    private final @Nullable Boolean allowCollapseAll;
    /// Optional keep-mounted flag.
    private final @Nullable Boolean keepMounted;
    /// Optional initially expanded section IDs for uncontrolled accordions.
    private final @Nullable @Unmodifiable List<String> initiallyExpanded;

    /// Full immutable constructor.
    private Accordion(
            WidgetModifiers modifiers,
            List<AccordionItem> items,
            @Nullable ReadableSignal<@Unmodifiable Set<String>> expandedIds,
            @Nullable Consumer<@Unmodifiable Set<String>> onChange,
            @Nullable Boolean allowMultiple,
            @Nullable Boolean allowCollapseAll,
            @Nullable Boolean keepMounted,
            @Nullable List<String> initiallyExpanded
    ) {
        super(modifiers);
        this.items = List.copyOf(Objects.requireNonNull(items, "items"));
        this.expandedIds = expandedIds;
        this.onChange = onChange;
        this.allowMultiple = allowMultiple;
        this.allowCollapseAll = allowCollapseAll;
        this.keepMounted = keepMounted;
        this.initiallyExpanded = initiallyExpanded == null ? null : List.copyOf(initiallyExpanded);
    }

    /// Creates an uncontrolled accordion.
    public static Accordion of(List<AccordionItem> items) {
        return new Accordion(WidgetModifiers.EMPTY, items, null, null, null, null, null, null);
    }

    /// Creates a controlled accordion synchronized with {@code expandedIds}.
    public static Accordion controlled(
            List<AccordionItem> items,
            ReadableSignal<@Unmodifiable Set<String>> expandedIds,
            Consumer<@Unmodifiable Set<String>> onChange
    ) {
        return new Accordion(WidgetModifiers.EMPTY, items,
                Objects.requireNonNull(expandedIds, "expandedIds"),
                Objects.requireNonNull(onChange, "onChange"), null, null, null, null);
    }

    /// Returns a copy allowing or forbidding multiple simultaneously expanded sections.
    public Accordion allowMultiple(boolean value) {
        return new Accordion(modifiers, items, expandedIds, onChange, value, allowCollapseAll, keepMounted, initiallyExpanded);
    }

    /// Returns a copy controlling whether all sections may be collapsed at once.
    public Accordion allowCollapseAll(boolean value) {
        return new Accordion(modifiers, items, expandedIds, onChange, allowMultiple, value, keepMounted, initiallyExpanded);
    }

    /// Returns a copy controlling whether collapsed section bodies remain mounted.
    public Accordion keepMounted(boolean value) {
        return new Accordion(modifiers, items, expandedIds, onChange, allowMultiple, allowCollapseAll, value, initiallyExpanded);
    }

    /// Returns a copy seeding initially expanded section IDs for uncontrolled usage.
    public Accordion initiallyExpanded(String... ids) {
        return new Accordion(modifiers, items, expandedIds, onChange, allowMultiple, allowCollapseAll, keepMounted, List.of(ids));
    }

    @Override
    protected Accordion withModifiers(WidgetModifiers next) {
        return new Accordion(next, items, expandedIds, onChange, allowMultiple, allowCollapseAll, keepMounted, initiallyExpanded);
    }

    @Override
    protected Widget createWidget() {
        var widget = expandedIds != null
                ? AccordionWidget.controlled(items, expandedIds, Objects.requireNonNull(onChange))
                : AccordionWidget.of(items);
        if (allowMultiple != null) widget.allowMultiple(allowMultiple);
        if (allowCollapseAll != null) widget.allowCollapseAll(allowCollapseAll);
        if (keepMounted != null) widget.keepMounted(keepMounted);
        if (initiallyExpanded != null) widget.initiallyExpanded(initiallyExpanded.toArray(String[]::new));
        return widget;
    }
}
