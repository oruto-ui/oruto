package org.glavo.oruto.theme.material3.component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.MainAxisAlignment;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.Material3TypeScale;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Material Design 3 vertical navigation rail supporting collapsed (`80dp`) and Expressive
/// expanded (`220..360dp`, default `240dp`) modes with optional section headings and FAB sync.
@NotNullByDefault
public final class M3NavigationRailWidget extends Component implements OverlayPainter {
    /// Collapsed rail width in logical dp.
    public static final float COLLAPSED_WIDTH = 80f;
    /// Default expanded rail width in logical dp.
    public static final float DEFAULT_EXPANDED_WIDTH = 240f;
    /// Minimum permitted expanded rail width in logical dp.
    public static final float MIN_EXPANDED_WIDTH = 220f;
    /// Maximum permitted expanded rail width in logical dp.
    public static final float MAX_EXPANDED_WIDTH = 360f;

    /// Ordered destinations and optional section headings.
    private final @Unmodifiable List<M3NavigationItem> items;
    /// Active destination ID signal.
    private final ReadableSignal<String> selectedId;
    /// Selection callback.
    private final Consumer<String> onSelect;
    /// Optional header widget (for example menu icon button and/or `M3FabWidget`).
    private @Nullable Widget header;
    /// Label visibility policy.
    private M3NavigationLabelBehavior labelBehavior = M3NavigationLabelBehavior.ALL;
    /// Destination group vertical alignment.
    private M3NavigationGroupAlignment groupAlignment = M3NavigationGroupAlignment.TOP;
    /// Whether to draw the trailing hairline divider (defaults to `false` per MD3 spec).
    private boolean showDivider;
    /// Local expanded state used when uncontrolled.
    private final BooleanSignal localExpanded = Signal.ofBoolean(false);
    /// Optional external expanded signal.
    private @Nullable ReadableBooleanSignal externalExpanded;
    /// Stable delegating signal exposing the active expanded state.
    private final ReadableBooleanSignal effectiveExpanded = new ReadableBooleanSignal() {
        @Override public boolean get() {
            return (externalExpanded != null ? externalExpanded : localExpanded).get();
        }
        @Override public boolean peek() {
            return (externalExpanded != null ? externalExpanded : localExpanded).peek();
        }
    };
    /// Target expanded rail width in dp, clamped to `[MIN_EXPANDED_WIDTH, MAX_EXPANDED_WIDTH]`.
    private float expandedWidth = DEFAULT_EXPANDED_WIDTH;
    /// Optional toggle handler invoked by the built-in menu toggle button.
    private @Nullable Runnable onToggleExpanded;
    /// Whether to render a built-in menu toggle icon button in the rail header.
    private boolean showExpandToggle;
    /// Animated rail width spring driver.
    private final SpringDriver widthDriver = Material3MotionScheme.springDriver(DirtyDomain.LAYOUT);
    /// Destination tab references for Up/Down arrow navigation.
    private final List<M3Destination> tabs = new ArrayList<>();
    /// Section heading widgets retained for visibility checks.
    private final List<Widget> sectionHeaders = new ArrayList<>();

    /// Constructs a controlled vertical navigation rail.
    public M3NavigationRailWidget(List<M3NavigationItem> items, ReadableSignal<String> selectedId,
                                  Consumer<String> onSelect) {
        this.items = List.copyOf(Objects.requireNonNull(items));
        this.selectedId = Objects.requireNonNull(selectedId);
        this.onSelect = Objects.requireNonNull(onSelect);
        semanticName("Navigation rail");
        style(s -> s.bind(StyleKey.BACKGROUND,
                () -> Brush.solid(Material3Tokens.from(environment()).colors().surface())));
    }

    /// Creates a controlled navigation rail.
    public static M3NavigationRailWidget controlled(List<M3NavigationItem> items, ReadableSignal<String> selectedId,
                                                    Consumer<String> onSelect) {
        return new M3NavigationRailWidget(items, selectedId, onSelect);
    }

