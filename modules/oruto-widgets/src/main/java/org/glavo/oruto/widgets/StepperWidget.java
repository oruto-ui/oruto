package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.IntConsumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.AnimatedSizeWidget;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemePalette;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Multi-step workflow/wizard container supporting horizontal header-rail and vertical accordion
/// layouts, step state badges, connector lines, animated body collapse, RTL mirroring, and
/// {@code TabNavigationMode.ONCE} keyboard navigation.
@NotNullByDefault
public final class StepperWidget extends ContainerWidget {
    /// Diameter of each circular step badge in logical pixels.
    private static final float BADGE_SIZE = 26f;
    /// Stroke width of connector hairlines between consecutive step badges.
    private static final float CONNECTOR_WIDTH = 2f;

    /// Immutable ordered list of step items.
    private @Unmodifiable List<StepItem> steps;
    /// Owned local step index when uncontrolled.
    private final @Nullable IntSignal localStep;
    /// Active zero-based step signal (local or external).
    private final ReadableIntSignal currentStep;
    /// External selection callback (may update controlled signal).
    private IntConsumer onStepSelected;
    /// Layout orientation (`HORIZONTAL` or `VERTICAL`).
    private ScrollAxis axis = ScrollAxis.VERTICAL;
    /// Whether clicking enabled step headers jumps directly to that step.
    private boolean allowStepJump = true;
    /// Whether built-in Back/Continue buttons are appended beneath active step content.
    private boolean showDefaultControls;
    /// Optional custom footer controls builder.
    private @Nullable Function<StepControlsContext, WidgetSpec> controlsBuilder;
    /// Tracked header nodes for roving keyboard navigation.
    private final List<StepHeader> headers = new ArrayList<>();
    /// Last rendered active step index used to guard redundant rebuilds.
    private int renderedStep = -1;
    /// Optional pending focus step index restored after rebuild.
    private int pendingFocusIndex = -1;
    /// Cached root container mounted inside this widget.
    private @Nullable Widget contentRoot;

    /// Constructs a stepper widget with optional local state ownership.
    private StepperWidget(List<StepItem> steps, @Nullable IntSignal localStep,
                          ReadableIntSignal currentStep, IntConsumer onStepSelected) {
        this.steps = List.copyOf(Objects.requireNonNull(steps, "steps"));
        this.localStep = localStep;
        this.currentStep = Objects.requireNonNull(currentStep, "currentStep");
        this.onStepSelected = Objects.requireNonNull(onStepSelected, "onStepSelected");
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        onKey(EventPhase.BUBBLING, this::handleArrowNavigation);
        rebuild();
    }

    /// Creates an uncontrolled stepper starting at {@code initialStep}.
    public static StepperWidget of(List<StepItem> steps, int initialStep) {
        int clamped = steps.isEmpty() ? 0 : Math.clamp(initialStep, 0, steps.size() - 1);
        var local = Signal.ofInt(clamped);
        return new StepperWidget(steps, local, local, _ -> {});
    }

    /// Creates a controlled stepper bound to {@code currentStep} and {@code onStepSelected}.
    public static StepperWidget of(List<StepItem> steps, ReadableIntSignal currentStep, IntConsumer onStepSelected) {
        return new StepperWidget(steps, null, currentStep, onStepSelected);
    }

    /// Replaces the step list.
    public StepperWidget steps(List<StepItem> next) {
        checkMutation();
        steps = List.copyOf(Objects.requireNonNull(next, "next"));
        rebuild();
        return this;
    }

    /// Sets vertical accordion or horizontal header-rail layout.
    public StepperWidget axis(ScrollAxis value) {
        checkMutation();
        if (axis != Objects.requireNonNull(value, "value")) {
            axis = value;
            rebuild();
        }
        return this;
    }

    /// Enables or disables direct header clicking on enabled steps.
    public StepperWidget allowStepJump(boolean value) {
        checkMutation();
        if (allowStepJump != value) {
            allowStepJump = value;
            rebuild();
        }
        return this;
    }

    /// Shows or hides default Back/Continue controls beneath the active step content.
    public StepperWidget showDefaultControls(boolean value) {
        checkMutation();
        if (showDefaultControls != value) {
            showDefaultControls = value;
            rebuild();
        }
        return this;
    }

