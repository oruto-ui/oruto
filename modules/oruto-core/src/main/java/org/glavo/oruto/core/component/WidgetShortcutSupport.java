package org.glavo.oruto.core.component;

import org.glavo.oruto.core.component.Widget.AcceleratorBinding;
import org.glavo.oruto.core.component.Widget.StandardShortcutBinding;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.AccessKeyManager;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.core.input.StandardShortcut;
import org.glavo.oruto.core.input.ShortcutOverrideEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Registers and resolves accelerators, platform shortcuts and access keys.
@NotNullByDefault
final class WidgetShortcutSupport {
    /// Optional keyboard accelerator bindings owned by this widget.
    private static final PropertyKey<List<AcceleratorBinding>> ACCELERATORS = new PropertyKey<>();
    /// Optional platform-resolved standard shortcut bindings owned by this widget.
    private static final PropertyKey<List<StandardShortcutBinding>> STANDARD_SHORTCUTS = new PropertyKey<>();
    /// Optional normalized access-key mnemonic sequence.
    static final PropertyKey<String> ACCESS_KEY = new PropertyKey<>();
    /// Marks this widget as a nested access-key scope boundary.
    static final PropertyKey<Boolean> ACCESS_KEY_SCOPE = new PropertyKey<>();
    /// Optional custom handler invoked when this widget's access key matches.
    private static final PropertyKey<Runnable> ON_ACCESS_KEY = new PropertyKey<>();
    /// Optional shortcut-override negotiation handler consulted before window-scoped accelerators fire.
    static final PropertyKey<Consumer<ShortcutOverrideEvent>> SHORTCUT_OVERRIDE = new PropertyKey<>();

    /// Static operations on the owning widget.
    private WidgetShortcutSupport() {}

    /// Registers a binding and refreshes the mounted accelerator index.
    private static <T> Widget addBinding(Widget widget, PropertyKey<List<T>> key, T binding) {
        @Nullable var bindings = widget.property(key);
        if (bindings == null) {
            bindings = new ArrayList<>(2);
            widget.store(key, bindings);
        }
        bindings.add(binding);
        if (widget.isMounted()) widget.runtime().syncAcceleratorOwner(widget);
        widget.markDirty(DirtyDomain.SEMANTICS);
        return widget;
    }

    /// Attaches a single-source {@link KeyboardAccelerator} binding with an optional enabled predicate and label.
    static Widget accelerator(Widget widget, KeyboardAccelerator accelerator, @Nullable BooleanSupplier enabled,
                              Runnable action, @Nullable String description) {
        widget.checkMutation();
        Objects.requireNonNull(accelerator, "accelerator");
        Objects.requireNonNull(action, "action");
        return addBinding(widget, ACCELERATORS, new AcceleratorBinding(accelerator, action, enabled, description));
    }

    /// Attaches a conditionally enabled platform-aware {@link StandardShortcut} with an optional prefix-hint label.
    static Widget standardShortcut(Widget widget, StandardShortcut shortcut, @Nullable BooleanSupplier enabled,
                                   Runnable action, @Nullable String description) {
        widget.checkMutation();
        Objects.requireNonNull(shortcut, "shortcut");
        Objects.requireNonNull(action, "action");
        return addBinding(widget, STANDARD_SHORTCUTS, new StandardShortcutBinding(shortcut, action, enabled, description));
    }

    /// Returns all {@link KeyboardAccelerator} declarations attached to this widget, resolving standard shortcuts
    /// against {@link Environment#SHORTCUT_PLATFORM}.
    static @Unmodifiable List<KeyboardAccelerator> accelerators(Widget widget) {
        @Nullable List<AcceleratorBinding> list = widget.property(ACCELERATORS);
        @Nullable List<StandardShortcutBinding> std = widget.property(STANDARD_SHORTCUTS);
        if ((list == null || list.isEmpty()) && (std == null || std.isEmpty())) return List.of();
        var result = new ArrayList<KeyboardAccelerator>((list == null ? 0 : list.size()) + (std == null ? 0 : std.size()));
        if (list != null) {
            for (var binding : list) result.add(binding.accelerator());
        }
        if (std != null && !std.isEmpty()) {
            var platform = widget.environment().get(Environment.SHORTCUT_PLATFORM);
            for (var binding : std) result.addAll(binding.shortcut().resolve(platform));
        }
        return List.copyOf(result);
    }

    /// Returns all active accelerator bindings including platform-resolved {@link StandardShortcut} entries.
    static @Unmodifiable List<AcceleratorBinding> acceleratorBindings(Widget widget) {
        @Nullable List<AcceleratorBinding> list = widget.property(ACCELERATORS);
        @Nullable List<StandardShortcutBinding> std = widget.property(STANDARD_SHORTCUTS);
        if (std == null || std.isEmpty()) return list == null ? List.of() : List.copyOf(list);
        var platform = widget.environment().get(Environment.SHORTCUT_PLATFORM);
        var combined = new ArrayList<AcceleratorBinding>((list == null ? 0 : list.size()) + std.size() * 2);
        if (list != null) combined.addAll(list);
        for (var binding : std) {
            for (var acc : binding.shortcut().resolve(platform)) {
                combined.add(new AcceleratorBinding(acc, binding.action(), binding.enabled(), binding.description()));
            }
        }
        return List.copyOf(combined);
    }

    /// Reports whether this widget owns any explicit or standard keyboard accelerator bindings.
    static boolean hasAccelerators(Widget widget) {
        @Nullable List<AcceleratorBinding> list = widget.property(ACCELERATORS);
        if (list != null && !list.isEmpty()) return true;
        @Nullable List<StandardShortcutBinding> std = widget.property(STANDARD_SHORTCUTS);
        return std != null && !std.isEmpty();
    }

    /// Assigns or clears a `1..3` character ASCII access-key mnemonic for KeyTip discovery.
    static Widget accessKey(Widget widget, @Nullable String sequence) {
        widget.checkMutation();
        @Nullable String normalized = sequence == null ? null : AccessKeyManager.normalizeSequence(sequence);
        widget.store(ACCESS_KEY, normalized);
        if (widget.isMounted()) widget.runtime().accessKeyManager().syncWidget(widget);
        return widget;
    }

    /// Marks or unmarks this widget as a nested access-key scope boundary.
    static Widget accessKeyScope(Widget widget, boolean isScope) {
        widget.checkMutation();
        widget.store(ACCESS_KEY_SCOPE, isScope ? Boolean.TRUE : null);
        return widget;
    }

    /// Registers a handler allowing this widget to preempt window-scoped accelerators when it or a descendant has focus.
    static Widget onShortcutOverride(Widget widget, @Nullable Consumer<ShortcutOverrideEvent> handler) {
        widget.checkMutation();
        widget.store(SHORTCUT_OVERRIDE, handler);
        return widget;
    }

    /// Installs or clears the callback invoked when this widget's access key is triggered.
    static Widget onAccessKeyInvoked(Widget widget, @Nullable Runnable handler) {
        widget.checkMutation();
        widget.store(ON_ACCESS_KEY, handler);
        return widget;
    }

    /// Activates this widget via its access-key handler, falling back to keyboard focus when focusable.
    static void invokeAccessKey(Widget widget) {
        @Nullable Runnable handler = widget.property(ON_ACCESS_KEY);
        if (handler != null) {
            handler.run();
        } else if (widget.isMounted() && widget.isFocusable()) {
            widget.runtime().focusManager().requestFocus(new FocusTarget(widget), FocusOrigin.KEYBOARD);
        }
    }
}
