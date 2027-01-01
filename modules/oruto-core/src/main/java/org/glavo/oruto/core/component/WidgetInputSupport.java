package org.glavo.oruto.core.component;

import org.glavo.oruto.base.geometry.Insets;
import org.glavo.oruto.core.input.GamepadAxisEvent;
import org.glavo.oruto.core.input.GamepadButtonEvent;
import org.glavo.oruto.core.input.UINavigationEvent;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.EventRouteKind;
import org.glavo.oruto.core.input.GestureRecognizer;
import org.glavo.oruto.core.input.HitShape;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Resolves input targeting, gesture registration and per-phase routed listeners.
@NotNullByDefault
final class WidgetInputSupport {
    /// Optional semantic handlers share the sparse event store.
    static final PropertyKey<EnumMap<EventPhase, Consumer<RoutedEventContext<UINavigationEvent>>>> NAVIGATION = new PropertyKey<>();
    /// Optional raw gamepad button listeners.
    static final PropertyKey<EnumMap<EventPhase, Consumer<RoutedEventContext<GamepadButtonEvent>>>> GAMEPAD_BUTTON = new PropertyKey<>();
    /// Optional raw gamepad axis listeners.
    static final PropertyKey<EnumMap<EventPhase, Consumer<RoutedEventContext<GamepadAxisEvent>>>> GAMEPAD_AXIS = new PropertyKey<>();
    /// Optional policy registration.
    static final PropertyKey<HitTestPolicy> POLICY = new PropertyKey<>();
    /// Optional slop registration.
    static final PropertyKey<Boolean> SLOP = new PropertyKey<>();
    /// Optional non-rectangular hit mask evaluated in local bounds coordinates.
    static final PropertyKey<HitShape> HIT_SHAPE = new PropertyKey<>();
    /// Optional device-agnostic outward logical hit expansion.
    static final PropertyKey<Insets> HIT_INSETS = new PropertyKey<>();
    /// Optional pointer registration.
    static final PropertyKey<EnumMap<EventPhase, Consumer<RoutedEventContext<PointerEvent>>>> POINTER = new PropertyKey<>();
    /// Optional keyboard registration.
    static final PropertyKey<EnumMap<EventPhase, Consumer<RoutedEventContext<KeyEvent>>>> KEYBOARD = new PropertyKey<>();
    /// Optional read-only post-route pointer observers.
    static final PropertyKey<Consumer<RoutedEventContext<PointerEvent>>> POINTER_OBSERVED = new PropertyKey<>();
    /// Optional read-only post-route keyboard observers.
    static final PropertyKey<Consumer<RoutedEventContext<KeyEvent>>> KEYBOARD_OBSERVED = new PropertyKey<>();
    /// Optional read-only post-route navigation observers.
    static final PropertyKey<Consumer<RoutedEventContext<UINavigationEvent>>> NAVIGATION_OBSERVED = new PropertyKey<>();
    /// Registrations in tie-breaking order, absent on widgets without gestures.
    static final PropertyKey<ArrayList<GestureRecognizer>> RECOGNIZERS = new PropertyKey<>();

    /// Static operations on the owning widget.
    private WidgetInputSupport() {}

    /// Containers are transparent to input until a target registration is present.
    static HitTestPolicy hitTestPolicy(Widget widget) {
        @Nullable HitTestPolicy policy = widget.property(POLICY);
        if (policy != null) return policy;
        return widget.hasGestureRecognizers() || widget.property(POINTER) != null || widget.dragSource() != null
                || widget.dropTarget() != null || widget.isFocusable() ? HitTestPolicy.OPAQUE : HitTestPolicy.PASSTHROUGH;
    }

    /// Adds a recognizer by identity for subsequent presses.
    static Widget addGestureRecognizer(Widget widget, GestureRecognizer recognizer) {
        widget.checkMutation();
        Objects.requireNonNull(recognizer);
        @Nullable var recognizers = widget.property(RECOGNIZERS);
        if (recognizers == null) {
            recognizers = new ArrayList<>();
            widget.store(RECOGNIZERS, recognizers);
            invalidateGestureTarget(widget);
        }
        for (var existing : recognizers) if (existing == recognizer) return widget;
        recognizers.add(recognizer);
        return widget;
    }

    /// Removes a registration by identity without cancelling already enrolled entries.
    static Widget removeGestureRecognizer(Widget widget, GestureRecognizer recognizer) {
        widget.checkMutation();
        Objects.requireNonNull(recognizer);
        @Nullable var recognizers = widget.property(RECOGNIZERS);
        if (recognizers == null) return widget;
        for (int i = 0; i < recognizers.size(); i++) {
            if (recognizers.get(i) != recognizer) continue;
            recognizers.remove(i);
            if (recognizers.isEmpty()) {
                widget.store(RECOGNIZERS, null);
                invalidateGestureTarget(widget);
            }
            break;
        }
        return widget;
    }