    /// Installs or clears a custom footer controls builder.
    public StepperWidget controlsBuilder(@Nullable Function<StepControlsContext, WidgetSpec> builder) {
        checkMutation();
        controlsBuilder = builder;
        rebuild();
        return this;
    }

    /// Replaces the step selection listener.
    public StepperWidget onStepSelected(IntConsumer listener) {
        checkMutation();
        onStepSelected = Objects.requireNonNull(listener, "listener");
        return this;
    }

    /// Returns the layout axis.
    public ScrollAxis axis() {
        return axis;
    }

    /// Returns the clamped active step index.
    public int activeStep() {
        return steps.isEmpty() ? 0 : Math.clamp(currentStep.peek(), 0, steps.size() - 1);
    }

    /// Returns whether direct step jumping via header clicks is enabled.
    public boolean allowStepJump() {
        return allowStepJump;
    }

    /// Requests selecting {@code index}, ignoring disabled steps and out-of-range values.
    public void selectStep(int index) {
        if (steps.isEmpty() || index < 0 || index >= steps.size()
                || SkinDrawing.isEffectivelyDisabled(this)) return;
        if (steps.get(index).state() == StepState.DISABLED) return;
        if (localStep != null) {
            localStep.set(index);
        }
        onStepSelected.accept(index);
    }

    /// Advances to the next non-disabled step after the active step, if one exists.
    public void nextStep() {
        int cur = activeStep();
        for (int i = cur + 1; i < steps.size(); i++) {
            if (steps.get(i).state() != StepState.DISABLED) {
                selectStep(i);
                return;
            }
        }
    }

    /// Returns to the previous non-disabled step before the active step, if one exists.
    public void previousStep() {
        int cur = activeStep();
        for (int i = cur - 1; i >= 0; i--) {
            if (steps.get(i).state() != StepState.DISABLED) {
                selectStep(i);
                return;
            }
        }
    }

    /// Subscribes to active step changes and rebuilds body expansion cleanly after commit.
    @Override
    protected void onMount() {
        super.onMount();
        int initial = activeStep();
        if (initial != renderedStep) {
            var guard = mountGuard();
            runtime().scheduleAfterCommit(() -> {
                if (guard.isAlive()) syncActiveStep();
            });
        }
        mountScope().effect(() -> {
            int next = steps.isEmpty() ? 0 : Math.clamp(currentStep.get(), 0, steps.size() - 1);
            if (next != renderedStep) {
                var guard = mountGuard();
                runtime().scheduleAfterCommit(() -> {
                    if (guard.isAlive()) syncActiveStep();
                });
            }
        });
    }

    /// Synchronizes displayed active step after a reactive change without touching mount phases.
    private void syncActiveStep() {
        int active = activeStep();
        if (active == renderedStep) return;
        if (axis == ScrollAxis.VERTICAL) {
            renderedStep = active;
            for (int i = 0; i < headers.size(); i++) {
                headers.get(i).updateActive(i == active);
            }
            if (contentRoot != null) {
                for (var row : contentRoot.children()) {
                    if (row instanceof VerticalStepRow vsr) {
                        vsr.setExpanded(vsr.index == active);
                    }
                }
            }
        } else {
            rebuild();
            if (pendingFocusIndex >= 0 && pendingFocusIndex < headers.size()) {
                int focusIdx = pendingFocusIndex;
                pendingFocusIndex = -1;
                focusManager().requestFocus(new FocusTarget(headers.get(focusIdx)), FocusOrigin.KEYBOARD);
            }
        }
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
    }

