package org.glavo.oruto.core.dnd;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.KeyEvent;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable drag event snapshot delivered to {@link WidgetDropHandler} callbacks.
@SuppressWarnings("exports")
@NotNullByDefault
public record DragEvent(DragPayload payload, Widget source, float windowX, float windowY,
                        float localX, float localY, Rect targetBounds,
                        @Unmodifiable Set<DragEffect> allowedEffects, int modifiersMask) {
    /// Validates required fields and freezes allowed effects.
    public DragEvent {
        Objects.requireNonNull(payload, "payload");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(targetBounds, "targetBounds");
        Objects.requireNonNull(allowedEffects, "allowedEffects");
        allowedEffects = Set.copyOf(allowedEffects);
    }

    /// Resolves the preferred transfer effect from active keyboard modifiers and {@link #allowedEffects()}.
    public DragEffect preferredEffect() {
        boolean ctrl = (modifiersMask & KeyEvent.CTRL) != 0;
        boolean alt = (modifiersMask & KeyEvent.ALT) != 0;
        boolean shift = (modifiersMask & KeyEvent.SHIFT) != 0;
        if (ctrl && shift && allowedEffects.contains(DragEffect.LINK)) return DragEffect.LINK;
        if ((ctrl || alt) && allowedEffects.contains(DragEffect.COPY)) return DragEffect.COPY;
        if (alt && allowedEffects.contains(DragEffect.LINK)) return DragEffect.LINK;
        if (allowedEffects.contains(DragEffect.MOVE)) return DragEffect.MOVE;
        if (allowedEffects.contains(DragEffect.COPY)) return DragEffect.COPY;
        if (allowedEffects.contains(DragEffect.LINK)) return DragEffect.LINK;
        return DragEffect.NONE;
    }
}
