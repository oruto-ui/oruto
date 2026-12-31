package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.InputMap;
import org.glavo.oruto.core.control.InputMask;
import org.glavo.oruto.core.control.KeymapPreset;
import org.glavo.oruto.core.control.TextEditFilter;
import org.glavo.oruto.core.control.TextFormatter;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.control.TextValidator;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link TextFieldWidget}.
@NotNullByDefault
public final class TextField extends AbstractWidgetSpec<TextField> {
    /// Optional formal controller.
    private final @Nullable TextInputController controller;
    /// Authoritative text source.
    private final ReadableSignal<String> source;
    /// Change callback.
    private final Consumer<String> onChange;
    /// Optional placeholder text.
    private final @Nullable String placeholder;
    /// Optional validator.
    private final @Nullable TextValidator validator;
    /// Optional committed-edit filter.
    private final @Nullable TextEditFilter editFilter;
    /// Optional fixed input mask.
    private final @Nullable InputMask inputMask;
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
    /// Optional submit action.
    private final @Nullable Runnable onSubmit;
    /// Optional highest-priority input map override for the inner {@link TextInput}.
    private final @Nullable InputMap<TextInput> inputMapOverride;
    /// Optional explicit {@link KeymapPreset} override for the inner {@link TextInput}.
    private final @Nullable KeymapPreset keymapPreset;
    /// Optional automation test tag applied to the inner {@link TextInput}.
    private final @Nullable String inputTestTag;

    /// Full immutable constructor including input map, keymap preset overrides, and inner input test tag.
    private TextField(
            WidgetModifiers modifiers,
            @Nullable TextInputController controller,
            ReadableSignal<String> source,
            Consumer<String> onChange,
            @Nullable String placeholder,
            @Nullable TextValidator validator,
            @Nullable TextEditFilter editFilter,
            @Nullable InputMask inputMask,
            @Nullable Boolean readOnly,
            @Nullable ReadableBooleanSignal invalid,
            @Nullable ControlSize size,
            @Nullable StandardIcon leadingIcon,
            @Nullable StandardIcon trailingIcon,
            @Nullable Boolean clearable,
            @Nullable Runnable onSubmit,
            @Nullable InputMap<TextInput> inputMapOverride,
            @Nullable KeymapPreset keymapPreset,
            @Nullable String inputTestTag
    ) {
        super(modifiers);
        this.controller = controller;
        this.source = Objects.requireNonNull(source, "source");
        this.onChange = Objects.requireNonNull(onChange, "onChange");
        this.placeholder = placeholder;
        this.validator = validator;
        this.editFilter = editFilter;
        this.inputMask = inputMask;
        this.readOnly = readOnly;
        this.invalid = invalid;
        this.size = size;
        this.leadingIcon = leadingIcon;
        this.trailingIcon = trailingIcon;
        this.clearable = clearable;
        this.onSubmit = onSubmit;
        this.inputMapOverride = inputMapOverride;
        this.keymapPreset = keymapPreset;
        this.inputTestTag = inputTestTag;
    }

    /// Creates an empty uncontrolled text field spec.
    public static TextField create() {
        return of("");
    }

