package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.focus.GamepadHint;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.widgets.MainAxisAlignment;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative spec materializing a {@link GamepadPromptBarWidget}.
@NotNullByDefault
public final class GamepadPromptBar extends AbstractWidgetSpec<GamepadPromptBar> {
    /// True when reading merged {@link org.glavo.oruto.core.focus.FocusedValues#GAMEPAD_HINTS}.
    private final boolean automatic;
    /// Optional explicit reactive hint source.
    private final @Nullable ReadableSignal<@Unmodifiable List<GamepadHint>> hints;
    /// Collapses to {@code 0x0} outside gamepad modality when true.
    private final boolean autoHideWhenNotGamepad;
    /// Horizontal gap between prompt entries in dp.
    private final float gap;
    /// Horizontal alignment of prompt entries.
    private final MainAxisAlignment alignment;

    /// Stores immutable prompt bar configuration and base modifiers.
    private GamepadPromptBar(boolean automatic,
                             @Nullable ReadableSignal<@Unmodifiable List<GamepadHint>> hints,
                             boolean autoHideWhenNotGamepad,
                             float gap,
                             MainAxisAlignment alignment,
                             WidgetModifiers modifiers) {
        super(modifiers);
        this.automatic = automatic;
        this.hints = hints;
        this.autoHideWhenNotGamepad = autoHideWhenNotGamepad;
        this.gap = gap;
        this.alignment = Objects.requireNonNull(alignment, "alignment");
    }

    /// Creates a prompt bar following merged focused-value hints along the active focus chain.
    public static GamepadPromptBar automatic() {
        return new GamepadPromptBar(true, null, true, 16f, MainAxisAlignment.START, WidgetModifiers.EMPTY);
    }

    /// Creates a prompt bar displaying a fixed list of hints.
    public static GamepadPromptBar of(List<GamepadHint> hints) {
        var copy = List.copyOf(Objects.requireNonNull(hints, "hints"));
        return new GamepadPromptBar(false, org.glavo.oruto.base.reactive.Signal.of(copy),
                true, 16f, MainAxisAlignment.START, WidgetModifiers.EMPTY);
    }

    /// Creates a prompt bar displaying a reactive signal of hints.
    public static GamepadPromptBar of(ReadableSignal<@Unmodifiable List<GamepadHint>> hints) {
        return new GamepadPromptBar(false, Objects.requireNonNull(hints, "hints"),
                true, 16f, MainAxisAlignment.START, WidgetModifiers.EMPTY);
    }

    /// Returns a copy controlling whether the bar collapses to {@code 0x0} outside gamepad modality.
    public GamepadPromptBar autoHideWhenNotGamepad(boolean enabled) {
        return new GamepadPromptBar(automatic, hints, enabled, gap, alignment, modifiers);
    }

    /// Returns a copy setting the horizontal gap between prompt entries in dp.
    public GamepadPromptBar gap(float value) {
        if (!Float.isFinite(value) || value < 0f) {
            throw new IllegalArgumentException("Gap must be finite and non-negative: " + value);
        }
        return new GamepadPromptBar(automatic, hints, autoHideWhenNotGamepad, value, alignment, modifiers);
    }

    /// Returns a copy setting horizontal alignment of prompt entries.
    public GamepadPromptBar alignment(MainAxisAlignment value) {
        return new GamepadPromptBar(automatic, hints, autoHideWhenNotGamepad, gap, value, modifiers);
    }

    /// Returns a copy applying updated base widget modifiers.
    @Override
    protected GamepadPromptBar withModifiers(WidgetModifiers next) {
        return new GamepadPromptBar(automatic, hints, autoHideWhenNotGamepad, gap, alignment, next);
    }

    /// Materializes a fresh {@link GamepadPromptBarWidget}.
    @Override
    protected Widget createWidget() {
        var bar = automatic
                ? GamepadPromptBarWidget.automatic()
                : GamepadPromptBarWidget.of(Objects.requireNonNull(hints));
        return bar.autoHideWhenNotGamepad(autoHideWhenNotGamepad)
                .gap(gap)
                .alignment(alignment);
    }
}
