package org.glavo.oruto.devtools;

import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.input.InputModality;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.surface.SurfaceRotation;
import org.jetbrains.annotations.*;

/// Reactive workspace preferences. Selection never owns a widget.
@NotNullByDefault
public final class DevToolsState {
    /// Drawer visibility.
    final Signal<Boolean> open = Signal.of(false);
    /// Active page.
    final Signal<Integer> tab = Signal.of(0);
    /// Selection identity.
    final Signal<@Nullable MountId> selected = Signal.of(null);
    /// Pointer inspection.
    final Signal<Boolean> picker = Signal.of(false);
    /// Damage visualization.
    final Signal<Boolean> flash = Signal.of(false);
    /// Statistics pill.
    final Signal<Boolean> hud = Signal.of(false);
    /// Overdraw density heatmap overlay.
    final Signal<Boolean> overdraw = Signal.of(false);
    /// Layer, clip, scroll, and static-subtree raster cache boundary overlay.
    final Signal<Boolean> layerBounds = Signal.of(false);
    /// Active hardware simulation preset, or {@code null} when using native host parameters.
    final Signal<@Nullable HardwareSimulationPreset> preset = Signal.of(null);
    /// Active simulated surface rotation.
    final Signal<SurfaceRotation> rotation = Signal.of(SurfaceRotation.DEGREES_0);
    /// Active display medium override, or {@code null} when inheriting the host medium.
    final Signal<@Nullable DisplayMedium> displayMedium = Signal.of(null);
    /// Active input modality override, or {@code null} when inheriting the host modality.
    final Signal<@Nullable InputModality> inputModality = Signal.of(null);

    /// Owned by a session.
    DevToolsState() {}

    /// Drawer visibility.
    public ReadableSignal<Boolean> open() { return open; }
    /// Active page.
    public ReadableSignal<Integer> activeTab() { return tab; }
    /// Selected generation.
    public ReadableSignal<@Nullable MountId> selection() { return selected; }
    /// Pointer inspection.
    public ReadableSignal<Boolean> pickerActive() { return picker; }
    /// Damage visualization.
    public ReadableSignal<Boolean> dirtyFlashEnabled() { return flash; }
    /// Statistics pill.
    public ReadableSignal<Boolean> hudVisible() { return hud; }
    /// Overdraw density heatmap overlay.
    public ReadableSignal<Boolean> overdrawEnabled() { return overdraw; }
    /// Layer, clip, scroll, and static-subtree raster cache boundary overlay.
    public ReadableSignal<Boolean> layerBoundsEnabled() { return layerBounds; }
    /// Active hardware simulation preset, or {@code null} for native host settings.
    public ReadableSignal<@Nullable HardwareSimulationPreset> activePreset() { return preset; }
    /// Active simulated surface rotation.
    public ReadableSignal<SurfaceRotation> simulatedRotation() { return rotation; }
    /// Active display medium override, or {@code null} when inheriting host settings.
    public ReadableSignal<@Nullable DisplayMedium> displayMediumOverride() { return displayMedium; }
    /// Active input modality override, or {@code null} when inheriting host settings.
    public ReadableSignal<@Nullable InputModality> inputModalityOverride() { return inputModality; }
}
