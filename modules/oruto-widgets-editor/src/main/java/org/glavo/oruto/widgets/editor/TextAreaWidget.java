package org.glavo.oruto.widgets.editor;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.focus.*;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.style.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.widgets.icon.*;
import org.glavo.oruto.theme.*;
import org.glavo.oruto.widgets.ContentSlotWidget;
import org.glavo.oruto.widgets.FormFieldWidget;
import org.glavo.oruto.widgets.FormInputContainer;
import org.glavo.oruto.widgets.icon.*;
import java.util.function.Consumer;

/// Multi-line form editor with bounded row growth and optional character feedback.
@NotNullByDefault
public final class TextAreaWidget extends Component implements FormInputContainer {
    /// Committed text and undo history.
    private final PieceTableDocument document;
    /// IME and selection owner.
    private final TextEditorWidget editor;
    /// Optional authoritative value.
    private final @Nullable ReadableSignal<String> source;
    /// User edit sink.
    private final Consumer<String> change;
    /// Additional user edit observer.
    private Consumer<String> listener = ignored -> {};
    /// Last observed committed revision, excluding preedit notifications.
    private long revision;
    /// Prevents echoing external edits.
    private boolean syncing;
    /// Visible row limits.
    private int min = 3, max = 3;
    /// Whether to display the counter.
    private boolean counter;
    /// Responsive text scale.
    private ControlSize size = ControlSize.M;
    /// Read-only chrome.
    private final BooleanSignal locked = Signal.ofBoolean(false);
    /// Validation status.
    private ReadableBooleanSignal invalid = Signal.ofBoolean(false);

