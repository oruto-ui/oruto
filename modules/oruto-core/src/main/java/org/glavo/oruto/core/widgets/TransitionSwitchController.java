package org.glavo.oruto.core.widgets;

import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.DoubleSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableDoubleSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.ControllerAttachment;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Reactive status handle and imperative controller bound to a single mounted {@link TransitionSwitchWidget}.
@NotNullByDefault
public final class TransitionSwitchController {
    /// Transactional attachment tracker supporting seamless replacement handoff.
    private final ControllerAttachment<TransitionSwitchWidget<?, ?>> attachment =
            new ControllerAttachment<>("TransitionSwitchController");
    /// Whether a background transition load is currently in flight.
    private final BooleanSignal pending = Signal.ofBoolean(false);
    /// Whether at least one destination or fallback has been committed.
    private final BooleanSignal hasContent = Signal.ofBoolean(false);
    /// Normalized progress in {@code [0, 1]} or {@code -1} when indeterminate.
    private final DoubleSignal progress = Signal.ofDouble(-1.0);
    /// Optional status message reported by the active loader.
    private final Signal<String> message = Signal.of("");
    /// Failure cause of the most recent transition, or {@code null} when clear.
    private final Signal<@Nullable Throwable> lastError = Signal.of(null);

    /// Creates an unbound controller.
    public TransitionSwitchController() {}

    /// Attaches this controller to a mounted switch widget.
    void attach(TransitionSwitchWidget<?, ?> owner) {
        attachment.attach(owner, owner);
    }

    /// Detaches only when the caller matches the active owner generation.
    void detach(TransitionSwitchWidget<?, ?> owner, MountId mountId) {
        attachment.detach(owner, mountId);
    }

    /// Updates pending state.
    void setPending(boolean value) {
        pending.set(value);
    }

    /// Updates whether committed content is present.
    void setHasContent(boolean value) {
        hasContent.set(value);
    }

    /// Updates normalized progress.
    void setProgress(double value) {
        progress.set(value);
    }

    /// Updates status message.
    void setMessage(String value) {
        message.set(value);
    }

    /// Updates latest failure cause.
    void setError(@Nullable Throwable error) {
        lastError.set(error);
    }

    /// True while loading a new key in the background while previous content stays visible and interactive.
    public ReadableBooleanSignal isPending() {
        return pending;
    }

    /// True once at least one key has resolved and committed.
    public ReadableBooleanSignal hasContent() {
        return hasContent;
    }

    /// Normalized progress ({@code -1.0} when indeterminate, {@code 0.0..1.0} otherwise).
    public ReadableDoubleSignal progress() {
        return progress;
    }

    /// Optional status message forwarded from {@code UITaskContext.updateMessage(...)}.
    public ReadableSignal<String> message() {
        return message;
    }

    /// Failure cause from the most recent transition, or {@code null}.
    public ReadableSignal<@Nullable Throwable> lastError() {
        return lastError;
    }

    /// Re-runs the loader for the currently requested key while keeping current content visible.
    public void reload() {
        attachment.checkThread();
        var target = attachment.target();
        if (target != null) target.reload();
    }

    /// Cancels an in-flight transition and retains the currently displayed content.
    public void cancel() {
        attachment.checkThread();
        var target = attachment.target();
        if (target != null) target.cancelTransition();
    }
}
