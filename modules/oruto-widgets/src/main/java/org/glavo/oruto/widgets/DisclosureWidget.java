package org.glavo.oruto.widgets;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.component.*;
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
    /// Optional custom header content rendered inside the interactive toggle trigger.
    private @Nullable Widget headerContent;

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
    /// Replaces the default quiet header button label with custom content while preserving expand/collapse semantics.
    public DisclosureWidget headerContent(@Nullable Widget widget) { checkBeforeMount(); headerContent = widget; return this; }
    /// Reads the current state without subscribing.
    public boolean isExpanded() { return expanded.peek(); }

    @Override protected Widget build(BuildContext cx) {
        Widget trigger;
        if (headerContent == null) {
            trigger = ActionButtonWidget.of(title, () -> change.accept(!expanded.peek()))
                    .controlStyle(ControlStyle.QUIET).expansion(expanded::get);
        } else {
            var chevron = new ChevronView(expanded);
            chevron.hitTestPolicy(org.glavo.oruto.core.input.HitTestPolicy.PASSTHROUGH);
            var slot = new ContentSlotWidget(headerContent);
            slot.hitTestPolicy(org.glavo.oruto.core.input.HitTestPolicy.PASSTHROUGH);
            var inner = FlexWidget.create(FlexDirection.INLINE).gap(12f)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(FlexLayoutData.grow(1f).applyTo(slot), chevron);
            inner.hitTestPolicy(org.glavo.oruto.core.input.HitTestPolicy.PASSTHROUGH);
            var box = BoxWidget.create().style(s -> s.paddingInline(16f).paddingBlock(12f)
                    .cursor(org.glavo.oruto.spi.surface.CursorShape.POINTER)).child(inner);
            box.hitTestPolicy(org.glavo.oruto.core.input.HitTestPolicy.OPAQUE);
            box.semanticName(title);
            var source = org.glavo.oruto.core.interaction.MutableInteractionSource.create();
            org.glavo.oruto.core.spec.WidgetDirectives.clickable(
                    source, Signal.ofBoolean(true), org.glavo.oruto.core.semantics.SemanticRole.BUTTON,
                    "Toggle " + title, () -> change.accept(!expanded.peek())).attach(box);
            org.glavo.oruto.core.spec.WidgetDirectives.indication(source, null, null,
                    () -> org.glavo.oruto.base.geometry.CornerRadii.ZERO).attach(box);
            box.semanticFlagsSupplier(() -> expanded.get()
                    ? org.glavo.oruto.core.semantics.SemanticFlag.EXPANDED.mask() : 0);
            box.whenActive(scope -> box.watchSemantics(scope, expanded::get));
            trigger = box;
        }
        var header = trailing == null ? trigger
                : FlexWidget.create(FlexDirection.INLINE).gap(8).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(headerContent == null ? trigger : FlexLayoutData.grow(1f).applyTo(trigger),
                        new ContentSlotWidget(trailing));
        Widget body = keep ? retained(content.get(), expanded, () -> change.accept(true))
                : ShowWidget.when(expanded::get, content);
        return FlexWidget.create(FlexDirection.BLOCK).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(header, body);
    }

    /// Wraps a kept-alive collapsible body in an {@link ActivityWidget} with bring-into-view auto-expansion.
    static ActivityWidget retained(Widget child, ReadableBooleanSignal expanded, @Nullable Runnable onExpand) {
        var activity = ActivityWidget.visible(expanded, child);
        if (onExpand != null) {
            activity.onBringIntoView(event -> {
                if (!expanded.peek()) {
                    onExpand.run();
                    event.markRevealed();
                    event.markHandled();
                    var source = event.originalSource();
                    var opts = event.options();
                    var guard = source.mountGuard();
                    activity.runtime().scheduleAfterCommit(() -> {
                        if (guard.isAlive() && expanded.peek()) {
                            source.bringIntoView(opts);
                        }
                    });
                }
            });
        }
        return activity;
    }

    /// Lightweight non-focusable chevron icon reflecting disclosure expansion state.
    @NotNullByDefault
    private static final class ChevronView extends Widget implements org.glavo.oruto.core.scene.OverlayPainter {
        /// Reactive expansion state.
        private final ReadableBooleanSignal expanded;

        ChevronView(ReadableBooleanSignal expanded) {
            this.expanded = expanded;
            focusable(false);
        }

        @Override
        protected void onMount() {
            super.onMount();
            watchPaintChange(expanded::get);
        }

        @Override
        public org.glavo.oruto.core.layout.LayoutMetrics measure(
                org.glavo.oruto.core.layout.LayoutContext cx,
                org.glavo.oruto.core.layout.BoxConstraints limits) {
            var s = limits.constrain(new org.glavo.oruto.base.geometry.Size(14f, 14f));
            return org.glavo.oruto.core.layout.LayoutMetrics.of(s.width(), s.height());
        }

        @Override
        public void paintOverlay(org.glavo.oruto.scene.Canvas canvas, org.glavo.oruto.base.geometry.Rect area) {
            if (area.isEmpty()) return;
            var icon = expanded.peek()
                    ? org.glavo.oruto.widgets.icon.StandardIcon.CHEVRON_UP
                    : org.glavo.oruto.widgets.icon.StandardIcon.CHEVRON_DOWN;
            org.glavo.oruto.widgets.icon.VectorIcons.paint(
                    canvas, icon, area, Theme.from(environment()).palette().textSecondary(), 1.6f);
        }
    }
}
