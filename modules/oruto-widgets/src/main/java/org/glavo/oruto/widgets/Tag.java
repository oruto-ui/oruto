package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link TagWidget}.
@NotNullByDefault
public final class Tag extends AbstractWidgetSpec<Tag> {
    /// Tag text label.
    private final String label;
    /// Optional semantic tone.
    private final @Nullable Tone tone;

    /// Full immutable constructor.
    private Tag(WidgetModifiers modifiers, String label, @Nullable Tone tone) {
        super(modifiers);
        this.label = Objects.requireNonNull(label, "label");
        this.tone = tone;
    }

    /// Creates a neutral tag displaying {@code label}.
    public static Tag of(String label) {
        return new Tag(WidgetModifiers.EMPTY, label, null);
    }

    /// Creates a tag displaying {@code label} with {@code tone}.
    public static Tag of(String label, Tone tone) {
        return new Tag(WidgetModifiers.EMPTY, label, Objects.requireNonNull(tone, "tone"));
    }

    @Override
    protected Tag withModifiers(WidgetModifiers next) {
        return new Tag(next, label, tone);
    }

    @Override
    protected Widget createWidget() {
        return tone != null ? TagWidget.of(label, tone) : TagWidget.of(label);
    }
}
