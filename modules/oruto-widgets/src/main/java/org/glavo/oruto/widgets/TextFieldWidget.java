package org.glavo.oruto.widgets;

import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.*;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.style.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.ime.IMEInputMode;
import org.glavo.oruto.widgets.icon.*;
import org.glavo.oruto.theme.*;
import org.jetbrains.annotations.*;

import java.util.ArrayList;
import java.util.function.*;

/// Single-line editor with shared field chrome and inline accessories.
@NotNullByDefault
public sealed class TextFieldWidget extends Component implements FormInputContainer permits SearchFieldWidget, PasswordFieldWidget {
    private final TextInput input;
    private final ReadableSignal<String> source;
    private Consumer<String> listener = ignored -> {};
    private ControlSize size = ControlSize.M;
    private @Nullable StandardIcon leading;
    private @Nullable StandardIcon trailing;
    /// Optional wrapped selections above the editor.
    private @Nullable Widget tokens;
    /// Clear button behavior, independent of draft edits.
    private Runnable clearAction;
    private @Nullable Widget accessory;
    private final Signal<Boolean> clear = Signal.of(false);
    private final Signal<Boolean> locked = Signal.of(false);
    /// Supplies the current validation state while resolving the field border.
    private BooleanSupplier invalid = () -> false;
    /// Optional painter rendered between the field background fill and its border and children.
    private @Nullable BiConsumer<Canvas, Rect> backgroundOverlay;

