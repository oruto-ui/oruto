package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link DisclosureWidget}.
@NotNullByDefault
public final class Disclosure extends AbstractWidgetSpec<Disclosure> {
    /// Optional formal controller.
    private final @Nullable DisclosureController controller;
    /// Section header title.
    private final String title;
    /// Lazy content spec builder.
    private final Supplier<? extends WidgetSpec> content;
    /// Optional external expanded signal (unboxed).
    private final @Nullable ReadableBooleanSignal expanded;
    /// Optional toggle callback.
    private final @Nullable Consumer<Boolean> onToggle;
    /// Optional initial expansion state for uncontrolled mode.
    private final @Nullable Boolean initiallyExpanded;
    /// Optional keep-mounted flag.
    private final @Nullable Boolean keepMounted;
    /// Optional trailing accessory spec.
    private final @Nullable WidgetSpec trailing;

    /// Full immutable constructor.
    private Disclosure(
            WidgetModifiers modifiers,
            @Nullable DisclosureController controller,
            String title,
            Supplier<? extends WidgetSpec> content,
            @Nullable ReadableBooleanSignal expanded,
            @Nullable Consumer<Boolean> onToggle,
            @Nullable Boolean initiallyExpanded,
            @Nullable Boolean keepMounted,
            @Nullable WidgetSpec trailing
    ) {
        super(modifiers);
        this.controller = controller;
        this.title = Objects.requireNonNull(title, "title");
        this.content = Objects.requireNonNull(content, "content");
        this.expanded = expanded;
        this.onToggle = onToggle;
        this.initiallyExpanded = initiallyExpanded;
        this.keepMounted = keepMounted;
        this.trailing = trailing;
    }

    /// Creates an uncontrolled disclosure spec.
    public static Disclosure of(String title, WidgetSpec content) {
        Objects.requireNonNull(content, "content");
        return of(title, () -> content);
    }

    /// Creates an uncontrolled disclosure spec with lazy content.
    public static Disclosure of(String title, Supplier<? extends WidgetSpec> content) {
        return new Disclosure(WidgetModifiers.EMPTY, null, title, content, null, null, null, null, null);
    }

    /// Creates a disclosure spec bound to {@code controller}.
    public static Disclosure of(DisclosureController controller, String title,
                                Supplier<? extends WidgetSpec> content) {
        Objects.requireNonNull(controller, "controller");
        return new Disclosure(WidgetModifiers.EMPTY, controller, title, content,
                controller.isOpenSignal(), controller::setOpen, null, null, null);
    }

    /// Creates a controlled disclosure spec (state first).
    public static Disclosure controlled(ReadableBooleanSignal expanded, Consumer<Boolean> onToggle,
                                        String title, Supplier<? extends WidgetSpec> content) {
        return new Disclosure(WidgetModifiers.EMPTY, null, title, content,
                Objects.requireNonNull(expanded, "expanded"), Objects.requireNonNull(onToggle, "onToggle"),
                null, null, null);
    }

    @Override
    protected Disclosure withModifiers(WidgetModifiers next) {
        return new Disclosure(next, controller, title, content, expanded, onToggle,
                initiallyExpanded, keepMounted, trailing);
    }

    /// Returns a copy setting initial expansion for uncontrolled disclosures.
    public Disclosure initiallyExpanded(boolean expanded) {
        return new Disclosure(modifiers, controller, title, content, this.expanded, onToggle,
                expanded, keepMounted, trailing);
    }

    /// Returns a copy controlling whether collapsed content stays mounted.
    public Disclosure keepMounted(boolean enabled) {
        return new Disclosure(modifiers, controller, title, content, expanded, onToggle,
                initiallyExpanded, enabled, trailing);
    }

    /// Returns a copy attaching a trailing header accessory.
    public Disclosure trailing(@Nullable WidgetSpec trailing) {
        return new Disclosure(modifiers, controller, title, content, expanded, onToggle,
                initiallyExpanded, keepMounted, trailing);
    }

    @Override
    protected Widget createWidget() {
        var disclosure = expanded != null
                ? DisclosureWidget.controlled(expanded, Objects.requireNonNull(onToggle),
                        title, () -> content.get().materialize())
                : DisclosureWidget.of(title, () -> content.get().materialize());
        if (initiallyExpanded != null && expanded == null) disclosure.initiallyExpanded(initiallyExpanded);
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
