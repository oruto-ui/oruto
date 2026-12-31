package org.glavo.oruto.canvas;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.ControllerAttachment;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-target handle coordinating a declarative {@link CanvasView} with linked {@link CanvasMinimap}s.
@NotNullByDefault
public final class CanvasController {
    /// Live attached viewport signal for minimaps and external observers.
    private final Signal<@Nullable CanvasViewWidget> viewSignal = Signal.of(null);
    /// Transactional mount attachment guard.
    private final ControllerAttachment<CanvasViewWidget> attachment = new ControllerAttachment<>("CanvasController");

    /// Creates a detached canvas controller.
    public CanvasController() {}

    /// Returns the currently attached {@link CanvasViewWidget}, or {@code null} if detached.
    public @Nullable CanvasViewWidget view() {
        return viewSignal.peek();
    }

    /// Observable attachment signal updated whenever a {@link CanvasViewWidget} attaches or detaches.
    public ReadableSignal<@Nullable CanvasViewWidget> viewSignal() {
        return viewSignal;
    }

    /// Moves the attached view camera to {@code camera} when mounted.
    public void setCamera(CanvasCamera camera) {
        Objects.requireNonNull(camera, "camera");
        @Nullable var view = viewSignal.peek();
        if (view != null) view.setCamera(camera);
    }

    /// Attaches {@code view} transactionally and returns the mount generation for safe detachment.
    MountId attach(CanvasViewWidget view) {
        Objects.requireNonNull(view, "view");
        @Nullable CanvasViewWidget prev = viewSignal.peek();
        attachment.attach(view, view, () -> viewSignal.set(prev));
        viewSignal.set(view);
        return view.mountId();
    }

    /// Detaches {@code view} if its mount generation still owns this controller.
    void detach(CanvasViewWidget view, MountId mountId) {
        attachment.detach(view, mountId);
        viewSignal.set(attachment.target());
    }
}
