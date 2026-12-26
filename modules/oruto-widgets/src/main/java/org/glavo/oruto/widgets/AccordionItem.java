package org.glavo.oruto.widgets;

import org.glavo.oruto.core.component.Widget;
import java.util.function.Supplier;
import org.jetbrains.annotations.*;

/// An expandable section with a stable id and lazily supplied content.
@SuppressWarnings("exports")
@NotNullByDefault
public record AccordionItem(String id, String title, Supplier<Widget> content, @Nullable Widget trailing, boolean disabled) {
    public static AccordionItem of(String id, String title, Widget content) { return of(id, title, () -> content); }
    public static AccordionItem of(String id, String title, Supplier<Widget> content) {
        return new AccordionItem(id, title, content, null, false);
    }
    public AccordionItem trailing(@Nullable Widget widget) { return new AccordionItem(id, title, content, widget, disabled); }
    public AccordionItem disabled(boolean value) { return new AccordionItem(id, title, content, trailing, value); }
}
