package org.glavo.oruto.core.component;

import org.glavo.oruto.core.focus.*;
import java.util.Collections;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.UnmodifiableView;

/// Owns sparse focus properties, value propagation and focus callbacks.
@NotNullByDefault
final class WidgetFocusSupport {
    /// Sparse direct and bubbling callbacks.
    private static final PropertyKey<EnumMap<FocusEventKind, Consumer<FocusEvent>>> FOCUS_EVENTS = new PropertyKey<>();
    /// Optional reactive attachment.
    static final PropertyKey<FocusHandle> HANDLE = new PropertyKey<>();
    /// Optional spatial overrides.
    static final PropertyKey<FocusNeighbors> NEIGHBORS = new PropertyKey<>();
    /// Optional delegated {@link FocusEditable} handler for wrapped focusable controls.
    static final PropertyKey<FocusEditable> FOCUS_EDITABLE = new PropertyKey<>();
    /// Optional focusable registration.
    static final PropertyKey<Boolean> FOCUSABLE = new PropertyKey<>();
    /// Optional focus scope registration.
    static final PropertyKey<FocusScopeConfig> FOCUS_SCOPE = new PropertyKey<>();
    /// Optional focus-chain contextual values keyed by identity.
    private static final PropertyKey<Map<FocusedValueKey<?>, Object>> FOCUSED_VALUES = new PropertyKey<>();

    /// Static operations on the owning widget.
    private WidgetFocusSupport() {}

    /// Attaches or removes a typed contextual value surfaced along the active focus chain.
    static <T> Widget focusedValue(Widget widget, FocusedValueKey<T> key, @Nullable T value) {
        widget.checkMutation();
        Objects.requireNonNull(key, "key");
        @Nullable Map<FocusedValueKey<?>, Object> map = widget.property(FOCUSED_VALUES);
        if (value == null) {
            if (map == null || !map.containsKey(key)) return widget;
            map.remove(key);
            if (map.isEmpty()) widget.store(FOCUSED_VALUES, null);
        } else {
            if (map == null) {
                map = new IdentityHashMap<>();
                widget.store(FOCUSED_VALUES, map);
            }
            if (Objects.equals(map.get(key), value)) return widget;
            map.put(key, value);
        }
        if (widget.isMounted() && widget.runtime().focusManager().isAncestorOrSelfFocused(widget)) {
            widget.runtime().focusManager().refreshFocusedValues();
        }
        return widget;
    }

    /// Reads a focused value attached directly to this widget without walking ancestors.
    @SuppressWarnings("unchecked")
    static <T> @Nullable T localFocusedValue(Widget widget, FocusedValueKey<T> key) {
        Objects.requireNonNull(key, "key");
        @Nullable Map<FocusedValueKey<?>, Object> map = widget.property(FOCUSED_VALUES);
        return map == null ? null : (T) map.get(key);
    }

    /// Returns a read-only view of this widget's local focused-value bindings.
    static @UnmodifiableView Map<FocusedValueKey<?>, Object> localFocusedValuesMap(Widget widget) {
        @Nullable Map<FocusedValueKey<?>, Object> map = widget.property(FOCUSED_VALUES);
        return map == null ? Map.of() : Collections.unmodifiableMap(map);
    }

    /// Transfers exclusive ownership of the handle.
    static Widget focusHandle(Widget widget, @Nullable FocusHandle handle) {
        widget.checkMutation();
        @Nullable var old = widget.focusHandle();
        if (old == handle) return widget;
        if (handle != null && handle.owner() != null) handle.owner().focusHandle(null);
        widget.store(HANDLE, handle);
        if (old != null) old.bind(null);
        if (handle != null) handle.bind(widget);
        return widget;
    }

    /// Delivers one direct or bubbling notification.
    static void deliverFocus(Widget widget, FocusEvent event) {
        @Nullable var events = widget.property(FOCUS_EVENTS);
        if (events == null) return;
        @Nullable var callback = events.get(event.kind());
        if (callback != null) callback.accept(event);
    }

    /// Appends a callback in registration order.
    static Widget listenFocus(Widget widget, FocusEventKind kind, Consumer<FocusEvent> listener) {
        widget.checkMutation();
        @Nullable var events = widget.property(FOCUS_EVENTS);
        if (events == null) {
            events = new EnumMap<>(FocusEventKind.class);
            widget.store(FOCUS_EVENTS, events);
        }
        events.merge(kind, listener, Consumer::andThen);
        return widget;
    }

    /// Releases the reactive attachment when the widget leaves the tree.
    static void releaseHandle(Widget widget) {
        @Nullable var handle = widget.focusHandle();
        if (handle != null) {
            widget.store(HANDLE, null);
            handle.bind(null);
        }
    }
}
