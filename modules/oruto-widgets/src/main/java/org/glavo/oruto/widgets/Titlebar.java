package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative description for {@link TitlebarWidget}.
@NotNullByDefault
public final class Titlebar extends AbstractWidgetSpec<Titlebar> {
    /// Window title text.
    private final String title;

    /// Full immutable constructor.
    private Titlebar(WidgetModifiers modifiers, String title) {
        super(modifiers);
        this.title = Objects.requireNonNull(title, "title");
    }

    /// Creates a titlebar displaying {@code title}.
    public static Titlebar of(String title) {
        return new Titlebar(WidgetModifiers.EMPTY, title);
    }

    @Override
    protected Titlebar withModifiers(WidgetModifiers next) {
        return new Titlebar(next, title);
    }

    @Override
    protected Widget createWidget() {
        return TitlebarWidget.of(title);
    }
}
