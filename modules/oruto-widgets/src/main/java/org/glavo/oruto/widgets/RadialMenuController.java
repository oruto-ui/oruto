package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Imperative controller driving an attached {@link RadialMenuWidget}'s visibility, anchor,
/// trigger mode, hover readout, and hold-release confirmation.
@NotNullByDefault
public final class RadialMenuController {
    /// Reactive open state of the pie menu.
    private final BooleanSignal open = Signal.ofBoolean(false);
    /// Reactive raw logical anchor requested before viewport clamping, or {@code null} for viewport center.
    private final Signal<@Nullable Point> anchor = Signal.of(null);
    /// Reactive interaction mode for the active opening.
    private final Signal<RadialMenuTriggerMode> triggerMode = Signal.of(RadialMenuTriggerMode.CLICK);
    /// Reactive identifier of the currently hovered enabled item, or {@code null}.
    private final Signal<@Nullable String> hoveredItemId = Signal.of(null);
    /// Currently attached mounted widget, if any.
    private @Nullable RadialMenuWidget attached;
    /// Mount generation captured when {@link #attached} bound to this controller.
    private @Nullable MountId attachedMount;

    /// Creates a closed radial menu controller.
    public RadialMenuController() {}

    /// Opens the menu at logical viewport coordinates {@code (x, y)} in {@link RadialMenuTriggerMode#CLICK} mode.
    public void openAt(float x, float y) {
        openAt(x, y, RadialMenuTriggerMode.CLICK);
    }

    /// Opens the menu at logical viewport coordinates {@code (x, y)} with the requested trigger {@code mode}.
    public void openAt(float x, float y, RadialMenuTriggerMode mode) {
        Objects.requireNonNull(mode, "mode");
        if (!Float.isFinite(x) || !Float.isFinite(y)) {
            throw new IllegalArgumentException("Anchor coordinates must be finite");
        }
        Signal.batch(() -> {
            anchor.set(new Point(x, y));
            triggerMode.set(mode);
            hoveredItemId.set(null);
            open.set(true);
        });
    }

    /// Opens the menu centered in the current viewport using {@link RadialMenuTriggerMode#CLICK} mode.
    public void openCentered() {
        openCentered(RadialMenuTriggerMode.CLICK);
    }

    /// Opens the menu centered in the current viewport using the requested trigger {@code mode}.
    public void openCentered(RadialMenuTriggerMode mode) {
        Objects.requireNonNull(mode, "mode");
        Signal.batch(() -> {
            anchor.set(null);
            triggerMode.set(mode);
            hoveredItemId.set(null);
            open.set(true);
        });
    }

    /// Closes the menu immediately and clears any hovered sector.
    public void close() {
        Signal.batch(() -> {
            open.set(false);
            hoveredItemId.set(null);
        });
    }

    /// Completes a {@link RadialMenuTriggerMode#HOLD_RELEASE} gesture, activating the hovered item
    /// or closing when inside the dead zone.
    public boolean releaseTrigger() {
        if (!open.peek()) return false;
        @Nullable RadialMenuWidget widget = liveWidget();
        if (widget != null) {
            return widget.releaseTrigger();
        }
        close();
        return false;
    }

    /// Activates the currently hovered sector (drilling into a submenu when present).
    public boolean confirmSelection() {
        if (!open.peek()) return false;
        @Nullable RadialMenuWidget widget = liveWidget();
        if (widget != null) {
            return widget.confirmSelection();
        }
        return false;
    }

    /// Reports whether the menu is currently open.
    public boolean isOpen() {
        return open.peek();
    }

    /// Reactive open-state signal.
    public ReadableBooleanSignal isOpenSignal() {
        return open;
    }

    /// Reactive signal exposing the currently hovered enabled item id, or {@code null}.
    public ReadableSignal<@Nullable String> hoveredItemIdSignal() {
        return hoveredItemId;
    }

    /// Reactive raw anchor point, or {@code null} when viewport-centered.
    public ReadableSignal<@Nullable Point> anchorSignal() {
        return anchor;
    }

    /// Reactive trigger mode signal for the current opening.
    public ReadableSignal<RadialMenuTriggerMode> triggerModeSignal() {
        return triggerMode;
    }

    /// Updates the hovered item id readout published by {@link RadialMenuWidget}.
    void updateHoveredItemId(@Nullable String id) {
        if (!Objects.equals(hoveredItemId.peek(), id)) {
            hoveredItemId.set(id);
        }
    }

    /// Attaches a mounted {@link RadialMenuWidget} and returns its captured mount id.
    MountId attach(RadialMenuWidget widget) {
        attached = widget;
        attachedMount = widget.mountId();
        return attachedMount;
    }

    /// Detaches only if {@code mountId} still owns this controller binding.
    void detach(MountId mountId) {
        if (Objects.equals(attachedMount, mountId)) {
            attached = null;
            attachedMount = null;
        }
    }

    /// Returns the attached widget only if it is still mounted on the recorded generation.
    private @Nullable RadialMenuWidget liveWidget() {
        if (attached != null && attached.isMounted() && Objects.equals(attachedMount, attached.mountId())) {
            return attached;
        }
        return null;
    }
}
