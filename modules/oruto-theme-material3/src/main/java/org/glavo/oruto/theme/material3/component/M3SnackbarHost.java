package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.EnvironmentKey;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;

/// Declarative Material Design 3 snackbar host spec backed by {@link M3SnackbarHostWidget}.
@NotNullByDefault
public final class M3SnackbarHost extends AbstractWidgetSpec<M3SnackbarHost> {
    /// Bottom offset in logical dp applied by {@link M3SnackbarHostWidget} to avoid bottom bars and floating FABs.
    public static final EnvironmentKey<Float> M3_SNACKBAR_BOTTOM_INSET = EnvironmentKey.of(() -> 16f);

    /// Snackbar FIFO queue controller rendered by this host.
    private final M3SnackbarController controller;

    private M3SnackbarHost(WidgetModifiers modifiers, M3SnackbarController controller) {
        super(modifiers);
        this.controller = Objects.requireNonNull(controller, "controller");
    }

    /// Creates a snackbar host bound to {@code controller}.
    public static M3SnackbarHost of(M3SnackbarController controller) {
        return new M3SnackbarHost(WidgetModifiers.EMPTY, controller);
    }

    @Override
    protected M3SnackbarHost withModifiers(WidgetModifiers next) {
        return new M3SnackbarHost(next, controller);
    }

    @Override
    protected Widget createWidget() {
        return M3SnackbarHostWidget.of(controller);
    }
}