    /// Sets an optional header widget (flattens `M3FabWidget` / `M3ExtendedFabWidget` and syncs extended FAB expansion).
    public M3NavigationRailWidget header(@Nullable Widget widget) {
        checkBeforeMount();
        if (widget instanceof M3FabWidget fab) {
            fab.elevationMode(M3FabElevationMode.FLAT);
        } else if (widget instanceof M3ExtendedFabWidget extFab) {
            extFab.elevationMode(M3FabElevationMode.FLAT);
            extFab.bindExpanded(effectiveExpanded);
        }
        header = widget;
        return this;
    }

    /// Sets the label visibility behavior.
    public M3NavigationRailWidget labelBehavior(M3NavigationLabelBehavior value) {
        checkBeforeMount();
        labelBehavior = Objects.requireNonNull(value);
        return this;
    }

    /// Sets vertical alignment of the destination group.
    public M3NavigationRailWidget groupAlignment(M3NavigationGroupAlignment value) {
        checkBeforeMount();
        groupAlignment = Objects.requireNonNull(value);
        return this;
    }

    /// Enables or disables the optional trailing hairline divider (default `false`).
    public M3NavigationRailWidget showDivider(boolean value) {
        checkMutation();
        showDivider = value;
        return this;
    }

    /// Binds expanded state to an external reactive signal.
    public M3NavigationRailWidget expanded(ReadableBooleanSignal signal) {
        checkBeforeMount();
        externalExpanded = Objects.requireNonNull(signal, "signal");
        return this;
    }

    /// Sets the expanded state directly when uncontrolled (or replaces the external binding before mount).
    public M3NavigationRailWidget expanded(boolean value) {
        checkMutation();
        if (!isMounted()) {
            externalExpanded = null;
            localExpanded.set(value);
        } else if (externalExpanded == null) {
            localExpanded.set(value);
        } else if (onToggleExpanded != null && externalExpanded.peek() != value) {
            onToggleExpanded.run();
        }
        return this;
    }

