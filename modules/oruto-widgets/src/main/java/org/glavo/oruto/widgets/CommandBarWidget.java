package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Priority-driven adaptive toolbar that overflows lower-priority primary commands into a `...` menu.
@NotNullByDefault
public final class CommandBarWidget extends ContainerWidget {
    /// Configured primary commands in bar order.
    private @Unmodifiable List<CommandBarItem> primary = List.of();
    /// Secondary commands always hosted inside the overflow menu.
    private @Unmodifiable List<CommandBarItem> secondary = List.of();
    /// Label layout mode for primary command buttons.
    private CommandBarLabelPosition labelPosition = CommandBarLabelPosition.BESIDE;
    /// Optional explicit override forcing or hiding the overflow trigger.
    private @Nullable Boolean overflowButtonOverride;
    /// Built widgets aligned 1:1 with {@link #primary}.
    private final List<Widget> primaryWidgets = new ArrayList<>();
    /// Trigger widget for overflowed primary commands and secondary commands.
    private MenuWidget overflowMenu = MenuWidget.of("...", List.of(MenuItem.separator()));
    /// Active subset of children participating in paint, hit-testing, focus, and semantics.
    private @Unmodifiable List<Widget> active = List.of();
    /// Number of non-separator primary commands moved to overflow in the latest layout pass.
    private int overflowedPrimaryCount;
    /// Overflowed primary items paired with {@link #secondary} from the latest layout pass.
    private @Unmodifiable List<CommandBarItem> lastOverflowItems = List.of();

    /// Creates an empty command bar.
    public CommandBarWidget() {
        rebuildChildren();
    }

    /// Replaces primary commands displayed directly on the bar when space permits.
    public CommandBarWidget primaryCommands(List<CommandBarItem> items) {
        checkMutation();
        primary = List.copyOf(Objects.requireNonNull(items, "items"));
        rebuildChildren();
        return this;
    }

