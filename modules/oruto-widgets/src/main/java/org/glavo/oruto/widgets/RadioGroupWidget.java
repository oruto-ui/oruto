package org.glavo.oruto.widgets;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.*;
import java.util.*;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Exclusive choice with one sequential focus stop and individually addressable parts.
@NotNullByDefault
public final class RadioGroupWidget<T> extends FormControl<RadioGroupWidget<T>>
        implements org.glavo.oruto.core.focus.FocusEditable {
    @Override public boolean supportsEditMode(@Nullable PartId part) {
        if (isDisabled()) return false;
        int enabled = 0;
        for (var option : options) {
            if (!option.disabled() && ++enabled > 1) return true;
        }
        return false;
    }

    @Override public EditModeTrigger editModeTrigger(@Nullable PartId part) {
        return EditModeTrigger.ROTARY_ONLY;
    }

    @Override public boolean handleEditStep(@Nullable PartId part, int delta) {
        if (!supportsEditMode(part)) return false;
        if (delta == 0) return true;
        var enabledIndices = new ArrayList<Integer>(options.size());
        int currentPos = 0;
        @Nullable T active = selected();
        for (int i = 0; i < options.size(); i++) {
            var option = options.get(i);
            if (option.disabled()) continue;
            if (option.value().equals(active)) currentPos = enabledIndices.size();
            enabledIndices.add(i);
        }
        if (enabledIndices.isEmpty()) return false;
        int targetPos = Math.clamp(currentPos + delta, 0, enabledIndices.size() - 1);
        int targetIdx = enabledIndices.get(targetPos);
        T nextValue = options.get(targetIdx).value();
        if (!nextValue.equals(active)) {
            if (local != null) local.set(nextValue);
            change.accept(nextValue);
        }
        if (isMounted()) {
            var fm = runtime().focusManager();
            var cur = fm.currentFocus();
            if (cur != null && cur.widget() == this) {
                fm.requestFocus(new FocusTarget(this, parts.get(targetIdx)), fm.currentFocusOrigin() == null
                        ? org.glavo.oruto.core.focus.FocusOrigin.ENCODER : fm.currentFocusOrigin());
            }
        }
        return true;
    }
    /// Immutable choices in document order.
    private final @Unmodifiable List<RadioOption<T>> options;
    /// Stable identity of each choice across value changes.
    private final @Unmodifiable List<PartId> parts;
    /// Authoritative value. Null represents no initial selection.
    private final ReadableSignal<@Nullable T> source;
    /// Local storage when selection is uncontrolled.
    private final @Nullable Signal<@Nullable T> local;
    /// Accepts selection requests.
    private Consumer<T> change;

    /// Validates distinct option keys before assigning identities.
    private RadioGroupWidget(List<RadioOption<T>> options, @Nullable T initial,
                       @Nullable ReadableSignal<@Nullable T> external, Consumer<T> listener) {
        super(new Skin<>());
        this.options = List.copyOf(options);
        var keys = new HashSet<T>();
        for (var option : options) {
            if (!keys.add(option.value())) throw new IllegalArgumentException("Duplicate radio option");
        }
        parts = options.stream().map(o -> PartId.of(o.label())).toList();
        local = external == null ? Signal.of(initial) : null;
        source = external == null ? Objects.requireNonNull(local) : external;
        change = Objects.requireNonNull(listener);
        focusable(false);
        touchSlopEnabled(false);
    }

    /// Creates an independent selection.
    public static <T> RadioGroupWidget<T> of(List<RadioOption<T>> options, @Nullable T initial) {
        return new RadioGroupWidget<>(options, initial, null, ignored -> {});
    }

    /// Binds a selection without mutating the supplied source.
    public static <T> RadioGroupWidget<T> controlled(List<RadioOption<T>> options, ReadableSignal<@Nullable T> source,
                                               Consumer<T> listener) {
        return new RadioGroupWidget<>(options, null, Objects.requireNonNull(source), listener);
    }

    /// Replaces the user selection listener.
    public RadioGroupWidget<T> onChange(Consumer<T> listener) {
        checkMutation();
        change = Objects.requireNonNull(listener);
        return this;
    }

    /// Choices in visual order.
    public @Unmodifiable List<RadioOption<T>> options() {
        return options;
    }

    /// Part token for a replacement skin.
    public PartId part(int index) {
        return parts.get(index);
    }

    /// Currently selected option value.
    public @Nullable T selected() {
        return source.peek();
    }

    /// Tracks the source only while mounted without forcing relayout.
    @Override protected void onMount() {
        super.onMount();
        watchPaint(source::get);
    }
    @Override public boolean hasDynamicHitGeometry() { return false; }

    /// Publishes this control as a single group.
    @Override public SemanticRole semanticRole() {
        return SemanticRole.RADIO_GROUP;
    }

    /// Publishes the selection on the corresponding radio item.
    @Override public int semanticFlags(@Nullable PartId part) {
        int i = part == null ? -1 : parts.indexOf(part);
        return i >= 0 && options.get(i).value().equals(selected()) ? SemanticFlag.CHECKED.mask() : 0;
    }

    /// Disabled choices cannot receive presses or keyboard focus.
    @Override public boolean isPartDisabled(PartId part) {
        int i = parts.indexOf(part);
        return i < 0 || options.get(i).disabled();
    }

    /// Selects the current value or the first enabled item as the sole tab stop.
    @Override public boolean isTabStop(@Nullable PartId part) {
        if (part == null) return false;
        @Nullable PartId first = null;
        for (int i = 0; i < options.size(); i++) {
            var option = options.get(i);
            if (option.disabled()) continue;
            if (first == null) first = parts.get(i);
            if (option.value().equals(selected())) return parts.get(i) == part;
        }
        return first == part;
    }

    /// Wraps in either direction, reversing Left/Right in horizontal RTL, and skips unavailable options.
    @Override boolean navigate(PhysicalKey key, @Nullable PartId part) {
        boolean rtl = vertical() ? environment().get(org.glavo.oruto.core.environment.Environment.WRITING_MODE)
                == org.glavo.oruto.text.WritingMode.VERTICAL_RL : environment().get(org.glavo.oruto.core.environment.Environment.TEXT_DIRECTION)
                == org.glavo.oruto.text.TextDirection.RTL;
        int step = switch (key) {
            case LEFT -> rtl ? 1 : -1;
            case RIGHT -> rtl ? -1 : 1;
            case UP -> -1;
            case DOWN -> 1;
            default -> 0;
        };
        if (step == 0 || part == null || options.isEmpty()) return false;
        int cursor = parts.indexOf(part);
        for (int n = 0; n < options.size(); n++) {
            cursor = Math.floorMod(cursor + step, parts.size());
            if (options.get(cursor).disabled()) continue;
            var next = parts.get(cursor);
            if (runtime().focusManager().requestFocus(new FocusTarget(this, next), true)) activate(next);
            break;
        }
        return true;
    }

    /// Publishes only actual changes.
    @Override void activate(@Nullable PartId part) {
        if (part == null || isPartDisabled(part)) return;
        T next = options.get(parts.indexOf(part)).value();
        if (next.equals(selected())) return;
        if (local != null) local.set(next);
        change.accept(next);
    }

    /// Equal inline cells with independent labels and focus rings.
    @NotNullByDefault
    private static final class Skin<T> implements ControlSkin<RadioGroupWidget<T>> {
        /// Text shapes in option order.
        private final List<@Nullable TextLayoutResult> labels = new ArrayList<>();

        /// Makes room for the longest choice.
        @Override public LayoutMetrics measure(RadioGroupWidget<T> c, LayoutContext cx, BoxConstraints limits) {
            labels.clear();
            float width = 0;
            for (var option : c.options) {
                @Nullable var label = c.labelLayout(option.label(), ControlSize.M);
                labels.add(label);
                width = Math.max(width, c.advance(label));
            }
            if (c.vertical()) return c.preferred(limits, width + 40, c.theme().height(ControlSize.M) * labels.size());
            return c.preferred(limits, (width + 40) * labels.size(), c.theme().height(ControlSize.M));
        }

        /// Uses the same boundaries for projection and interaction.
        private Rect cell(RadioGroupWidget<T> c, Rect box, int index) {
            if (c.vertical()) {
                float width = box.width() / c.parts.size();
                boolean reverse = c.environment().get(org.glavo.oruto.core.environment.Environment.WRITING_MODE)
                        == org.glavo.oruto.text.WritingMode.VERTICAL_RL;
                float x = box.x() + width * (reverse ? c.parts.size() - 1 - index : index);
                return new Rect(x, box.y(), width, box.height());
            }
            float length = c.length(box) / c.parts.size();
            return c.slot(box, index * length, length, c.vertical() ? box.width() : box.height());
        }

        /// Exposes all options, including disabled ones.
        @Override public @Unmodifiable List<SubPart> subParts(RadioGroupWidget<T> c, Rect bounds) {
            var result = new ArrayList<SubPart>();
            for (int i = 0; i < c.parts.size(); i++) {
                var option = c.options.get(i);
                result.add(new SubPart(c.part(i), cell(c, bounds, i), !option.disabled(), true,
                        SemanticRole.RADIO, option.label(), null, null, null));
            }
            return List.copyOf(result);
        }

        /// Draws selection, hover and keyboard focus per option.
        @Override public void paint(RadioGroupWidget<T> c, Canvas canvas, Rect box, float scale) {
            var p = c.theme().palette();
            for (int i = 0; i < labels.size(); i++) {
                var id = c.part(i);
                var cell = cell(c, box, i);
                var dot = c.slot(cell, 4, 16, 16);
                boolean checked = c.semanticFlags(id) != 0;
                boolean disabled = c.isEffectivelyDisabled() || c.options.get(i).disabled();
                int partState = c.partPseudoStateMask(id);
                boolean hover = !disabled && (partState & PseudoState.HOVERED.mask()) != 0;
                boolean pressed = !disabled && (partState & PseudoState.PRESSED.mask()) != 0;
                var color = disabled ? p.textDisabled() : pressed ? p.accentActive()
                        : hover ? p.accentHover() : checked ? p.accent() : p.borderStrong();
                canvas.fillCircle(dot.centerX(), dot.centerY(), 8, Brush.solid(color));
                canvas.fillCircle(dot.centerX(), dot.centerY(), checked ? 3.5f : 6.5f,
                        Brush.solid(checked ? p.onAccent() : p.surface()));
                @Nullable var label = labels.get(i);
                canvas.withClip(cell, clip -> c.text(clip, cell, 26, label, disabled ? p.textDisabled() : p.textPrimary()));
                c.ring(canvas, dot, 8, id);
            }
        }
    }
}
