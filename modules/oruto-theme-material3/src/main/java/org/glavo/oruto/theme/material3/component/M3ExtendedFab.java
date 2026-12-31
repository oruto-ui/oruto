package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Declarative Material Design 3 Extended FAB spec backed by {@link M3ExtendedFabWidget} with unboxed boolean expansion.
@NotNullByDefault
public final class M3ExtendedFab extends AbstractWidgetSpec<M3ExtendedFab> {
    /// Optional leading icon spec.
    private final @Nullable WidgetSpec icon;
    /// Pill label text.
    private final String label;
    /// Unboxed reactive expansion state.
    private final ReadableBooleanSignal expanded;
    /// Activation handler.
    private final Runnable onClick;
    /// Optional color tone override.
    private final @Nullable M3FabWidget.ColorTone tone;
    /// Optional elevation mode override.
    private final @Nullable M3FabWidget.ElevationMode elevationMode;

    private M3ExtendedFab(WidgetModifiers modifiers, @Nullable WidgetSpec icon, String label,
                          ReadableBooleanSignal expanded, Runnable onClick,
                          @Nullable M3FabWidget.ColorTone tone,
                          @Nullable M3FabWidget.ElevationMode elevationMode) {
        super(modifiers);
        this.icon = icon;
        this.label = Objects.requireNonNull(label, "label");
        this.expanded = Objects.requireNonNull(expanded, "expanded");
        this.onClick = Objects.requireNonNull(onClick, "onClick");
        this.tone = tone;
        this.elevationMode = elevationMode;
    }

    /// Creates an extended Material 3 FAB spec controlled by an unboxed {@link ReadableBooleanSignal}.
    public static M3ExtendedFab of(@Nullable WidgetSpec icon, String label,
                                   ReadableBooleanSignal expanded, Runnable onClick) {
        return new M3ExtendedFab(WidgetModifiers.EMPTY, icon, label, expanded, onClick, null, null);
    }

    /// Returns a copy selecting a color tone.
    public M3ExtendedFab tone(M3FabWidget.ColorTone value) {
        return new M3ExtendedFab(modifiers, icon, label, expanded, onClick,
                Objects.requireNonNull(value, "value"), elevationMode);
    }

    /// Returns a copy selecting an elevation mode.
    public M3ExtendedFab elevationMode(M3FabWidget.ElevationMode value) {
        return new M3ExtendedFab(modifiers, icon, label, expanded, onClick,
                tone, Objects.requireNonNull(value, "value"));
    }

    @Override
    protected M3ExtendedFab withModifiers(WidgetModifiers next) {
        return new M3ExtendedFab(next, icon, label, expanded, onClick, tone, elevationMode);
    }

    @Override
    protected Widget createWidget() {
        var fab = new M3ExtendedFabWidget(icon == null ? null : icon.materialize(), label, expanded, onClick);
        if (tone != null) fab.tone(tone);
        if (elevationMode != null) fab.elevationMode(elevationMode);
        return fab;
    }
}
