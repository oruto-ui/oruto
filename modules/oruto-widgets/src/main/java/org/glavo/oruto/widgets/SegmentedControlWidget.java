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
import org.glavo.oruto.theme.*;
import java.util.*;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Exclusive choice with one sequential focus stop and individually addressable parts.
@NotNullByDefault
public final class SegmentedControlWidget<T> extends FormControl<SegmentedControlWidget<T>>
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
        T active = selected();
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
    private final @Unmodifiable List<SegmentOption<T>> options;
    /// Stable identity of each choice across value changes.
    private final @Unmodifiable List<PartId> parts;
    /// Authoritative selected value.
    private final ReadableSignal<T> source;
    /// Local storage when selection is uncontrolled.
    private final @Nullable Signal<T> local;
    /// Accepts selection requests.
    private Consumer<T> change;
    private ControlSize size = ControlSize.M;
    private boolean expand;
    private SegmentSizing sizing = SegmentSizing.AUTO;

    public SegmentedControlWidget<T> size(ControlSize value) {
        size = value;
        markDirty(org.glavo.oruto.core.DirtyDomain.LAYOUT);
        return this;
    }

    public SegmentedControlWidget<T> fullWidth(boolean enabled) {
        expand = enabled;
        markDirty(org.glavo.oruto.core.DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets how inline segment widths are allocated across options.
    public SegmentedControlWidget<T> sizing(SegmentSizing value) {
        checkMutation();
        Objects.requireNonNull(value, "value");
        if (sizing == value) return this;
        sizing = value;
        markDirty(org.glavo.oruto.core.DirtyDomain.LAYOUT);
        markDirty(org.glavo.oruto.core.DirtyDomain.PAINT);
        return this;
    }

    /// Validates distinct option keys before assigning identities.
    private SegmentedControlWidget(List<SegmentOption<T>> options, T initial,
                       @Nullable ReadableSignal<T> external, Consumer<T> listener) {
        super(new Skin<>());
        this.options = List.copyOf(options);
        if (options.isEmpty()) throw new IllegalArgumentException("No segments");
        var keys = new HashSet<T>();
        for (var option : options) {
            if (!keys.add(option.value())) throw new IllegalArgumentException("Duplicate segment option");
        }
        parts = options.stream().map(o -> PartId.of(o.label())).toList();
        local = external == null ? Signal.of(initial) : null;
        source = external == null ? Objects.requireNonNull(local) : external;
        change = Objects.requireNonNull(listener);
        focusable(false);
        touchSlopEnabled(false);
    }

    /// Creates an independent selection.
    public static <T> SegmentedControlWidget<T> of(List<SegmentOption<T>> options, T initial) {
        return new SegmentedControlWidget<>(options, initial, null, ignored -> {});
    }

    /// Binds a selection without mutating the supplied source.
    public static <T> SegmentedControlWidget<T> controlled(List<SegmentOption<T>> options, ReadableSignal<T> source,
                                               Consumer<T> listener) {
        return new SegmentedControlWidget<>(options, source.peek(), Objects.requireNonNull(source), listener);
    }

    /// Replaces the user selection listener.
    public SegmentedControlWidget<T> onChange(Consumer<T> listener) {
        checkMutation();
        change = Objects.requireNonNull(listener);
        return this;
    }

    /// Choices in visual order.
    public @Unmodifiable List<SegmentOption<T>> options() {
        return options;
    }

    /// Part token for a replacement skin.
    public PartId part(int index) {
        return parts.get(index);
    }

    /// Currently selected option value.
    public T selected() {
        return source.peek();
    }

    /// Requested segment size.
    public ControlSize size() { return size; }

    /// Whether the group fills the inline axis.
    public boolean isFullWidth() { return expand; }

    /// Inline segment width distribution strategy.
    public SegmentSizing sizing() { return sizing; }

    /// Tracks the source and OS text scale only while mounted.
    @Override protected void onMount() {
        super.onMount();
        watchLayout(() -> {
            source.get();
            environment().get(org.glavo.oruto.core.environment.Environment.TEXT_SCALE);
        });
    }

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
            case END, UP -> -1;
            case HOME, DOWN -> 1;
            default -> 0;
        };
        if (step == 0 || part == null || options.isEmpty()) return false;
        int cursor = key == PhysicalKey.HOME ? -1 : key == PhysicalKey.END ? 0 : parts.indexOf(part);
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

    /// Proportional/auto inline cells with stable selection bounds, ellipsis truncation, and focus rings.
    @NotNullByDefault
    private static final class Skin<T> implements ControlSkin<SegmentedControlWidget<T>> {
        /// Minimum inline padding.
        private static final float MIN_INLINE_PAD = 6f;
        /// Icon edge length.
        private static final float ICON_EDGE = 14f;
        /// Gap between the icon and caption.
        private static final float ICON_GAP = 6f;
        /// Icon stroke width.
        private static final float ICON_STROKE = 1.5f;
        /// Font weight reserved for selected captions.
        private static final int NATURAL_WEIGHT = 600;
        /// Retains measured labels and stable segment spans.
        private final SegmentedControlSkinLayout layout =
                new SegmentedControlSkinLayout.Tray(16f, NATURAL_WEIGHT, 400);
        /// Caches single-line ellipsized labels for narrow cells.
        private final SegmentedLayout.LabelCache labelCache = new SegmentedLayout.LabelCache();

        /// Reports the preferred extent for the requested axis.
        @Override public float intrinsic(SegmentedControlWidget<T> c, IntrinsicKind kind, float crossExtent) {
            return layout.intrinsic(c, kind, c.theme().height(c.size()));
        }

        /// Measures labels and reserves stable cell widths.
        @Override public LayoutMetrics measure(SegmentedControlWidget<T> c, LayoutContext cx, BoxConstraints limits) {
            return layout.measure(c, limits, c.theme().height(c.size()));
        }

        /// Uses the same option bounds as painting.
        @Override public @Unmodifiable List<SubPart> subParts(SegmentedControlWidget<T> c, Rect box) {
            return layout.subParts(c, box);
        }

        /// Draws selection, hover, inner-padded clipped labels with ellipsis fallback, and keyboard focus per option.
        @Override public void paint(SegmentedControlWidget<T> c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            boolean contrast = c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST;
            var track = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), 7);
            canvas.fillRoundedRect(track, Brush.solid(p.surfaceSubtle()));
            canvas.strokeRoundedRect(track, 1, Brush.solid(contrast ? p.border() : p.borderSubtle()));

            var rects = layout.cells(c, box);
            int n = rects.length;
            float fontSize = c.theme().fontSize(c.size);
            for (int i = 0; i < n; i++) {
                var id = c.part(i);
                var option = c.options.get(i);
                var cell = rects[i];
                if (cell.isEmpty()) continue;
                var pill = RoundedRect.of(cell.x(), cell.y(), cell.width(), cell.height(), 5);
                boolean selected = c.semanticFlags(id) != 0;
                boolean disabled = c.isEffectivelyDisabled() || option.disabled();
                if (selected) {
                    canvas.drawShadow(pill, c.theme().metrics().elevationSm());
                    canvas.fillRoundedRect(pill, Brush.solid(p.surfaceElevated()));
                    canvas.strokeRoundedRect(pill, 1, Brush.solid(contrast ? p.accent() : p.borderSubtle()));
                } else if (!disabled && (c.partPseudoStateMask(id) & PseudoState.HOVERED.mask()) != 0) {
                    canvas.fillRoundedRect(pill, Brush.solid(p.surfaceHover()));
                }
                var ink = disabled ? p.textDisabled() : selected ? p.textPrimary() : p.textSecondary();
                @Nullable var full = layout.caption(i);
                boolean hasIcon = option.icon() != null;
                boolean hasLabel = !option.iconOnly();
                float maxLabelSpan = SegmentedLayout.availableLabelSpan(
                        c.length(cell), MIN_INLINE_PAD, hasIcon, ICON_EDGE, hasLabel ? ICON_GAP : 0f);
                @Nullable var ellipsized = hasLabel
                        ? labelCache.getOrShape(c, n, i, option.label(), full,
                                selected ? NATURAL_WEIGHT : 400, fontSize, maxLabelSpan)
                        : null;
                SegmentedLayout.paintCellContent(c, canvas, cell, full, ellipsized, MIN_INLINE_PAD,
                        option.icon(), ICON_EDGE, ICON_GAP, ICON_STROKE, ink);
                c.ring(canvas, cell, 5, id);
            }
        }
    }
}
