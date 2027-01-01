package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.IntPredicate;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Declarative N-cell OTP/PIN verification-code input backed by {@link PinInputWidget}.
@NotNullByDefault
public final class PinInput extends AbstractWidgetSpec<PinInput> {
    /// Number of input cells (`2..12`).
    private final int length;
    /// Optional external controlled value signal.
    private final @Nullable ReadableSignal<String> valueSignal;
    /// Change callback fired on edits.
    private final @Nullable Consumer<String> onChange;
    /// Completion callback fired once all cells become populated.
    private final @Nullable Consumer<String> onComplete;
    /// Whether entered characters are masked with bullets.
    private final boolean masked;
    /// Whether letters are accepted in addition to digits.
    private final boolean alphanumeric;
    /// Optional custom character filter overriding digits/alphanumeric defaults.
    private final @Nullable IntPredicate charFilter;
    /// Optional reactive validation error flag.
    private final @Nullable ReadableBooleanSignal errorSignal;
    /// Static validation error flag when no signal is bound.
    private final boolean error;
    /// Optional placeholder glyph painted in empty cells ({@code '\0'} for none).
    private final char placeholder;
    /// Logical width of each cell.
    private final float cellWidth;
    /// Logical height of each cell.
    private final float cellHeight;
    /// Logical spacing between consecutive cells.
    private final float gap;
    /// Optional visual grouping stride (for example {@code 3} renders {@code 123 - 456}).
    private final int groupSize;
    /// Whether edits are blocked while cells remain visible.
    private final boolean readOnly;

    /// Constructs an immutable PIN input spec.
    private PinInput(WidgetModifiers modifiers, int length,
                     @Nullable ReadableSignal<String> valueSignal,
                     @Nullable Consumer<String> onChange,
                     @Nullable Consumer<String> onComplete,
                     boolean masked, boolean alphanumeric, @Nullable IntPredicate charFilter,
                     @Nullable ReadableBooleanSignal errorSignal, boolean error,
                     char placeholder, float cellWidth, float cellHeight, float gap,
                     int groupSize, boolean readOnly) {
        super(modifiers);
        this.length = PinInputWidget.validateLength(length);
        this.valueSignal = valueSignal;
        this.onChange = onChange;
        this.onComplete = onComplete;
        this.masked = masked;
        this.alphanumeric = alphanumeric;
        this.charFilter = charFilter;
        this.errorSignal = errorSignal;
        this.error = error;
        this.placeholder = placeholder;
        this.cellWidth = cellWidth;
        this.cellHeight = cellHeight;
        this.gap = gap;
        this.groupSize = groupSize;
        this.readOnly = readOnly;
    }

    /// Creates an uncontrolled PIN input with {@code length} cells (`2..12`).
    public static PinInput of(int length) {
        return new PinInput(WidgetModifiers.EMPTY, length, null, null, null,
                false, false, null, null, false, '\0', 40f, 48f, 8f, 0, false);
    }

    /// Creates a 6-cell uncontrolled numeric PIN input.
    public static PinInput create() {
        return of(6);
    }

    /// Creates a controlled PIN input bound to {@code value} and {@code onChange}.
    public static PinInput controlled(int length, ReadableSignal<String> value, Consumer<String> onChange) {
        return new PinInput(WidgetModifiers.EMPTY, length,
                Objects.requireNonNull(value, "value"), Objects.requireNonNull(onChange, "onChange"),
                null, false, false, null, null, false, '\0', 40f, 48f, 8f, 0, false);
    }

    /// Masks entered characters with bullet dots and sets {@code SemanticFlag.PASSWORD}.
    public PinInput masked(boolean value) {
        return new PinInput(modifiers, length, valueSignal, onChange, onComplete,
                value, alphanumeric, charFilter, errorSignal, error, placeholder,
                cellWidth, cellHeight, gap, groupSize, readOnly);
    }

    /// Enables ASCII alphanumeric input instead of digits only.
    public PinInput alphanumeric(boolean value) {
        return new PinInput(modifiers, length, valueSignal, onChange, onComplete,
                masked, value, null, errorSignal, error, placeholder,
                cellWidth, cellHeight, gap, groupSize, readOnly);
    }

