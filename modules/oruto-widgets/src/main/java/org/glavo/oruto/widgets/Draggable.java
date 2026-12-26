package org.glavo.oruto.widgets;

import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.dnd.DragDataKey;
import org.glavo.oruto.core.dnd.DragEffect;
import org.glavo.oruto.core.dnd.DragPayload;
import org.glavo.oruto.core.dnd.DragPreview;
import org.glavo.oruto.core.dnd.DragResult;
import org.glavo.oruto.core.dnd.DragSourceHandler;
import org.glavo.oruto.core.dnd.DragStartRequest;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.spi.surface.CursorShape;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Convenience wrapper attaching typed in-app drag initiation and optional active dimming to any child widget.
@SuppressWarnings("exports")
@NotNullByDefault
public final class Draggable extends Component {
    /// Opacity applied to the wrapped content while this source is actively dragged.
    public static final float DRAGGING_OPACITY = 0.45f;

    /// Wrapped content subtree.
    private final Widget child;
    /// Supplier producing the start request when drag threshold is exceeded.
    private final Supplier<@Nullable DragStartRequest> requestSupplier;
    /// Optional explicit preview overriding the supplier's preview when non-null.
    private @Nullable DragPreview previewOverride;
    /// Optional explicit allowed effect set overriding the supplier's effects when non-null.
    private @Nullable @Unmodifiable Set<DragEffect> allowedOverride;
    /// Custom drag threshold in logical units, or negative for platform defaults.
    private float thresholdDp = -1f;
    /// Whether opacity dims while this widget is the active drag source.
    private boolean dimWhileDragging = true;
    /// Optional completion listener invoked when the drag finishes.
    private @Nullable Consumer<DragResult> endListener;

    /// Constructs a draggable wrapper from a dynamic start request supplier.
    private Draggable(Widget child, Supplier<@Nullable DragStartRequest> requestSupplier) {
        this.child = Objects.requireNonNull(child, "child");
        this.requestSupplier = Objects.requireNonNull(requestSupplier, "requestSupplier");
    }

    /// Creates a draggable wrapper carrying a single typed payload entry.
    public static <T> Draggable of(Widget child, DragDataKey<T> key, T value) {
        return of(child, DragPayload.of(key, value));
    }

    /// Creates a draggable wrapper carrying the supplied immutable payload.
    public static Draggable of(Widget child, DragPayload payload) {
        Objects.requireNonNull(payload, "payload");
        return new Draggable(child, () -> DragStartRequest.move(payload, null));
    }

    /// Creates a draggable wrapper whose start request is evaluated when dragging begins.
    public static Draggable of(Widget child, Supplier<@Nullable DragStartRequest> requestSupplier) {
        return new Draggable(child, requestSupplier);
    }

    /// Overrides the floating drag preview shown under the pointer.
    public Draggable preview(@Nullable DragPreview preview) {
        checkMutation();
        previewOverride = preview;
        return this;
    }

    /// Overrides the set of transfer effects permitted for this drag source.
    public Draggable allowedEffects(Set<DragEffect> effects) {
        checkMutation();
        Objects.requireNonNull(effects, "effects");
        allowedOverride = Set.copyOf(EnumSet.copyOf(effects));
        return this;
    }

    /// Sets an explicit activation distance threshold in logical units.
    public Draggable threshold(float thresholdDp) {
        checkMutation();
        if (Float.isNaN(thresholdDp)) {
            throw new IllegalArgumentException("Drag threshold must not be NaN");
        }
        this.thresholdDp = thresholdDp;
        return this;
    }

    /// Controls whether the wrapped child dims to {@link #DRAGGING_OPACITY} while being dragged.
    public Draggable dimWhileDragging(boolean enabled) {
        checkMutation();
        dimWhileDragging = enabled;
        return this;
    }

    /// Registers a callback invoked once the initiated drag completes, rejects, or cancels.
    public Draggable onDragEnd(Consumer<DragResult> listener) {
        checkMutation();
        endListener = Objects.requireNonNull(listener, "listener");
        return this;
    }

    /// Builds the retained host box with drag source registration and reactive opacity feedback.
    @Override
    protected Widget build(BuildContext cx) {
        var host = Box.create().child(new ContentSlot(child));
        var drag = cx.runtime().dragManager();
        host.dragSource(new DragSourceHandler() {
            @Override
            public @Nullable DragStartRequest onDragStart(Widget source, PointerEvent startEvent) {
                @Nullable DragStartRequest base = requestSupplier.get();
                if (base == null) return null;
                var effects = allowedOverride != null ? allowedOverride : base.allowedEffects();
                var preview = previewOverride != null ? previewOverride : base.preview();
                return new DragStartRequest(base.payload(), effects, preview);
            }

            @Override
            public void onDragEnd(Widget source, DragResult result) {
                if (endListener != null) endListener.accept(result);
            }
        }, thresholdDp);
        host.style(s -> {
            s.set(StyleKey.CURSOR, CursorShape.GRAB);
            if (dimWhileDragging) {
                s.bind(StyleKey.OPACITY, () -> drag.activeSourceSignal().get() == host ? DRAGGING_OPACITY : 1f);
            }
        });
        return host;
    }
}
