package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.focus.FocusPolicy;
import org.glavo.oruto.core.input.DragDeltaEvent;
import org.glavo.oruto.core.interaction.MutableInteractionSource;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.spi.surface.CursorShape;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link ThumbWidget}.
@NotNullByDefault
public final class Thumb extends AbstractWidgetSpec<Thumb> {
    /// Default unconfigured thumb singleton.
    public static final Thumb EMPTY = new Thumb(WidgetModifiers.EMPTY, 12f, 12f, CursorShape.MOVE,
            FocusPolicy.KEYBOARD_ONLY, null, null, null, null, null);

    /// Preferred logical width.
    private final float width;
    /// Preferred logical height.
    private final float height;
    /// Pointer cursor shape.
    private final CursorShape cursor;
    /// Focus acquisition policy (defaults to {@link FocusPolicy#KEYBOARD_ONLY}).
    private final FocusPolicy focusPolicy;
    /// Optional drag-start callback.
    private final @Nullable Runnable onDragStart;
    /// Optional drag-delta callback.
    private final @Nullable Consumer<DragDeltaEvent> onDragDelta;
    /// Optional drag-end callback.
    private final @Nullable Consumer<DragDeltaEvent> onDragEnd;
    /// Optional reactive enablement flag.
    private final @Nullable ReadableBooleanSignal enabled;
    /// Optional interaction source emitting paired drag interactions.
    private final @Nullable MutableInteractionSource interactionSource;

    /// Constructs a thumb spec snapshot.
    private Thumb(WidgetModifiers modifiers, float width, float height, CursorShape cursor, FocusPolicy focusPolicy,
                  @Nullable Runnable onDragStart, @Nullable Consumer<DragDeltaEvent> onDragDelta,
                  @Nullable Consumer<DragDeltaEvent> onDragEnd, @Nullable ReadableBooleanSignal enabled,
                  @Nullable MutableInteractionSource interactionSource) {
        super(modifiers);
        this.width = width;
        this.height = height;
        this.cursor = cursor;
        this.focusPolicy = focusPolicy;
        this.onDragStart = onDragStart;
        this.onDragDelta = onDragDelta;
        this.onDragEnd = onDragEnd;
        this.enabled = enabled;
        this.interactionSource = interactionSource;
    }

    /// Returns a default thumb spec.
    public static Thumb create() {
        return EMPTY;
    }

    /// Returns a copy with the requested logical dimensions.
    public Thumb size(float width, float height) {
        if (!Float.isFinite(width) || width < 0f || !Float.isFinite(height) || height < 0f) {
            throw new IllegalArgumentException("Thumb size must be finite and non-negative");
        }
        return new Thumb(modifiers, width, height, cursor, focusPolicy, onDragStart, onDragDelta,
                onDragEnd, enabled, interactionSource);
    }

    /// Returns a copy with the requested logical size.
    public Thumb size(Size size) {
        Objects.requireNonNull(size, "size");
        return size(size.width(), size.height());
    }

    /// Returns a copy setting the pointer cursor shape.
    public Thumb cursor(CursorShape cursor) {
        return new Thumb(modifiers, width, height, Objects.requireNonNull(cursor, "cursor"), focusPolicy,
                onDragStart, onDragDelta, onDragEnd, enabled, interactionSource);
    }

    /// Returns a copy setting the focus acquisition policy.
    public Thumb focusPolicy(FocusPolicy focusPolicy) {
        return new Thumb(modifiers, width, height, cursor, Objects.requireNonNull(focusPolicy, "focusPolicy"),
                onDragStart, onDragDelta, onDragEnd, enabled, interactionSource);
    }

    /// Returns a copy setting the drag-start callback.
    public Thumb onDragStart(@Nullable Runnable onDragStart) {
        return new Thumb(modifiers, width, height, cursor, focusPolicy, onDragStart, onDragDelta,
                onDragEnd, enabled, interactionSource);
    }

    /// Returns a copy setting the drag-delta callback.
    public Thumb onDragDelta(@Nullable Consumer<DragDeltaEvent> onDragDelta) {
        return new Thumb(modifiers, width, height, cursor, focusPolicy, onDragStart, onDragDelta,
                onDragEnd, enabled, interactionSource);
    }

    /// Returns a copy setting the drag-end callback.
    public Thumb onDragEnd(@Nullable Consumer<DragDeltaEvent> onDragEnd) {
        return new Thumb(modifiers, width, height, cursor, focusPolicy, onDragStart, onDragDelta,
                onDragEnd, enabled, interactionSource);
    }

    /// Returns a copy setting an optional reactive enablement flag.
    public Thumb enabled(@Nullable ReadableBooleanSignal enabled) {
        return new Thumb(modifiers, width, height, cursor, focusPolicy, onDragStart, onDragDelta,
                onDragEnd, enabled, interactionSource);
    }

    /// Returns a copy setting an optional {@link MutableInteractionSource}.
    public Thumb interactionSource(@Nullable MutableInteractionSource interactionSource) {
        return new Thumb(modifiers, width, height, cursor, focusPolicy, onDragStart, onDragDelta,
                onDragEnd, enabled, interactionSource);
    }

    @Override
    protected Thumb withModifiers(WidgetModifiers next) {
        return new Thumb(next, width, height, cursor, focusPolicy, onDragStart, onDragDelta,
                onDragEnd, enabled, interactionSource);
    }

    @Override
    protected Widget createWidget() {
        var widget = ThumbWidget.create()
                .size(width, height)
                .cursor(cursor)
                .onDragStart(onDragStart)
                .onDragDelta(onDragDelta)
                .onDragEnd(onDragEnd)
                .enabled(enabled)
                .interactionSource(interactionSource);
        widget.focusPolicy(focusPolicy);
        return widget;
    }
}
