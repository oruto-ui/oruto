package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link InlineAlertWidget}.
@NotNullByDefault
public final class InlineAlert extends AbstractWidgetSpec<InlineAlert> {
    /// Semantic severity tone.
    private final Tone tone;
    /// Alert heading text.
    private final String title;
    /// Optional body message.
    private final @Nullable String message;

    /// Full immutable constructor.
    private InlineAlert(WidgetModifiers modifiers, Tone tone, String title, @Nullable String message) {
        super(modifiers);
        this.tone = Objects.requireNonNull(tone, "tone");
        this.title = Objects.requireNonNull(title, "title");
        this.message = message;
    }

    /// Creates an inline alert with {@code tone} and {@code title}.
    public static InlineAlert of(Tone tone, String title) {
        return new InlineAlert(WidgetModifiers.EMPTY, tone, title, null);
    }

    /// Creates an inline alert with {@code tone}, {@code title}, and {@code message}.
    public static InlineAlert of(Tone tone, String title, String message) {
        return new InlineAlert(WidgetModifiers.EMPTY, tone, title, Objects.requireNonNull(message, "message"));
    }

    @Override
    protected InlineAlert withModifiers(WidgetModifiers next) {
        return new InlineAlert(next, tone, title, message);
    }

    @Override
    protected Widget createWidget() {
        return message != null ? InlineAlertWidget.of(tone, title, message) : InlineAlertWidget.of(tone, title);
    }
}
