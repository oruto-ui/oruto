package org.glavo.oruto.widgets.spec;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.InputMap;
import org.glavo.oruto.core.control.InputMask;
import org.glavo.oruto.core.control.TextEditFilter;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.control.TextValidator;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.widgets.TextField;
import org.glavo.oruto.widgets.TextInputController;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link TextField}.
@NotNullByDefault
public final class TextFieldSpec extends AbstractWidgetSpec<TextFieldSpec> {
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

    /// Full immutable constructor.
    private TextFieldSpec(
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
            @Nullable Runnable onSubmit
    ) {
        this(modifiers, controller, source, onChange, placeholder, validator, editFilter,
                inputMask, readOnly, invalid, size, leadingIcon, trailingIcon, clearable, onSubmit, null);
    }

    /// Full immutable constructor including input map override.
    private TextFieldSpec(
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
            @Nullable InputMap<TextInput> inputMapOverride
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
    }

    /// Creates a text field spec bound to {@code controller}.
    public static TextFieldSpec of(TextInputController controller) {
        Objects.requireNonNull(controller, "controller");
        return new TextFieldSpec(WidgetModifiers.EMPTY, controller, controller.textSignal(),
                controller::setText, null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a controlled text field spec.
    public static TextFieldSpec controlled(ReadableSignal<String> source, Consumer<String> onChange) {
        return new TextFieldSpec(WidgetModifiers.EMPTY, null, source, onChange,
                null, null, null, null, null, null, null, null, null, null, null);
    }

    @Override
    protected TextFieldSpec withModifiers(WidgetModifiers next) {
        return new TextFieldSpec(next, controller, source, onChange, placeholder, validator, editFilter,
                inputMask, readOnly, invalid, size, leadingIcon, trailingIcon, clearable, onSubmit, inputMapOverride);
    }

    /// Returns a copy installing a highest-priority {@link InputMap} override.
    public TextFieldSpec inputMapOverride(@Nullable InputMap<TextInput> override) {
        return new TextFieldSpec(modifiers, controller, source, onChange, placeholder, validator, editFilter,
                inputMask, readOnly, invalid, size, leadingIcon, trailingIcon, clearable, onSubmit, override);
    }

    /// Returns a copy with placeholder text.
    public TextFieldSpec placeholder(String text) {
        return new TextFieldSpec(modifiers, controller, source, onChange,
                Objects.requireNonNull(text, "text"), validator, editFilter, inputMask, readOnly, invalid, size,
                leadingIcon, trailingIcon, clearable, onSubmit);
    }

    /// Returns a copy with a {@link TextValidator}.
    public TextFieldSpec validator(@Nullable TextValidator validator) {
        return new TextFieldSpec(modifiers, controller, source, onChange, placeholder, validator, editFilter,
                inputMask, readOnly, invalid, size, leadingIcon, trailingIcon, clearable, onSubmit);
    }

    /// Returns a copy with a {@link TextEditFilter}.
    public TextFieldSpec editFilter(@Nullable TextEditFilter filter) {
        return new TextFieldSpec(modifiers, controller, source, onChange, placeholder, validator, filter,
                inputMask, readOnly, invalid, size, leadingIcon, trailingIcon, clearable, onSubmit);
    }

    /// Returns a copy with an {@link InputMask}.
    public TextFieldSpec inputMask(@Nullable InputMask mask) {
        return new TextFieldSpec(modifiers, controller, source, onChange, placeholder, validator, editFilter,
                mask, readOnly, invalid, size, leadingIcon, trailingIcon, clearable, onSubmit);
    }

    /// Returns a copy setting read-only mode.
    public TextFieldSpec readOnly(boolean enabled) {
        return new TextFieldSpec(modifiers, controller, source, onChange, placeholder, validator, editFilter,
                inputMask, enabled, invalid, size, leadingIcon, trailingIcon, clearable, onSubmit);
    }

    /// Returns a copy binding reactive invalid state.
    public TextFieldSpec invalid(ReadableBooleanSignal signal) {
        return new TextFieldSpec(modifiers, controller, source, onChange, placeholder, validator, editFilter,
                inputMask, readOnly, Objects.requireNonNull(signal, "signal"), size,
                leadingIcon, trailingIcon, clearable, onSubmit);
    }

    /// Returns a copy setting control size.
    public TextFieldSpec size(ControlSize size) {
        return new TextFieldSpec(modifiers, controller, source, onChange, placeholder, validator, editFilter,
                inputMask, readOnly, invalid, Objects.requireNonNull(size, "size"),
                leadingIcon, trailingIcon, clearable, onSubmit);
    }

    /// Returns a copy setting leading icon.
    public TextFieldSpec leadingIcon(@Nullable StandardIcon icon) {
        return new TextFieldSpec(modifiers, controller, source, onChange, placeholder, validator, editFilter,
                inputMask, readOnly, invalid, size, icon, trailingIcon, clearable, onSubmit);
    }

    /// Returns a copy setting trailing icon.
    public TextFieldSpec trailingIcon(@Nullable StandardIcon icon) {
        return new TextFieldSpec(modifiers, controller, source, onChange, placeholder, validator, editFilter,
                inputMask, readOnly, invalid, size, leadingIcon, icon, clearable, onSubmit);
    }

    /// Returns a copy enabling or disabling the clear button.
    public TextFieldSpec clearable(boolean enabled) {
        return new TextFieldSpec(modifiers, controller, source, onChange, placeholder, validator, editFilter,
                inputMask, readOnly, invalid, size, leadingIcon, trailingIcon, enabled, onSubmit);
    }

    /// Returns a copy registering a submit action.
    public TextFieldSpec onSubmit(Runnable action) {
        return new TextFieldSpec(modifiers, controller, source, onChange, placeholder, validator, editFilter,
                inputMask, readOnly, invalid, size, leadingIcon, trailingIcon, clearable,
                Objects.requireNonNull(action, "action"));
    }

    @Override
    protected Widget createWidget() {
        var field = TextField.controlled(source, onChange);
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
