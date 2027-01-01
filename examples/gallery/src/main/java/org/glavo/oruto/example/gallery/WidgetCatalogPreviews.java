package org.glavo.oruto.example.gallery;

import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.EnvironmentScope;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.Wrap;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;

/// Shared typography, spacing and motion policy for widget catalog previews.
@NotNullByDefault
final class WidgetCatalogPreviews {
    /// Utility container only.
    private WidgetCatalogPreviews() {}

    /// Creates a subtle theme-aware section heading reading from {@code Theme.from(widget.environment())}.
    static WidgetSpec caption(String text) {
        return () -> {
            var t = Text.of(text).fontSize(11f).fontWeight(700f).maxLines(1).materialize();
            t.style(s -> s.bind(StyleKey.FOREGROUND, () -> Theme.from(t.environment()).palette().textSecondary()));
            return t;
        };
    }

    /// Creates a primary-ink label reading from the enclosing {@code ThemeScope}.
    static WidgetSpec envText(String text, float size, float weight) {
        return () -> {
            var t = Text.of(text).fontSize(size).fontWeight(weight).materialize();
            t.style(s -> s.bind(StyleKey.FOREGROUND, () -> Theme.from(t.environment()).palette().textPrimary()));
            return t;
        };
    }

    /// Creates a reactive primary-ink label reading from the enclosing {@code ThemeScope}.
    static WidgetSpec envText(ReadableSignal<String> text, float size, float weight) {
        return () -> {
            var t = Text.of(text).fontSize(size).fontWeight(weight).materialize();
            t.style(s -> s.bind(StyleKey.FOREGROUND, () -> Theme.from(t.environment()).palette().textPrimary()));
            return t;
        };
    }

    /// Creates a secondary-ink description reading from the enclosing {@code ThemeScope}.
    static WidgetSpec mutedText(String text) {
        return () -> {
            var t = Text.of(text).fontSize(12f).fontWeight(400f).materialize();
            t.style(s -> s.bind(StyleKey.FOREGROUND, () -> Theme.from(t.environment()).palette().textSecondary()));
            return t;
        };
    }

    /// Creates a subtle bordered container reading surface and border colors from the enclosing {@code ThemeScope}.
    static WidgetSpec frame(WidgetSpec content) {
        return () -> {
            var box = Box.of(content).padding(12f, 10f).cornerRadius(8f)
                    .styleConfigurer(s -> s.borderWidth(1f)).materialize();
            box.style(s -> s
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(box.environment()).palette().surfaceSubtle()))
                    .bind(StyleKey.BORDER_COLOR, () -> Theme.from(box.environment()).palette().borderSubtle()));
            return box;
        };
    }

    /// Creates a vertical column with consistent preview spacing.
    static Flex col(WidgetSpec... children) {
        return Flex.block(children).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Creates a wrapping horizontal row for control variants.
    static Wrap wrapRow(WidgetSpec... children) {
        return Wrap.of(children).spacing(8f).runSpacing(8f).crossAxisAlignment(CrossAxisAlignment.CENTER);
    }

    /// Wraps {@code child} in {@link Environment#REDUCED_MOTION} when {@code animate} is {@code false}.
    static WidgetSpec motionGated(ReadableBooleanSignal animate, Supplier<WidgetSpec> child) {
        return Switch.of(Signal.computed(animate::get), active -> active
                ? child.get()
                : EnvironmentScope.with(Environment.REDUCED_MOTION, true, child.get()));
    }
}
