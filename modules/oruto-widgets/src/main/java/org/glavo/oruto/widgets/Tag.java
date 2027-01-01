package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link TagWidget}.
@NotNullByDefault
public final class Tag extends AbstractWidgetSpec<Tag> {
    /// Tag text label.
    private final String label;
    /// Optional semantic tone.
    private final @Nullable Tone tone;
    /// Optional leading icon.
    private final @Nullable StandardIcon leadingIcon;
    /// Optional control density size.
    private final @Nullable ControlSize size;
    /// Optional reactive selection state.
    private final @Nullable org.glavo.oruto.base.reactive.ReadableBooleanSignal selected;
    /// Optional initial uncontrolled selection state.
    private final @Nullable Boolean initialSelected;
    /// Optional selection toggle callback.
    private final @Nullable Consumer<Boolean> onToggle;
    /// Optional remove action callback.
    private final @Nullable Runnable onRemove;

    /// Full immutable constructor.
    private Tag(WidgetModifiers modifiers, String label, @Nullable Tone tone,
                @Nullable StandardIcon leadingIcon, @Nullable ControlSize size,
                @Nullable org.glavo.oruto.base.reactive.ReadableBooleanSignal selected, @Nullable Boolean initialSelected,
                @Nullable Consumer<Boolean> onToggle, @Nullable Runnable onRemove) {
        super(modifiers);
        this.label = Objects.requireNonNull(label, "label");
        this.tone = tone;
        this.leadingIcon = leadingIcon;
        this.size = size;
        this.selected = selected;
        this.initialSelected = initialSelected;
        this.onToggle = onToggle;
        this.onRemove = onRemove;
    }

    /// Creates a neutral tag displaying {@code label}.
    public static Tag of(String label) {
        return new Tag(WidgetModifiers.EMPTY, label, null, null, null, null, null, null, null);
    }

    /// Creates a tag displaying {@code label} with {@code tone}.
    public static Tag of(String label, Tone tone) {
        return new Tag(WidgetModifiers.EMPTY, label, Objects.requireNonNull(tone, "tone"),
                null, null, null, null, null, null);
    }

    /// Returns a copy configuring a leading icon.
    public Tag leadingIcon(@Nullable StandardIcon icon) {
        return new Tag(modifiers, label, tone, icon, size, selected, initialSelected, onToggle, onRemove);
    }

    /// Returns a copy configuring tag size.
    public Tag size(ControlSize value) {
        return new Tag(modifiers, label, tone, leadingIcon, Objects.requireNonNull(value, "value"),
                selected, initialSelected, onToggle, onRemove);
    }

    /// Returns a copy enabling controlled selection state.
    public Tag selectable(ReadableSignal<Boolean> selectedSignal, Consumer<Boolean> onToggle) {
        Objects.requireNonNull(selectedSignal, "selectedSignal");
        return selectable(new org.glavo.oruto.base.reactive.ReadableBooleanSignal() {
            @Override public boolean get() { return selectedSignal.get(); }
            @Override public boolean peek() { return selectedSignal.peek(); }
        }, onToggle);
    }

    /// Returns a copy enabling selectable toggle behavior bound to an unboxed primitive boolean signal.
    public Tag selectable(org.glavo.oruto.base.reactive.ReadableBooleanSignal selectedSignal, Consumer<Boolean> onToggle) {
        return new Tag(modifiers, label, tone, leadingIcon, size,
                Objects.requireNonNull(selectedSignal, "selectedSignal"), null,
                Objects.requireNonNull(onToggle, "onToggle"), onRemove);
    }

    /// Returns a copy enabling uncontrolled selection state.
    public Tag selectable(boolean initialSelected, Consumer<Boolean> onToggle) {
        return new Tag(modifiers, label, tone, leadingIcon, size, null, initialSelected,
                Objects.requireNonNull(onToggle, "onToggle"), onRemove);
    }

    /// Returns a copy adding a dedicated remove target.
    public Tag removable(Runnable onRemove) {
        return new Tag(modifiers, label, tone, leadingIcon, size, selected, initialSelected, onToggle,
                Objects.requireNonNull(onRemove, "onRemove"));
    }

    @Override
    protected Tag withModifiers(WidgetModifiers next) {
        return new Tag(next, label, tone, leadingIcon, size, selected, initialSelected, onToggle, onRemove);
    }

    @Override
    protected Widget createWidget() {
        var tag = tone != null ? TagWidget.of(label, tone) : TagWidget.of(label);
        if (leadingIcon != null) tag.leadingIcon(leadingIcon);
        if (size != null) tag.size(size);
        if (selected != null) tag.selectable(selected, Objects.requireNonNull(onToggle));
        else if (initialSelected != null) tag.selectable(initialSelected, Objects.requireNonNull(onToggle));
        if (onRemove != null) tag.removable(onRemove);
        return tag;
    }
}
