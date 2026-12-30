package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.spi.host.AppMenuItem;
import org.glavo.oruto.spi.host.AppMenuRole;
import org.glavo.oruto.theme.ActionRole;
import org.glavo.oruto.theme.PlatformEtiquette;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// First-class observable command synchronizing buttons, menus, command bars, palettes, and native app menus.
@NotNullByDefault
public final class UIAction {
    /// Stable command identifier.
    private final String id;
    /// Observable display label.
    private final Signal<String> label;
    /// Observable leading icon.
    private final Signal<@Nullable StandardIcon> icon = Signal.of(null);
    /// Observable structured keyboard shortcut.
    private final Signal<@Nullable KeyboardAccelerator> accelerator = Signal.of(null);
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

    /// Constructs a command backed by reactive signals.
    private UIAction(String id, String label, Runnable handler) {
        this.id = Objects.requireNonNull(id, "id");
        this.label = Signal.of(Objects.requireNonNull(label, "label"));
        this.handler = Objects.requireNonNull(handler, "handler");
    }

    /// Creates a new observable command.
    public static UIAction of(String id, String label, Runnable handler) {
        return new UIAction(id, label, handler);
    }

    /// Returns the stable command identifier.
    public String id() { return id; }

    /// Returns the observable display label signal.
    public Signal<String> label() { return label; }

    /// Returns the observable icon signal.
    public Signal<@Nullable StandardIcon> icon() { return icon; }

    /// Returns the observable structured accelerator signal.
    public Signal<@Nullable KeyboardAccelerator> accelerator() { return accelerator; }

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
        accelerator.set(value);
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

    /// Snapshots this command into a {@link MenuItem}.
    public MenuItem toMenuItem() {
        return new MenuItem(
                label.peek(),
                "",
                !enabled.peek(),
                this::trigger,
                checkState.peek() == CheckState.CHECKED,
                java.util.List.of(),
                role.peek(),
                accelerator.peek());
    }

    /// Snapshots this command into a {@link CommandBarItem}.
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

    /// Snapshots this command into a {@link CommandItem} for {@link CommandPaletteWidget}.
    public CommandItem toCommandItem(PlatformEtiquette etiquette) {
        Objects.requireNonNull(etiquette, "etiquette");
        var acc = accelerator.peek();
        String shortcut = acc == null ? null : acc.formatDisplay(
                etiquette.primaryModifierMask(),
                etiquette.primaryModifierMask() == KeyEvent.META);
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

    /// Snapshots this command into an {@link AppMenuItem} suitable for native OS menu relocation.
    public AppMenuItem toAppMenuItem(PlatformEtiquette etiquette) {
        Objects.requireNonNull(etiquette, "etiquette");
        var acc = accelerator.peek();
        String shortcut = acc == null ? "" : acc.formatDisplay(
                etiquette.primaryModifierMask(),
                etiquette.primaryModifierMask() == KeyEvent.META);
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
