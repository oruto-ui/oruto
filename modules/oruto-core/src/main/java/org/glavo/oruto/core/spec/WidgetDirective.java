package org.glavo.oruto.core.spec;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;

/// Zero-wrapper reusable behavior attached directly to a retained {@link Widget}.
@FunctionalInterface
@NotNullByDefault
public interface WidgetDirective {
    /// No-op directive singleton.
    WidgetDirective EMPTY = _ -> {};

    /// Attaches this behavior to {@code widget} during materialization or imperative setup.
    void attach(Widget widget);

    /// Returns a directive applying {@code this} followed by {@code next}.
    default WidgetDirective andThen(WidgetDirective next) {
        Objects.requireNonNull(next, "next");
        if (this == EMPTY) return next;
        if (next == EMPTY) return this;
        return widget -> {
            this.attach(widget);
            next.attach(widget);
        };
    }

    /// Composes zero or more directives in order, skipping {@link #EMPTY}.
    static WidgetDirective compose(WidgetDirective... directives) {
        Objects.requireNonNull(directives, "directives");
        WidgetDirective result = EMPTY;
        for (var directive : directives) {
            result = result.andThen(Objects.requireNonNull(directive, "directive"));
        }
        return result;
    }

    /// Composes a list of directives in order, skipping {@link #EMPTY}.
    static WidgetDirective compose(List<? extends WidgetDirective> directives) {
        Objects.requireNonNull(directives, "directives");
        WidgetDirective result = EMPTY;
        for (int i = 0, count = directives.size(); i < count; i++) {
            result = result.andThen(Objects.requireNonNull(directives.get(i), "directive"));
        }
        return result;
    }
}
