package org.glavo.oruto.widgets;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.widgets.icon.*;
import org.glavo.oruto.theme.*;
import java.util.*;
import java.util.function.*;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.focus.FocusTarget;

/// Editable picker with a non-activating popup and optional removable selections.
@NotNullByDefault
public final class AutocompleteWidget<T> extends Component {
    /// Live option catalog.
    private final ReadableSignal<List<AutocompleteOption<T>>> options;
    /// Selection in display order.
    private final ReadableSignal<List<T>> selection;
    /// Selection requests.
    private final Consumer<List<T>> change;
    /// Whether to retain the popup after a choice.
    private final boolean multiple;
    /// Uncommitted input, absent while displaying the committed label.
    private final Signal<@Nullable String> draft = Signal.of(null);
    /// Visibility independent of keyboard focus.
    private final BooleanSignal open = Signal.ofBoolean(false);
    /// Stable editing target.
    private final TextFieldWidget field;
    /// Results for the current filter.
    private @Nullable PickerResults<AutocompleteOption<T>> results;
    /// Optional filtering override.
    private @Nullable BiPredicate<AutocompleteOption<T>, String> predicate;
    /// Optional row body.
    private @Nullable Function<AutocompleteOption<T>, Widget> renderer;
    /// Query observer.
    private Consumer<String> queryListener = ignored -> {};
    /// Empty result message.
    private String empty = "No matching items";
    /// Dropdown height limit.
    private float height = 280;