    /// Replaces secondary commands always placed in the overflow menu.
    public CommandBarWidget secondaryCommands(List<CommandBarItem> items) {
        checkMutation();
        secondary = List.copyOf(Objects.requireNonNull(items, "items"));
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Configures label layout mode (`BESIDE`, `BOTTOM`, or icon-only `COLLAPSED`).
    public CommandBarWidget labelPosition(CommandBarLabelPosition position) {
        checkMutation();
        if (labelPosition != Objects.requireNonNull(position, "position")) {
            labelPosition = position;
            rebuildChildren();
        }
        return this;
    }

    /// Returns the active label layout mode.
    public CommandBarLabelPosition labelPosition() {
        return labelPosition;
    }

    /// Forces the overflow button visible or hidden; leave unset for automatic visibility.
    public CommandBarWidget overflowButtonVisible(boolean visible) {
        checkMutation();
        overflowButtonOverride = visible;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Reports how many non-separator primary commands overflowed in the latest layout pass.
    public int overflowedPrimaryCount() {
        return overflowedPrimaryCount;
    }

    /// Returns the deduplicated command items currently residing inside the overflow menu.
    public @Unmodifiable List<CommandBarItem> overflowItems() {
        return lastOverflowItems;
    }

    /// Returns the subset of children currently visible in the bar (excluding overflowed primary items).
    @Override
    public @Unmodifiable List<Widget> activeChildren() {
        return active;
    }

    /// Rebuilds child widgets for all primary items plus the overflow menu trigger.
    private void rebuildChildren() {
        primaryWidgets.clear();
        var all = new ArrayList<Widget>(primary.size() + 1);
        for (var item : primary) {
            Widget widget = createWidget(item);
            primaryWidgets.add(widget);
            all.add(widget);
        }
        all.add(overflowMenu);
        children(all.toArray(Widget[]::new));
        active = List.copyOf(all);
        markDirty(DirtyDomain.LAYOUT);
    }

    /// Constructs the widget representing one primary command or separator.
    private Widget createWidget(CommandBarItem item) {
        if (item.isSeparator()) {
            return DividerWidget.vertical();
        }
        String text = labelPosition == CommandBarLabelPosition.COLLAPSED && item.icon() != null ? "" : item.label();
        var btn = ActionButtonWidget.of(text, Objects.requireNonNullElse(item.action(), () -> {}))
                .controlStyle(ControlStyle.QUIET)
                .size(ControlSize.S)
                .leadingIcon(item.icon())
                .role(item.role());
        btn.semanticName(item.label());
        if (item.disabled()) btn.disabled(true);
        if (item.accelerator() != null) btn.accelerator(item.accelerator());
        if (labelPosition == CommandBarLabelPosition.COLLAPSED && !item.label().isEmpty()) {
            return TooltipWidget.of(btn, item.label());
        }
        return btn;
    }

    /// Collapses leading, trailing, and consecutive duplicate separators.
    public static @Unmodifiable List<CommandBarItem> collapseSeparators(List<CommandBarItem> items) {
        var result = new ArrayList<CommandBarItem>(items.size());
        boolean lastWasSeparator = true;
        for (var item : items) {
            if (item.isSeparator()) {
                if (!lastWasSeparator) {
                    result.add(item);
                    lastWasSeparator = true;
                }
            } else {
                result.add(item);
                lastWasSeparator = false;
            }
        }
        while (!result.isEmpty() && result.getLast().isSeparator()) {
            result.removeLast();
        }
        return List.copyOf(result);
    }

    /// Partitions primary commands by `overflowOrder` in a single measure pass.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        float gap = 4f;
        float maxW = constraints.maxWidth();
        int n = primary.size();
        float[] widths = new float[n];
        boolean[] overflowed = new boolean[n];
        float totalPrimaryWidth = 0f;
        int visibleCount = 0;

        var childLimits = BoxConstraints.loose(new Size(
                Float.isFinite(maxW) ? maxW : Float.POSITIVE_INFINITY, constraints.maxHeight()));
        var measured = new LayoutMetrics[n];
        for (int i = 0; i < n; i++) {
            var m = cx.layout(primaryWidgets.get(i), childLimits, false);
            measured[i] = m;
            widths[i] = m.width();
            totalPrimaryWidth += m.width();
            visibleCount++;
        }
        if (visibleCount > 1) totalPrimaryWidth += gap * (visibleCount - 1);

        boolean needsOverflow = !secondary.isEmpty()
                || Boolean.TRUE.equals(overflowButtonOverride)
                || (Float.isFinite(maxW) && totalPrimaryWidth > maxW);
        @Nullable LayoutMetrics overflowMetrics = needsOverflow
                ? cx.layout(overflowMenu, childLimits, false) : null;
        float overflowBtnWidth = overflowMetrics == null ? 0f : Math.max(32f, overflowMetrics.width());

        if (Float.isFinite(maxW) && needsOverflow) {
            while (true) {
                float used = overflowBtnWidth;
                int count = 0;
                for (int i = 0; i < n; i++) {
                    if (overflowed[i]) continue;
                    used += widths[i];
                    count++;
                }
                if (count > 0) used += gap * count; // gap before overflow trigger too
                if (used <= maxW) break;
                int victim = pickOverflowVictim(overflowed);
                if (victim < 0) break;
                overflowed[victim] = true;
            }
        }

        // Collapse redundant separators among visible primary items.
        boolean prevSep = true;
        int lastVisibleNonSep = -1;
        for (int i = 0; i < n; i++) {
            if (overflowed[i]) continue;
            if (primary.get(i).isSeparator()) {
                if (prevSep) overflowed[i] = true;
                else prevSep = true;
            } else {
                prevSep = false;
                lastVisibleNonSep = i;
            }
        }
        for (int i = n - 1; i > lastVisibleNonSep; i--) {
            if (!overflowed[i] && primary.get(i).isSeparator()) overflowed[i] = true;
        }

        // Build active children and overflow menu items.
        var activeList = new ArrayList<Widget>(n + 1);
        var activeMetrics = new ArrayList<LayoutMetrics>(n + 1);
        var overflowPrimary = new ArrayList<CommandBarItem>();
        int overflowCount = 0;
        for (int i = 0; i < n; i++) {
            if (overflowed[i]) {
                overflowPrimary.add(primary.get(i));
                if (!primary.get(i).isSeparator()) overflowCount++;
            } else {
                activeList.add(primaryWidgets.get(i));
                activeMetrics.add(measured[i]);
            }
        }
        overflowedPrimaryCount = overflowCount;

        var combinedOverflow = new ArrayList<CommandBarItem>(overflowPrimary);
        if (!overflowPrimary.isEmpty() && !secondary.isEmpty()) {
            combinedOverflow.add(CommandBarItem.separator());
        }
        combinedOverflow.addAll(secondary);
        lastOverflowItems = collapseSeparators(combinedOverflow);

        boolean showOverflow = !Boolean.FALSE.equals(overflowButtonOverride)
                && (Boolean.TRUE.equals(overflowButtonOverride) || !lastOverflowItems.isEmpty());
        if (showOverflow) {
            if (overflowMetrics == null) overflowMetrics = cx.layout(overflowMenu, childLimits, false);
            activeList.add(overflowMenu);
            activeMetrics.add(overflowMetrics);
        }
        active = List.copyOf(activeList);

        float x = 0f;
        float height = constraints.minHeight();
        for (int i = 0; i < active.size(); i++) {
            var child = active.get(i);
            var m = activeMetrics.get(i);
            cx.place(child, x, 0f);
            x += m.width() + (i + 1 < active.size() ? gap : 0f);
            height = Math.max(height, m.height());
        }
        Size constrained = constraints.constrain(new Size(x, height));
        return LayoutMetrics.of(constrained.width(), constrained.height());
    }

    /// Selects the highest-`overflowOrder` (right-most on tie) overflowable primary item.
    private int pickOverflowVictim(boolean[] overflowed) {
        int victim = -1;
        int bestOrder = Integer.MIN_VALUE;
        for (int i = primary.size() - 1; i >= 0; i--) {
            if (overflowed[i]) continue;
            var item = primary.get(i);
            if (!item.allowOverflow()) continue;
            if (item.overflowOrder() > bestOrder) {
                bestOrder = item.overflowOrder();
                victim = i;
            }
        }
        return victim;
    }
}
