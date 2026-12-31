package org.glavo.oruto.widgets;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.theme.*;
import java.util.Objects;
import java.util.function.*;

/// Expandable section with optional retained content.
@NotNullByDefault
public final class DisclosureWidget extends Component {
    /// Accessible label of the toggle.
    private final String title;
    /// Lazy section content.
    private final Supplier<Widget> content;
    /// Uncontrolled state.
    private final BooleanSignal local = Signal.ofBoolean(false);
    /// Effective expansion source.
    private ReadableBooleanSignal expanded = local;
    /// Receives requested state changes.
    private Consumer<Boolean> change = local::set;
    /// Whether collapsed content retains its mount.
    private boolean keep;
    /// Adds an accessory after the header button.
    private @Nullable Widget trailing;

    /// Creates a collapsed section.
    private DisclosureWidget(String title, Supplier<Widget> content) { this.title = title; this.content = content; }
    /// Creates a section whose body mounts on expansion.
    public static DisclosureWidget of(String title, Widget content) { return of(title, () -> content); }
    /// Creates a section whose body mounts on expansion.
    public static DisclosureWidget of(String title, Supplier<Widget> content) { return new DisclosureWidget(title, content); }
    /// Delegates expansion decisions to the caller.
    public static DisclosureWidget controlled(ReadableBooleanSignal expanded, Consumer<Boolean> onToggle,
                                              String title, Supplier<Widget> content) {
        var section = of(title, content);
        section.expanded = Objects.requireNonNull(expanded, "expanded");
        section.change = Objects.requireNonNull(onToggle, "onToggle");
        return section;
    }
    /// Configures the initial uncontrolled state before mounting.
    public DisclosureWidget initiallyExpanded(boolean value) {
        checkBeforeMount();
        if (expanded == local) {
            local.set(value);
        }
        return this;
    }
    /// Preserves the body across collapse when enabled.
    public DisclosureWidget keepMounted(boolean value) { checkBeforeMount(); keep = value; return this; }
    /// Adds an accessory after the header button.
    public DisclosureWidget trailing(@Nullable Widget widget) { checkBeforeMount(); trailing = widget; return this; }
    /// Reads the current state without subscribing.
    public boolean isExpanded() { return expanded.peek(); }

    @Override protected Widget build(BuildContext cx) {
        var button = ActionButtonWidget.of(title, () -> change.accept(!expanded.peek()))
                .controlStyle(ControlStyle.QUIET).expansion(expanded::get);
        var header = trailing == null ? button
                : FlexWidget.create(FlexDirection.INLINE).gap(8).children(button, new ContentSlotWidget(trailing));
        Widget body = keep ? BoxWidget.create().clipContent(true).child(new Retained(content.get(), expanded, () -> change.accept(true)))
                : ShowWidget.when(expanded::get, content);
        return FlexWidget.create(FlexDirection.BLOCK).children(header, body);
    }

    @NotNullByDefault
    static final class Retained extends ContainerWidget {
        /// Retained subtree, excluded from traversal while hidden.
        private final Widget child;
        /// Keeps local state without exposing collapsed controls to keyboard focus.
        private final ReadableBooleanSignal expanded;

        Retained(Widget child, ReadableBooleanSignal expanded, @Nullable Runnable onExpand) {
            this.expanded = expanded;
            this.child = new ContentSlotWidget(child);
            children(this.child);
            focusScope(org.glavo.oruto.core.focus.FocusScopeConfig.DEFAULT.withInert(!expanded.peek()));
            if (onExpand != null) {
                onBringIntoView(event -> {
                    if (!expanded.peek()) {
                        onExpand.run();
                        event.markRevealed();
                        event.markHandled();
                        var source = event.originalSource();
                        var opts = event.options();
                        var guard = source.mountGuard();
                        runtime().scheduleAfterCommit(() -> {
                            if (guard.isAlive() && expanded.peek()) {
                                source.bringIntoView(opts);
                            }
                        });
                    }
                });
            }
        }
        @Override protected void onMount() {
            watchLayout(() -> {
                boolean inert = !expanded.get();
                if (focusScope().inert() != inert) {
                    var guard = mountGuard();
                    runtime().scheduleAfterCommit(() -> {
                        if (guard.isAlive()) focusScope(focusScope().withInert(!expanded.peek()));
                    });
                }
            });
        }
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var result = cx.layout(child, expanded.peek() ? limits : BoxConstraints.tightFor(0, 0), false);
            cx.place(child, 0, 0);
            return expanded.peek() ? result : LayoutMetrics.of(limits.minWidth(), limits.minHeight());
        }
    }
}