    /// Creates an uncontrolled text field spec seeded with {@code initialText}.
    public static TextField of(String initialText) {
        var local = org.glavo.oruto.base.reactive.Signal.of(Objects.requireNonNull(initialText, "initialText"));
        return new TextField(WidgetModifiers.EMPTY, null, local, local::set,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a text field spec bound to {@code controller}.
    public static TextField of(TextInputController controller) {
        Objects.requireNonNull(controller, "controller");
        return new TextField(WidgetModifiers.EMPTY, controller, controller.textSignal(),
                controller::setText, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a controlled text field spec.
    public static TextField controlled(ReadableSignal<String> source, Consumer<String> onChange) {
        return new TextField(WidgetModifiers.EMPTY, null, source, onChange,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a formatted text field spec bound to {@code controller}.
    public static <T> FormattedTextField<T> formatted(FormattedTextController<T> controller,
                                                      TextFormatter<T> formatter) {
        return FormattedTextField.of(controller, formatter);
    }

    /// Creates a controlled formatted text field spec bound to an external typed signal (state first).
    public static <T> FormattedTextField<T> formatted(ReadableSignal<@Nullable T> value,
                                                      Consumer<@Nullable T> onValueChange,
                                                      TextFormatter<T> formatter) {
        return FormattedTextField.controlled(value, onValueChange, formatter);
    }

    @Override
    protected TextField withModifiers(WidgetModifiers next) {
        return new TextField(next, controller, source, onChange, placeholder, validator, editFilter,
                inputMask, readOnly, invalid, size, leadingIcon, trailingIcon, clearable, onSubmit,
                inputMapOverride, keymapPreset, inputTestTag);
    }

    /// Returns a copy installing a highest-priority {@link InputMap} override.
    public TextField inputMapOverride(@Nullable InputMap<TextInput> override) {
        return new TextField(modifiers, controller, source, onChange, placeholder, validator, editFilter,
                inputMask, readOnly, invalid, size, leadingIcon, trailingIcon, clearable, onSubmit,
                override, keymapPreset, inputTestTag);
    }

    /// Returns a copy selecting an explicit {@link KeymapPreset} override.
    public TextField keymapPreset(@Nullable KeymapPreset preset) {
        return new TextField(modifiers, controller, source, onChange, placeholder, validator, editFilter,
                inputMask, readOnly, invalid, size, leadingIcon, trailingIcon, clearable, onSubmit,
                inputMapOverride, preset, inputTestTag);
    }

    /// Returns a copy assigning an automation test tag directly to the inner {@link TextInput}.
    public TextField inputTestTag(@Nullable String tag) {
        return new TextField(modifiers, controller, source, onChange, placeholder, validator, editFilter,
                inputMask, readOnly, invalid, size, leadingIcon, trailingIcon, clearable, onSubmit,
                inputMapOverride, keymapPreset, tag);
    }

    /// Returns a copy with placeholder text.
    public TextField placeholder(String text) {
        return new TextField(modifiers, controller, source, onChange,
                Objects.requireNonNull(text, "text"), validator, editFilter, inputMask, readOnly, invalid, size,
                leadingIcon, trailingIcon, clearable, onSubmit, inputMapOverride, keymapPreset, inputTestTag);
    }

    /// Returns a copy with a {@link TextValidator}.
    public TextField validator(@Nullable TextValidator validator) {
        return new TextField(modifiers, controller, source, onChange, placeholder, validator, editFilter,
                inputMask, readOnly, invalid, size, leadingIcon, trailingIcon, clearable, onSubmit,
                inputMapOverride, keymapPreset, inputTestTag);
    }

    /// Returns a copy with a {@link TextEditFilter}.
    public TextField editFilter(@Nullable TextEditFilter filter) {
        return new TextField(modifiers, controller, source, onChange, placeholder, validator, filter,
                inputMask, readOnly, invalid, size, leadingIcon, trailingIcon, clearable, onSubmit,
                inputMapOverride, keymapPreset, inputTestTag);
    }

    /// Returns a copy with an {@link InputMask}.
    public TextField inputMask(@Nullable InputMask mask) {
        return new TextField(modifiers, controller, source, onChange, placeholder, validator, editFilter,
                mask, readOnly, invalid, size, leadingIcon, trailingIcon, clearable, onSubmit,
                inputMapOverride, keymapPreset, inputTestTag);
    }

    /// Returns a copy setting read-only mode.
    public TextField readOnly(boolean enabled) {
        return new TextField(modifiers, controller, source, onChange, placeholder, validator, editFilter,
                inputMask, enabled, invalid, size, leadingIcon, trailingIcon, clearable, onSubmit,
                inputMapOverride, keymapPreset, inputTestTag);
    }

    /// Returns a copy with static invalid state.
    public TextField invalid(boolean value) {
        return invalid(org.glavo.oruto.base.reactive.Signal.ofBoolean(value));
    }

    /// Returns a copy binding reactive invalid state.
    public TextField invalid(ReadableBooleanSignal signal) {
        return new TextField(modifiers, controller, source, onChange, placeholder, validator, editFilter,
                inputMask, readOnly, Objects.requireNonNull(signal, "signal"), size,
                leadingIcon, trailingIcon, clearable, onSubmit, inputMapOverride, keymapPreset, inputTestTag);
    }

    /// Returns a copy setting control size.
    public TextField size(ControlSize size) {
        return new TextField(modifiers, controller, source, onChange, placeholder, validator, editFilter,
                inputMask, readOnly, invalid, Objects.requireNonNull(size, "size"),
                leadingIcon, trailingIcon, clearable, onSubmit, inputMapOverride, keymapPreset, inputTestTag);
    }

    /// Returns a copy setting leading icon.
    public TextField leadingIcon(@Nullable StandardIcon icon) {
        return new TextField(modifiers, controller, source, onChange, placeholder, validator, editFilter,
                inputMask, readOnly, invalid, size, icon, trailingIcon, clearable, onSubmit,
                inputMapOverride, keymapPreset, inputTestTag);
    }

    /// Returns a copy setting trailing icon.
    public TextField trailingIcon(@Nullable StandardIcon icon) {
        return new TextField(modifiers, controller, source, onChange, placeholder, validator, editFilter,
                inputMask, readOnly, invalid, size, leadingIcon, icon, clearable, onSubmit,
                inputMapOverride, keymapPreset, inputTestTag);
    }

    /// Returns a copy enabling or disabling the clear button.
    public TextField clearable(boolean enabled) {
        return new TextField(modifiers, controller, source, onChange, placeholder, validator, editFilter,
                inputMask, readOnly, invalid, size, leadingIcon, trailingIcon, enabled, onSubmit,
                inputMapOverride, keymapPreset, inputTestTag);
    }

    /// Returns a copy registering a submit action.
    public TextField onSubmit(Runnable action) {
        return new TextField(modifiers, controller, source, onChange, placeholder, validator, editFilter,
                inputMask, readOnly, invalid, size, leadingIcon, trailingIcon, clearable,
                Objects.requireNonNull(action, "action"), inputMapOverride, keymapPreset, inputTestTag);
    }

    @Override
    protected Widget createWidget() {
        var field = TextFieldWidget.controlled(source, onChange);
        if (placeholder != null) field.placeholder(placeholder);
        if (validator != null) field.validator(validator);
        if (editFilter != null) field.editFilter(editFilter);
        if (inputMask != null) field.inputMask(inputMask);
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
        if (onSubmit != null) field.onSubmit(onSubmit);
        if (inputMapOverride != null) field.inputMapOverride(inputMapOverride);
        if (keymapPreset != null) field.keymapPreset(keymapPreset);
        if (inputTestTag != null) field.input().testTag(inputTestTag);
        if (controller != null) {
            var ctrl = controller;
            field.attachMountEffect(scope -> {
                var mountId = ctrl.attach(field, field.input());
                scope.onDispose(() -> ctrl.detach(field, mountId));
            });
        }
        return field;
    }
}
