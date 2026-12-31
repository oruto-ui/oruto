package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.core.focus.FocusedValueKey;
import org.glavo.oruto.core.focus.FocusedValues;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.core.input.ShortcutPlatform;
import org.glavo.oruto.core.input.StandardShortcut;
import org.glavo.oruto.core.semantics.CommandId;
import org.glavo.oruto.core.semantics.CommandRegistry;
import org.glavo.oruto.spi.host.AppMenuItem;
import org.glavo.oruto.spi.host.AppMenuRole;
import org.glavo.oruto.theme.ActionRole;
import org.glavo.oruto.theme.PlatformEtiquette;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// First-class observable command synchronizing buttons, menus, command bars, palettes, and native app menus.
@NotNullByDefault
public final class UIAction {
    /// Stable command identifier.
    private final String id;
    /// Observable display label.
    private final Signal<String> label;
    /// Observable leading icon.
    private final Signal<@Nullable StandardIcon> icon = Signal.of(null);
    /// Observable structured keyboard shortcut (primary accelerator when multiple are registered).
    private final Signal<@Nullable KeyboardAccelerator> accelerator = Signal.of(null);
    /// Observable explicit accelerator list when multiple bindings are attached directly.
    private final Signal<@Unmodifiable List<KeyboardAccelerator>> accelerators = Signal.of(List.of());
    /// Observable platform-resolved standard shortcut.
    private final Signal<@Nullable StandardShortcut> standardShortcut = Signal.of(null);
    /// Observable semantic action role.
    private final Signal<ActionRole> role = Signal.of(ActionRole.DEFAULT);
    /// Observable OS-native application menu relocation role.
    private final Signal<AppMenuRole> menuRole = Signal.of(AppMenuRole.NONE);
    /// Observable enabled flag.
    private final BooleanSignal enabled = Signal.ofBoolean(true);
    /// Whether triggering automatically toggles between UNCHECKED and CHECKED.
    private final BooleanSignal checkable = Signal.ofBoolean(false);
    /// Observable tri-state checked state.
    private final Signal<CheckState> checkState = Signal.of(CheckState.UNCHECKED);
    /// Observable tooltip text.
    private final Signal<@Nullable String> tooltip = Signal.of(null);
    /// Observable status-bar hint text.
    private final Signal<@Nullable String> statusTip = Signal.of(null);
    /// Underlying command handler.
    private final Runnable handler;
    /// Optional binding connecting this command to a typed {@link FocusedValueKey}.
    private final @Nullable FocusedValueBinding<?> focusedBinding;

    /// Tracks active target resolution and reference count for focused-value commands.
    @NotNullByDefault
    private static final class FocusedValueBinding<T> {
        /// Key queried from {@link FocusedValues}.
        final FocusedValueKey<T> key;
        /// Optional predicate further gating execution when a value is present.
        final @Nullable Predicate<T> canExecute;
        /// Command body invoked with the resolved focused target.
        final Consumer<T> consumer;
        /// Most recently resolved target value.
        @Nullable T current;
        /// Active scope attachment count preventing premature clearing when sibling widgets unmount.
        int attachments;

        FocusedValueBinding(FocusedValueKey<T> key, @Nullable Predicate<T> canExecute, Consumer<T> consumer) {
            this.key = key;
            this.canExecute = canExecute;
            this.consumer = consumer;
        }

        boolean update(FocusedValues values, BooleanSignal enabled, @Nullable Consumer<Runnable> defer) {
            @Nullable T next = values.get(key);
            current = next;
            boolean ok = next != null && (canExecute == null || canExecute.test(next));
            if (enabled.peek() != ok) {
                if (defer != null) defer.accept(() -> enabled.set(ok));
                else enabled.set(ok);
            }
            return ok;
        }

        boolean invoke() {
            @Nullable T target = current;
            if (target == null) return false;
            if (canExecute != null && !canExecute.test(target)) return false;
            consumer.accept(target);
            return true;
        }
    }

