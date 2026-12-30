package org.glavo.oruto.core.host;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.controller.*;
import java.util.*;
import org.glavo.oruto.spi.host.PlatformHost;
import java.util.function.Consumer;

/// One subscription per selected driver, released with its final window.
@NotNullByDefault
final class ControllerSubscriptions implements ControllerListener {
    /// Host identities across independent UI threads.
    private static final Map<Object, Map<ControllerSelectionPolicy, ControllerSubscriptions>> HOSTS =
            new IdentityHashMap<>();
    /// Capability identity isolates independent browser tabs hosted by the same event loop.
    private final Object key;
    /// Selected input provider.
    final @Nullable ControllerCapability capability;
    /// Snapshot supports window closure inside a callback and cross-thread driver delivery.
    private volatile @Unmodifiable List<ControllerRouter> windows = List.of();

    /// Mirrors share the same stream for the owner and any active popup.
    ControllerSubscriptions(ControllerSubscriptions owner) {
        key = owner;
        capability = null;
    }

    /// Tracks one driver for all windows that resolved to it.
    private ControllerSubscriptions(Object key, @Nullable ControllerCapability capability) {
        this.key = key;
        this.capability = capability;
    }

    /// Attaches with the default provider precedence.
    static ControllerSubscriptions attach(PlatformHost host, ControllerRouter router) {
        return attach(host, router, ControllerSelectionPolicy.automatic());
    }

    /// Resolves each policy once per host or browser tab, sharing the native listener across policies.
    static ControllerSubscriptions attach(PlatformHost host, ControllerRouter router, ControllerSelectionPolicy policy) {
        if (policy == ControllerSelectionPolicy.disabled()) return new ControllerSubscriptions(host, null);
        @Nullable var nativeInput = host.queryCapability(ControllerCapability.class);
        Object key = nativeInput == null ? host : nativeInput;
        ControllerSubscriptions group;
        synchronized (HOSTS) {
            var drivers = HOSTS.getOrDefault(key, new IdentityHashMap<>());
            group = drivers.computeIfAbsent(policy, choice -> {
                @Nullable var provider = choice.replacement(nativeInput != null);
                @Nullable var input = provider == null ? nativeInput : provider.create(host.eventLoop());
                for (var existing : drivers.values()) {
                    if (existing.capability == input) return existing;
                }
                return new ControllerSubscriptions(key, input);
            });
            HOSTS.put(key, drivers);
        }
        int count;
        synchronized (group) {
            var next = new ArrayList<>(group.windows);
            next.add(router);
            group.windows = List.copyOf(next);
            count = next.size();
        }
        try {
            if (count == 1 && group.capability != null) group.capability.setListener(group);
            return group;
        } catch (RuntimeException | Error failure) {
            group.remove(router);
            throw failure;
        }
    }

    /// Stops hardware polling at the final unsubscribe.
    void remove(ControllerRouter router) {
        boolean empty;
        synchronized (this) {
            windows = windows.stream().filter(window -> window != router).toList();
            empty = windows.isEmpty();
        }
        if (!empty) return;
        synchronized (HOSTS) {
            @Nullable var drivers = HOSTS.get(key);
            if (drivers != null) {
                drivers.values().removeIf(group -> group == this);
                if (drivers.isEmpty()) HOSTS.remove(key);
            }
        }
        if (capability != null) capability.setListener(null);
    }

    /// Enters each window's input batch.
    private void send(Consumer<ControllerRouter> event) {
        var targets = key instanceof ControllerSubscriptions owner ? owner.windows : windows;
        for (var window : targets) window.enqueue(event);
    }

    /// Forwards the device event.
    @Override public void onConnected(ControllerInfo info) {
        send(listener -> listener.onConnected(info));
    }

    /// Forwards the device event.
    @Override public void onDisconnected(long id) {
        send(listener -> listener.onDisconnected(id));
    }

    /// Forwards the device event.
    @Override public void onButtonChanged(long id, GamepadButton button, boolean pressed, long time) {
        send(listener -> listener.onButtonChanged(id, button, pressed, time));
    }

    /// Forwards the device event.
    @Override public void onAxisChanged(long id, GamepadAxis axis, float value, long time) {
        send(listener -> listener.onAxisChanged(id, axis, value, time));
    }

    /// Forwards the device event.
    @Override public void onNavigationAction(long id, UINavigationAction action, boolean repeat, long time) {
        send(listener -> listener.onNavigationAction(id, action, repeat, time));
    }

    /// Forwards a rotary encoder delta sample.
    @Override public void onRotaryDelta(long id, float deltaDetents, float velocityDetentsPerSec, long time) {
        send(listener -> listener.onRotaryDelta(id, deltaDetents, velocityDetentsPerSec, time));
    }

    /// Forwards the device event.
    @Override public void onBatteryChanged(long id, int percent, boolean charging) {
        send(listener -> listener.onBatteryChanged(id, percent, charging));
    }
}