    /// Configures the expanded rail width in dp, clamped to `[220, 360]`.
    public M3NavigationRailWidget expandedWidth(float width) {
        checkMutation();
        if (!Float.isFinite(width)) throw new IllegalArgumentException("expandedWidth must be finite");
        expandedWidth = Math.clamp(width, MIN_EXPANDED_WIDTH, MAX_EXPANDED_WIDTH);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Registers a callback invoked when the built-in expand toggle button is pressed.
    public M3NavigationRailWidget onToggleExpanded(@Nullable Runnable handler) {
        checkMutation();
        onToggleExpanded = handler;
        return this;
    }

    /// Shows or hides the built-in menu expand/collapse toggle button in the rail header.
    public M3NavigationRailWidget showExpandToggle(boolean show) {
        checkBeforeMount();
        showExpandToggle = show;
        return this;
    }

    /// Returns the effective expanded state signal.
    public ReadableBooleanSignal isExpanded() {
        return effectiveExpanded;
    }

    /// Returns the clamped expanded width target in dp.
    public float expandedWidth() {
        return expandedWidth;
    }

    /// Returns the current animated rail width in dp.
    public float currentWidth() {
        float pos = widthDriver.value();
        if (Float.isNaN(pos)) {
            return effectiveExpanded.peek() ? expandedWidth : COLLAPSED_WIDTH;
        }
        return pos;
    }

    /// Returns the section header widgets built inside this rail.
    @Unmodifiable List<Widget> sectionHeaders() {
        return List.copyOf(sectionHeaders);
    }

    /// Exposes `TAB_LIST` semantic role.
    @Override
    public SemanticRole semanticRole() { return SemanticRole.TAB_LIST; }

    /// Opts into `surface` rail background painting.
    @Override
    public boolean paintsDecoration() { return true; }

    /// Resolves the active destination layout mode based on current expansion.
    private M3Destination.Mode resolveMode() {
        return effectiveExpanded.peek() ? M3Destination.Mode.RAIL_EXPANDED : M3Destination.Mode.RAIL_VERTICAL;
    }

    /// Builds the animated rail column with optional toggle button, header, section headings, and destinations.
    @Override
    protected Widget build(BuildContext cx) {
        tabs.clear();
        sectionHeaders.clear();
        var group = ColumnWidget.create().gap(4f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .mainAxisAlignment(groupAlignment == M3NavigationGroupAlignment.CENTER
                        ? MainAxisAlignment.CENTER : MainAxisAlignment.START);
        var entries = new ArrayList<Widget>();
        for (var item : items) {
            if (item.isSection()) {
                var heading = new SectionHeading(item.label());
                sectionHeaders.add(heading);
                entries.add(heading);
                continue;
            }
            int idx = tabs.size();
            var tab = new M3Destination(item, this::resolveMode, effectiveExpanded, labelBehavior,
                    Signal.computedBoolean(() -> selectedId.get().equals(item.id())),
                    () -> onSelect.accept(item.id()), delta -> moveFocus(idx, delta));
            tabs.add(tab);
            entries.add(tab);
        }
        group.children(entries.toArray(Widget[]::new));
        FlexLayoutData.grow(1f).applyTo(group);

        var outer = ColumnWidget.create().gap(0f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
        var headerItems = new ArrayList<Widget>(2);
        if (showExpandToggle) {
            var toggleBtn = IconButtonWidget.custom((canvas, rect, ink, width) -> {
                var brush = Brush.solid(ink);
                float padX = rect.width() * 0.12f;
                float stroke = Math.max(1.6f, width);
                float barW = Math.max(0f, rect.width() - padX * 2f);
                float cy = rect.centerY();
                float dy = rect.height() * 0.25f;
                canvas.fillRect(new Rect(rect.x() + padX, cy - dy - stroke * 0.5f, barW, stroke), brush);
                canvas.fillRect(new Rect(rect.x() + padX, cy - stroke * 0.5f, barW, stroke), brush);
                canvas.fillRect(new Rect(rect.x() + padX, cy + dy - stroke * 0.5f, barW, stroke), brush);
            }, "Toggle navigation rail", () -> {
                if (onToggleExpanded != null) {
                    onToggleExpanded.run();
                } else if (externalExpanded == null) {
                    localExpanded.set(!localExpanded.peek());
                }
            }).controlStyle(ControlStyle.QUIET);
            headerItems.add(new HeaderItemAligner(toggleBtn));
        }
        if (header != null) {
            headerItems.add(new HeaderItemAligner(header));
        }
        if (!headerItems.isEmpty()) {
            var headerCol = ColumnWidget.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(headerItems.toArray(Widget[]::new));
            var spacer = BoxWidget.create().height(24f);
            outer.children(headerCol, spacer, group);
        } else {
            outer.children(group);
        }
        return new RailFrame(outer);
    }

    /// Moves keyboard focus cyclically on Up/Down arrow keys across selectable destinations (skipping section headings).
    private void moveFocus(int index, int delta) {
        if (tabs.isEmpty()) return;
        int next = Math.floorMod(index + delta, tabs.size());
        focusManager().requestFocus(new FocusTarget(tabs.get(next), null), FocusOrigin.KEYBOARD, true);
    }

    /// Paints the optional trailing hairline divider above children (mirrored in RTL).
    @Override
    public void paintOverlay(Canvas canvas, Rect bounds) {
        if (!showDivider || bounds.isEmpty()) return;
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        var colors = Material3Tokens.from(environment()).colors();
        canvas.fillRect(new Rect(rtl ? bounds.x() : bounds.maxX() - 1f, bounds.y(), 1f, bounds.height()),
                Brush.solid(colors.outlineVariant()));
    }

    /// Aligns header controls centered when collapsed and inline-start (`16dp` inset) when expanded.
    @NotNullByDefault
    private final class HeaderItemAligner extends ContainerWidget {
        /// Wrapped header control widget.
        private final Widget content;

        HeaderItemAligner(Widget content) {
            this.content = content;
            children(content);
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            boolean exp = effectiveExpanded.peek();
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float maxW = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : limits.minWidth();
            var m = cx.layout(content, new BoxConstraints(0f, Math.max(0f, maxW - (exp ? 32f : 0f)),
                    0f, limits.maxHeight()), false);
            float w = Math.clamp(maxW, limits.minWidth(), limits.maxWidth());
            float x = exp ? (rtl ? Math.max(0f, w - 16f - m.width()) : 16f) : (w - m.width()) / 2f;
            cx.place(content, x, 0f);
            return LayoutMetrics.of(w, m.height());
        }
    }

    /// Section heading rendered in `labelLarge` `onSurfaceVariant` when expanded and collapsed cleanly to zero height otherwise.
    @NotNullByDefault
    private final class SectionHeading extends ContainerWidget {
        /// Heading text widget.
        private final TextWidget label;

        SectionHeading(String title) {
            this.label = TextWidget.of(title).maxLines(1);
            M3Typography.apply(this.label, Material3TypeScale::labelLarge);
            this.label.style(s -> s.bind(StyleKey.FOREGROUND,
                    () -> Material3Tokens.from(environment()).colors().onSurfaceVariant()));
            children(this.label);
            semanticName(title);
        }

        @Override
        protected void onMount() {
            super.onMount();
            watchLayout(effectiveExpanded::get);
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            if (!effectiveExpanded.peek()) {
                return LayoutMetrics.of(limits.minWidth(), 0f);
            }
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float maxW = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : limits.minWidth();
            float padX = 16f;
            float topPad = 12f;
            float bottomPad = 4f;
            var m = cx.layout(label, new BoxConstraints(0f, Math.max(0f, maxW - padX * 2f), 0f, limits.maxHeight()), false);
            float w = Math.clamp(maxW, limits.minWidth(), limits.maxWidth());
            float x = rtl ? Math.max(0f, w - padX - m.width()) : padX;
            cx.place(label, x, topPad);
            return LayoutMetrics.of(w, m.height() + topPad + bottomPad);
        }

        @Override
        public @Unmodifiable List<Widget> activeChildren() {
            return effectiveExpanded.peek() ? super.activeChildren() : List.of();
        }
    }

    /// Animates the rail width smoothly between `80dp` and {@link #expandedWidth} using the default spatial spring.
    @NotNullByDefault
    private final class RailFrame extends ContainerWidget {
        /// Wrapped vertical rail content.
        private final Widget content;

        RailFrame(Widget content) {
            this.content = content;
            children(content);
        }

        @Override
        protected void onMount() {
            super.onMount();
            watchLayout(effectiveExpanded::get);
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float target = effectiveExpanded.peek() ? expandedWidth : COLLAPSED_WIDTH;
            var spec = Material3Tokens.from(environment()).motion().defaultSpatial();
            float animated = widthDriver.animateTo(this, target, spec);
            float w = Math.clamp(Math.max(COLLAPSED_WIDTH, animated), limits.minWidth(), limits.maxWidth());
            float padY = 12f;
            float maxH = Float.isFinite(limits.maxHeight())
                    ? Math.max(0f, limits.maxHeight() - padY * 2f)
                    : Float.POSITIVE_INFINITY;
            var m = cx.layout(content, new BoxConstraints(w, w, 0f, maxH), false);
            cx.place(content, 0f, padY);
            var size = limits.constrain(new Size(w, m.height() + padY * 2f));
            return LayoutMetrics.of(size.width(), size.height());
        }
    }
}
