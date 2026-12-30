package org.glavo.oruto.core.focus;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.spi.controller.ControllerInfo;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-writer registry mapping connected device channels to declarative {@link NavigationGroupId}s.
///
/// Registrations are evaluated in insertion order; the first matching binding wins.
@NotNullByDefault
public final class DeviceNavigationBindings {
    /// Active bindings in deterministic registration order.
    private final List<NavigationBinding> entries = new ArrayList<>();
    /// Optional owner callback verifying the writer thread.
    private final Runnable checkThread;
    /// Optional listener invoked whenever bindings change.
    private final Consumer<@Nullable NavigationGroupId> onChange;

    /// Creates a registry backed by the host session's writer guard and change hook.
    public DeviceNavigationBindings(Runnable checkThread, Consumer<@Nullable NavigationGroupId> onChange) {
        this.checkThread = Objects.requireNonNull(checkThread, "checkThread");
        this.onChange = Objects.requireNonNull(onChange, "onChange");
    }

    /// Registers {@code binding} and returns an idempotent {@link Subscription} removing only this entry.
    public Subscription bind(NavigationBinding binding) {
        checkThread.run();
        Objects.requireNonNull(binding, "binding");
        entries.add(binding);
        onChange.accept(binding.group());
        return () -> {
            checkThread.run();
            if (entries.remove(binding)) {
                onChange.accept(binding.group());
            }
        };
    }

    /// Convenience shortcut binding an exact controller ID's primary channel to {@code group}.
    public Subscription bind(long controllerId, NavigationGroupId group) {
        return bind(NavigationBinding.primary(DeviceMatcher.byId(controllerId), group));
    }

    /// Convenience shortcut binding matching devices on {@code channel} to {@code group}.
    public Subscription bind(DeviceMatcher matcher, NavigationInputChannel channel, NavigationGroupId group) {
        return bind(new NavigationBinding(matcher, channel, group,
                null, RightStickBindingMode.SCROLL_VIEWPORT, true));
    }

    /// Removes all bindings targeting {@code group}.
    public void unbindGroup(NavigationGroupId group) {
        checkThread.run();
        Objects.requireNonNull(group, "group");
        if (entries.removeIf(b -> b.group().equals(group))) {
            onChange.accept(group);
        }
    }

    /// Removes every registered binding and notifies observers.
    public void clear() {
        checkThread.run();
        if (entries.isEmpty()) return;
        var groups = new HashSet<NavigationGroupId>();
        for (int i = 0; i < entries.size(); i++) groups.add(entries.get(i).group());
        entries.clear();
        for (var group : groups) onChange.accept(group);
    }

    /// Returns whether at least one binding is currently registered.
    public boolean hasBindings() {
        return !entries.isEmpty();
    }

    /// Resolves the first binding matching {@code (info, kindSlotIndex, channel)}, or {@code null}.
    public @Nullable NavigationBinding resolve(@Nullable ControllerInfo info, int kindSlotIndex,
                                               NavigationInputChannel channel) {
        if (info == null || entries.isEmpty()) return null;
        for (int i = 0; i < entries.size(); i++) {
            var binding = entries.get(i);
            if (binding.channel() == channel && binding.matcher().matches(info, kindSlotIndex)) {
                return binding;
            }
        }
        return null;
    }

    /// Returns the first non-null {@link FocusVisualStyle} registered for {@code group}, if any.
    public @Nullable FocusVisualStyle ringStyle(NavigationGroupId group) {
        for (int i = 0; i < entries.size(); i++) {
            var binding = entries.get(i);
            if (binding.group().equals(group) && binding.ringStyle() != null) {
                return binding.ringStyle();
            }
        }
        return null;
    }

    /// Returns whether {@code group} still has at least one active binding.
    public boolean hasBindingsFor(NavigationGroupId group) {
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).group().equals(group)) return true;
        }
        return false;
    }
}
