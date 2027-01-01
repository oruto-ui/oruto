package org.glavo.oruto.theme.fluent2.component;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Horizontal {@code TOP} mode navigation strip with automatic overflow into a {@code ...} flyout button.
@NotNullByDefault
final class Fluent2TopNavOverflowBar<K> extends ContainerWidget {
    /// Owning navigation view receiving item selections.
    private final Fluent2NavigationViewWidget<K> owner;
    /// Rendered horizontal item rows.
    private final List<Fluent2NavigationViewWidget.NavRow<K>> rows = new ArrayList<>();
    /// Parallel item metadata for building the overflow flyout menu.
    private final List<Fluent2NavigationEntry.Item<K>> items = new ArrayList<>();
    /// Overflow trigger and flyout host.
    private final Fluent2FlyoutWidget overflow;
    /// Active children exposed by the latest layout pass.
    private @Unmodifiable List<Widget> active = List.of();
    /// Number of leading items fitting inline.
    private int fitCount;
    /// Number of trailing items moved into the overflow menu.
    private int overflowCount;

    /// Builds the strip and its overflow trigger for {@code entries}.
    Fluent2TopNavOverflowBar(Fluent2NavigationViewWidget<K> owner, List<Fluent2NavigationEntry<K>> entries) {
        this.owner = owner;
        var all = new ArrayList<Widget>();
        for (var entry : entries) {
            if (entry instanceof Fluent2NavigationEntry.Item<K> item) {
                items.add(item);
                var row = new Fluent2NavigationViewWidget.NavRow<>(owner, item, 0, !item.children().isEmpty(), false, true);
                rows.add(row);
                all.add(row);
            }
        }
        var trigger = ActionButtonWidget.of("...", this::toggleOverflow)
                .controlStyle(ControlStyle.QUIET)
                .size(ControlSize.S);
        trigger.semanticName("More navigation items");
        overflow = Fluent2FlyoutWidget.of(trigger, this::buildOverflowMenu).padding(4f, 4f);
        all.add(overflow);
        children(all.toArray(Widget[]::new));
        active = List.copyOf(all);
    }

    /// Toggles the overflow flyout menu.
    private void toggleOverflow() {
        overflow.toggle();
    }

    /// Materializes overflow menu buttons for entries starting at {@link #fitCount}.
    private WidgetSource buildOverflowMenu() {
        var menuRows = new ArrayList<Widget>();
        for (int i = fitCount; i < items.size(); i++) {
            var item = items.get(i);
            var btn = ActionButtonWidget.of(item.label(), () -> {
                owner.selectFromBar(item.key());
                overflow.close();
            }).controlStyle(ControlStyle.QUIET).size(ControlSize.M);
            if (item.disabled()) btn.disabled(true);
            menuRows.add(btn);
        }
        return ColumnWidget.create().gap(2f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(menuRows.toArray(Widget[]::new));
    }

    /// Returns the number of entries currently relegated to the overflow menu.
    int overflowCount() {
        return overflowCount;
    }

    @Override
    public @Unmodifiable List<Widget> activeChildren() {
        return active;
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        float maxW = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : Float.POSITIVE_INFINITY;
        float gap = 4f;
        var loose = new BoxConstraints(0f, Float.POSITIVE_INFINITY, 0f, 36f);
        float overflowW = cx.intrinsic(overflow, IntrinsicKind.MAX_INLINE, 36f);
        if (!(overflowW > 0f)) overflowW = 36f;

        var widths = new float[rows.size()];
        float totalW = 0f;
        for (int i = 0; i < rows.size(); i++) {
            var m = cx.layout(rows.get(i), loose, false);
            widths[i] = m.width();
            totalW += widths[i] + (i > 0 ? gap : 0f);
        }

        int fitted = rows.size();
        if (totalW > maxW) {
            float used = overflowW;
            fitted = 0;
            for (int i = 0; i < rows.size(); i++) {
                float needed = widths[i] + (fitted > 0 ? gap : 0f) + gap;
                if (used + needed <= maxW) {
                    used += widths[i] + gap;
                    fitted++;
                } else {
                    break;
                }
            }
        }

        fitCount = fitted;
        overflowCount = rows.size() - fitted;
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        var nextActive = new ArrayList<Widget>(fitted + (overflowCount > 0 ? 1 : 0));
        float cursor = 0f;
        float totalUsed = 0f;
        for (int i = 0; i < fitted; i++) totalUsed += widths[i] + (i > 0 ? gap : 0f);
        if (overflowCount > 0) totalUsed += (fitted > 0 ? gap : 0f) + overflowW;

        float width = Float.isFinite(maxW) ? Math.min(maxW, Math.max(limits.minWidth(), totalUsed))
                : Math.max(limits.minWidth(), totalUsed);
        for (int i = 0; i < fitted; i++) {
            float x = rtl ? width - cursor - widths[i] : cursor;
            cx.place(rows.get(i), x, 0f);
            nextActive.add(rows.get(i));
            cursor += widths[i] + gap;
        }
        if (overflowCount > 0) {
            var om = cx.layout(overflow, BoxConstraints.tightFor(overflowW, 36f), false);
            float ox = rtl ? width - cursor - om.width() : cursor;
            cx.place(overflow, ox, 0f);
            nextActive.add(overflow);
        }
        active = List.copyOf(nextActive);
        return LayoutMetrics.of(width, 36f);
    }
}