    /// Constructs a command backed by reactive signals.
    private UIAction(String id, String label, Runnable handler, @Nullable FocusedValueBinding<?> focusedBinding) {
        this.id = Objects.requireNonNull(id, "id");
        this.label = Signal.of(Objects.requireNonNull(label, "label"));
        this.handler = Objects.requireNonNull(handler, "handler");
        this.focusedBinding = focusedBinding;
    }

    /// Creates a new observable command.
    public static UIAction of(String id, String label, Runnable handler) {
        return new UIAction(id, label, handler, null);
    }

    /// Creates an observable command that enables automatically when the active focus chain exposes {@code key}.
    /// Bind explicitly with {@link #bindFocusedValues(EffectScope, ReadableSignal)} or mount in a reactive control.
    public static <T> UIAction forFocusedValue(
            String id, String label, FocusedValueKey<T> key, Consumer<T> handler) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(handler, "handler");
        var binding = new FocusedValueBinding<>(key, null, handler);
        var action = new UIAction(id, label, binding::invoke, binding);
        action.enabled.set(false);
        return action;
    }

    /// Creates an observable command gated by both {@code key} presence and {@code canExecute}.
    public static <T> UIAction forFocusedValue(
            String id, String label, FocusedValueKey<T> key, Predicate<T> canExecute, Consumer<T> handler) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(canExecute, "canExecute");
        Objects.requireNonNull(handler, "handler");
        var binding = new FocusedValueBinding<>(key, canExecute, handler);
        var action = new UIAction(id, label, binding::invoke, binding);
        action.enabled.set(false);
        return action;
    }

    /// Reports whether this command tracks a {@link FocusedValueKey}.
    public boolean isFocusedValueAction() {
        return focusedBinding != null;
    }

    /// Connects a focused-value command to {@code focusedValues} for the lifetime of {@code scope}.
    public UIAction bindFocusedValues(EffectScope scope, ReadableSignal<FocusedValues> focusedValues) {
        return bindFocusedValues(scope, focusedValues, null);
    }

    /// Connects a focused-value command to {@code focusedValues}, optionally deferring signal writes
    /// when invoked inside a restricted commit phase.
    public UIAction bindFocusedValues(EffectScope scope, ReadableSignal<FocusedValues> focusedValues,
                                      @Nullable Consumer<Runnable> defer) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(focusedValues, "focusedValues");
        if (focusedBinding == null) return this;
        var binding = focusedBinding;
        binding.attachments++;
        scope.effect(() -> binding.update(focusedValues.get(), enabled, defer));
        scope.onDispose(() -> {
            if (--binding.attachments == 0) {
                binding.current = null;
                if (enabled.peek()) {
                    if (defer != null) defer.accept(() -> enabled.set(false));
                    else enabled.set(false);
                }
            }
        });
        return this;
    }

    /// Returns the stable command identifier.
    public String id() { return id; }

    /// Returns the observable display label signal.
    public Signal<String> label() { return label; }

    /// Returns the observable icon signal.
    public Signal<@Nullable StandardIcon> icon() { return icon; }

    /// Returns the observable structured accelerator signal.
    public Signal<@Nullable KeyboardAccelerator> accelerator() { return accelerator; }

    /// Returns the observable explicit multi-accelerator signal.
    public Signal<@Unmodifiable List<KeyboardAccelerator>> accelerators() { return accelerators; }

    /// Returns the observable platform-resolved standard shortcut signal.
    public Signal<@Nullable StandardShortcut> standardShortcut() { return standardShortcut; }

    /// Resolves all active accelerators for {@code platform} (index `0` is the primary display shortcut).
    public @Unmodifiable List<KeyboardAccelerator> resolvedAccelerators(ShortcutPlatform platform) {
        Objects.requireNonNull(platform, "platform");
        @Nullable var std = standardShortcut.peek();
        if (std != null) return std.resolve(platform);
        var explicit = accelerators.peek();
        if (!explicit.isEmpty()) return explicit;
        @Nullable var single = accelerator.peek();
        return single == null ? List.of() : List.of(single);
    }

    /// Returns the primary display accelerator for {@code platform}, or {@code null} when unbound.
    public @Nullable KeyboardAccelerator primaryAccelerator(ShortcutPlatform platform) {
        var resolved = resolvedAccelerators(platform);
        return resolved.isEmpty() ? null : resolved.getFirst();
    }

    /// Returns the observable semantic role signal.
    public Signal<ActionRole> role() { return role; }

    /// Returns the observable OS menu relocation role signal.
    public Signal<AppMenuRole> menuRole() { return menuRole; }

    /// Returns the observable enabled flag signal.
    public BooleanSignal enabled() { return enabled; }

    /// Returns the observable checkable flag signal.
    public BooleanSignal checkable() { return checkable; }

    /// Returns the observable tri-state check signal.
    public Signal<CheckState> checkState() { return checkState; }

    /// Returns the observable tooltip signal.
    public Signal<@Nullable String> tooltip() { return tooltip; }

    /// Returns the observable status-tip signal.
    public Signal<@Nullable String> statusTip() { return statusTip; }

    /// Convenience icon setter.
    public UIAction icon(@Nullable StandardIcon value) {
        icon.set(value);
        return this;
    }

    /// Convenience structured accelerator setter.
    public UIAction accelerator(@Nullable KeyboardAccelerator value) {
        standardShortcut.set(null);
        accelerators.set(value == null ? List.of() : List.of(value));
        accelerator.set(value);
        return this;
    }

    /// Convenience setter binding multiple ordered explicit accelerators (index `0` is primary display).
    public UIAction accelerators(List<KeyboardAccelerator> values) {
        var copy = List.copyOf(Objects.requireNonNull(values, "values"));
        standardShortcut.set(null);
        accelerators.set(copy);
        accelerator.set(copy.isEmpty() ? null : copy.getFirst());
        return this;
    }

    /// Convenience setter binding a platform-aware {@link StandardShortcut}.
    public UIAction shortcut(@Nullable StandardShortcut value) {
        accelerators.set(List.of());
        standardShortcut.set(value);
        accelerator.set(value == null ? null : value.primary(ShortcutPlatform.current()));
        return this;
    }

    /// Convenience semantic role setter.
    public UIAction role(ActionRole value) {
        role.set(Objects.requireNonNull(value, "role"));
        return this;
    }

    /// Convenience OS menu relocation role setter.
    public UIAction menuRole(AppMenuRole value) {
        menuRole.set(Objects.requireNonNull(value, "menuRole"));
        return this;
    }

    /// Convenience enabled setter.
    public UIAction enabled(boolean value) {
        enabled.set(value);
        return this;
    }

    /// Binds {@link #enabled()} to an external signal for the lifetime of {@code scope}.
    public UIAction bindEnabled(EffectScope scope, ReadableBooleanSignal source) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(source, "source");
        scope.effect(() -> enabled.set(source.get()));
        return this;
    }

    /// Convenience checkable setter.
    public UIAction checkable(boolean value) {
        checkable.set(value);
        return this;
    }

    /// Convenience boolean checked setter (maps to CHECKED / UNCHECKED).
    public UIAction checked(boolean value) {
        checkState.set(value ? CheckState.CHECKED : CheckState.UNCHECKED);
        return this;
    }

    /// Convenience tri-state check setter.
    public UIAction checkState(CheckState value) {
        checkState.set(Objects.requireNonNull(value, "checkState"));
        return this;
    }

    /// Convenience tooltip setter.
    public UIAction tooltip(@Nullable String value) {
        tooltip.set(value);
        return this;
    }

    /// Convenience status-tip setter.
    public UIAction statusTip(@Nullable String value) {
        statusTip.set(value);
        return this;
    }

    /// Reports whether this command is currently enabled.
    public boolean isEnabled() {
        return enabled.peek();
    }

    /// Triggers this command if enabled, automatically toggling {@link #checkState()} when checkable.
    public boolean trigger() {
        if (!enabled.peek()) return false;
        if (checkable.peek()) {
            checkState.set(checkState.peek() == CheckState.CHECKED ? CheckState.UNCHECKED : CheckState.CHECKED);
        }
        handler.run();
        return true;
    }

    /// Reactively registers this action in {@code registry} for the lifetime of {@code scope},
    /// keeping label, tooltip description, and enabled state synchronized with semantic command callers.
    public Subscription bindToCommandRegistry(CommandRegistry registry, EffectScope scope) {
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(scope, "scope");
        var commandId = new CommandId(id);
        var active = new AtomicBoolean(true);
        Subscription subscription = () -> {
            if (active.compareAndSet(true, false)) {
                registry.unregister(commandId);
            }
        };
        scope.effect(() -> {
            String currentLabel = label.get();
            @Nullable String tip = tooltip.get();
            enabled.get();
            if (!active.get()) return;
            registry.register(
                    commandId,
                    currentLabel,
                    tip == null ? "" : tip,
                    "",
                    enabled::peek,
                    ignored -> trigger());
        });
        scope.onDispose(subscription::unsubscribe);
        return subscription;
    }

    /// Creates a point-in-time immutable {@link MenuItem} snapshot of this command.
    /// Prefer {@link MenuWidget#ofActions} / {@link Menu#ofActions} for live reactive updates.
    public MenuItem toMenuItem() {
        return new MenuItem(
                label.peek(),
                !enabled.peek(),
                this::trigger,
                checkState.peek() == CheckState.CHECKED,
                java.util.List.of(),
                role.peek(),
                accelerator.peek());
    }

    /// Creates a point-in-time immutable {@link CommandBarItem} snapshot of this command.
    /// Prefer {@link CommandBarWidget#primaryActions} / {@link CommandBar#ofActions} for live reactive updates.
    public CommandBarItem toCommandBarItem() {
        return new CommandBarItem(
                label.peek(),
                icon.peek(),
                this::trigger,
                0,
                true,
                !enabled.peek(),
                checkState.peek() == CheckState.CHECKED,
                role.peek(),
                accelerator.peek(),
                false);
    }

    /// Creates a point-in-time immutable {@link CommandItem} snapshot of this command.
    /// Prefer {@link CommandPaletteWidget#ofActions} / {@link CommandPalette#ofActions} for live reactive updates.
    public CommandItem toCommandItem(PlatformEtiquette etiquette) {
        Objects.requireNonNull(etiquette, "etiquette");
        var platform = etiquette.primaryModifierMask() == KeyEvent.META ? ShortcutPlatform.MACOS : ShortcutPlatform.current();
        return toCommandItem(platform);
    }

    /// Creates a point-in-time immutable {@link CommandItem} snapshot resolved for {@code platform}.
    public CommandItem toCommandItem(ShortcutPlatform platform) {
        Objects.requireNonNull(platform, "platform");
        @Nullable var acc = primaryAccelerator(platform);
        String shortcut = acc == null ? null : acc.formatDisplay(
                platform.primaryModifierMask(),
                platform.usesMacSymbols());
        return new CommandItem(
                id,
                label.peek(),
                tooltip.peek(),
                null,
                shortcut,
                icon.peek(),
                java.util.List.of(),
                !enabled.peek(),
                this::trigger);
    }

    /// Creates a point-in-time immutable {@link AppMenuItem} snapshot suitable for native OS menu relocation.
    public AppMenuItem toAppMenuItem(PlatformEtiquette etiquette) {
        Objects.requireNonNull(etiquette, "etiquette");
        var platform = etiquette.primaryModifierMask() == KeyEvent.META ? ShortcutPlatform.MACOS : ShortcutPlatform.current();
        @Nullable var acc = primaryAccelerator(platform);
        String shortcut = acc == null ? "" : acc.formatDisplay(
                platform.primaryModifierMask(),
                platform.usesMacSymbols());
        return new AppMenuItem(
                id,
                label.peek(),
                shortcut,
                !enabled.peek(),
                checkState.peek() == CheckState.CHECKED,
                false,
                java.util.List.of(),
                menuRole.peek());
    }
}
