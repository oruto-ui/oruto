package org.glavo.oruto.widgets;

import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.widgets.icon.*;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.*;

import java.util.function.Supplier;

/// Label and accessory row with a single validation or description slot.
@NotNullByDefault
public final class FormFieldWidget extends Component {
    private final String label;
    private final Widget control;
    private boolean required;
    private @Nullable Widget trailing;
    private @Nullable Supplier<String> description;
    private ReadableSignal<@Nullable String> error = Signal.of(null);
    private boolean adornerErrors;

    private FormFieldWidget(String label, Widget control) {
        this.label = label;
        this.control = control;
        Widget target = control instanceof FormInputContainer container ? container.formInputTarget() : control;
        if (target.semanticName() == null) target.semanticName(label);
    }

    public static FormFieldWidget of(String label, Widget control) { return new FormFieldWidget(label, control); }
    /// Creates a form field bound to {@code state}, auto-wiring {@code state.firstError()} and blur-to-touch tracking.
    public static FormFieldWidget of(String label, FormFieldState<?> state, Widget control) {
        var field = new FormFieldWidget(label, control).error(state.firstError());
        Widget target = control instanceof FormInputContainer container ? container.formInputTarget() : control;
        target.onBlur(_ -> state.markTouched());
        return field;
    }
    /// Marks whether the field displays a required indicator before mounting.
    public FormFieldWidget required(boolean value) { checkBeforeMount(); required = value; return this; }
    /// Sets an optional trailing accessory widget before mounting.
    public FormFieldWidget trailing(@Nullable Widget accessory) { checkBeforeMount(); trailing = accessory; return this; }
    /// Sets a static helper description before mounting.
    public FormFieldWidget description(@Nullable String text) { checkBeforeMount(); description = text == null ? null : () -> text; return this; }
    /// Sets a helper description supplier before mounting.
    public FormFieldWidget description(Supplier<String> text) { checkBeforeMount(); description = text; return this; }
    /// Sets a static validation error message before mounting.
    public FormFieldWidget error(@Nullable String message) { return error(Signal.of(message)); }
    /// Binds a reactive validation error signal before mounting.
    public FormFieldWidget error(ReadableSignal<@Nullable String> message) { checkBeforeMount(); error = message; return this; }
    /// Renders validation errors as a non-layout-shifting top-level {@link ValidationAdorner} instead of inline text.
    public FormFieldWidget adornerErrors(boolean enabled) { checkBeforeMount(); adornerErrors = enabled; return this; }
    /// Returns whether validation errors render as an unclipped overlay adorner.
    public boolean usesAdornerErrors() { return adornerErrors; }

    /// Keeps form labels accessible on hosts without installed fonts.
    public static Widget caption(Environment env, Supplier<String> text) {
        if (env.containsLocal(TextWidget.FONTS) || env.get(Environment.FONT_MANAGER) != null)
            return TextWidget.bind(text);
        return new AccessibleCaption(text);
    }

    @NotNullByDefault
    private static final class AccessibleCaption extends Widget {
        private final Supplier<String> text;

        AccessibleCaption(Supplier<String> text) { this.text = text; }
        @Override protected void onMount() {
    super.onMount(); watchLayout(text::get); }
        @Override public SemanticRole semanticRole() { return SemanticRole.TEXT; }
        @Override public String semanticName() { return text.get(); }
    }

    private Widget note(Supplier<String> text, boolean negative) {
        var note = caption(environment(), text);
        note.style(s -> s.fontSize(11.5f).bind(StyleKey.FOREGROUND, () -> {
            var palette = Theme.from(environment()).palette();
            return negative ? palette.negative() : palette.textSecondary();
        }));
        return note;
    }

    private Widget feedback(@Nullable String message) {
        var help = description;
        if (message == null || message.isBlank()) return help == null ? BoxWidget.create() : note(help, false);
        var icon = IconWidget.of(StandardIcon.ERROR).size(12);
        icon.style(s -> s.bind(StyleKey.FOREGROUND, () -> Theme.from(environment()).palette().negative()));
        return FlexWidget.create(FlexDirection.INLINE).gap(4).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(icon, FlexLayoutData.grow(1).applyTo(note(() -> message, true)));
    }

    @Override protected Widget build(BuildContext cx) {
        var title = caption(environment(), () -> label);
        title.style(s -> s.fontSize(12).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(environment()).palette().textPrimary()));
        var row = FlexWidget.create(FlexDirection.INLINE).gap(3).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(title, required ? note(() -> "*", true) : BoxWidget.create(),
                        FlexLayoutData.grow(1).applyTo(BoxWidget.create()),
                        trailing == null ? BoxWidget.create() : new ContentSlotWidget(trailing));
        var controlSlot = new ContentSlotWidget(control);
        if (adornerErrors) {
            control.use(ValidationAdorner.directive(error));
            var help = description;
            return FlexWidget.create(FlexDirection.BLOCK).gap(5).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(row, controlSlot, help == null ? BoxWidget.create() : note(help, false));
        }
        return FlexWidget.create(FlexDirection.BLOCK).gap(5).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(row, controlSlot, SwitchWidget.of(error, this::feedback));
    }
}