    /// Builds the full horizontal or vertical step tree.
    private void rebuild() {
        headers.clear();
        int active = activeStep();
        renderedStep = active;
        if (steps.isEmpty()) {
            contentRoot = BoxWidget.create();
            children(contentRoot);
            return;
        }
        if (axis == ScrollAxis.HORIZONTAL) {
            var rail = new HorizontalHeaderRail(this);
            rail.focusScope(FocusScopeConfig.DEFAULT
                    .withTabNavigation(org.glavo.oruto.core.focus.TabNavigationMode.ONCE)
                    .withRememberLastFocus(true));
            var railChildren = new ArrayList<Widget>(steps.size());
            for (int i = 0; i < steps.size(); i++) {
                var header = new StepHeader(this, i, steps.get(i), i == active, true);
                headers.add(header);
                railChildren.add(header);
            }
            rail.children(railChildren.toArray(Widget[]::new));
            var col = FlexWidget.create(FlexDirection.COLUMN)
                    .gap(16f)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH);
            var body = buildStepBody(active);
            col.children(rail, body);
            contentRoot = col;
        } else {
            var col = FlexWidget.create(FlexDirection.COLUMN)
                    .gap(0f)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH);
            col.focusScope(FocusScopeConfig.DEFAULT
                    .withTabNavigation(org.glavo.oruto.core.focus.TabNavigationMode.ONCE)
                    .withRememberLastFocus(true));
            var rows = new ArrayList<Widget>(steps.size());
            for (int i = 0; i < steps.size(); i++) {
                var header = new StepHeader(this, i, steps.get(i), i == active, false);
                headers.add(header);
                var anim = AnimatedSizeWidget.create();
                var row = new VerticalStepRow(this, i, header, anim, i == steps.size() - 1);
                row.setExpanded(i == active);
                rows.add(row);
            }
            col.children(rows.toArray(Widget[]::new));
            contentRoot = col;
        }
        children(contentRoot);
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
    }

    /// Materializes a step's optional body content plus default or custom footer controls.
    private Widget buildStepBody(int index) {
        var step = steps.get(index);
        var parts = new ArrayList<Widget>(2);
        if (step.content() != null) {
            parts.add(step.content().materialize());
        }
        if (controlsBuilder != null || showDefaultControls) {
            var ctx = new StepControlsContext(
                    index,
                    steps.size(),
                    index == 0,
                    index == steps.size() - 1,
                    this::nextStep,
                    this::previousStep);
            if (controlsBuilder != null) {
                parts.add(controlsBuilder.apply(ctx).materialize());
            } else {
                var row = FlexWidget.create(FlexDirection.INLINE)
                        .gap(8f)
                        .crossAxisAlignment(CrossAxisAlignment.CENTER);
                var btns = new ArrayList<Widget>(2);
                var cont = ActionButtonWidget.of(ctx.isLast() ? "Finish" : "Continue", ctx.onContinue())
                        .variant(ControlVariant.ACCENT)
                        .size(ControlSize.M);
                btns.add(cont);
                if (!ctx.isFirst()) {
                    btns.add(ActionButtonWidget.of("Back", ctx.onBack()).size(ControlSize.M));
                }
                row.children(btns.toArray(Widget[]::new));
                parts.add(row);
            }
        }
        if (parts.isEmpty()) return BoxWidget.create();
        if (parts.size() == 1) return parts.getFirst();
        return FlexWidget.create(FlexDirection.COLUMN)
                .gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.START)
                .children(parts.toArray(Widget[]::new));
    }

    /// Handles Left/Right (horizontal) or Up/Down (vertical) + Home/End keyboard navigation across step headers.
    private void handleArrowNavigation(RoutedEventContext<KeyEvent> cx) {
        if (cx.isDefaultPrevented() || cx.event().action() != KeyAction.DOWN) return;
        if (headers.isEmpty()) return;
        int currentIdx = -1;
        @Nullable var focused = focusManager().currentFocus();
        if (focused != null) {
            for (int i = 0; i < headers.size(); i++) {
                if (headers.get(i) == focused.widget()) {
                    currentIdx = i;
                    break;
                }
            }
        }
        if (currentIdx < 0) return;
        boolean horiz = axis == ScrollAxis.HORIZONTAL;
        boolean rtl = horiz && environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        PhysicalKey key = cx.event().physicalKey();
        int nextIdx = switch (key) {
            case RIGHT -> horiz ? findEnabledStep(currentIdx, rtl ? -1 : 1) : -1;
            case LEFT -> horiz ? findEnabledStep(currentIdx, rtl ? 1 : -1) : -1;
            case DOWN -> !horiz ? findEnabledStep(currentIdx, 1) : -1;
            case UP -> !horiz ? findEnabledStep(currentIdx, -1) : -1;
            case HOME -> findFirstEnabledStep();
            case END -> findLastEnabledStep();
            default -> -1;
        };
        if (nextIdx >= 0 && nextIdx != currentIdx) {
            focusManager().requestFocus(new FocusTarget(headers.get(nextIdx)), FocusOrigin.KEYBOARD);
            cx.preventDefault();
            cx.stopPropagation();
        }
    }

    /// Finds the next non-disabled step index starting from {@code from} moving by {@code delta}.
    private int findEnabledStep(int from, int delta) {
        for (int i = from + delta; i >= 0 && i < steps.size(); i += delta) {
            if (steps.get(i).state() != StepState.DISABLED) return i;
        }
        return -1;
    }

    /// Finds the first non-disabled step index, or {@code -1} if all steps are disabled.
    private int findFirstEnabledStep() {
        for (int i = 0; i < steps.size(); i++) {
            if (steps.get(i).state() != StepState.DISABLED) return i;
        }
        return -1;
    }

    /// Finds the last non-disabled step index, or {@code -1} if all steps are disabled.
    private int findLastEnabledStep() {
        for (int i = steps.size() - 1; i >= 0; i--) {
            if (steps.get(i).state() != StepState.DISABLED) return i;
        }
        return -1;
    }

    /// Resolves badge fill and foreground ink for a step state using the active theme palette.
    private static Color[] resolveBadgeColors(StepState state, boolean active, ThemePalette p) {
        return switch (state) {
            case COMPLETE, EDITING -> new Color[]{p.accent(), p.onAccent()};
            case ERROR -> new Color[]{p.negative(), Color.WHITE};
            case DISABLED -> new Color[]{p.surfaceSubtle(), p.textDisabled()};
            case INDEXED -> active
                    ? new Color[]{p.accent(), p.onAccent()}
                    : new Color[]{p.surfaceSubtle(), p.textSecondary()};
        };
    }

    /// Exposes {@link SemanticRole#TAB_LIST} semantics on the stepper container.
    @Override
    public SemanticRole semanticRole() {
        return SemanticRole.TAB_LIST;
    }

    /// Measures the underlying horizontal or vertical step tree.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        if (contentRoot == null) return LayoutMetrics.of(limits.minWidth(), limits.minHeight());
        var m = cx.layout(contentRoot, limits, false);
        cx.place(contentRoot, 0f, 0f);
        return m;
    }

    /// Horizontal step header rail painting connecting lines between consecutive circular badges.
    @NotNullByDefault
    private static final class HorizontalHeaderRail extends ContainerWidget implements OverlayPainter {
        /// Owning stepper.
        private final StepperWidget owner;
        /// Cached badge centers along X for connector line drawing.
        private float[] badgeCentersX = new float[0];
        /// Cached badge vertical center Y for connector line drawing.
        private float badgeCenterY;

        /// Creates the horizontal header rail.
        HorizontalHeaderRail(StepperWidget owner) {
            this.owner = owner;
            hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var kids = children();
            int count = kids.size();
            if (count == 0) return LayoutMetrics.of(limits.minWidth(), 0f);
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float totalW = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : count * 120f;
            float cellW = totalW / count;
            if (badgeCentersX.length != count) badgeCentersX = new float[count];
            float maxH = 0f;
            var cellLimits = new BoxConstraints(0f, Math.max(0f, cellW - 8f), 0f, limits.maxHeight());
            float[] heights = new float[count];
            float[] widths = new float[count];
            for (int i = 0; i < count; i++) {
                var m = cx.layout(kids.get(i), cellLimits, false);
                widths[i] = m.width();
                heights[i] = m.height();
                if (m.height() > maxH) maxH = m.height();
            }
            for (int i = 0; i < count; i++) {
                int visual = rtl ? (count - 1 - i) : i;
                float cxPos = visual * cellW + cellW * 0.5f;
                badgeCentersX[i] = cxPos;
                cx.place(kids.get(i), cxPos - widths[i] * 0.5f, 0f);
            }
            badgeCenterY = BADGE_SIZE * 0.5f + 4f;
            var size = limits.constrain(new Size(totalW, maxH));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            int count = badgeCentersX.length;
            if (count < 2) return;
            var p = Theme.from(environment()).palette();
            float pad = BADGE_SIZE * 0.5f + 8f;
            float y = area.y() + badgeCenterY - CONNECTOR_WIDTH * 0.5f;
            for (int i = 0; i < count - 1; i++) {
                float c1 = area.x() + badgeCentersX[i];
                float c2 = area.x() + badgeCentersX[i + 1];
                float x1 = Math.min(c1, c2) + pad;
                float x2 = Math.max(c1, c2) - pad;
                if (x2 <= x1) continue;
                boolean complete = owner.steps.get(i).state() == StepState.COMPLETE;
                Color color = complete ? p.accent() : p.borderSubtle();
                canvas.fillRect(new Rect(x1, y, x2 - x1, CONNECTOR_WIDTH), Brush.solid(color));
            }
        }
    }

    /// Single vertical accordion row pairing a header, vertical connector line, and animated collapsible body.
    @NotNullByDefault
    private static final class VerticalStepRow extends ContainerWidget implements OverlayPainter {
        /// Owning stepper.
        private final StepperWidget owner;
        /// Zero-based index of this step.
        private final int index;
        /// Clickable/focusable step header widget.
        private final StepHeader header;
        /// Smooth size animator wrapping optional body content.
        private final AnimatedSizeWidget bodyHost;
        /// Whether this is the final step (no trailing vertical connector line).
        private final boolean isLast;
        /// Whether this step body is currently expanded.
        private boolean expanded;
        /// Cached badge horizontal center for drawing the vertical connector.
        private float badgeCenterX;
        /// Cached bottom Y of the badge for drawing the vertical connector.
        private float badgeBottomY;

        /// Creates one vertical step row.
        VerticalStepRow(StepperWidget owner, int index, StepHeader header,
                        AnimatedSizeWidget bodyHost, boolean isLast) {
            this.owner = owner;
            this.index = index;
            this.header = header;
            this.bodyHost = bodyHost;
            this.isLast = isLast;
            children(header, bodyHost);
            hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        }

        /// Expands or collapses the animated body container.
        void setExpanded(boolean next) {
            if (expanded == next && !bodyHost.children().isEmpty()) return;
            expanded = next;
            if (next) {
                var body = owner.buildStepBody(index);
                bodyHost.child(body);
            } else {
                bodyHost.children();
            }
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            var hm = cx.layout(header, limits, false);
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : hm.width();
            cx.place(header, 0f, 0f);
            float indent = BADGE_SIZE + 12f;
            float bodyMaxW = Math.max(0f, w - indent);
            var bodyLimits = new BoxConstraints(0f, bodyMaxW, 0f, limits.maxHeight());
            var bm = cx.layout(bodyHost, bodyLimits, false);
            float bodyGap = bm.height() > 0.5f ? 8f : 0f;
            float bottomGap = isLast ? 0f : 12f;
            float bodyX = rtl ? 0f : indent;
            float bodyY = hm.height() + bodyGap;
            cx.place(bodyHost, bodyX, bodyY);
            badgeCenterX = rtl ? (w - 4f - BADGE_SIZE * 0.5f) : (4f + BADGE_SIZE * 0.5f);
            badgeBottomY = Math.min(hm.height(), 4f + BADGE_SIZE);
            float totalH = hm.height() + bodyGap + bm.height() + bottomGap;
            var size = limits.constrain(new Size(w, totalH));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            if (isLast) return;
            float y1 = area.y() + badgeBottomY + 4f;
            float y2 = area.maxY() - 4f;
            if (y2 <= y1) return;
            var p = Theme.from(environment()).palette();
            boolean complete = owner.steps.get(index).state() == StepState.COMPLETE;
            Color color = complete ? p.accent() : p.borderSubtle();
            canvas.fillRect(new Rect(area.x() + badgeCenterX - CONNECTOR_WIDTH * 0.5f, y1,
                    CONNECTOR_WIDTH, y2 - y1), Brush.solid(color));
        }
    }

    /// Clickable and focusable step header drawing the circular state badge, title, and optional subtitle.
    @NotNullByDefault
    private static final class StepHeader extends ContainerWidget implements OverlayPainter {
        /// Owning stepper.
        private final StepperWidget owner;
        /// Zero-based step index.
        private final int index;
        /// Step descriptor snapshot.
        private final StepItem item;
        /// Whether this header is arranged in the horizontal rail (centered badge above label).
        private final boolean horizontalLayout;
        /// Whether this step is currently active.
        private boolean active;
        /// Label node displaying title and optional subtitle.
        private final Widget labelCol;
        /// Optional numeric label centered inside the circular badge when no icon is shown.
        private final @Nullable Widget badgeLabel;
        /// Cached badge rectangle relative to this header.
        private Rect badgeRect = Rect.EMPTY;
        /// Pointer hover state.
        private boolean hovered;

        /// Creates one step header node.
        StepHeader(StepperWidget owner, int index, StepItem item, boolean active, boolean horizontalLayout) {
            this.owner = owner;
            this.index = index;
            this.item = item;
            this.active = active;
            this.horizontalLayout = horizontalLayout;
            boolean disabled = item.state() == StepState.DISABLED;
            disabled(disabled);
            focusable(!disabled);
            semanticRole(SemanticRole.TAB);
            semanticName(item.subtitle() == null ? item.title() : item.title() + ", " + item.subtitle());
            semanticDescription("Step " + (index + 1) + " (" + item.state().name().toLowerCase(java.util.Locale.ROOT) + ")");
            semanticFlagsSupplier(() -> this.active ? SemanticFlag.SELECTED.mask() : 0);
            if (owner.allowStepJump && !disabled) {
                style(s -> s.cursor(CursorShape.POINTER));
            }
            var titleText = TextWidget.of(item.title()).maxLines(1);
            titleText.style(s -> s.fontSize(13f).fontWeight(this.active ? 600f : 500f)
                    .bind(StyleKey.FOREGROUND, () -> {
                        var p = Theme.from(titleText.environment()).palette();
                        return disabled ? p.textDisabled() : p.textPrimary();
                    }));
            if (item.subtitle() != null && !item.subtitle().isEmpty()) {
                var subText = TextWidget.of(item.subtitle()).maxLines(1);
                subText.style(s -> s.fontSize(11f).fontWeight(400f)
                        .bind(StyleKey.FOREGROUND, () -> {
                            var p = Theme.from(subText.environment()).palette();
                            return disabled ? p.textDisabled()
                                    : item.state() == StepState.ERROR ? p.negative() : p.textSecondary();
                        }));
                labelCol = FlexWidget.create(FlexDirection.COLUMN)
                        .gap(1f)
                        .crossAxisAlignment(horizontalLayout ? CrossAxisAlignment.CENTER : CrossAxisAlignment.START)
                        .children(titleText, subText);
            } else {
                labelCol = titleText;
            }
            boolean hasIcon = item.state() == StepState.COMPLETE
                    || item.state() == StepState.ERROR
                    || item.icon() != null;
            if (hasIcon) {
                badgeLabel = null;
                children(labelCol);
            } else {
                var num = TextWidget.of(Integer.toString(index + 1)).maxLines(1);
                num.style(s -> s.fontSize(12f).fontWeight(600f)
                        .bind(StyleKey.FOREGROUND, () -> resolveBadgeColors(
                                item.state(), this.active, Theme.from(num.environment()).palette())[1]));
                badgeLabel = num;
                children(labelCol, num);
            }
            hitTestPolicy(HitTestPolicy.OPAQUE);
            onPointer(EventPhase.AT_TARGET, this::handlePointer);
            onKey(EventPhase.AT_TARGET, this::handleKey);
        }

        /// Updates active visual and semantic state without remounting the header.
        void updateActive(boolean next) {
            if (active == next) return;
            active = next;
            markDirty(DirtyDomain.PAINT);
            markDirty(DirtyDomain.SEMANTICS);
        }

        /// Selects this step when jumping is permitted and the step is enabled.
        private void activate(FocusOrigin origin) {
            if (item.state() == StepState.DISABLED || !owner.allowStepJump
                    || SkinDrawing.isEffectivelyDisabled(owner)) return;
            if (origin == FocusOrigin.KEYBOARD) owner.pendingFocusIndex = index;
            owner.selectStep(index);
        }

        private void handlePointer(RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            if (e.action() == PointerAction.ENTER) {
                hovered = true;
                markDirty(DirtyDomain.PAINT);
            } else if (e.action() == PointerAction.LEAVE) {
                hovered = false;
                markDirty(DirtyDomain.PAINT);
            } else if (e.action() == PointerAction.DOWN && e.button() <= 1 && item.state() != StepState.DISABLED) {
                focusManager().requestFocus(new FocusTarget(this), FocusOrigin.POINTER);
                activate(FocusOrigin.POINTER);
                cx.preventDefault();
            }
        }

        private void handleKey(RoutedEventContext<KeyEvent> cx) {
            if (cx.event().action() != KeyAction.DOWN) return;
            var key = cx.event().physicalKey();
            if (key == PhysicalKey.ENTER || key == PhysicalKey.SPACE) {
                activate(FocusOrigin.KEYBOARD);
                cx.preventDefault();
            }
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            if (horizontalLayout) {
                var lm = cx.layout(labelCol, new BoxConstraints(0f, limits.maxWidth(), 0f, limits.maxHeight()), false);
                float w = Math.max(BADGE_SIZE + 8f, lm.width() + 8f);
                float h = 4f + BADGE_SIZE + 6f + lm.height() + 4f;
                var size = limits.constrain(new Size(w, h));
                badgeRect = new Rect((size.width() - BADGE_SIZE) * 0.5f, 4f, BADGE_SIZE, BADGE_SIZE);
                if (badgeLabel != null) {
                    var nm = cx.layout(badgeLabel, BoxConstraints.loose(new Size(BADGE_SIZE, BADGE_SIZE)), false);
                    cx.place(badgeLabel, badgeRect.centerX() - nm.width() * 0.5f, badgeRect.centerY() - nm.height() * 0.5f);
                }
                cx.place(labelCol, (size.width() - lm.width()) * 0.5f, 4f + BADGE_SIZE + 6f);
                return LayoutMetrics.of(size.width(), size.height());
            }
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float availLabel = Math.max(0f, limits.maxWidth() - BADGE_SIZE - 16f);
            var lm = cx.layout(labelCol, new BoxConstraints(0f, availLabel, 0f, limits.maxHeight()), false);
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : (BADGE_SIZE + 16f + lm.width());
            float h = Math.max(BADGE_SIZE + 8f, lm.height() + 8f);
            var size = limits.constrain(new Size(w, h));
            float badgeX = rtl ? (size.width() - 4f - BADGE_SIZE) : 4f;
            float badgeY = (size.height() - BADGE_SIZE) * 0.5f;
            badgeRect = new Rect(badgeX, badgeY, BADGE_SIZE, BADGE_SIZE);
            if (badgeLabel != null) {
                var nm = cx.layout(badgeLabel, BoxConstraints.loose(new Size(BADGE_SIZE, BADGE_SIZE)), false);
                cx.place(badgeLabel, badgeRect.centerX() - nm.width() * 0.5f, badgeRect.centerY() - nm.height() * 0.5f);
            }
            float labelX = rtl ? (badgeX - 8f - lm.width()) : (badgeX + BADGE_SIZE + 8f);
            cx.place(labelCol, labelX, (size.height() - lm.height()) * 0.5f);
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            var p = Theme.from(environment()).palette();
            boolean disabled = item.state() == StepState.DISABLED;
            if (hovered && !disabled && owner.allowStepJump) {
                var hover = p.surfaceHover();
                canvas.fillRoundedRect(RoundedRect.of(area, CornerRadii.all(6f)),
                        Brush.solid(Color.of(hover.space(), hover.c0(), hover.c1(), hover.c2(), 0.35f)));
            }
            if (!badgeRect.isEmpty()) {
                var rr = new Rect(area.x() + badgeRect.x(), area.y() + badgeRect.y(),
                        badgeRect.width(), badgeRect.height());
                Color[] colors = resolveBadgeColors(item.state(), active, p);
                canvas.fillCircle(rr.centerX(), rr.centerY(), BADGE_SIZE * 0.5f, Brush.solid(colors[0]));
                if (item.state() == StepState.INDEXED && !active) {
                    canvas.strokeRoundedRect(RoundedRect.of(rr.inset(0.5f, 0.5f), CornerRadii.all(BADGE_SIZE * 0.5f)),
                            1f, Brush.solid(p.border()));
                }
                @Nullable StandardIcon icon = switch (item.state()) {
                    case COMPLETE -> StandardIcon.CHECK;
                    case ERROR -> StandardIcon.WARNING;
                    default -> item.icon();
                };
                if (icon != null) {
                    var iconRect = new Rect(rr.centerX() - 7f, rr.centerY() - 7f, 14f, 14f);
                    VectorIcons.paint(canvas, icon, iconRect, colors[1], 1.7f);
                }
            }
            if ((focusManager().currentFocus() != null && focusManager().currentFocus().widget() == this)
                    && focusManager().isFocusVisible()) {
                canvas.strokeRoundedRect(RoundedRect.of(area.inset(1f, 1f), CornerRadii.all(6f)),
                        2f, Brush.solid(p.focusRing()));
            }
        }
    }
}
