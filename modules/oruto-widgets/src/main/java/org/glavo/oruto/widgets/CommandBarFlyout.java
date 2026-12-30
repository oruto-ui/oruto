package org.glavo.oruto.widgets;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative description for {@link CommandBarFlyoutWidget}.
@NotNullByDefault
public final class CommandBarFlyout extends AbstractWidgetSpec<CommandBarFlyout> {
    /// Full immutable constructor.
    private CommandBarFlyout(WidgetModifiers modifiers) {
        super(modifiers);
    }

    /// Creates an empty command bar flyout description.
    public static CommandBarFlyout create() {
        return new CommandBarFlyout(WidgetModifiers.EMPTY);
    }

    @Override
    protected CommandBarFlyout withModifiers(WidgetModifiers next) {
        return new CommandBarFlyout(next);
    }

    @Override
    protected Widget createWidget() {
        return new CommandBarFlyoutWidget();
    }
}
