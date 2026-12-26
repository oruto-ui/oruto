package org.glavo.oruto.core.dnd;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Configuration returned by {@link DragSourceHandler#onDragStart} when a drag begins.
@SuppressWarnings("exports")
@NotNullByDefault
public record DragStartRequest(DragPayload payload, @Unmodifiable Set<DragEffect> allowedEffects,
                               @Nullable DragPreview preview) {
    /// Allowed set used by {@link #move(DragPayload, DragPreview)}.
    private static final @Unmodifiable Set<DragEffect> MOVE_ONLY = Set.copyOf(EnumSet.of(DragEffect.MOVE));

    /// Copies allowed effects into an immutable set and validates non-null payload.
    public DragStartRequest {
        Objects.requireNonNull(payload, "payload");
        Objects.requireNonNull(allowedEffects, "allowedEffects");
        allowedEffects = Set.copyOf(allowedEffects);
    }

    /// Creates a move-only drag request with an optional floating preview.
    public static DragStartRequest move(DragPayload payload, @Nullable DragPreview preview) {
        return new DragStartRequest(payload, MOVE_ONLY, preview);
    }

    /// Creates a drag request allowing the specified transfer effects.
    public static DragStartRequest of(DragPayload payload, Set<DragEffect> allowedEffects,
                                      @Nullable DragPreview preview) {
        return new DragStartRequest(payload, allowedEffects, preview);
    }
}
