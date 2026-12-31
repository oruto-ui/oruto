package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Supplier;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.WidgetSpec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// An expandable section with a stable id and lazily supplied content.
@NotNullByDefault
public record AccordionItem(String id, String title, Supplier<? extends WidgetSource> content,
                            @Nullable WidgetSource trailing, boolean disabled) {
    /// Creates an accordion item wrapping a {@link WidgetSource} or {@link WidgetSpec}.
    public static AccordionItem of(String id, String title, WidgetSource content) {
        Objects.requireNonNull(content, "content");
        return of(id, title, () -> content);
    }

    /// Creates an accordion item with a lazy {@link WidgetSource} factory.
    public static AccordionItem of(String id, String title, Supplier<? extends WidgetSource> content) {
        return new AccordionItem(id, title, content, null, false);
    }

    /// Returns a copy setting an optional trailing header accessory.
    public AccordionItem trailing(@Nullable WidgetSource widget) {
        return new AccordionItem(id, title, content, widget, disabled);
    }

    /// Returns a copy toggling disabled state.
    public AccordionItem disabled(boolean value) {
        return new AccordionItem(id, title, content, trailing, value);
    }
}