    /// Installs a custom Unicode code-point filter accepting valid characters.
    public PinInput charFilter(@Nullable IntPredicate filter) {
        return new PinInput(modifiers, length, valueSignal, onChange, onComplete,
                masked, alphanumeric, filter, errorSignal, error, placeholder,
                cellWidth, cellHeight, gap, groupSize, readOnly);
    }

    /// Registers a change listener.
    public PinInput onChange(@Nullable Consumer<String> listener) {
        return new PinInput(modifiers, length, valueSignal, listener, onComplete,
                masked, alphanumeric, charFilter, errorSignal, error, placeholder,
                cellWidth, cellHeight, gap, groupSize, readOnly);
    }

    /// Registers a completion listener fired whenever all cells are filled.
    public PinInput onComplete(@Nullable Consumer<String> listener) {
        return new PinInput(modifiers, length, valueSignal, onChange, listener,
                masked, alphanumeric, charFilter, errorSignal, error, placeholder,
                cellWidth, cellHeight, gap, groupSize, readOnly);
    }

    /// Sets static validation error state.
    public PinInput error(boolean value) {
        return new PinInput(modifiers, length, valueSignal, onChange, onComplete,
                masked, alphanumeric, charFilter, null, value, placeholder,
                cellWidth, cellHeight, gap, groupSize, readOnly);
    }

    /// Binds a reactive validation error signal.
    public PinInput error(ReadableBooleanSignal signal) {
        return new PinInput(modifiers, length, valueSignal, onChange, onComplete,
                masked, alphanumeric, charFilter, Objects.requireNonNull(signal, "signal"), false, placeholder,
                cellWidth, cellHeight, gap, groupSize, readOnly);
    }

    /// Sets an optional placeholder glyph drawn in empty cells ({@code '\0'} for none).
    public PinInput placeholder(char value) {
        return new PinInput(modifiers, length, valueSignal, onChange, onComplete,
                masked, alphanumeric, charFilter, errorSignal, error, value,
                cellWidth, cellHeight, gap, groupSize, readOnly);
    }

    /// Sets logical cell dimensions.
    public PinInput cellSize(float width, float height) {
        return new PinInput(modifiers, length, valueSignal, onChange, onComplete,
                masked, alphanumeric, charFilter, errorSignal, error, placeholder,
                width, height, gap, groupSize, readOnly);
    }

    /// Sets horizontal gap between adjacent cells.
    public PinInput gap(float value) {
        return new PinInput(modifiers, length, valueSignal, onChange, onComplete,
                masked, alphanumeric, charFilter, errorSignal, error, placeholder,
                cellWidth, cellHeight, value, groupSize, readOnly);
    }

    /// Inserts a visual hyphen separator every {@code size} cells ({@code <= 0} disables grouping).
    public PinInput groupSize(int size) {
        return new PinInput(modifiers, length, valueSignal, onChange, onComplete,
                masked, alphanumeric, charFilter, errorSignal, error, placeholder,
                cellWidth, cellHeight, gap, size, readOnly);
    }

    /// Marks the control read-only.
    public PinInput readOnly(boolean value) {
        return new PinInput(modifiers, length, valueSignal, onChange, onComplete,
                masked, alphanumeric, charFilter, errorSignal, error, placeholder,
                cellWidth, cellHeight, gap, groupSize, value);
    }

    @Override
    protected PinInput withModifiers(WidgetModifiers next) {
        return new PinInput(next, length, valueSignal, onChange, onComplete,
                masked, alphanumeric, charFilter, errorSignal, error, placeholder,
                cellWidth, cellHeight, gap, groupSize, readOnly);
    }

    @Override
    protected Widget createWidget() {
        var widget = valueSignal != null
                ? PinInputWidget.controlled(length, valueSignal, Objects.requireNonNullElse(onChange, _ -> {}))
                : PinInputWidget.of(length);
        if (valueSignal == null && onChange != null) widget.onChange(onChange);
        widget.masked(masked)
                .alphanumeric(alphanumeric)
                .charFilter(charFilter)
                .onComplete(onComplete)
                .placeholder(placeholder)
                .cellSize(cellWidth, cellHeight)
                .gap(gap)
                .groupSize(groupSize)
                .readOnly(readOnly);
        if (errorSignal != null) widget.error(errorSignal);
        else widget.error(Signal.ofBoolean(error));
        return widget;
    }
}
