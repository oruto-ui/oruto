package org.glavo.oruto.core.interaction;

import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Read-only stream of synchronous {@link Interaction} events with lazy boolean state signals.
@NotNullByDefault
public interface InteractionSource {
    /// Subscribes {@code listener} until the returned {@link Subscription} is closed.
    Subscription subscribe(InteractionListener listener);

    /// Subscribes {@code listener} for the lifetime of {@code scope}, automatically detaching on disposal.
    void subscribe(EffectScope scope, InteractionListener listener);

    /// Lazily allocated signal reporting whether at least one {@link PressInteraction.Press} is active.
    ReadableBooleanSignal isPressed();

    /// Lazily allocated signal reporting whether at least one {@link HoverInteraction.Enter} is active.
    ReadableBooleanSignal isHovered();

    /// Lazily allocated signal reporting whether at least one {@link FocusInteraction.Focus} is active.
    ReadableBooleanSignal isFocused();

    /// Lazily allocated signal reporting whether any active {@link FocusInteraction.Focus} has {@code focusVisible}.
    ReadableBooleanSignal isFocusVisible();

    /// Lazily allocated signal reporting whether at least one {@link DragInteraction.Start} is active.
    ReadableBooleanSignal isDragged();

    /// Returns whether at least one press is currently active without subscribing.
    boolean peekPressed();

    /// Returns whether at least one hover is currently active without subscribing.
    boolean peekHovered();

    /// Returns whether at least one focus is currently active without subscribing.
    boolean peekFocused();

    /// Returns whether at least one drag is currently active without subscribing.
    boolean peekDragged();

    /// Returns whether at least one press targeting {@code part} is currently active without subscribing.
    /// Passing {@code null} checks whether any press targeting the whole widget is active.
    boolean peekPressed(@Nullable PartId part);

    /// Returns whether at least one hover targeting {@code part} is currently active without subscribing.
    /// Passing {@code null} checks whether any hover targeting the whole widget is active.
    boolean peekHovered(@Nullable PartId part);
}
