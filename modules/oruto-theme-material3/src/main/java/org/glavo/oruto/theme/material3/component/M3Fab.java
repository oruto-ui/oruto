package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Declarative Material Design 3 Floating Action Button spec backed by {@link M3FabWidget}.
@NotNullByDefault
public final class M3Fab extends AbstractWidgetSpec<M3Fab> {
    /// Icon widget spec.
    private final WidgetSpec icon;
    /// Accessible button label.
    private final String name;
    /// Activation handler.
    private final Runnable onClick;
    /// Optional size tier override.
    private final @Nullable M3FabWidget.FabSize fabSize;
    /// Optional color tone override.
    private final @Nullable M3FabWidget.ColorTone tone;
    /// Optional elevation mode override.
    private final @Nullable M3FabWidget.ElevationMode elevationMode;

    private M3Fab(WidgetModifiers modifiers, WidgetSpec icon, String name, Runnable onClick,
                  @Nullable M3FabWidget.FabSize fabSize, @Nullable M3FabWidget.ColorTone tone,
                  @Nullable M3FabWidget.ElevationMode elevationMode) {
        super(modifiers);
        this.icon = Objects.requireNonNull(icon, "icon");
        this.name = Objects.requireNonNull(name, "name");
        this.onClick = Objects.requireNonNull(onClick, "onClick");
        this.fabSize = fabSize;
        this.tone = tone;
        this.elevationMode = elevationMode;
    }

    /// Creates a regular Material 3 FAB spec.
    public static M3Fab of(WidgetSpec icon, String name, Runnable onClick) {
        return new M3Fab(WidgetModifiers.EMPTY, icon, name, onClick, null, null, null);
    }

    /// Returns a copy selecting a size tier.
    public M3Fab size(M3FabWidget.FabSize value) {
        return new M3Fab(modifiers, icon, name, onClick, Objects.requireNonNull(value, "value"), tone, elevationMode);
    }

    /// Returns a copy selecting a color tone.
    public M3Fab tone(M3FabWidget.ColorTone value) {
        return new M3Fab(modifiers, icon, name, onClick, fabSize, Objects.requireNonNull(value, "value"), elevationMode);
    }

    /// Returns a copy selecting an elevation mode.
    public M3Fab elevationMode(M3FabWidget.ElevationMode value) {
        return new M3Fab(modifiers, icon, name, onClick, fabSize, tone, Objects.requireNonNull(value, "value"));
    }

    @Override
    protected M3Fab withModifiers(WidgetModifiers next) {
        return new M3Fab(next, icon, name, onClick, fabSize, tone, elevationMode);
    }

    @Override
    protected Widget createWidget() {
        var fab = M3FabWidget.of(icon.materialize(), name, onClick);
        if (fabSize != null) fab.size(fabSize);
        if (tone != null) fab.tone(tone);
        if (elevationMode != null) fab.elevationMode(elevationMode);
        return fab;
    }
}
