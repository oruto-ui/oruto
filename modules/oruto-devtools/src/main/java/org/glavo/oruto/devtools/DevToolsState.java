package org.glavo.oruto.devtools;

import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.MountId;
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
}
