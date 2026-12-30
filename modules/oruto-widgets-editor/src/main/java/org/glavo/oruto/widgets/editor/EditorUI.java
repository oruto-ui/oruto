package org.glavo.oruto.widgets.editor;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.ComponentSpec;
import org.glavo.oruto.core.component.WidgetSpec;
import org.jetbrains.annotations.NotNullByDefault;

/// Isolated declarative static entry point for {@code oruto-widgets-editor}.
@NotNullByDefault
public final class EditorUI {
    /// Non-instantiable namespace.
    private EditorUI() {}

    /// Creates a reusable {@link WidgetSpec} for a plain {@link TextEditor}.
    public static WidgetSpec textEditor(String initialText) {
        Objects.requireNonNull(initialText, "initialText");
        return ComponentSpec.of(() -> TextEditor.of(initialText));
    }

    /// Creates a reusable {@link WidgetSpec} for an uncontrolled {@link TextArea}.
    public static WidgetSpec textArea(String initialText) {
        Objects.requireNonNull(initialText, "initialText");
        return ComponentSpec.of(() -> TextArea.of(initialText));
    }

    /// Creates a reusable {@link WidgetSpec} for a controlled {@link TextArea}.
    public static WidgetSpec textArea(ReadableSignal<String> source, Consumer<String> onChange) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(onChange, "onChange");
        return ComponentSpec.of(() -> TextArea.controlled(source, onChange));
    }
}
