package org.glavo.oruto.devtools.ui;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.devtools.DevToolsSession;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative description for {@link DevToolsDrawerWidget}.
@NotNullByDefault
public final class DevToolsDrawer extends AbstractWidgetSpec<DevToolsDrawer> {
    /// DevTools session shared by controls and diagnostics.
    private final DevToolsSession session;

    /// Full immutable constructor.
    private DevToolsDrawer(WidgetModifiers modifiers, DevToolsSession session) {
        super(modifiers);
        this.session = Objects.requireNonNull(session, "session");
    }

    /// Creates a declarative DevTools inspector drawer backed by {@code session}.
    public static DevToolsDrawer of(DevToolsSession session) {
        return new DevToolsDrawer(WidgetModifiers.EMPTY, session);
    }

    @Override
    protected DevToolsDrawer withModifiers(WidgetModifiers next) {
        return new DevToolsDrawer(next, session);
    }

    @Override
    protected Widget createWidget() {
        return new DevToolsDrawerWidget(session);
    }
}