    /// Binds one editor for the lifetime of the field.
    private TextAreaWidget(String initial, @Nullable ReadableSignal<String> source, Consumer<String> change) {
        this.source = source;
        this.change = change;
        document = new PieceTableDocument(initial);
        editor = new TextEditorWidget(document).chromeless(true).showLineNumbers(false);
        editor.style(s -> s.bind(StyleKey.FONT_SIZE, () -> theme().fontSize(size)));
        style(s -> s.borderWidth(1)
                .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(theme().metrics().fieldRadius()))
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(locked.get() || isDisabled()
                        ? palette().surfaceSubtle() : palette().surface()))
                .bind(StyleKey.FOREGROUND, () -> isDisabled() ? palette().textDisabled() : palette().textPrimary())
                .bind(StyleKey.BORDER_COLOR, () -> invalid.get() ? palette().negative() : palette().border())
                .pseudo(PseudoState.HOVERED, h -> h.bind(StyleKey.BORDER_COLOR,
                        () -> invalid.get() ? palette().negative() : palette().borderStrong()))
                .pseudo(PseudoState.FOCUS_WITHIN, f -> f.borderWidth(2).bind(StyleKey.BORDER_COLOR,
                        () -> invalid.get() ? palette().negative() : palette().accent()))
                .pseudo(PseudoState.DISABLED, d -> d.borderWidth(1).bind(StyleKey.BORDER_COLOR,
                        () -> palette().borderSubtle())));
        onPointer(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() == PointerAction.DOWN && !isDisabled() && cx.event().button() <= 1) {
                focusManager().requestFocus(new FocusTarget(editor), FocusOrigin.POINTER);
                cx.preventDefault();
            }
        });
    }

    /// Paints the themed field surface without changing the editor's layout or focus target.
    @Override public boolean paintsDecoration() { return theme().metrics().framedFields(); }

    /// Current inherited theme.
    private Theme theme() { return Theme.from(environment()); }
    /// Current field colors.
    private ThemePalette palette() { return theme().palette(); }
    /// Creates an empty field.
    public static TextAreaWidget create() { return of(""); }
    /// Creates an uncontrolled field.
    public static TextAreaWidget of(String initial) { return new TextAreaWidget(initial, null, ignored -> {}); }
    /// Synchronizes external changes without echoing them to the listener.
    public static TextAreaWidget controlled(ReadableSignal<String> source, Consumer<String> change) {
        return new TextAreaWidget(source.peek(), source, change);
    }
    /// Editing and selection target.
    public TextEditorWidget editor() { return editor; }
    /// Exposes the inner editor for semantic labeling inside {@link org.glavo.oruto.widgets.FormFieldWidget}.
    @Override public Widget formInputTarget() { return editor; }
    /// Sets the empty-state prompt.
    public TextAreaWidget placeholder(String text) { checkMutation(); editor.placeholder(text); return this; }
    /// Sets a fixed visible line count.
    public TextAreaWidget rows(int count) { return autoResize(count, count); }
    /// Grows with the line count until the upper limit.
    public TextAreaWidget autoResize(int low, int high) {
        checkMutation();
        if (low < 1 || high < low) throw new IllegalArgumentException("Invalid row range");
        min = low; max = high;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }
    /// Limits user edits in UTF-16 units.
    public TextAreaWidget maxLength(int limit) { checkMutation(); editor.maxLength(limit); return this; }
    /// Includes a trailing length indicator.
    public TextAreaWidget showCharacterCount(boolean enabled) { checkBeforeMount(); counter = enabled; return this; }
    /// Retains selection while blocking edits.
    public TextAreaWidget readOnly(boolean value) { checkMutation(); locked.set(value); editor.readOnly(value); return this; }
    /// Sets constant validation feedback.
    public TextAreaWidget invalid(boolean value) { return invalid(Signal.ofBoolean(value)); }
    /// Binds unboxed reactive validation feedback.
    public TextAreaWidget invalid(ReadableBooleanSignal value) {
        checkMutation();
        invalid = java.util.Objects.requireNonNull(value, "value");
        markDirty(DirtyDomain.STYLE);
        return this;
    }
    /// Binds boxed reactive validation feedback.
    public TextAreaWidget invalid(ReadableSignal<Boolean> value) {
        java.util.Objects.requireNonNull(value, "value");
        return invalid(new ReadableBooleanSignal() {
            @Override public boolean get() { return value.get(); }
            @Override public boolean peek() { return value.peek(); }
        });
    }
    /// Chooses the themed font size.
    public TextAreaWidget size(ControlSize value) {
        checkMutation();
        size = java.util.Objects.requireNonNull(value, "value");
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }
    /// Uses unmodified Enter to submit.
    public TextAreaWidget submitOnEnter(boolean value) { checkMutation(); editor.submitOnEnter(value); return this; }
    /// Registers the submit action.
    public TextAreaWidget onSubmit(Runnable action) { checkMutation(); editor.onSubmit(action); return this; }
    /// Observes committed user edits.
    public TextAreaWidget onChange(Consumer<String> action) { checkMutation(); listener = action; return this; }

    /// Keeps reactive synchronization scoped to this mount.
    @Override protected Widget build(BuildContext cx) {
        watchLayout(this::theme);
        revision = document.snapshot().editRevision();
        var length = Signal.ofInt(document.snapshot().length());
        cx.scope().onDispose(document.onChange(() -> {
            var snapshot = document.snapshot();
            if (revision == snapshot.editRevision()) return;
            revision = snapshot.editRevision();
            length.set(snapshot.length());
            markDirty(DirtyDomain.LAYOUT);
            if (!syncing) {
                String value = snapshot.fullText();
                change.accept(value);
                listener.accept(value);
            }
        }));
        if (source != null) cx.scope().effect(() -> {
            String value = source.get();
            var snapshot = document.snapshot();
            if (value.equals(snapshot.fullText())) return;
            var guard = mountGuard();
            cx.runtime().scheduleAfterCommit(() -> {
                if (!guard.isAlive() || !value.equals(source.peek()) || document.snapshot() != snapshot) return;
                syncing = true;
                try { document.resetContent(value); }
                finally { syncing = false; }
            });
        });
        if (!counter) return editor;
        var label = FormFieldWidget.caption(environment(), () -> length.get() + (editor.maxLength() == 0 ? "" : " / " + editor.maxLength()));
        label.style(s -> s.fontSize(11).bind(StyleKey.FOREGROUND, () -> {
            int limit = editor.maxLength(), n = length.get();
            return limit == 0 || n < limit * .9 ? palette().textSecondary()
                    : n >= limit ? palette().negative() : palette().notice();
        }));
        var row = FlexWidget.create(FlexDirection.INLINE).mainAxisAlignment(MainAxisAlignment.END).children(label);
        return FlexWidget.create(FlexDirection.BLOCK).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(FlexLayoutData.grow(1).applyTo(new ContentSlotWidget(editor)), row);
    }

    /// Reserves padding outside the editor's own inline text inset.
    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var mode = cx.writingMode();
        float rows = Math.clamp(document.snapshot().lineCount(), min, max);
        float inline = Math.clamp(240f, limits.minInline(mode), limits.maxInline(mode));
        float block = Math.clamp(rows * theme().fontSize(size) * 1.5f + (mode.isVertical() ? 32 : 16)
                + (counter ? 18 : 0), limits.minBlock(mode), limits.maxBlock(mode));
        float i = Math.max(0, inline - 4), b = Math.max(0, block - 16);
        var body = children().getFirst();
        cx.layout(body, BoxConstraints.fromLogical(mode, i, i, b, b));
        cx.place(body, mode.isVertical() ? 8 : 2, mode.isVertical() ? 2 : 8);
        return mode.isVertical() ? LayoutMetrics.of(block, inline) : LayoutMetrics.of(inline, block);
    }
}
