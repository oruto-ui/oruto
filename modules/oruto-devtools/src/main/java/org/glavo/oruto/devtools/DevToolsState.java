package org.glavo.oruto.devtools;

import java.util.EnumSet;
import java.util.Set;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.input.EventRouteKind;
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
    /// Whether live event route tracing is currently attached to the input dispatcher.
    final Signal<Boolean> eventTracing = Signal.of(false);
    /// Whether event capture is paused by the user.
    final Signal<Boolean> eventTracingPaused = Signal.of(false);
    /// Enabled event route kinds shown in the Events tab.
    final Signal<@Unmodifiable Set<EventRouteKind>> eventKindFilters =
            Signal.of(Set.copyOf(EnumSet.allOf(EventRouteKind.class)));
    /// Whether pointer MOVE/HOVER/LEAVE traces are hidden from the Events tab (default ON).
    final Signal<Boolean> hidePointerMoveHover = Signal.of(true);
    /// Whether only consumed/prevented event traces are shown in the Events tab.
    final Signal<Boolean> consumedEventsOnly = Signal.of(false);
    /// Whether events targeting the DevTools drawer itself are excluded from capture.
    final Signal<Boolean> excludeDevToolsEvents = Signal.of(true);
    /// Sequence number of the currently expanded event trace row, or {@code null}.
    final Signal<@Nullable Long> expandedEventTrace = Signal.of(null);
    /// Search query filtering style cascade rows by property name or value.
    final Signal<String> styleFilterQuery = Signal.of("");
    /// Whether the Styles tab shows only properties with at least one overridden candidate.
    final Signal<Boolean> styleOverriddenOnly = Signal.of(false);
    /// Whether the Styles tab hides properties whose winning origin is {@code DEFAULT}.
    final Signal<Boolean> styleNonDefaultOnly = Signal.of(false);
    /// Active hardware simulation preset, or {@code null} when using native host parameters.
    final Signal<@Nullable HardwareSimulationPreset> preset = Signal.of(null);
    /// Active simulated surface rotation.
    final Signal<SurfaceRotation> rotation = Signal.of(SurfaceRotation.DEGREES_0);
    /// Active display medium override, or {@code null} when inheriting the host medium.
    final Signal<@Nullable DisplayMedium> displayMedium = Signal.of(null);
    /// Active input modality override, or {@code null} when inheriting the host modality.
    final Signal<@Nullable InputModality> inputModality = Signal.of(null);
    /// Whether simulated soft-keyboard occlusion (`IME_INSETS` / `INPUT_PANE_RECT`) is active.
    final Signal<Boolean> softKeyboardSimulated = Signal.of(false);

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
    /// Whether live event route tracing is currently attached.
    public ReadableSignal<Boolean> eventTracing() { return eventTracing; }
    /// Whether event capture is paused.
    public ReadableSignal<Boolean> eventTracingPaused() { return eventTracingPaused; }
    /// Active event route kind filters.
    public ReadableSignal<@Unmodifiable Set<EventRouteKind>> eventKindFilters() { return eventKindFilters; }
    /// Whether pointer move/hover traces are hidden.
    public ReadableSignal<Boolean> hidePointerMoveHover() { return hidePointerMoveHover; }
    /// Whether only consumed event traces are shown.
    public ReadableSignal<Boolean> consumedEventsOnly() { return consumedEventsOnly; }
    /// Whether events targeting the DevTools drawer are excluded from capture.
    public ReadableSignal<Boolean> excludeDevToolsEvents() { return excludeDevToolsEvents; }
    /// Sequence number of the expanded event trace row, or {@code null}.
    public ReadableSignal<@Nullable Long> expandedEventTrace() { return expandedEventTrace; }
    /// Current search query for the style cascade inspector.
    public ReadableSignal<String> styleFilterQuery() { return styleFilterQuery; }
    /// Whether the style cascade inspector shows only overridden properties.
    public ReadableSignal<Boolean> styleOverriddenOnly() { return styleOverriddenOnly; }
    /// Whether the style cascade inspector hides properties with {@code DEFAULT} origin.
    public ReadableSignal<Boolean> styleNonDefaultOnly() { return styleNonDefaultOnly; }
    /// Active hardware simulation preset, or {@code null} for native host settings.
    public ReadableSignal<@Nullable HardwareSimulationPreset> activePreset() { return preset; }
    /// Active simulated surface rotation.
    public ReadableSignal<SurfaceRotation> simulatedRotation() { return rotation; }
    /// Active display medium override, or {@code null} when inheriting host settings.
    public ReadableSignal<@Nullable DisplayMedium> displayMediumOverride() { return displayMedium; }
    /// Active input modality override, or {@code null} when inheriting host settings.
    public ReadableSignal<@Nullable InputModality> inputModalityOverride() { return inputModality; }
    /// Whether simulated soft-keyboard occlusion is active.
    public ReadableSignal<Boolean> softKeyboardSimulated() { return softKeyboardSimulated; }
}