    /// Normalizes single and multiple selection to ordered values.
    private AutocompleteWidget(ReadableSignal<List<AutocompleteOption<T>>> options, ReadableSignal<List<T>> selection,
                         Consumer<List<T>> change, boolean multiple) {
        this.options = options;
        this.selection = selection;
        this.change = change;
        this.multiple = multiple;
        field = TextFieldWidget.controlled(Signal.computed(this::display), this::edit).clearable(!multiple);
        field.onClear(() -> {
            if (!locked()) {
                change.accept(List.of());
                edit("");
            }
        });
        field.accessory(SwitchWidget.of(Signal.computed(open::get), shown -> {
            var icon = IconWidget.of(shown ? StandardIcon.CHEVRON_UP : StandardIcon.CHEVRON_DOWN).size(14);
            icon.hitTestPolicy(HitTestPolicy.OPAQUE);
            icon.onPointer(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == PointerAction.DOWN && !locked()) {
                    focusManager().requestFocus(new FocusTarget(input()), false);
                    if (open.peek()) dismiss(); else open.set(true);
                    cx.preventDefault();
                }
            });
            return icon;
        }));
        field.onPointer(EventPhase.CAPTURING, cx -> {
            if (cx.target() == input() && cx.event().action() == PointerAction.DOWN
                    && cx.event().button() <= 1 && !locked()) open.set(true);
        });
        onKey(EventPhase.CAPTURING, this::key);
        onNavigation(EventPhase.CAPTURING, cx -> {
            if (!isOpen() || locked() || !cx.event().isPressedOrRepeat()) return;
            switch (cx.event().action()) {
                case UP -> { if (results != null) results.move(-1); }
                case DOWN -> { if (results != null) results.move(1); }
                case PAGE_PREV -> { if (results != null) results.move(-5); }
                case PAGE_NEXT -> { if (results != null) results.move(5); }
                case CONFIRM -> { if (results != null) results.accept(); }
                case CANCEL -> dismiss();
                default -> { return; }
            }
            cx.preventDefault();
            cx.stopPropagation();
        });
        onFocusOut(event -> {
            @Nullable var next = event.relatedTarget();
            for (@Nullable Widget node = next == null ? null : next.widget(); node != null; node = node.parent())
                if (node == this) return;
            if (open.peek() && runtime().currentPhase() != org.glavo.oruto.core.CommitPhase.STRUCTURAL_RECONCILIATION)
                dismiss();
        });
    }

    /// Represents an optional single selection.
    private static <T> @Unmodifiable List<T> single(@Nullable T value) {
        return value == null ? List.of() : List.of(value);
    }
    /// Creates a locally owned picker.
    public static <T> AutocompleteWidget<T> of(List<AutocompleteOption<T>> items, @Nullable T initial) {
        Signal<@Nullable T> value = Signal.of(initial);
        return controlled(items, value, value::set);
    }
    /// Binds a single value to a fixed catalog.
    public static <T> AutocompleteWidget<T> controlled(List<AutocompleteOption<T>> items,
            ReadableSignal<@Nullable T> selected, Consumer<@Nullable T> change) {
        return controlled(Signal.of(List.copyOf(items)), selected, change);
    }
    /// Binds a single value to a live catalog.
    public static <T> AutocompleteWidget<T> controlled(ReadableSignal<List<AutocompleteOption<T>>> items,
            ReadableSignal<@Nullable T> selected, Consumer<@Nullable T> change) {
        return new AutocompleteWidget<>(items, Signal.computed(() -> single(selected.get())),
                values -> change.accept(values.isEmpty() ? null : values.getFirst()), false);
    }
    /// Creates an ordered multi-selection.
    public static <T> AutocompleteWidget<T> multi(List<AutocompleteOption<T>> items, List<T> initial) {
        var values = Signal.of(List.copyOf(initial));
        return controlledMulti(items, values, values::set);
    }
    /// Binds multiple values to a fixed catalog.
    public static <T> AutocompleteWidget<T> controlledMulti(List<AutocompleteOption<T>> items,
            ReadableSignal<List<T>> selected, Consumer<List<T>> change) {
        return controlledMulti(Signal.of(List.copyOf(items)), selected, change);
    }
    /// Binds multiple values to a live catalog.
    public static <T> AutocompleteWidget<T> controlledMulti(ReadableSignal<List<AutocompleteOption<T>>> items,
            ReadableSignal<List<T>> selected, Consumer<List<T>> change) {
        return new AutocompleteWidget<>(items, selected, change, true);
    }

    /// Editing and focus target.
    public TextInput input() { return field.input(); }
    /// Current selections in insertion order.
    public @Unmodifiable List<T> values() { return List.copyOf(selection.peek()); }
    /// Current popup state.
    public boolean isOpen() { return open.peek(); }
    /// Sets the empty field prompt.
    public AutocompleteWidget<T> placeholder(String text) { checkMutation(); field.placeholder(text); return this; }
    /// Sets the empty dropdown caption.
    public AutocompleteWidget<T> emptyText(String text) { checkMutation(); empty = text; return this; }
    /// Chooses field size.
    public AutocompleteWidget<T> size(ControlSize value) { checkMutation(); field.size(value); return this; }
    /// Enables the clear action.
    public AutocompleteWidget<T> clearable(boolean value) { checkMutation(); field.clearable(value); return this; }
    /// Replaces fuzzy ranking with source-order filtering.
    public AutocompleteWidget<T> filter(@Nullable BiPredicate<AutocompleteOption<T>, String> value) {
        checkMutation(); predicate = value; return this;
    }
    /// Supplies a custom row body.
    public AutocompleteWidget<T> optionRenderer(@Nullable Function<AutocompleteOption<T>, Widget> value) {
        checkMutation(); renderer = value; return this;
    }
    /// Limits the popup height.
    public AutocompleteWidget<T> maxDropdownHeight(float value) { checkMutation(); height = Math.max(1, value); return this; }
    /// Sets constant validation state.
    public AutocompleteWidget<T> invalid(boolean value) { checkMutation(); field.invalid(value); return this; }
    /// Binds validation feedback.
    public AutocompleteWidget<T> invalid(ReadableSignal<Boolean> value) { checkMutation(); field.invalid(value); return this; }
    /// Binds an unboxed primitive boolean invalid state signal.
    public AutocompleteWidget<T> invalid(org.glavo.oruto.base.reactive.ReadableBooleanSignal value) {
        checkMutation();
        field.invalid(value);
        return this;
    }
    /// Keeps the label selectable but prevents editing.
    public AutocompleteWidget<T> readOnly(boolean value) { checkMutation(); field.readOnly(value); if (value) dismiss(); return this; }
    /// Receives filter changes for asynchronous sources.
    public AutocompleteWidget<T> onQueryChange(Consumer<String> value) { checkMutation(); queryListener = value; return this; }

    /// Whether user changes are blocked.
    private boolean locked() { return SkinDrawing.isEffectivelyDisabled(this) || input().isReadOnly(); }

    /// Resolves display labels against the current catalog.
    private String label(T value) {
        for (var option : options.get()) if (option.value().equals(value)) return option.label();
        return value.toString();
    }

    /// Reverts uncommitted input on dismissal.
    private String display() {
        @Nullable String text = draft.get();
        if (text != null) return text;
        var values = selection.get();
        return multiple || values.isEmpty() ? "" : label(values.getFirst());
    }

    /// Filters without changing the committed value.
    private void edit(String value) {
        draft.set(value);
        open.set(true);
        queryListener.accept(value);
    }

    /// Closes without committing the draft.
    private void dismiss() {
        open.set(false);
        draft.set(null);
    }

    /// Adds or removes one value without disturbing other tags.
    private void toggle(T value) {
        if (locked()) return;
        var next = new ArrayList<>(selection.peek());
        if (!next.remove(value)) next.add(value);
        change.accept(List.copyOf(next));
        focusManager().requestFocus(new FocusTarget(input()), false);
    }

    /// Accepts the highlighted value.
    private void choose(AutocompleteOption<T> option) {
        if (locked() || option.disabled()) return;
        if (multiple) {
            toggle(option.value());
            edit("");
        } else {
            dismiss();
            change.accept(single(option.value()));
        }
    }

    /// Leaves composition and ordinary caret motion to TextInput.
    private void key(RoutedEventContext<KeyEvent> cx) {
        var event = cx.event();
        if (cx.target() != input() || locked() || input().hasPreedit() || event.action() == KeyAction.UP) return;
        var key = event.physicalKey();
        if (key == PhysicalKey.ESCAPE && isOpen()) dismiss();
        else if (key == PhysicalKey.BACKSPACE && multiple && input().text().isEmpty() && !selection.peek().isEmpty())
            toggle(selection.peek().getLast());
        else if (!isOpen() && (key == PhysicalKey.DOWN || key == PhysicalKey.UP)) open.set(true);
        else if (!isOpen() || results == null || !results.key(key)) return;
        cx.preventDefault();
        cx.stopPropagation();
    }

    /// Produces an immutable ranking for the current query.
    private @Unmodifiable List<PickerResults.Row<AutocompleteOption<T>>> matches() {
        String query = Objects.requireNonNullElse(draft.get(), "");
        var values = selection.get();
        return PickerResults.rank(options.get(), option -> {
            if (predicate != null && !predicate.test(option, query)) return null;
            @Nullable var match = FuzzyMatcher.match(option.label(), predicate == null ? query : "");
            return match == null ? null : new PickerResults.Row<>(option, option.label(), option.description(),
                    option.group(), option.icon(), null, option.disabled(), values.contains(option.value()), match);
        }, predicate == null && !query.isBlank());
    }

    /// Rebuilds only the list when filtering.
    private Widget popup() {
        return SwitchWidget.of(Signal.computed(this::matches), rows -> {
            results = new PickerResults<>(rows, this::choose, environment(), empty, height - 8, renderer);
            @Nullable var geometry = layoutGeometry();
            float width = geometry == null ? 180 : geometry.snappedLogicalBounds().width();
            return BoxWidget.create().width(Math.max(172, width - 8)).child(results.view);
        });
    }

    /// Keeps the underlying input mounted when tags change.
    @Override protected Widget build(BuildContext cx) {
        if (multiple) {
            var tags = SwitchWidget.of(Signal.computed(() -> selection.get().stream().map(value -> {
                var tag = TagWidget.of(label(value));
                if (!locked()) tag.removable(() -> toggle(value));
                return tag;
            }).toList()), TagGroupWidget::of);
            field.tokens(tags);
        }
        return PopoverWidget.controlled(field, open, show -> { if (show) open.set(true); else dismiss(); }, this::popup)
                .usePickerPopupSkin(true).maxHeight(height).autoFocus(false).restoreFocusOnClose(false).dismissOnEscape(false);
    }
}
