package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.focus.FocusPolicy;
import org.glavo.oruto.core.input.DragDeltaEvent;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.interaction.MutableInteractionSource;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.spec.WidgetDirectives;
import org.glavo.oruto.spi.surface.CursorShape;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Minimal lookless draggable handle primitive encapsulating exclusive pointer capture,
/// incremental and cumulative drag deltas, and {@code Escape} cancel-and-rollback semantics.
@NotNullByDefault
public final class ThumbWidget extends Widget {
    /// Preferred logical width.
    private float width = 12f;
    /// Preferred logical height.
    private float height = 12f;
    /// Cursor displayed while hovering or dragging the handle.
    private CursorShape cursor = CursorShape.MOVE;
    /// Optional callback invoked when a drag gesture starts.
    private @Nullable Runnable onDragStart;
    /// Optional callback invoked on each drag move delta.
    private @Nullable Consumer<DragDeltaEvent> onDragDelta;
    /// Optional callback invoked on drag completion or cancellation.
    private @Nullable Consumer<DragDeltaEvent> onDragEnd;
    /// Optional reactive enablement flag checked before starting a drag.
    private @Nullable ReadableBooleanSignal enabled;
    /// Optional interaction source emitting paired {@code DragInteraction} events.
    private @Nullable MutableInteractionSource interactionSource;
    /// Internal interaction source passed once to {@code WidgetDirectives.dragDelta} before mount.
    private final MutableInteractionSource internalInteractions = MutableInteractionSource.create();
    /// Active forwarding subscription from {@link #internalInteractions} to {@link #interactionSource}.
    private @Nullable Subscription interactionForwarding;
    /// Dynamic enablement proxy forwarding to {@link #enabled} without replacing listeners.
    private final ReadableBooleanSignal enabledProxy = new ReadableBooleanSignal() {
        @Override public boolean get() {
            return enabled == null || enabled.get();
        }

        @Override public boolean peek() {
            return enabled == null || enabled.peek();
        }
    };

    /// Creates a thumb handle with default {@code 12x12} size, {@link CursorShape#MOVE},
    /// {@link SemanticRole#SEPARATOR}, and {@link FocusPolicy#KEYBOARD_ONLY}.
    public ThumbWidget() {
        hitTestPolicy(HitTestPolicy.OPAQUE);
        semanticRole(SemanticRole.SEPARATOR);
        focusPolicy(FocusPolicy.KEYBOARD_ONLY);
        focusable(true);
        WidgetDirectives.dragDelta(
                event -> {
                    var handler = onDragDelta;
                    if (handler != null) handler.accept(event);
                },
                () -> {
                    var handler = onDragStart;
                    if (handler != null) handler.run();
                },
                event -> {
                    var handler = onDragEnd;
                    if (handler != null) handler.accept(event);
                },
                enabledProxy,
                internalInteractions
        ).attach(this);
    }

    /// Creates a new thumb handle.
    public static ThumbWidget create() {
        return new ThumbWidget();
    }

    /// Sets the preferred logical width and height.
    public ThumbWidget size(float width, float height) {
        checkMutation();
        if (!Float.isFinite(width) || width < 0f || !Float.isFinite(height) || height < 0f) {
            throw new IllegalArgumentException("Thumb size must be finite and non-negative");
        }
        this.width = width;
        this.height = height;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the preferred logical size.
    public ThumbWidget size(Size size) {
        Objects.requireNonNull(size, "size");
        return size(size.width(), size.height());
    }

    /// Returns the preferred logical size.
    public Size size() {
        return new Size(width, height);
    }

    /// Sets the pointer cursor displayed over this handle.
    public ThumbWidget cursor(CursorShape cursor) {
        checkMutation();
        this.cursor = Objects.requireNonNull(cursor, "cursor");
        markDirty(DirtyDomain.STYLE);
        return this;
    }

    /// Returns the configured pointer cursor.
    public CursorShape cursor() {
        return cursor;
    }

    /// Sets the drag-start callback.
    public ThumbWidget onDragStart(@Nullable Runnable onDragStart) {
        checkMutation();
        this.onDragStart = onDragStart;
        return this;
    }

    /// Sets the drag-delta callback.
    public ThumbWidget onDragDelta(@Nullable Consumer<DragDeltaEvent> onDragDelta) {
        checkMutation();
        this.onDragDelta = onDragDelta;
        return this;
    }

    /// Sets the drag-end callback (invoked with {@link DragDeltaEvent#cancelled()} on cancel or {@code Escape}).
    public ThumbWidget onDragEnd(@Nullable Consumer<DragDeltaEvent> onDragEnd) {
        checkMutation();
        this.onDragEnd = onDragEnd;
        return this;
    }

    /// Sets an optional reactive enablement flag checked before initiating drags.
    public ThumbWidget enabled(@Nullable ReadableBooleanSignal enabled) {
        checkBeforeMount();
        this.enabled = enabled;
        return this;
    }

    /// Sets an optional {@link MutableInteractionSource} emitting paired {@code DragInteraction} events.
    public ThumbWidget interactionSource(@Nullable MutableInteractionSource interactionSource) {
        checkBeforeMount();
        if (interactionForwarding != null) {
            interactionForwarding.unsubscribe();
            interactionForwarding = null;
        }
        this.interactionSource = interactionSource;
        if (interactionSource != null) {
            interactionForwarding = internalInteractions.subscribe(interactionSource::emit);
        }
        return this;
    }

    @Override
    protected CursorShape pointerCursor(CursorShape fallback) {
        return fallback == CursorShape.DEFAULT ? cursor : fallback;
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        var resolved = constraints.constrain(new Size(width, height));
        return LayoutMetrics.of(resolved.width(), resolved.height());
    }
}