    /// Snapshot of recognizers in registration order.
    static @Unmodifiable List<GestureRecognizer> gestureRecognizers(Widget widget) {
        @Nullable var recognizers = widget.property(RECOGNIZERS);
        return recognizers == null ? List.of() : List.copyOf(recognizers);
    }

    /// Receives borrowed pointer cursors in registration order.
    static Widget onPointer(Widget widget, EventPhase phase, Consumer<RoutedEventContext<PointerEvent>> listener) {
        boolean first = widget.property(POINTER) == null;
        listen(widget, POINTER, phase, listener);
        if (first && widget.isMounted()) widget.host().markHitGeometryDirty();
        return widget;
    }

    /// Appends a listener to a sparse per-phase chain.
    static <E> Widget listen(Widget widget, PropertyKey<EnumMap<EventPhase, Consumer<RoutedEventContext<E>>>> key,
                             EventPhase phase, Consumer<RoutedEventContext<E>> listener) {
        widget.checkMutation();
        Objects.requireNonNull(phase);
        Objects.requireNonNull(listener);
        @Nullable EnumMap<EventPhase, Consumer<RoutedEventContext<E>>> handlers = widget.property(key);
        if (handlers == null) {
            handlers = new EnumMap<>(EventPhase.class);
            widget.store(key, handlers);
        }
        handlers.merge(phase, listener, Consumer::andThen);
        widget.markDirty(DirtyDomain.SEMANTICS);
        return widget;
    }

    /// Refreshes the implicit hit policy after the first addition or last removal.
    private static void invalidateGestureTarget(Widget widget) {
        if (widget.isMounted()) {
            widget.host().markHitGeometryDirty();
            widget.markDirty(DirtyDomain.SEMANTICS);
        }
    }

    /// Dispatches the current phase without creating iterators.
    static <E> void deliver(Widget widget, PropertyKey<EnumMap<EventPhase, Consumer<RoutedEventContext<E>>>> key,
                            RoutedEventContext<E> context) {
        if (context.currentTarget() != widget) throw new IllegalArgumentException("Incorrect route target");
        @Nullable EnumMap<EventPhase, Consumer<RoutedEventContext<E>>> handlers = widget.property(key);
        if (handlers != null) {
            @Nullable Consumer<RoutedEventContext<E>> handler = handlers.get(context.phase());
            if (handler != null) handler.accept(context);
        }
    }

    /// Appends a read-only post-route observer and enables the widget's fast observer flag.
    static <E> Widget listenObserved(Widget widget,
                                     PropertyKey<Consumer<RoutedEventContext<E>>> key,
                                     Consumer<RoutedEventContext<E>> listener) {
        widget.checkMutation();
        Objects.requireNonNull(listener, "listener");
        @Nullable Consumer<RoutedEventContext<E>> existing = widget.property(key);
        widget.store(key, existing == null ? listener : existing.andThen(listener));
        widget.hasObservedListeners = true;
        return widget;
    }

    /// Dispatches read-only post-route observers registered on {@code widget}, if any.
    static <E> void deliverObserved(Widget widget,
                                    PropertyKey<Consumer<RoutedEventContext<E>>> key,
                                    RoutedEventContext<E> context) {
        if (context.currentTarget() != widget) throw new IllegalArgumentException("Incorrect route target");
        @Nullable Consumer<RoutedEventContext<E>> handler = widget.property(key);
        if (handler != null) handler.accept(context);
    }

    /// Reports whether {@code widget} has a registered listener for {@code kind} and {@code phase}.
    static boolean hasEventListener(Widget widget, EventRouteKind kind, EventPhase phase, boolean observing) {
        if (observing) {
            return switch (kind) {
                case POINTER -> widget.property(POINTER_OBSERVED) != null;
                case KEY -> widget.property(KEYBOARD_OBSERVED) != null;
                case NAVIGATION -> widget.property(NAVIGATION_OBSERVED) != null;
                case GAMEPAD, GESTURE -> false;
            };
        }
        return switch (kind) {
            case POINTER -> hasPhaseListener(widget, POINTER, phase);
            case KEY -> hasPhaseListener(widget, KEYBOARD, phase);
            case NAVIGATION -> hasPhaseListener(widget, NAVIGATION, phase);
            case GAMEPAD -> hasPhaseListener(widget, GAMEPAD_BUTTON, phase)
                    || hasPhaseListener(widget, GAMEPAD_AXIS, phase);
            case GESTURE -> widget.hasGestureRecognizers();
        };
    }

    /// Checks whether a sparse per-phase listener map contains a handler for {@code phase}.
    private static <E> boolean hasPhaseListener(
            Widget widget, PropertyKey<EnumMap<EventPhase, Consumer<RoutedEventContext<E>>>> key, EventPhase phase) {
        @Nullable EnumMap<EventPhase, Consumer<RoutedEventContext<E>>> handlers = widget.property(key);
        return handlers != null && handlers.get(phase) != null;
    }
}
