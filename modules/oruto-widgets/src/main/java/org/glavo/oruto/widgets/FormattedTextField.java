package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.TextFormatter;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for a typed {@link TextFormatter}-backed {@link TextFieldWidget}.
@NotNullByDefault
public final class FormattedTextField<T extends @Nullable Object>
        extends AbstractWidgetSpec<FormattedTextField<T>> {
    /// Formatter defining conversion, filtering, validation, and commit policy.
    private final TextFormatter<T> formatter;
    /// Optional formal transactional controller.
    private final @Nullable FormattedTextController<T> controller;
    /// External reactive value source when used in controlled mode.
    private final @Nullable ReadableSignal<@Nullable T> externalValue;
    /// External value change callback when used in controlled mode.
    private final @Nullable Consumer<@Nullable T> onValueChange;
    /// Optional placeholder text.
    private final @Nullable String placeholder;
    /// Optional read-only flag.
    private final @Nullable Boolean readOnly;
    /// Optional reactive invalid flag.
    private final @Nullable ReadableBooleanSignal invalid;
    /// Optional size.
    private final @Nullable ControlSize size;
    /// Optional leading/trailing icons.
    private final @Nullable StandardIcon leadingIcon, trailingIcon;
    /// Optional clear button flag.
    private final @Nullable Boolean clearable;
    /// Optional submit callback executed after commit.
    private final @Nullable Runnable onSubmit;

    /// Full immutable constructor.
    private FormattedTextField(
            WidgetModifiers modifiers,
            TextFormatter<T> formatter,
            @Nullable FormattedTextController<T> controller,
            @Nullable ReadableSignal<@Nullable T> externalValue,
            @Nullable Consumer<@Nullable T> onValueChange,
            @Nullable String placeholder,
            @Nullable Boolean readOnly,
            @Nullable ReadableBooleanSignal invalid,
            @Nullable ControlSize size,
            @Nullable StandardIcon leadingIcon,
            @Nullable StandardIcon trailingIcon,
            @Nullable Boolean clearable,
            @Nullable Runnable onSubmit
    ) {
        super(modifiers);
        this.formatter = Objects.requireNonNull(formatter, "formatter");
        this.controller = controller;
        this.externalValue = externalValue;
        this.onValueChange = onValueChange;
        this.placeholder = placeholder;
        this.readOnly = readOnly;
        this.invalid = invalid;
        this.size = size;
        this.leadingIcon = leadingIcon;
        this.trailingIcon = trailingIcon;
        this.clearable = clearable;
        this.onSubmit = onSubmit;
    }

    /// Creates a spec bound to {@code controller} and {@code formatter}.
    public static <T extends @Nullable Object> FormattedTextField<T> of(
            FormattedTextController<T> controller,
            TextFormatter<T> formatter
    ) {
        Objects.requireNonNull(controller, "controller");
        Objects.requireNonNull(formatter, "formatter");
        return new FormattedTextField<>(WidgetModifiers.EMPTY, formatter, controller, null, null,
                null, null, null, null, null, null, null, null);
    }

    /// Creates a controlled spec synchronized with an external {@code value} signal (state first).
    public static <T extends @Nullable Object> FormattedTextField<T> controlled(
            ReadableSignal<@Nullable T> value,
            Consumer<@Nullable T> onValueChange,
            TextFormatter<T> formatter
    ) {
        Objects.requireNonNull(formatter, "formatter");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(onValueChange, "onValueChange");
        return new FormattedTextField<>(WidgetModifiers.EMPTY, formatter, null, value, onValueChange,
                null, null, null, null, null, null, null, null);
    }

    @Override
    protected FormattedTextField<T> withModifiers(WidgetModifiers next) {
        return new FormattedTextField<>(next, formatter, controller, externalValue, onValueChange,
                placeholder, readOnly, invalid, size, leadingIcon, trailingIcon, clearable, onSubmit);
    }

    /// Returns a copy with placeholder text.
    public FormattedTextField<T> placeholder(String text) {
        return new FormattedTextField<>(modifiers, formatter, controller, externalValue, onValueChange,
                Objects.requireNonNull(text, "text"), readOnly, invalid, size, leadingIcon, trailingIcon, clearable, onSubmit);
    }

    /// Returns a copy setting read-only mode.
    public FormattedTextField<T> readOnly(boolean enabled) {
        return new FormattedTextField<>(modifiers, formatter, controller, externalValue, onValueChange,
                placeholder, enabled, invalid, size, leadingIcon, trailingIcon, clearable, onSubmit);
    }

    /// Returns a copy with static invalid state.
    public FormattedTextField<T> invalid(boolean value) {
        return invalid(org.glavo.oruto.base.reactive.Signal.ofBoolean(value));
    }

    /// Returns a copy binding reactive invalid state.
    public FormattedTextField<T> invalid(ReadableBooleanSignal signal) {
        return new FormattedTextField<>(modifiers, formatter, controller, externalValue, onValueChange,
                placeholder, readOnly, Objects.requireNonNull(signal, "signal"), size, leadingIcon, trailingIcon, clearable, onSubmit);
    }

    /// Returns a copy setting control size.
    public FormattedTextField<T> size(ControlSize size) {
        return new FormattedTextField<>(modifiers, formatter, controller, externalValue, onValueChange,
                placeholder, readOnly, invalid, Objects.requireNonNull(size, "size"), leadingIcon, trailingIcon, clearable, onSubmit);
    }

    /// Returns a copy setting leading icon.
    public FormattedTextField<T> leadingIcon(@Nullable StandardIcon icon) {
        return new FormattedTextField<>(modifiers, formatter, controller, externalValue, onValueChange,
                placeholder, readOnly, invalid, size, icon, trailingIcon, clearable, onSubmit);
    }

    /// Returns a copy setting trailing icon.
    public FormattedTextField<T> trailingIcon(@Nullable StandardIcon icon) {
        return new FormattedTextField<>(modifiers, formatter, controller, externalValue, onValueChange,
                placeholder, readOnly, invalid, size, leadingIcon, icon, clearable, onSubmit);
    }

    /// Returns a copy toggling the clear button.
    public FormattedTextField<T> clearable(boolean enabled) {
        return new FormattedTextField<>(modifiers, formatter, controller, externalValue, onValueChange,
                placeholder, readOnly, invalid, size, leadingIcon, trailingIcon, enabled, onSubmit);
    }

    /// Returns a copy registering a submit callback invoked after committing the draft.
    public FormattedTextField<T> onSubmit(Runnable action) {
        return new FormattedTextField<>(modifiers, formatter, controller, externalValue, onValueChange,
                placeholder, readOnly, invalid, size, leadingIcon, trailingIcon, clearable,
                Objects.requireNonNull(action, "action"));
    }

    @Override
    protected Widget createWidget() {
        final FormattedTextController<T> activeController = controller != null
                ? controller
                : new FormattedTextController<>(formatter, Objects.requireNonNull(externalValue).peek());
        final var field = TextFieldWidget.controlled(activeController.draftTextSignal(), activeController::updateDraft);
        if (formatter.editFilter() != null) field.editFilter(formatter.editFilter());
        if (formatter.validator() != null) field.validator(formatter.validator());
        if (placeholder != null) field.placeholder(placeholder);
        if (readOnly != null) field.readOnly(readOnly);
        if (invalid != null) {
            var inv = invalid;
            field.invalid(new ReadableSignal<>() {
                @Override public Boolean get() { return inv.get(); }
                @Override public Boolean peek() { return inv.peek(); }
            });
        }
        if (size != null) field.size(size);
        if (leadingIcon != null) field.leadingIcon(leadingIcon);
        if (trailingIcon != null) field.trailingIcon(trailingIcon);
        if (clearable != null) field.clearable(clearable);

        field.onBlur(activeController::commit);
        field.onSubmit(() -> {
            activeController.commit();
            if (onSubmit != null) onSubmit.run();
        });

        field.attachMountEffect(scope -> {
            if (controller != null) {
                var mountId = controller.attach(field, field.input());
                scope.onDispose(() -> controller.detach(field, mountId));
            }
            if (externalValue != null && onValueChange != null) {
                var syncing = new boolean[]{false};
                var lastExternal = new Object[]{externalValue.peek()};
                // External typed signal -> controller canonical text (no feedback loop).
                scope.effect(() -> {
                    @Nullable T ext = externalValue.get();
                    if (syncing[0]) return;
                    if (!Objects.equals(ext, lastExternal[0])) {
                        lastExternal[0] = ext;
                        Runnable apply = () -> {
                            if (!field.isMounted() || syncing[0]) return;
                            syncing[0] = true;
                            try {
                                activeController.setValue(ext);
                            } finally {
                                syncing[0] = false;
                            }
                        };
                        if (field.isMounted() && field.runtime().currentPhase() != org.glavo.oruto.core.CommitPhase.IDLE) {
                            field.runtime().scheduleAfterCommit(apply);
                        } else {
                            apply.run();
                        }
                    }
                });
                // Controller committed typed value -> external callback.
                var lastCommitted = new Object[]{activeController.value()};
                scope.effect(() -> {
                    @Nullable T committed = activeController.valueSignal().get();
                    if (syncing[0]) {
                        lastCommitted[0] = committed;
                        return;
                    }
                    if (!Objects.equals(committed, lastCommitted[0])) {
                        lastCommitted[0] = committed;
                        lastExternal[0] = committed;
                        Runnable notify = () -> {
                            if (!field.isMounted() || syncing[0]) return;
                            syncing[0] = true;
                            try {
                                onValueChange.accept(committed);
                            } finally {
                                syncing[0] = false;
                            }
                        };
                        if (field.isMounted() && field.runtime().currentPhase() != org.glavo.oruto.core.CommitPhase.IDLE) {
                            field.runtime().scheduleAfterCommit(notify);
                        } else {
                            notify.run();
                        }
                    }
                });
            }
        });
        return field;
    }
}