    TextFieldWidget(String initial, @Nullable ReadableSignal<String> external, Consumer<String> change) {
        var local = Signal.of(initial);
        source = external == null ? local : external;
        input = TextInput.controlled(source, value -> {
            if (external == null) local.set(value);
            change.accept(value);
            listener.accept(value);
        }).chromeless(true);
        clearAction = () -> input.requestText("");
        input.style(s -> s.bind(StyleKey.FONT_SIZE, () -> theme().fontSize(size)));
        style(s -> s.borderWidth(1)
                .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(theme().metrics().fieldRadius()))
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(locked.get() || SkinDrawing.isEffectivelyDisabled(this)
                        ? palette().surfaceSubtle() : palette().surface()))
                .bind(StyleKey.FOREGROUND, () -> SkinDrawing.isEffectivelyDisabled(this) ? palette().textDisabled() : palette().textPrimary())
                .bind(StyleKey.BORDER_COLOR, () -> invalid.getAsBoolean() ? palette().negative() : palette().border())
                .pseudo(PseudoState.HOVERED, h -> h.bind(StyleKey.BORDER_COLOR,
                        () -> invalid.getAsBoolean() ? palette().negative() : palette().borderStrong()))
                .pseudo(PseudoState.FOCUS_WITHIN, f -> f.borderWidth(2).bind(StyleKey.BORDER_COLOR,
                        () -> invalid.getAsBoolean() ? palette().negative() : palette().accent()))
                .pseudo(PseudoState.DISABLED, d -> d.borderWidth(1).bind(StyleKey.BORDER_COLOR,
                        () -> palette().borderSubtle())));
        onPointer(EventPhase.AT_TARGET, this::focusPadding);
        input.focusedValue(FocusedValues.GAMEPAD_HINTS, java.util.List.of(
                GamepadHint.of(org.glavo.oruto.spi.controller.UINavigationAction.CONFIRM, "Type")));
    }

    /// Paints the themed field surface without changing the editor's layout or focus target.
    @Override public boolean paintsDecoration() { return theme().metrics().framedFields(); }

    /// Records the field background, optional custom underlay (such as a range fill bar), and border.
    @Override public @Nullable Consumer<Canvas> recordPrimaryPaint(Rect localArea, float scale, boolean ePaper) {
        var overlay = backgroundOverlay;
        if (overlay == null) return super.recordPrimaryPaint(localArea, scale, ePaper);
        boolean framed = paintsDecoration();
        var shape = RoundedRect.of(localArea, presented(StyleKey.CORNER_RADII));
        var shadow = ePaper ? null : presented(StyleKey.SHADOW);
        var background = presented(StyleKey.BACKGROUND);
        float borderWidth = presented(StyleKey.BORDER_WIDTH);
        var borderColor = presented(StyleKey.BORDER_COLOR);
        return canvas -> {
            if (framed) {
                if (shadow != null && shadow.color().alpha() > 0f && !shadow.inset()) {
                    canvas.drawShadow(shape, shadow);
                }
                canvas.fillRoundedRect(shape, background);
            }
            canvas.withClip(shape, c -> overlay.accept(c, localArea));
            if (framed) {
                if (shadow != null && shadow.color().alpha() > 0f && shadow.inset()) {
                    canvas.drawShadow(shape, shadow);
                }
                if (borderWidth > 0f && borderColor.alpha() > 0f) {
                    canvas.strokeRoundedRect(shape, borderWidth, Brush.solid(borderColor));
                }
            }
        };
    }

    /// Installs or clears a custom painter rendered behind the field border and text content.
    void backgroundOverlay(@Nullable BiConsumer<Canvas, Rect> painter) {
        backgroundOverlay = painter;
        markDirty(DirtyDomain.PAINT);
    }

    private Theme theme() { return Theme.from(environment()); }
    private ThemePalette palette() { return theme().palette(); }

    public static TextFieldWidget create() { return of(""); }
    public static TextFieldWidget of(String initial) { return new TextFieldWidget(initial, null, ignored -> {}); }
    public static TextFieldWidget controlled(ReadableSignal<String> source, Consumer<String> onChange) {
        return new TextFieldWidget(source.peek(), source, onChange);
    }

    public TextInput input() { return input; }
    /// Exposes the inner text input for semantic labeling inside {@link FormFieldWidget}.
    @Override public Widget formInputTarget() { return input; }
    public String text() { return source.peek(); }
    /// Sets placeholder text. May be updated before or after mounting.
    public TextFieldWidget placeholder(String text) { checkMutation(); input.placeholder(text); return this; }
    /// Sets control density size. May be updated before or after mounting.
    public TextFieldWidget size(ControlSize value) { checkMutation(); size = value; markDirty(DirtyDomain.LAYOUT); return this; }
    /// Sets the leading icon. Must be configured before mounting.
    public TextFieldWidget leadingIcon(@Nullable StandardIcon icon) { checkBeforeMount(); leading = icon; return this; }
    /// Sets the trailing icon. Must be configured before mounting.
    public TextFieldWidget trailingIcon(@Nullable StandardIcon icon) { checkBeforeMount(); trailing = icon; return this; }
    /// Toggles the clear button. May be updated before or after mounting.
    public TextFieldWidget clearable(boolean enabled) {
        checkMutation();
        clear.set(enabled);
        return this;
    }
    /// Toggles read-only editing. May be updated before or after mounting.
    public TextFieldWidget readOnly(boolean enabled) {
        checkMutation();
        input.readOnly(enabled);
        locked.set(enabled);
        return this;
    }
    /// Sets static invalid state. May be updated before or after mounting.
    public TextFieldWidget invalid(boolean value) { return bindInvalid(() -> value); }
    /// Binds unboxed reactive invalid state. May be updated before or after mounting.
    public TextFieldWidget invalid(ReadableBooleanSignal signal) {
        return bindInvalid(signal::get);
    }
    /// Binds reactive invalid state. May be updated before or after mounting.
    public TextFieldWidget invalid(ReadableSignal<Boolean> signal) {
        return bindInvalid(signal::get);
    }

    /// Refreshes the field decoration from a static or reactive validation state.
    private TextFieldWidget bindInvalid(BooleanSupplier supplier) {
        checkMutation();
        invalid = supplier;
        markDirty(DirtyDomain.STYLE);
        return this;
    }

    /// Installs or clears a three-state {@link TextValidator} on the inner {@link TextInput}.
    public TextFieldWidget validator(@Nullable TextValidator validator) {
        input.validator(validator);
        return this;
    }

    /// Installs or clears a {@link TextEditFilter} applied strictly to committed edits (never IME preedit).
    public TextFieldWidget editFilter(@Nullable TextEditFilter filter) {
        input.editFilter(filter);
        return this;
    }

    /// Registers a focus-loss callback on the inner {@link TextInput}.
    public TextFieldWidget onBlur(@Nullable Runnable listener) {
        input.onBlur(listener);
        return this;
    }

    /// Installs or clears a fixed-template {@link InputMask} on the inner {@link TextInput}.
    public TextFieldWidget inputMask(@Nullable InputMask mask) {
        input.inputMask(mask);
        return this;
    }

    /// Installs or clears a highest-priority {@link InputMap} override on the inner {@link TextInput}.
    public TextFieldWidget inputMapOverride(@Nullable InputMap<TextInput> override) {
        input.inputMapOverride(override);
        return this;
    }

    /// Selects an explicit {@link KeymapPreset} for the inner {@link TextInput} (null inherits environment).
    public TextFieldWidget keymapPreset(@Nullable KeymapPreset preset) {
        input.keymapPreset(preset);
        return this;
    }

    /// Observable three-state validation outcome from the inner {@link TextInput}.
    public ReadableSignal<ValidationState> validationStateSignal() {
        return input.validationStateSignal();
    }
    public TextFieldWidget inputMode(IMEInputMode mode) { input.inputMode(mode); return this; }
    public TextFieldWidget selectAllOnKeyboardFocus(boolean enabled) { input.selectAllOnKeyboardFocus(enabled); return this; }
    public TextFieldWidget onChange(Consumer<String> change) { listener = change; return this; }
    public TextFieldWidget onSubmit(Runnable action) { input.onSubmit(action); return this; }

    /// Places removable selections inside the same focus border.
    void tokens(Widget value) { tokens = value; }

    /// Allows pickers to clear the selection explicitly.
    void onClear(Runnable action) { clearAction = action; }

    void accessory(Widget widget) { accessory = widget; }

    private void focusPadding(RoutedEventContext<PointerEvent> cx) {
        if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1 && !SkinDrawing.isEffectivelyDisabled(this)) {
            focusEditor();
            cx.preventDefault();
        }
    }

    private void focusEditor() {
        runtime().focusManager().requestFocus(new FocusTarget(input), FocusOrigin.POINTER);
    }

    ActionButtonWidget button(StandardIcon icon, String name, Runnable action) {
        var button = ActionButtonWidget.of("", () -> {
            action.run();
            focusEditor();
        }).controlStyle(ControlStyle.QUIET).size(ControlSize.S).leadingIcon(icon);
        button.semanticName(name);
        return button;
    }

    private Widget decoration(StandardIcon icon) {
        var image = IconWidget.of(icon).size(14);
        image.focusable(false);
        return image;
    }

    @Override protected void onMount() {
    super.onMount();
        watchLayout(this::theme);
    }

    @Override protected Widget build(BuildContext cx) {
        var items = new ArrayList<Widget>();
        if (leading != null) items.add(decoration(leading));
        items.add(FlexLayoutData.grow(1).applyTo(new InputSlot(input)));
        if (trailing != null) items.add(decoration(trailing));
        items.add(SwitchWidget.of(Signal.computed(() -> clear.get() && !locked.get() && !source.get().isEmpty()),
                show -> show ? button(StandardIcon.CLOSE, "Clear", clearAction) : BoxWidget.create()));
        if (accessory != null) items.add(new ContentSlotWidget(accessory));
        var row = FlexWidget.create(FlexDirection.INLINE).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(items.toArray(Widget[]::new));
        row.onPointer(EventPhase.AT_TARGET, this::focusPadding);
        if (tokens == null) return row;
        return new TokenRows(new ContentSlotWidget(tokens), row);
    }

    /// Temporarily parents the inner text input while supplying {@link DefaultTextInputSkin} as fallback.
    @NotNullByDefault
    private static final class InputSlot extends Component {
        /// Externally owned text input retained across composite rebuilds.
        private final TextInput input;

        /// Wraps the inner text input without altering sibling controls' skin providers.
        InputSlot(TextInput input) { this.input = input; }

        /// Adopts the inner text input for this mount.
        @Override protected Widget build(BuildContext cx) {
            return input;
        }

        /// Preserves custom theme skin overrides while falling back to {@link DefaultTextInputSkin}.
        @Override protected Environment childEnvironment() {
            var env = environment();
            var parentProvider = env.get(ControlSkinProvider.KEY);
            return env.with(ControlSkinProvider.KEY, new TextInputFallbackProvider(parentProvider));
        }
    }

    /// Delegates skin resolution first, installing {@link DefaultTextInputSkin} only for unskinned {@link TextInput}.
    @NotNullByDefault
    private record TextInputFallbackProvider(ControlSkinProvider delegate) implements ControlSkinProvider {
        /// Uses the delegated skin when overridden, otherwise {@link DefaultTextInputSkin#INSTANCE}.
        @SuppressWarnings("unchecked")
        @Override public <C extends Control<?, ?>> ControlSkin<C> resolve(C control, ControlSkin<C> fallback) {
            var resolved = delegate.resolve(control, fallback);
            if (resolved == fallback && control instanceof TextInput) {
                return (ControlSkin<C>) DefaultTextInputSkin.INSTANCE;
            }
            return resolved;
        }

        /// Mirrors the delegate revision so theme switches still invalidate cached skins.
        @Override public Object skinRevision() {
            return delegate.skinRevision();
        }
    }

    /// Keeps the editing row at control height as wrapped selections grow.
    @NotNullByDefault
    private final class TokenRows extends ContainerWidget {
        /// Mounts both rows once to preserve editor focus.
        TokenRows(Widget tags, Widget row) { children(tags, row); }

        /// Places the tags at block start in either writing direction.
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var mode = cx.writingMode();
            float span = limits.maxInline(mode);
            float line = Math.min(theme().height(size), limits.maxBlock(mode));
            var tags = children().getFirst();
            var row = children().getLast();
            float extra = cx.layout(tags, BoxConstraints.fromLogical(mode, span, span, 0,
                    limits.maxBlock(mode) - line)).blockSize(mode);
            float total = Math.max(limits.minBlock(mode), extra + line);
            cx.layout(row, BoxConstraints.fromLogical(mode, span, span, line, line));
            boolean reverse = mode == org.glavo.oruto.text.WritingMode.VERTICAL_RL;
            cx.place(tags, reverse ? total - extra : 0, 0);
            cx.place(row, mode.isVertical() && !reverse ? extra : 0, mode.isVertical() ? 0 : extra);
            return mode.isVertical() ? LayoutMetrics.of(total, span) : LayoutMetrics.of(span, total);
        }
    }

    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var mode = environment().get(Environment.WRITING_MODE);
        float block = Math.clamp(theme().height(size), limits.minBlock(mode), limits.maxBlock(mode));
        float inline = Math.clamp(180f, limits.minInline(mode), limits.maxInline(mode));
        var row = children().getFirst();
        float inset = Math.min(4, inline / 2);
        float span = inline - 2 * inset;
        if (tokens == null) {
            cx.layout(row, BoxConstraints.fromLogical(mode, span, span, block, block));
        } else {
            block = cx.layout(row, BoxConstraints.fromLogical(mode, span, span, block, limits.maxBlock(mode)))
                    .blockSize(mode);
        }
        cx.place(row, mode.isVertical() ? 0 : inset, mode.isVertical() ? inset : 0);
        return mode.isVertical() ? LayoutMetrics.of(block, inline) : LayoutMetrics.of(inline, block);
    }
}
