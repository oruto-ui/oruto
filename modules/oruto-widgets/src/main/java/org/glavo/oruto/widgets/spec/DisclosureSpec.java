package org.glavo.oruto.widgets.spec;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.Disclosure;
import org.glavo.oruto.widgets.DisclosureController;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link Disclosure}.
@NotNullByDefault
public final class DisclosureSpec extends AbstractWidgetSpec<DisclosureSpec> {
    /// Optional formal controller.
    private final @Nullable DisclosureController controller;
    /// Section header title.
    private final String title;
    /// Lazy content spec builder.
    private final Supplier<? extends WidgetSpec> content;
    /// Optional external expanded signal.
    private final @Nullable ReadableSignal<Boolean> expanded;
    /// Optional toggle callback.
    private final @Nullable Consumer<Boolean> onToggle;
    /// Optional keep-mounted flag.
    private final @Nullable Boolean keepMounted;
    /// Optional trailing accessory spec.
    private final @Nullable WidgetSpec trailing;

    /// Full immutable constructor.
    private DisclosureSpec(
            WidgetModifiers modifiers,
            @Nullable DisclosureController controller,
            String title,
            Supplier<? extends WidgetSpec> content,
            @Nullable ReadableSignal<Boolean> expanded,
            @Nullable Consumer<Boolean> onToggle,
            @Nullable Boolean keepMounted,
            @Nullable WidgetSpec trailing
    ) {
        super(modifiers);
        this.controller = controller;
        this.title = Objects.requireNonNull(title, "title");
        this.content = Objects.requireNonNull(content, "content");
        this.expanded = expanded;
        this.onToggle = onToggle;
        this.keepMounted = keepMounted;
        this.trailing = trailing;
    }

    /// Creates a disclosure spec bound to {@code controller}.
    public static DisclosureSpec of(DisclosureController controller, String title,
                                    Supplier<? extends WidgetSpec> content) {
        Objects.requireNonNull(controller, "controller");
        var open = controller.isOpenSignal();
        ReadableSignal<Boolean> bridged = new ReadableSignal<>() {
            @Override public Boolean get() { return open.get(); }
            @Override public Boolean peek() { return open.peek(); }
        };
        return new DisclosureSpec(WidgetModifiers.EMPTY, controller, title, content,
                bridged, controller::setOpen, null, null);
    }

    /// Creates a controlled disclosure spec.
    public static DisclosureSpec controlled(String title, ReadableSignal<Boolean> expanded,
                                            Consumer<Boolean> onToggle,
                                            Supplier<? extends WidgetSpec> content) {
        return new DisclosureSpec(WidgetModifiers.EMPTY, null, title, content,
                Objects.requireNonNull(expanded, "expanded"), Objects.requireNonNull(onToggle, "onToggle"),
                null, null);
    }

    @Override
    protected DisclosureSpec withModifiers(WidgetModifiers next) {
        return new DisclosureSpec(next, controller, title, content, expanded, onToggle, keepMounted, trailing);
    }

    /// Returns a copy controlling whether collapsed content stays mounted.
    public DisclosureSpec keepMounted(boolean enabled) {
        return new DisclosureSpec(modifiers, controller, title, content, expanded, onToggle, enabled, trailing);
    }

    /// Returns a copy attaching a trailing header accessory.
    public DisclosureSpec trailing(@Nullable WidgetSpec trailing) {
        return new DisclosureSpec(modifiers, controller, title, content, expanded, onToggle, keepMounted, trailing);
    }

    @Override
    protected Widget createWidget() {
        var disclosure = expanded != null
                ? Disclosure.controlled(title, expanded, Objects.requireNonNull(onToggle),
                        () -> content.get().materialize())
                : Disclosure.of(title, () -> content.get().materialize());
        if (keepMounted != null) disclosure.keepMounted(keepMounted);
        if (trailing != null) disclosure.trailing(trailing.materialize());
        if (controller != null) {
            var ctrl = controller;
            disclosure.attachMountEffect(scope -> {
                var mountId = ctrl.attach(disclosure);
                scope.onDispose(() -> ctrl.detach(disclosure, mountId));
            });
        }
        return disclosure;
    }
}
